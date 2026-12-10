package ict.minesunshineone.kaleidoscope.effect;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.NamespacedKey;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** The server counterpart of Cookery's PowderSnowBlock/LivingEntity mixins. */
final class PowderSnowPhysicsPatch implements AutoCloseable {
    static final NamespacedKey WALK = new NamespacedKey("kaleidoscope_addons", "tundra_walk");
    private static final String BRIDGE = PowderSnowBridge.class.getName();
    private final ResettableClassFileTransformer transformer;
    private final Instrumentation instrumentation;
    private boolean closed;

    PowderSnowPhysicsPatch() {
        try {
            if (PowderSnowBlock.class.getDeclaredMethod("canEntityWalkOnPowderSnow", Entity.class).getReturnType() != boolean.class) {
                throw new IllegalStateException("Powder snow collision method is unavailable on this server");
            }
            if (LivingEntity.class.getDeclaredMethod("getBlockSpeedFactor").getReturnType() != float.class) {
                throw new IllegalStateException("Block speed method is unavailable on this server");
            }
            ClassLoader serverLoader = Entity.class.getClassLoader();
            try {
                Class.forName(BRIDGE, false, serverLoader);
            } catch (ClassNotFoundException missing) {
                ClassFileLocator locator = BridgeBytecode.locator(getClass().getClassLoader(), serverLoader);
                new ByteBuddy()
                        .redefine(TypePool.Default.of(locator).describe(BRIDGE).resolve(), locator)
                        .make()
                        .load(serverLoader, ClassLoadingStrategy.Default.INJECTION);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Server snow implementation is unavailable", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException missing) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger changed = new AtomicInteger();
        this.transformer = new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED))
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(
                            net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,
                            ClassLoader loader,
                            JavaModule module,
                            boolean loaded,
                            net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic
                    ) {
                        changed.incrementAndGet();
                    }
                })
                .type(named(PowderSnowBlock.class.getName()).or(named(LivingEntity.class.getName())))
                .transform((builder, type, loader, module, domain) -> type.getName().endsWith("PowderSnowBlock")
                        ? builder.visit(Advice.to(WalkAdvice.class).on(named("canEntityWalkOnPowderSnow").and(takesArguments(1)).and(returns(boolean.class))))
                        : builder.visit(Advice.to(SpeedAdvice.class).on(named("getBlockSpeedFactor").and(takesArguments(0)).and(returns(float.class)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || changed.get() != 2) {
            close();
            throw new IllegalStateException("Snow physics advice could not be applied", failure.get());
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Cannot restore Tundra Strider physics");
        }
        this.closed = true;
    }

    public static final class WalkAdvice {
        @Advice.OnMethodExit(suppress = RuntimeException.class)
        public static void exit(@Advice.Argument(0) Object entity, @Advice.Return(readOnly = false) boolean result) {
            if (!result) {
                result = PowderSnowBridge.canWalk(entity);
            }
        }
    }

    public static final class SpeedAdvice {
        @Advice.OnMethodExit(suppress = RuntimeException.class)
        public static void exit(@Advice.This Object entity, @Advice.Return(readOnly = false) float result) {
            result = PowderSnowBridge.speedFactor(entity, result);
        }
    }
}
