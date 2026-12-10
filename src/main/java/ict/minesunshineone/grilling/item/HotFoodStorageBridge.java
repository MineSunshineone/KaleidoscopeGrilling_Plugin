package ict.minesunshineone.grilling.item;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.craftbukkit.inventory.CraftContainer;
import org.bukkit.entity.Player;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Runs after Bukkit click cancellation and before native transfer, then restores unextracted output. */
public final class HotFoodStorageBridge implements AutoCloseable {
    private static final String HOOKS_CLASS = HotFoodStorageHooks.class.getName();

    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Field handlerField;

    public HotFoodStorageBridge(BiFunction<String, Object[], Object> callback) {
        Objects.requireNonNull(callback, "callback");
        ClassLoader serverLoader = AbstractContainerMenu.class.getClassLoader();
        try {
            AbstractContainerMenu.class.getMethod("clicked", int.class, int.class, ContainerInput.class, net.minecraft.world.entity.player.Player.class);
            AbstractFurnaceMenu.class.getMethod("quickMoveStack", net.minecraft.world.entity.player.Player.class, int.class);
            CraftContainer.class.getMethod("stillValid", net.minecraft.world.entity.player.Player.class);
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
            AdvancedRackFeedback.install();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native furnace transfer methods changed", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException missing) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> transformed = ConcurrentHashMap.newKeySet();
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
                            transformed.add(type.getName());
                        }
                    })
                    .type(namedOneOf(
                            AbstractContainerMenu.class.getName(),
                            AbstractFurnaceMenu.class.getName(),
                            CraftContainer.class.getName()
                    ))
                    .transform((builder, type, loader, module, domain) -> type.getName().endsWith("CraftContainer")
                            ? builder.visit(Advice.to(RackValidity.class).on(named("stillValid").and(takesArguments(1))))
                            : (type.getName().endsWith("AbstractFurnaceMenu")
                                    ? builder.visit(Advice.to(QuickMoveAdvice.class).on(named("quickMoveStack").and(takesArguments(2))))
                                    : builder.visit(Advice.to(ClickAdvice.class).on(named("clicked").and(takesArguments(4))))
                                            .visit(Advice.to(RackAdvice.class).on(named("clicked").and(takesArguments(4))))))
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            clearHandler();
            AdvancedRackFeedback.clear();
            throw error;
        }
        if (failure.get() != null || transformed.size() != 3) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            clearHandler();
            AdvancedRackFeedback.clear();
            throw new IllegalStateException("Native inventory advice incomplete: " + transformed, failure.get());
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
        AdvancedRackFeedback.clear();
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Furnace heat reset rejected");
        }
    }

    public static final class ClickAdvice {
        @Advice.OnMethodEnter
        public static Object enter(
                @Advice.This Object menu,
                @Advice.Argument(0) int index,
                @Advice.Argument(2) Object input,
                @Advice.Argument(3) Object nativePlayer,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            String action = ((Enum<?>) input).name();
            if (action.equals("CLONE") || action.equals("QUICK_CRAFT") || (index != 2 && !action.equals("PICKUP_ALL"))) {
                return null;
            }
            BiFunction<String, Object[], Object> active = HotFoodStorageHooks.handler;
            if (active == null) {
                return null;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativePlayer).getBukkitEntity();
            if (bukkit instanceof Player player) {
                handler = active;
                return active.apply("begin", new Object[]{menu, player});
            }
            return null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(
                @Advice.Enter Object token,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            if (handler != null) {
                handler.apply("end", new Object[]{token});
            }
        }
    }

    public static final class RackAdvice {
        @Advice.OnMethodEnter
        public static Runnable enter(@Advice.This Object menu) {
            return AdvancedRackFeedbackBridge.begin(menu);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter Runnable callback, @Advice.Thrown Throwable failure) {
            AdvancedRackFeedbackBridge.finish(callback, failure);
        }
    }

    public static final class RackValidity {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object menu, @Advice.Return(readOnly = false) boolean valid) {
            valid = AdvancedRackFeedbackBridge.valid(menu, valid);
        }
    }

    public static final class QuickMoveAdvice {
        @Advice.OnMethodEnter
        public static Object enter(
                @Advice.This Object menu,
                @Advice.Argument(0) Object nativePlayer,
                @Advice.Argument(1) int index,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            if (index != 2) {
                return null;
            }
            BiFunction<String, Object[], Object> active = HotFoodStorageHooks.handler;
            if (active == null) {
                return null;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativePlayer).getBukkitEntity();
            if (bukkit instanceof Player player) {
                handler = active;
                return active.apply("begin", new Object[]{menu, player});
            }
            return null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(
                @Advice.Enter Object token,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            if (handler != null) {
                handler.apply("end", new Object[]{token});
            }
        }
    }
}
