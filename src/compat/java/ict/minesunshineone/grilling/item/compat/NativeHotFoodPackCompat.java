package ict.minesunshineone.grilling.item.compat;

import java.lang.instrument.Instrumentation;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.is;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** CE pack workflow hook using NativeHookRegistry (zero injected bridge classes). */
public final class NativeHotFoodPackCompat implements AutoCloseable {
    public static final String TARGET = "net.momirealms.craftengine.core.pack.AbstractPackManager$WorkflowRun";
    public static final String KEY = "grilling:hot_food_pack";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Consumer<Object> callback;
    private boolean closed;

    public NativeHotFoodPackCompat(Consumer<Object> callback) {
        this.callback = Objects.requireNonNull(callback, "callback");
        this.serverLoader = Entity.class.getClassLoader();
        ClassLoader targetLoader;
        try {
            Class<?> target = Class.forName(TARGET);
            targetLoader = target.getClassLoader();
            target.getMethod("generate", Class.forName("net.momirealms.craftengine.core.pack.PackGenerationOptions"));
            target.getMethod("loadZip", String.class);
            target.getMethod("generatedPackPath");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("CE pack workflow signatures changed", error);
        }
        NativeHookInstaller.bind(this.serverLoader, KEY, this.callback);
        NativeHookRegistry.bind(KEY, this.callback);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger transformed = new AtomicInteger();
        try {
            this.transformer = new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED))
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
                                transformed.incrementAndGet();
                            }
                        }
                    })
                    .type(named(TARGET), is(targetLoader))
                    .transform((builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(GeneratedAdvice.class).on(named("generate").or(named("loadZip")).and(takesArguments(1)))))
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            unbind();
            throw error;
        }
        if (failure.get() != null || transformed.get() != 1) {
            unbind();
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("CE hot food model hook incomplete", failure.get());
        }
    }

    private void unbind() {
        NativeHookInstaller.unbind(this.serverLoader, KEY, this.callback);
        NativeHookRegistry.unbind(KEY, this.callback);
    }

    public static final class GeneratedAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object context) {
            Object fn = NativeHookRegistry.get(KEY);
            if (fn instanceof Consumer consumer) {
                consumer.accept(context);
            }
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        unbind();
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Cannot restore CE pack workflow");
        }
    }
}
