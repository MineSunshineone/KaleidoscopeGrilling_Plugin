package ict.minesunshineone.grilling.item.compat;

import ict.minesunshineone.grilling.item.HotFoodConsumption;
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
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native use/finish boundary hook.
 * Probes Paper's 2-arg startUsingItem(InteractionHand, boolean) vs vanilla 1-arg startUsingItem(InteractionHand)
 * and optional totalEatTimeTicks field.
 */
public final class HotFoodUseBridgeCompat implements HotFoodConsumption.BridgeHandle {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final ConcurrentMap<UUID, Integer> clock;
    private final AtomicBoolean clockInstalled;
    private final Field handlerField;
    private final Field anyActiveField;
    private final Field hasVanillaProfilesField;
    private final Set<UUID> activeUsers;

    @Override
    public ConcurrentMap<UUID, Integer> clock() {
        return this.clock;
    }

    @Override
    public void markActive(UUID actor) {
        if (actor != null && this.activeUsers.add(actor)) {
            setFlag(this.anyActiveField, true);
        }
    }

    @Override
    public void clearActive(UUID actor) {
        if (actor != null && this.activeUsers.remove(actor) && this.activeUsers.isEmpty()) {
            setFlag(this.anyActiveField, false);
        }
    }

    @Override
    public void setHasVanillaProfiles(boolean value) {
        setFlag(this.hasVanillaProfilesField, value);
    }

    private static void setFlag(Field field, boolean value) {
        try {
            field.setBoolean(null, value);
        } catch (IllegalAccessException ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    public HotFoodUseBridgeCompat(BiFunction<String, Object[], Object> callback) {
        Objects.requireNonNull(callback, "callback");
        ClassLoader serverLoader = net.minecraft.world.entity.LivingEntity.class.getClassLoader();
        boolean twoArgStart = hasMethod(net.minecraft.world.entity.LivingEntity.class, "startUsingItem", InteractionHand.class, boolean.class);
        if (!twoArgStart && !hasMethod(net.minecraft.world.entity.LivingEntity.class, "startUsingItem", InteractionHand.class)) {
            throw new IllegalStateException("Native LivingEntity.startUsingItem method missing");
        }
        boolean hasTotalEatTime = hasDeclaredField(net.minecraft.world.entity.LivingEntity.class, "totalEatTimeTicks");
        try {
            net.minecraft.world.entity.LivingEntity.class.getMethod("completeUsingItem");
            net.minecraft.world.entity.LivingEntity.class.getMethod("stopUsingItem");
            net.minecraft.world.entity.LivingEntity.class.getMethod("releaseUsingItem");
            net.minecraft.world.entity.LivingEntity.class.getMethod("getTicksUsingItem");
            net.minecraft.world.entity.LivingEntity.class.getDeclaredField("useItemRemaining");
            net.minecraft.world.item.ItemStack.class.getMethod("finishUsingItem", Level.class, net.minecraft.world.entity.LivingEntity.class);
            Class<?> bridge = NativeHookInstaller.injectClass(serverLoader, SkewerUseClock.class);
            this.clock = (ConcurrentMap<UUID, Integer>) bridge.getField("offsets").get(null);
            this.activeUsers = (Set<UUID>) bridge.getField("activeUsers").get(null);
            this.clockInstalled = (AtomicBoolean) bridge.getField("installed").get(null);
            this.handlerField = bridge.getField("handler");
            this.anyActiveField = bridge.getField("anyActive");
            this.hasVanillaProfilesField = bridge.getField("hasVanillaProfiles");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native food-use methods are unavailable", error);
        }
        this.instrumentation = NativeHookInstaller.instrumentation();
        if (!this.clockInstalled.compareAndSet(false, true)) {
            throw new IllegalStateException("Eating clock is already installed");
        }
        this.clock.clear();
        this.activeUsers.clear();
        setFlag(this.anyActiveField, false);
        setFlag(this.hasVanillaProfilesField, false);
        try {
            this.handlerField.set(null, callback);
        } catch (IllegalAccessException error) {
            this.clockInstalled.set(false);
            throw new IllegalStateException("Cannot bind food-use handler", error);
        }
        Class<?> startAdvice = twoArgStart
                ? (hasTotalEatTime ? StartAdvice2.class : StartAdvice2NoTotal.class)
                : (hasTotalEatTime ? StartAdvice1.class : StartAdvice1NoTotal.class);
        int startArgs = twoArgStart ? 2 : 1;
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
                        public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                     boolean loaded, DynamicType dynamicType) {
                            transformed.add(type.getName());
                        }
                    })
                    .type(namedOneOf("net.minecraft.world.entity.LivingEntity", "net.minecraft.world.item.ItemStack"))
                    .transform((builder, type, loader, module, domain) -> type.getName().endsWith("ItemStack")
                            ? builder.visit(Advice.to(FinishAdvice.class).on(named("finishUsingItem").and(takesArguments(2))))
                            : builder.visit(Advice.to(startAdvice).on(named("startUsingItem").and(takesArguments(startArgs))))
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

    private static boolean hasMethod(Class<?> type, String name, Class<?>... params) {
        try {
            type.getMethod(name, params);
            return true;
        } catch (NoSuchMethodException ignored) {
            return false;
        }
    }

    private static boolean hasDeclaredField(Class<?> type, String name) {
        try {
            type.getDeclaredField(name);
            return true;
        } catch (NoSuchFieldException ignored) {
            return false;
        }
    }

    private void clearBridge() {
        try {
            this.handlerField.set(null, null);
        } catch (IllegalAccessException ignored) {
        }
        this.clock.clear();
        this.activeUsers.clear();
        setFlag(this.anyActiveField, false);
        setFlag(this.hasVanillaProfilesField, false);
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
        this.activeUsers.clear();
        setFlag(this.anyActiveField, false);
        setFlag(this.hasVanillaProfilesField, false);
        this.clockInstalled.set(false);
    }

    public static final class ElapsedAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.FieldValue("uuid") UUID actor, @Advice.Return(readOnly = false) int value) {
            if (value > 0 && !SkewerUseClock.offsets.isEmpty()) {
                value = SkewerUseClock.elapsed(actor, value);
            }
        }
    }

    public static final class StartAdvice2 {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.This Object nativeActor, @Advice.Argument(0) Object hand,
                                    @Advice.Argument(1) boolean force,
                                    @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) {
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler == null) {
                return false;
            }
            if (!SkewerUseClock.hasVanillaProfiles && !SkewerUseClock.isActive(((Entity) nativeActor).getUUID())) {
                net.minecraft.world.item.ItemStack held = ((net.minecraft.world.entity.LivingEntity) nativeActor).getItemInHand((InteractionHand) hand);
                if (held.isEmpty() || held.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA) == null) {
                    return false;
                }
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
        public static void exit(@Advice.Enter boolean skipped, @Advice.Argument(1) boolean force, @Advice.Thrown Throwable failure,
                                @Advice.FieldValue(value = "useItemRemaining", readOnly = false) int remaining,
                                @Advice.FieldValue(value = "totalEatTimeTicks", readOnly = false) int total,
                                @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) {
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

    public static final class StartAdvice2NoTotal {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.This Object nativeActor, @Advice.Argument(0) Object hand,
                                    @Advice.Argument(1) boolean force,
                                    @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) {
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler == null) {
                return false;
            }
            if (!SkewerUseClock.hasVanillaProfiles && !SkewerUseClock.isActive(((Entity) nativeActor).getUUID())) {
                net.minecraft.world.item.ItemStack held = ((net.minecraft.world.entity.LivingEntity) nativeActor).getItemInHand((InteractionHand) hand);
                if (held.isEmpty() || held.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA) == null) {
                    return false;
                }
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
        public static void exit(@Advice.Enter boolean skipped, @Advice.Argument(1) boolean force, @Advice.Thrown Throwable failure,
                                @Advice.FieldValue(value = "useItemRemaining", readOnly = false) int remaining,
                                @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) {
            if (skipped || actor == null) {
                return;
            }
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler != null) {
                Object selected = handler.apply("start", new Object[]{actor, wasUsing, force, remaining, failure});
                if (selected instanceof Number ticks && ticks.intValue() > 0) {
                    remaining = ticks.intValue();
                }
            }
        }
    }

    public static final class StartAdvice1 {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.This Object nativeActor, @Advice.Argument(0) Object hand,
                                    @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) {
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler == null) {
                return false;
            }
            if (!SkewerUseClock.hasVanillaProfiles && !SkewerUseClock.isActive(((Entity) nativeActor).getUUID())) {
                net.minecraft.world.item.ItemStack held = ((net.minecraft.world.entity.LivingEntity) nativeActor).getItemInHand((InteractionHand) hand);
                if (held.isEmpty() || held.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA) == null) {
                    return false;
                }
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (bukkit instanceof LivingEntity living) {
                actor = living;
                wasUsing = living.hasActiveItem();
                return Boolean.TRUE.equals(handler.apply("prepare", new Object[]{actor, ((Enum<?>) hand).name(), false, wasUsing}));
            }
            return false;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter boolean skipped, @Advice.Thrown Throwable failure,
                                @Advice.FieldValue(value = "useItemRemaining", readOnly = false) int remaining,
                                @Advice.FieldValue(value = "totalEatTimeTicks", readOnly = false) int total,
                                @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) {
            if (skipped || actor == null) {
                return;
            }
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler != null) {
                Object selected = handler.apply("start", new Object[]{actor, wasUsing, false, remaining, failure});
                if (selected instanceof Number ticks && ticks.intValue() > 0) {
                    remaining = ticks.intValue();
                    total = remaining;
                }
            }
        }
    }

    public static final class StartAdvice1NoTotal {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.This Object nativeActor, @Advice.Argument(0) Object hand,
                                    @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) {
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler == null) {
                return false;
            }
            if (!SkewerUseClock.hasVanillaProfiles && !SkewerUseClock.isActive(((Entity) nativeActor).getUUID())) {
                net.minecraft.world.item.ItemStack held = ((net.minecraft.world.entity.LivingEntity) nativeActor).getItemInHand((InteractionHand) hand);
                if (held.isEmpty() || held.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA) == null) {
                    return false;
                }
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (bukkit instanceof LivingEntity living) {
                actor = living;
                wasUsing = living.hasActiveItem();
                return Boolean.TRUE.equals(handler.apply("prepare", new Object[]{actor, ((Enum<?>) hand).name(), false, wasUsing}));
            }
            return false;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter boolean skipped, @Advice.Thrown Throwable failure,
                                @Advice.FieldValue(value = "useItemRemaining", readOnly = false) int remaining,
                                @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) {
            if (skipped || actor == null) {
                return;
            }
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler != null) {
                Object selected = handler.apply("start", new Object[]{actor, wasUsing, false, remaining, failure});
                if (selected instanceof Number ticks && ticks.intValue() > 0) {
                    remaining = ticks.intValue();
                }
            }
        }
    }

    public static final class CompleteAdvice {
        @Advice.OnMethodEnter
        public static Object enter(@Advice.This Object nativeActor,
                                   @Advice.Local("handler") BiFunction<String, Object[], Object> handler) {
            BiFunction<String, Object[], Object> active = SkewerUseClock.handler;
            if (active == null) {
                return null;
            }
            if (!SkewerUseClock.hasVanillaProfiles && !SkewerUseClock.isActive(((Entity) nativeActor).getUUID())) {
                net.minecraft.world.item.ItemStack useItem = ((net.minecraft.world.entity.LivingEntity) nativeActor).getUseItem();
                if (useItem.isEmpty() || useItem.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA) == null) {
                    return null;
                }
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (bukkit instanceof LivingEntity actor) {
                handler = active;
                return active.apply("begin", new Object[]{actor});
            }
            return null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter Object token, @Advice.Thrown Throwable failure,
                                @Advice.Local("handler") BiFunction<String, Object[], Object> handler) {
            if (handler != null) {
                handler.apply("end", new Object[]{token, failure});
            }
        }
    }

    public static final class StopAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.This Object nativeActor,
                                 @Advice.Local("actor") LivingEntity actor,
                                 @Advice.Local("handler") BiFunction<String, Object[], Object> handler) {
            BiFunction<String, Object[], Object> active = SkewerUseClock.handler;
            if (active == null || !SkewerUseClock.anyActive) {
                return;
            }
            if (!SkewerUseClock.isActive(((Entity) nativeActor).getUUID())) {
                return;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (bukkit instanceof LivingEntity living) {
                actor = living;
                handler = active;
            }
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Local("actor") LivingEntity actor,
                                @Advice.Local("handler") BiFunction<String, Object[], Object> handler) {
            if (handler != null) {
                handler.apply("stop", new Object[]{actor});
            }
        }
    }

    public static final class ReleaseAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.This Object nativeActor) {
            BiFunction<String, Object[], Object> handler = SkewerUseClock.handler;
            if (handler == null || !SkewerUseClock.anyActive) {
                return;
            }
            if (!SkewerUseClock.isActive(((Entity) nativeActor).getUUID())) {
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
        public static Object enter(@Advice.This Object nativeStack, @Advice.Argument(1) Object nativeActor,
                                   @Advice.Local("actor") LivingEntity actor,
                                   @Advice.Local("primary") boolean primary,
                                   @Advice.Local("handler") BiFunction<String, Object[], Object> handler) {
            BiFunction<String, Object[], Object> active = SkewerUseClock.handler;
            if (active == null) {
                return null;
            }
            if (!SkewerUseClock.hasVanillaProfiles && !SkewerUseClock.isActive(((Entity) nativeActor).getUUID())
                    && ((net.minecraft.world.item.ItemStack) nativeStack).get(net.minecraft.core.component.DataComponents.CUSTOM_DATA) == null) {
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
        public static void exit(@Advice.Return Object result, @Advice.Local("primary") boolean primary,
                                @Advice.Enter Object token, @Advice.Thrown Throwable failure,
                                @Advice.Local("handler") BiFunction<String, Object[], Object> handler) {
            if (handler != null) {
                handler.apply("eat_result", new Object[]{token, result, primary});
                handler.apply("native_exit", new Object[]{token, failure});
            }
        }
    }
}
