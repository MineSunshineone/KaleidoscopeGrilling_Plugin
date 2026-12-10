package ict.minesunshineone.grilling.effect.compat;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) Entity.saveWithoutId hook capturing dragon health before serialization.
 * Probes >=1.21.6 (ValueOutput, boolean, boolean, boolean), 1.21.1-1.21.5 Paper (CompoundTag, boolean, boolean, boolean),
 * and vanilla 1-arg (CompoundTag) without static links to ValueOutput.
 */
public final class NativeDragonHealthSaveCompat implements AutoCloseable {
    public static final String KEY = "grilling:dragon_health_save";
    private static final String TARGET = Entity.class.getName();

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Function<LivingEntity, Runnable> callback;
    private boolean closed;

    public NativeDragonHealthSaveCompat(Function<LivingEntity, Runnable> callback) {
        this.callback = Objects.requireNonNull(callback, "callback");
        this.serverLoader = Entity.class.getClassLoader();
        int argCount = detectSaveArgCount();
        try {
            Entity.class.getDeclaredField("bukkitEntity");
        } catch (NoSuchFieldException error) {
            throw new IllegalStateException("Native Entity.bukkitEntity field missing", error);
        }
        NativeHookInstaller.bind(this.serverLoader, KEY, this.callback);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger changed = new AtomicInteger();
        try {
            this.transformer = new AgentBuilder.Default()
                    .disableClassFormatChanges()
                    .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                            if (TARGET.equals(name)) {
                                failure.compareAndSet(null, error);
                            }
                        }

                        @Override
                        public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                     boolean loaded, DynamicType dynamic) {
                            if (TARGET.equals(type.getName())) {
                                changed.incrementAndGet();
                            }
                        }
                    })
                    .type(named(TARGET))
                    .transform((builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(SaveAdvice.class).on(named("saveWithoutId").and(takesArguments(argCount)))
                    ))
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            NativeHookInstaller.unbind(this.serverLoader, KEY, this.callback);
            throw error;
        }
        if (failure.get() != null || changed.get() != 1) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbind(this.serverLoader, KEY, this.callback);
            throw new IllegalStateException("Dragon health save hook was not installed", failure.get());
        }
    }

    private static int detectSaveArgCount() {
        boolean has4 = false;
        boolean has1 = false;
        for (Method method : Entity.class.getDeclaredMethods()) {
            if (!"saveWithoutId".equals(method.getName())) {
                continue;
            }
            Class<?>[] params = method.getParameterTypes();
            if (params.length == 4 && params[1] == boolean.class && params[2] == boolean.class && params[3] == boolean.class) {
                String first = params[0].getName();
                if ("net.minecraft.world.level.storage.ValueOutput".equals(first)
                        || "net.minecraft.nbt.CompoundTag".equals(first)) {
                    has4 = true;
                }
            } else if (params.length == 1 && "net.minecraft.nbt.CompoundTag".equals(params[0].getName())) {
                has1 = true;
            }
        }
        if (has4) {
            return 4;
        }
        if (has1) {
            return 1;
        }
        throw new IllegalStateException("Native Entity.saveWithoutId signature not found");
    }

    public static final class SaveAdvice {
        @Advice.OnMethodEnter(suppress = RuntimeException.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Runnable enter(@Advice.FieldValue(value = "bukkitEntity", typing = Assigner.Typing.DYNAMIC) Object entity) {
            if (!(entity instanceof LivingEntity living) || !Bukkit.isOwnedByCurrentRegion(living)) {
                return null;
            }
            Object callback = NativeHookRegistry.get(KEY);
            return callback instanceof Function fn ? (Runnable) fn.apply(living) : null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = RuntimeException.class)
        public static void exit(@Advice.Enter Runnable restore) {
            if (restore != null) {
                restore.run();
            }
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        NativeHookInstaller.unbind(this.serverLoader, KEY, this.callback);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Dragon health save hook reset rejected");
        }
    }
}
