package ict.minesunshineone.grilling.effect;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.ValueOutput;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Capture before Bukkit values are serialized; never turn the temporary health bonus permanent. */
final class NativeDragonHealthSave implements AutoCloseable {
    static final String TARGET = Entity.class.getName();
    private static final String BRIDGE_CLASS = DragonHealthSaveBridge.class.getName();

    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Field handlerField;
    private boolean closed;

    NativeDragonHealthSave(Function<LivingEntity, Runnable> callback) {
        Objects.requireNonNull(callback, "callback");
        ClassLoader serverLoader = Entity.class.getClassLoader();
        try {
            if (Entity.class.getDeclaredMethod("saveWithoutId", ValueOutput.class, boolean.class, boolean.class, boolean.class).getReturnType() != void.class) {
                throw new IllegalStateException("Native entity save signature changed");
            }
            Entity.class.getDeclaredField("bukkitEntity");
            Class<?> bridge;
            try {
                bridge = Class.forName(BRIDGE_CLASS, false, serverLoader);
            } catch (ClassNotFoundException missing) {
                ClassFileLocator locator = BridgeBytecode.locator(getClass().getClassLoader(), serverLoader);
                bridge = new ByteBuddy()
                        .redefine(TypePool.Default.of(locator).describe(BRIDGE_CLASS).resolve(), locator)
                        .make()
                        .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                        .getLoaded();
            }
            this.handlerField = bridge.getField("handler");
            this.handlerField.set(null, callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind dragon health serialization", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException absent) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger changed = new AtomicInteger();
        try {
            this.transformer = new AgentBuilder.Default()
                    .disableClassFormatChanges()
                    .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                            if (name.equals(TARGET)) {
                                failure.compareAndSet(null, error);
                            }
                        }

                        @Override
                        public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                            if (type.getName().equals(TARGET)) {
                                changed.incrementAndGet();
                            }
                        }
                    })
                    .type(named(TARGET))
                    .transform((builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(Save.class).on(named("saveWithoutId").and(takesArguments(4)))
                    ))
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            clearHandler();
            throw error;
        }
        if (failure.get() != null || changed.get() != 1) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            clearHandler();
            throw new IllegalStateException("Dragon health save hook was not installed", failure.get());
        }
    }

    private void clearHandler() {
        try {
            this.handlerField.set(null, null);
        } catch (IllegalAccessException ignored) {
        }
    }

    public static final class Save {
        @Advice.OnMethodEnter(suppress = RuntimeException.class)
        public static Runnable enter(@Advice.FieldValue(value = "bukkitEntity", typing = Assigner.Typing.DYNAMIC) Object entity) {
            if (!(entity instanceof LivingEntity living) || !Bukkit.isOwnedByCurrentRegion(living)) {
                return null;
            }
            Function<LivingEntity, Runnable> handler = DragonHealthSaveBridge.handler;
            return handler != null ? handler.apply(living) : null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = RuntimeException.class)
        public static void exit(@Advice.Enter Runnable restore) {
            if (restore != null) {
                restore.run();
            }
        }
    }

    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        clearHandler();
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Dragon health save hook reset rejected");
        }
    }
}
