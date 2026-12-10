package ict.minesunshineone.grilling.item;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.entity.LivingEntity;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Item-specific finish bodies; native stack cooldown/remainder processing stays intact. */
public final class GrillingItemFinishBridge implements AutoCloseable {
    private static final String HOOKS_CLASS = GrillingItemFinishHooks.class.getName();

    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Field handlerField;

    public GrillingItemFinishBridge(BiFunction<LivingEntity, Object, Object> callback) {
        Objects.requireNonNull(callback, "callback");
        ClassLoader serverLoader = Item.class.getClassLoader();
        try {
            Item.class.getMethod("finishUsingItem", ItemStack.class, Level.class, net.minecraft.world.entity.LivingEntity.class);
            Class<?> hooks;
            try {
                hooks = Class.forName(HOOKS_CLASS, false, serverLoader);
            } catch (ClassNotFoundException missing) {
                ClassFileLocator locator = BridgeBytecode.locator(getClass().getClassLoader(), serverLoader);
                hooks = new ByteBuddy()
                        .redefine(TypePool.Default.of(locator).describe(HOOKS_CLASS).resolve(), locator)
                        .make()
                        .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                        .getLoaded();
            }
            this.handlerField = hooks.getField("handler");
            this.handlerField.set(null, callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native grilling item finish method changed", error);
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
            this.transformer = new AgentBuilder.Default()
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
                    .type(named(Item.class.getName()))
                    .transform((builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(FinishAdvice.class).on(named("finishUsingItem").and(takesArguments(3)))
                    ))
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            clearHandler();
            throw error;
        }
        if (failure.get() != null || !installed.get()) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            clearHandler();
            throw new IllegalStateException("Native grilling item bodies were not installed", failure.get());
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
            throw new IllegalStateException("Native grilling item finish reset rejected");
        }
    }

    public static final class FinishAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static Object enter(@Advice.Argument(0) Object stack, @Advice.Argument(2) Object nativeActor) {
            BiFunction<LivingEntity, Object, Object> handler = GrillingItemFinishHooks.handler;
            if (handler == null) {
                return null;
            }
            org.bukkit.entity.Entity actor = ((Entity) nativeActor).getBukkitEntity();
            return actor instanceof LivingEntity living ? handler.apply(living, stack) : null;
        }

        @Advice.OnMethodExit
        public static void exit(
                @Advice.Enter Object itemResult,
                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result
        ) {
            if (itemResult != null) {
                result = itemResult;
            }
        }
    }
}
