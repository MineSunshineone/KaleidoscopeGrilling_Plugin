package ict.minesunshineone.grilling.item;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Hook native use/finish boundaries; consumption and cancellation remain in the native bodies. */
public final class HotFoodUseBridge implements AutoCloseable {
    private static final String CLOCK_CLASS = SkewerUseClock.class.getName();
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final ConcurrentMap<UUID, Integer> clock;
    private final AtomicBoolean clockInstalled;
    private final Field handlerField;

    public ConcurrentMap<UUID, Integer> clock() {
        return this.clock;
    }

    @SuppressWarnings("unchecked")
    public HotFoodUseBridge(BiFunction<String, Object[], Object> callback) {
        Objects.requireNonNull(callback, "callback");
        ClassLoader serverLoader = net.minecraft.world.entity.LivingEntity.class.getClassLoader();
        try {
            net.minecraft.world.entity.LivingEntity.class.getMethod("startUsingItem", InteractionHand.class, boolean.class);
            net.minecraft.world.entity.LivingEntity.class.getMethod("completeUsingItem");
            net.minecraft.world.entity.LivingEntity.class.getMethod("stopUsingItem");
            net.minecraft.world.entity.LivingEntity.class.getMethod("releaseUsingItem");
            net.minecraft.world.entity.LivingEntity.class.getMethod("getTicksUsingItem");
            net.minecraft.world.entity.LivingEntity.class.getDeclaredField("useItemRemaining");
            net.minecraft.world.entity.LivingEntity.class.getDeclaredField("totalEatTimeTicks");
            net.minecraft.world.item.ItemStack.class.getMethod("finishUsingItem", Level.class, net.minecraft.world.entity.LivingEntity.class);
            Class<?> bridge;
            try {
                bridge = Class.forName(CLOCK_CLASS, false, serverLoader);
            } catch (ClassNotFoundException missing) {
                ClassFileLocator locator = BridgeBytecode.locator(getClass().getClassLoader(), serverLoader);
                bridge = new ByteBuddy()
                        .redefine(TypePool.Default.of(locator).describe(CLOCK_CLASS).resolve(), locator)
                        .make()
                        .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                        .getLoaded();
            }
            this.clock = (ConcurrentMap<UUID, Integer>) bridge.getField("offsets").get(null);
            this.clockInstalled = (AtomicBoolean) bridge.getField("installed").get(null);
            this.handlerField = bridge.getField("handler");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native food-use methods are unavailable", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException missing) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        if (!this.clockInstalled.compareAndSet(false, true)) {
            throw new IllegalStateException("Eating clock is already installed");
        }
        this.clock.clear();
        try {
            this.handlerField.set(null, callback);
        } catch (IllegalAccessException error) {
            this.clockInstalled.set(false);
            throw new IllegalStateException("Cannot bind food-use handler", error);
        }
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
                    .type(namedOneOf("net.minecraft.world.entity.LivingEntity", "net.minecraft.world.item.ItemStack"))
                    .transform((builder, type, loader, module, domain) -> type.getName().endsWith("ItemStack")
                            ? builder.visit(Advice.to(FinishAdvice.class).on(named("finishUsingItem").and(takesArguments(2))))
                            : builder.visit(Advice.to(StartAdvice.class).on(named("startUsingItem").and(takesArguments(2))))
                            .visit(Advice.to(CompleteAdvice.class).on(named("completeUsingItem").and(takesArguments(0))))
                            .visit(Advice.to(StopAdvice.class).on(named("stopUsingItem").and(takesArguments(0))))
                            .visit(Advice.to(ReleaseAdvice.class).on(named("releaseUsingItem").and(takesArguments(0))))
                            .visit(Advice.to(ElapsedAdvice.class).on(named("getTicksUsingItem").and(takesArguments(0)))))
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            clearBridge();
            throw error;
        }
        if (failure.get() != null || transformed.size() != 2) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            clearBridge();
            throw new IllegalStateException("Hot-food use advice incomplete: " + transformed, failure.get());
        }
    }

    private void clearBridge() {
        try {
            this.handlerField.set(null, null);
        } catch (IllegalAccessException ignored) {
        }
        this.clock.clear();
        this.clockInstalled.set(false);
    }

    @Override
    public void close() {
        try {
            this.handlerField.set(null, null);
        } catch (IllegalAccessException ignored) {
        }
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Hot-food use reset rejected");
        }
        this.clock.clear();
        this.clockInstalled.set(false);
    }

    public static final class ElapsedAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.FieldValue("uuid") UUID actor, @Advice.Return(readOnly = false) int value) {
            if (value > 0) {
                value = SkewerUseClock.elapsed(actor, value);
            }
        }
    }

    public static final class StartAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(
                @Advice.This Object nativeActor,
                @Advice.Argument(0) Object hand,
                @Advice.Argument(1) boolean force,
                @Advice.Local("actor") LivingEntity actor,
                @Advice.Local("wasUsing") boolean wasUsing
        ) {
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler == null) {
                return false;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (bukkit instanceof LivingEntity living) {
                actor = living;
                wasUsing = living.hasActiveItem();
                return Boolean.TRUE.equals(handler.apply("prepare", new Object[]{actor, ((Enum<?>) hand).name(), force, wasUsing}));
            }
            return false;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(
                @Advice.Enter boolean skipped,
                @Advice.Argument(1) boolean force,
                @Advice.Thrown Throwable failure,
                @Advice.FieldValue(value = "useItemRemaining", readOnly = false) int remaining,
                @Advice.FieldValue(value = "totalEatTimeTicks", readOnly = false) int total,
                @Advice.Local("actor") LivingEntity actor,
                @Advice.Local("wasUsing") boolean wasUsing
        ) {
            if (skipped || actor == null) {
                return;
            }
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler != null) {
                Object selected = handler.apply("start", new Object[]{actor, wasUsing, force, remaining, failure});
                if (selected instanceof Number ticks && ticks.intValue() > 0) {
                    remaining = ticks.intValue();
                    total = remaining;
                }
            }
        }
    }

    public static final class CompleteAdvice {
        @Advice.OnMethodEnter
        public static Object enter(
                @Advice.This Object nativeActor,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            BiFunction<String, Object[], Object> active = SkewerUseClock.handler;
            if (active == null) {
                return null;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (bukkit instanceof LivingEntity actor) {
                handler = active;
                return active.apply("begin", new Object[]{actor});
            }
            return null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(
                @Advice.Enter Object token,
                @Advice.Thrown Throwable failure,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            if (handler != null) {
                handler.apply("end", new Object[]{token, failure});
            }
        }
    }

    public static final class StopAdvice {
        @Advice.OnMethodEnter
        public static void enter(
                @Advice.This Object nativeActor,
                @Advice.Local("actor") LivingEntity actor,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            BiFunction<String, Object[], Object> active = SkewerUseClock.handler;
            if (active == null) {
                return;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (bukkit instanceof LivingEntity living) {
                actor = living;
                handler = active;
            }
        }

        @Advice.OnMethodExit
        public static void exit(
                @Advice.Local("actor") LivingEntity actor,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            if (handler != null) {
                handler.apply("stop", new Object[]{actor});
            }
        }
    }

    public static final class ReleaseAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.This Object nativeActor) {
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler == null) {
                return;
            }
            org.bukkit.entity.Entity actor = ((Entity) nativeActor).getBukkitEntity();
            if (!(actor instanceof LivingEntity) || actor instanceof Player) {
                return;
            }
            handler.apply("before_release", new Object[]{actor});
        }
    }

    public static final class FinishAdvice {
        @Advice.OnMethodEnter
        public static Object enter(
                @Advice.This Object nativeStack,
                @Advice.Argument(1) Object nativeActor,
                @Advice.Local("actor") LivingEntity actor,
                @Advice.Local("primary") boolean primary,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            BiFunction<String, Object[], Object> active = SkewerUseClock.handler;
            if (active == null) {
                return null;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (!(bukkit instanceof LivingEntity living)) {
                return null;
            }
            actor = living;
            primary = ((net.minecraft.world.entity.LivingEntity) nativeActor).getUseItem() == nativeStack;
            handler = active;
            return active.apply("native_enter", new Object[]{actor, nativeStack});
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(
                @Advice.Return Object result,
                @Advice.Local("primary") boolean primary,
                @Advice.Enter Object token,
                @Advice.Thrown Throwable failure,
                @Advice.Local("handler") BiFunction<String, Object[], Object> handler
        ) {
            if (handler != null) {
                handler.apply("eat_result", new Object[]{token, result, primary});
                handler.apply("native_exit", new Object[]{token, failure});
            }
        }
    }
}
