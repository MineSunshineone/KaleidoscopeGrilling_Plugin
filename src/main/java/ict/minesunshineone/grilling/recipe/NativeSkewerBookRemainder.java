package ict.minesunshineone.grilling.recipe;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.is;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isStatic;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** CE's definition-less vanilla fallback has no configurable per-recipe remainder. */
public final class NativeSkewerBookRemainder implements AutoCloseable {
    public static final String TARGET = "net.momirealms.craftengine.bukkit.item.recipe.RecipeConversions";
    private static final String BRIDGE_CLASS = SkewerBookRemainderBridge.class.getName();

    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Field handlerField;

    public NativeSkewerBookRemainder(Function<Object, Object> callback) {
        Objects.requireNonNull(callback, "callback");
        Class<?> helper;
        try {
            helper = Class.forName(TARGET, false, CraftEngine.class.getClassLoader());
            Method method = helper.getDeclaredMethod("remainder", Key.class, Object.class);
            if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != Object.class) {
                throw new NoSuchMethodException("Unexpected remainder signature");
            }
            ClassLoader serverLoader = Bukkit.class.getClassLoader();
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
            throw new IllegalStateException("Unsupported CE native recipe remainder binding", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException missing) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean installed = new AtomicBoolean();
        try {
            // Preserve CE's shipped generic annotations; the JVM still verifies the transformed class.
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
                                net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamicType
                        ) {
                            installed.set(true);
                        }
                    })
                    .type(named(TARGET), is(helper.getClassLoader()))
                    .transform((builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(RemainderAdvice.class, BridgeBytecode.locator(getClass().getClassLoader(), Bukkit.class.getClassLoader()))
                                    .on(named("remainder").and(isStatic()).and(takesArguments(Key.class, Object.class)))
                    ))
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            clearHandler();
            throw error;
        }
        if (failure.get() != null || !installed.get()) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            clearHandler();
            throw new IllegalStateException("Native skewer recording remainder was not installed", failure.get());
        }
    }

    private void clearHandler() {
        try {
            this.handlerField.set(null, null);
        } catch (IllegalAccessException ignored) {
        }
    }

    @Override
    public void close() {
        clearHandler();
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native skewer recording remainder reset rejected");
        }
    }

    public static final class RemainderAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static Object enter(@Advice.Argument(0) Object recipe, @Advice.Argument(1) Object stack) {
            if (recipe == null || !"kaleidoscope_grilling:record_skewer_recipe".equals(recipe.toString())) {
                return null;
            }
            Function<Object, Object> handler = SkewerBookRemainderBridge.handler;
            return handler != null ? handler.apply(stack) : null;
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
