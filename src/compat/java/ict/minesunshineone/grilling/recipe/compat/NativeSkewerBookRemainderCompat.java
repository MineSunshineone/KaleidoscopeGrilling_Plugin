package ict.minesunshineone.grilling.recipe.compat;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.BridgeBytecode;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.is;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isStatic;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** CE 26.11 RecipeConversions#remainder hook using NativeHookRegistry (same signature across 1.21.1-26.3). */
public final class NativeSkewerBookRemainderCompat implements AutoCloseable {
    public static final String TARGET = "net.momirealms.craftengine.bukkit.item.recipe.RecipeConversions";
    public static final String KEY = "grilling:skewer_book_remainder";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Function<Object, Object> callback;
    private boolean closed;

    public NativeSkewerBookRemainderCompat(Function<Object, Object> callback) {
        this.callback = Objects.requireNonNull(callback, "callback");
        this.serverLoader = Entity.class.getClassLoader();
        Class<?> helper;
        try {
            helper = Class.forName(TARGET, false, CraftEngine.class.getClassLoader());
            Method method = helper.getDeclaredMethod("remainder", Key.class, Object.class);
            if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != Object.class) {
                throw new NoSuchMethodException("Unexpected remainder signature");
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Unsupported CE native recipe remainder binding", error);
        }
        NativeHookInstaller.bind(this.serverLoader, KEY, this.callback);
        NativeHookRegistry.bind(KEY, this.callback);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean installed = new AtomicBoolean();
        try {
            this.transformer = new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED))
                    .disableClassFormatChanges()
                    .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                            failure.compareAndSet(null, error);
                        }

                        @Override
                        public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                     boolean loaded, DynamicType dynamicType) {
                            installed.set(true);
                        }
                    })
                    .type(named(TARGET), is(helper.getClassLoader()))
                    .transform((builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(RemainderAdvice.class, BridgeBytecode.locator(getClass().getClassLoader()))
                                    .on(named("remainder").and(isStatic()).and(takesArguments(Key.class, Object.class)))
                    ))
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            unbind();
            throw error;
        }
        if (failure.get() != null || !installed.get()) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            unbind();
            throw new IllegalStateException("Native skewer recording remainder was not installed", failure.get());
        }
    }

    private void unbind() {
        NativeHookInstaller.unbind(this.serverLoader, KEY, this.callback);
        NativeHookRegistry.unbind(KEY, this.callback);
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        unbind();
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native skewer recording remainder reset rejected");
        }
    }

    public static final class RemainderAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Object enter(@Advice.Argument(0) Object recipe, @Advice.Argument(1) Object stack) {
            if (recipe == null || !"kaleidoscope_grilling:record_skewer_recipe".equals(recipe.toString())) {
                return null;
            }
            Object callback = NativeHookRegistry.get(KEY);
            return callback instanceof Function fn ? fn.apply(stack) : null;
        }

        @Advice.OnMethodExit
        public static void exit(
                @Advice.Enter Object remainder,
                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result
        ) {
            if (remainder != null) {
                result = remainder;
            }
        }
    }
}
