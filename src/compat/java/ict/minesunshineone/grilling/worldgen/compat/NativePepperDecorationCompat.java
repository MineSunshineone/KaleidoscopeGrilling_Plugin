package ict.minesunshineone.grilling.worldgen.compat;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.kaleidoscope.lib.compat.EntityClassResolver;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.world.chunk.ChunkGenerationStage;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.description.method.MethodDescription;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.Implementation;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Multi-version (1.21.1-26.3) decorator weaver appending pepper generation before step advance. */
public final class NativePepperDecorationCompat implements AutoCloseable {
    static final String TARGET = ChunkGenerator.class.getName();
    static final String CE_TARGET = "net.momirealms.craftengine.bukkit.world.gen.InjectedCustomChunkGenerator";
    static final String BRIDGE = PepperDecorationBridge.class.getName();

    private final Field handler;
    private final Field step;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;

    public NativePepperDecorationCompat(int stage, Consumer<Object[]> callback) {
        boolean hasVanillaSplit;
        boolean hasFeaturePlacer;
        try {
            ClassLoader serverLoader = ChunkGenerator.class.getClassLoader();
            Class<?> ceTarget = Class.forName(CE_TARGET, true, BukkitCraftEngine.class.getClassLoader());
            ceTarget.getDeclaredMethod("beginStage", Object.class, ChunkGenerationStage.class);
            ceTarget.getDeclaredMethod("finishDecoration", Object.class, Object.class, Object.class, Runnable.class);
            hasVanillaSplit = hasAddVanillaDecorations(ChunkGenerator.class);
            hasFeaturePlacer = EntityClassResolver.resolveOptional(
                    "net.minecraft.world.level.levelgen.placement.FeaturePlacer") != null;
            Class<?> bridge = NativeHookInstaller.injectClass(serverLoader, PepperDecorationBridge.class);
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
        this.instrumentation = NativeHookInstaller.instrumentation();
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
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                 boolean loaded, DynamicType dynamic) {
                        changed.add(type.getName());
                    }
                })
                .type(namedOneOf(TARGET, CE_TARGET))
                .transform((builder, type, loader, module, domain) -> TARGET.equals(type.getName())
                        ? visitor(builder, hasVanillaSplit, hasFeaturePlacer)
                        : captureVisitor(builder))
                .installOn(this.instrumentation);
        if (failure.get() != null || !changed.containsAll(Set.of(TARGET, CE_TARGET))) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native pepper decoration weaving failed: " + changed, failure.get());
        }
        try {
            this.step.setInt(null, stage);
            this.handler.set(null, callback);
        } catch (IllegalAccessException error) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException(error);
        }
    }

    private static boolean hasAddVanillaDecorations(Class<?> generatorClass) {
        for (Method method : generatorClass.getDeclaredMethods()) {
            if ("addVanillaDecorations".equals(method.getName()) && method.getParameterCount() == 3) {
                return true;
            }
        }
        return false;
    }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder, boolean hasVanillaSplit, boolean hasFeaturePlacer) {
        String loopMethod = hasVanillaSplit ? "addVanillaDecorations" : "applyBiomeDecoration";
        return builder
                .visit(Advice.to(ApplyDecorationErrorAdvice.class).on(named("applyBiomeDecoration").and(takesArguments(3))))
                .visit(new AsmVisitorWrapper.ForDeclaredMethods()
                        .method(named(loopMethod).and(takesArguments(3)), new StageVisitor(hasFeaturePlacer))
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
        private final boolean expectFeaturePlacer;

        StageVisitor(boolean expectFeaturePlacer) {
            this.expectFeaturePlacer = expectFeaturePlacer;
        }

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
            if (!"net.minecraft.world.level.WorldGenLevel".equals(method.getParameters().get(0).getType().asErasure().getName())) {
                throw new IllegalStateException("Unexpected decoration world parameter");
            }
            boolean usePlacer = this.expectFeaturePlacer;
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
                            && "featuresPerStep".equals(name)
                            && "Ljava/util/function/Supplier;".equals(descriptor)) {
                        this.featureCast = true;
                        this.featureFields++;
                    }
                    super.visitFieldInsn(opcode, owner, name, descriptor);
                }

                @Override
                public void visitTypeInsn(int opcode, String typeName) {
                    if (this.featureCast && opcode == Opcodes.CHECKCAST && "java/util/List".equals(typeName)) {
                        this.featuresStore = true;
                        this.featureCast = false;
                    }
                    super.visitTypeInsn(opcode, typeName);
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
                    if ("net/minecraft/core/SectionPos".equals(owner)
                            && "origin".equals(name)
                            && "()Lnet/minecraft/core/BlockPos;".equals(descriptor)) {
                        this.originStore = true;
                        this.originCalls++;
                    }
                    if ("net/minecraft/world/level/levelgen/WorldgenRandom".equals(owner)) {
                        if ("<init>".equals(name) && "(Lnet/minecraft/util/RandomSource;)V".equals(descriptor)) {
                            this.randomStore = true;
                            this.randomConstructors++;
                        }
                        if ("setDecorationSeed".equals(name) && "(JII)J".equals(descriptor) && this.seed < 0) {
                            this.seedStore = true;
                        }
                        if ("setFeatureSeed".equals(name) && "(JII)V".equals(descriptor)) {
                            if (this.lastOpcode != Opcodes.ILOAD || (this.stage >= 0 && this.stage != this.lastVar)) {
                                throw new IllegalStateException("Decoration step local changed");
                            }
                            this.stage = this.lastVar;
                            this.seedCalls++;
                        }
                    }
                    if (usePlacer && "net/minecraft/world/level/levelgen/placement/FeaturePlacer".equals(owner)
                            && "<init>".equals(name)
                            && "(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;)V".equals(descriptor)) {
                        this.placerStore = true;
                        this.placerConstructors++;
                    }
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                }

                @Override
                public void visitIincInsn(int variable, int increment) {
                    if (variable == this.stage) {
                        if (increment != 1 || this.origin < 0 || this.features < 0 || this.seed < 0
                                || this.random < 0 || (usePlacer && this.placer < 0)) {
                            throw new IllegalStateException("Native decoration loop layout changed");
                        }
                        super.visitVarInsn(Opcodes.ALOAD, 1);
                        super.visitVarInsn(Opcodes.ALOAD, this.origin);
                        super.visitVarInsn(Opcodes.ALOAD, this.features);
                        super.visitVarInsn(Opcodes.ALOAD, this.random);
                        // >=26.3 passes FeaturePlacer local; <26.3 passes `this` (ChunkGenerator).
                        super.visitVarInsn(Opcodes.ALOAD, usePlacer ? this.placer : 0);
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
                    int expectedPlacers = usePlacer ? 1 : 0;
                    if (this.hooks != 1 || this.seedCalls != 2 || this.featureFields != 1
                            || this.originCalls != 1 || this.randomConstructors != 1 || this.placerConstructors != expectedPlacers) {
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
