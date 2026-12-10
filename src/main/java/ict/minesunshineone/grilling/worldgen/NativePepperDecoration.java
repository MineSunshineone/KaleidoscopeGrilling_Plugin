package ict.minesunshineone.grilling.worldgen;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.world.chunk.ChunkGenerationStage;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.description.method.MethodDescription;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.Implementation;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Append the custom feature before the native decoration loop advances to the next step. */
public final class NativePepperDecoration implements AutoCloseable {
    static final String TARGET = ChunkGenerator.class.getName();
    static final String CE_TARGET = "net.momirealms.craftengine.bukkit.world.gen.InjectedCustomChunkGenerator";
    static final String BRIDGE = PepperDecorationBridge.class.getName();

    private final Field handler;
    private final Field step;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;

    public NativePepperDecoration(ClassLoader pluginLoader, int stage, Consumer<Object[]> callback) {
        try {
            ClassLoader serverLoader = ChunkGenerator.class.getClassLoader();
            Class<?> ceTarget = Class.forName(CE_TARGET, true, BukkitCraftEngine.class.getClassLoader());
            ceTarget.getDeclaredMethod("beginStage", Object.class, ChunkGenerationStage.class);
            ceTarget.getDeclaredMethod("finishDecoration", Object.class, Object.class, Object.class, Runnable.class);
            Class<?> bridge;
            try {
                bridge = Class.forName(BRIDGE, false, serverLoader);
            } catch (ClassNotFoundException missing) {
                ClassFileLocator locator = BridgeBytecode.locator(pluginLoader, serverLoader);
                bridge = new ByteBuddy()
                        .redefine(TypePool.Default.of(locator).describe(BRIDGE).resolve(), locator)
                        .make()
                        .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                        .getLoaded();
            }
            bridge.getMethod("decorate", Object.class, Object.class, List.class, Object.class, Object.class, long.class, int.class);
            bridge.getMethod("begin");
            bridge.getMethod("capture", Object.class);
            bridge.getMethod("end");
            this.handler = bridge.getField("handler");
            this.step = bridge.getField("step");
            if (this.handler.get(null) != null) {
                throw new IllegalStateException("A Grilling decoration callback is already installed");
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot inject pepper decoration bridge", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException absent) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> changed = ConcurrentHashMap.newKeySet();
        this.transformer = new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        changed.add(type.getName());
                    }
                })
                .type(namedOneOf(TARGET, CE_TARGET))
                .transform((builder, type, loader, module, domain) -> type.getName().equals(TARGET) ? visitor(builder) : captureVisitor(builder))
                .installOn(agent);
        if (failure.get() != null || !changed.containsAll(Set.of(TARGET, CE_TARGET))) {
            this.transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native pepper decoration weaving failed: " + changed, failure.get());
        }
        try {
            this.step.setInt(null, stage);
            this.handler.set(null, callback);
        } catch (IllegalAccessException error) {
            this.transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException(error);
        }
    }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder) {
        return builder
                .visit(Advice.to(ApplyDecorationErrorAdvice.class).on(named("applyBiomeDecoration").and(takesArguments(3))))
                .visit(new AsmVisitorWrapper.ForDeclaredMethods()
                        .method(named("addVanillaDecorations").and(takesArguments(3)), new StageVisitor())
                        .writerFlags(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES));
    }

    static DynamicType.Builder<?> captureVisitor(DynamicType.Builder<?> builder) {
        return builder
                .visit(Advice.to(BeginStageAdvice.class).on(named("beginStage").and(takesArguments(2))))
                .visit(Advice.to(FinishDecorationAdvice.class).on(named("finishDecoration").and(takesArguments(4))));
    }

    public static final class BeginStageAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.Argument(1) Object stage, @Advice.Return Object save) {
            if (stage != null && "FEATURE".equals(stage.toString())) {
                PepperDecorationBridge.begin();
                PepperDecorationBridge.capture(save);
            }
        }
    }

    public static final class FinishDecorationAdvice {
        @Advice.OnMethodEnter
        public static void enter() {
            PepperDecorationBridge.end();
        }
    }

    public static final class ApplyDecorationErrorAdvice {
        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Thrown Throwable thrown) {
            if (thrown != null) {
                PepperDecorationBridge.end();
            }
        }
    }

    static final class StageVisitor implements AsmVisitorWrapper.ForDeclaredMethods.MethodVisitorWrapper {
        @Override
        public MethodVisitor wrap(
                TypeDescription type,
                MethodDescription method,
                MethodVisitor visitor,
                Implementation.Context context,
                TypePool pool,
                int writerFlags,
                int readerFlags
        ) {
            if (!method.getParameters().get(0).getType().asErasure().getName().equals("net.minecraft.world.level.WorldGenLevel")) {
                throw new IllegalStateException("Unexpected decoration world parameter");
            }
            return new MethodVisitor(Opcodes.ASM9, visitor) {
                int origin = -1;
                int features = -1;
                int random = -1;
                int placer = -1;
                int seed = -1;
                int stage = -1;
                int lastVar = -1;
                int lastOpcode = -1;
                int hooks;
                int seedCalls;
                int featureFields;
                int originCalls;
                int randomConstructors;
                int placerConstructors;
                boolean originStore;
                boolean seedStore;
                boolean featureCast;
                boolean featuresStore;
                boolean randomStore;
                boolean placerStore;

                @Override
                public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                    if (opcode == Opcodes.GETFIELD
                            && owner.equals(TARGET.replace('.', '/'))
                            && name.equals("featuresPerStep")
                            && descriptor.equals("Ljava/util/function/Supplier;")) {
                        this.featureCast = true;
                        this.featureFields++;
                    }
                    super.visitFieldInsn(opcode, owner, name, descriptor);
                }

                @Override
                public void visitTypeInsn(int opcode, String type) {
                    if (this.featureCast && opcode == Opcodes.CHECKCAST && type.equals("java/util/List")) {
                        this.featuresStore = true;
                        this.featureCast = false;
                    }
                    super.visitTypeInsn(opcode, type);
                }

                @Override
                public void visitVarInsn(int opcode, int variable) {
                    if (this.originStore && opcode == Opcodes.ASTORE) {
                        this.origin = variable;
                        this.originStore = false;
                    }
                    if (this.seedStore && opcode == Opcodes.LSTORE) {
                        this.seed = variable;
                        this.seedStore = false;
                    }
                    if (this.featuresStore && opcode == Opcodes.ASTORE) {
                        this.features = variable;
                        this.featuresStore = false;
                    }
                    if (this.randomStore && opcode == Opcodes.ASTORE) {
                        this.random = variable;
                        this.randomStore = false;
                    }
                    if (this.placerStore && opcode == Opcodes.ASTORE) {
                        this.placer = variable;
                        this.placerStore = false;
                    }
                    this.lastVar = variable;
                    this.lastOpcode = opcode;
                    super.visitVarInsn(opcode, variable);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                    if (owner.equals("net/minecraft/core/SectionPos")
                            && name.equals("origin")
                            && descriptor.equals("()Lnet/minecraft/core/BlockPos;")) {
                        this.originStore = true;
                        this.originCalls++;
                    }
                    if (owner.equals("net/minecraft/world/level/levelgen/WorldgenRandom")) {
                        if (name.equals("<init>") && descriptor.equals("(Lnet/minecraft/util/RandomSource;)V")) {
                            this.randomStore = true;
                            this.randomConstructors++;
                        }
                        if (name.equals("setDecorationSeed") && descriptor.equals("(JII)J") && this.seed < 0) {
                            this.seedStore = true;
                        }
                        if (name.equals("setFeatureSeed") && descriptor.equals("(JII)V")) {
                            if (this.lastOpcode != Opcodes.ILOAD || (this.stage >= 0 && this.stage != this.lastVar)) {
                                throw new IllegalStateException("Decoration step local changed");
                            }
                            this.stage = this.lastVar;
                            this.seedCalls++;
                        }
                    }
                    if (owner.equals("net/minecraft/world/level/levelgen/placement/FeaturePlacer")
                            && name.equals("<init>")
                            && descriptor.equals("(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;)V")) {
                        this.placerStore = true;
                        this.placerConstructors++;
                    }
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                }

                @Override
                public void visitIincInsn(int variable, int increment) {
                    if (variable == this.stage) {
                        if (increment != 1 || this.origin < 0 || this.features < 0 || this.seed < 0 || this.random < 0 || this.placer < 0) {
                            throw new IllegalStateException("Native decoration loop layout changed");
                        }
                        super.visitVarInsn(Opcodes.ALOAD, 1);
                        super.visitVarInsn(Opcodes.ALOAD, this.origin);
                        super.visitVarInsn(Opcodes.ALOAD, this.features);
                        super.visitVarInsn(Opcodes.ALOAD, this.random);
                        super.visitVarInsn(Opcodes.ALOAD, this.placer);
                        super.visitVarInsn(Opcodes.LLOAD, this.seed);
                        super.visitVarInsn(Opcodes.ILOAD, this.stage);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                BRIDGE.replace('.', '/'),
                                "decorate",
                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;JI)V",
                                false
                        );
                        this.hooks++;
                    }
                    super.visitIincInsn(variable, increment);
                }

                @Override
                public void visitEnd() {
                    if (this.hooks != 1 || this.seedCalls != 2 || this.featureFields != 1
                            || this.originCalls != 1 || this.randomConstructors != 1 || this.placerConstructors != 1) {
                        throw new IllegalStateException("Unexpected native decoration layout: "
                                + this.hooks + "/" + this.seedCalls + "/" + this.featureFields + "/"
                                + this.originCalls + "/" + this.randomConstructors + "/" + this.placerConstructors);
                    }
                    super.visitEnd();
                }
            };
        }
    }

    @Override
    public void close() {
        try {
            this.handler.set(null, null);
            this.step.setInt(null, -1);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException(error);
        }
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Cannot restore native pepper decoration hook");
        }
    }
}
