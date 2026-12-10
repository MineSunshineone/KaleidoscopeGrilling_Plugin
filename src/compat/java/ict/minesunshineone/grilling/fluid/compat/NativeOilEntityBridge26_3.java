package ict.minesunshineone.grilling.fluid.compat;

import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.material.Fluid;

/** MC 26.3+ server-loader bridge (0 inner classes) for EntityFluidInteraction oil tracking. */
public final class NativeOilEntityBridge26_3 {
    public static final AtomicBoolean installed = new AtomicBoolean();
    public static final AtomicBoolean active = new AtomicBoolean();
    public static final AtomicBoolean failed = new AtomicBoolean();
    public static final AtomicBoolean anyInOil = new AtomicBoolean();
    public static final Set<UUID> inOil = ConcurrentHashMap.newKeySet();
    public static volatile Map<Object, Object> types = Map.of();
    public static volatile Object[] tags = new Object[0];
    public static MethodHandle factory;
    public static MethodHandle height;
    public static MethodHandle fluidType;
    public static MethodHandle trackers;
    public static MethodHandle currents;
    private static final Map<Object, WeakReference<Object>> touched = new WeakHashMap<>();

    private NativeOilEntityBridge26_3() { }

    public static void forget(UUID id) {
        if (id != null && inOil.remove(id) && inOil.isEmpty()) {
            anyInOil.set(false);
        }
    }

    public static void clearInOil() {
        inOil.clear();
        anyInOil.set(false);
    }

    public static Object accumulator(Object holder, Map<Object, Object> values) {
        if (!active.get()) {
            return null;
        }
        Object tag = types.get(holder);
        if (tag == null) {
            return null;
        }
        try {
            Object value = values.get(tag);
            if (value == null) {
                value = factory.invokeExact();
                values.put(tag, value);
            }
            return value;
        } catch (Throwable error) {
            disable(error);
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public static void after(Object actor, Object interaction) {
        if (!active.get()) {
            return;
        }
        try {
            Entity entity = (Entity) actor;
            List<?> trackerList = (List<?>) (Object) trackers.invokeExact(interaction);
            int trackerCount = trackerList.size();
            if (trackerCount == 0) {
                if (anyInOil.get()) {
                    forget(entity.getUUID());
                }
                return;
            }
            Map<Object, Object> oilTypes = types;
            boolean inside = false;
            for (int i = 0; i < trackerCount; i++) {
                Object tracker = trackerList.get(i);
                if (oilTypes.containsKey((Object) fluidType.invokeExact(tracker)) && (double) height.invokeExact(tracker) > 0) {
                    inside = true;
                    break;
                }
            }
            if (inside) {
                if (inOil.add(entity.getUUID())) {
                    anyInOil.set(true);
                }
            } else if (anyInOil.get()) {
                forget(entity.getUUID());
            }
            Map<?, ?> values = (Map<?, ?>) (Object) currents.invokeExact(interaction);
            if (!inside && values.isEmpty()) {
                return;
            }
            EntityFluidInteraction fluidInteraction = (EntityFluidInteraction) interaction;
            boolean tracked = false;
            boolean pushed = inside && entity.isPushedByFluid();
            Object[] oilTags = tags;
            for (int i = 0; i < oilTags.length; i++) {
                Object tag = oilTags[i];
                if (values.containsKey(tag)) {
                    tracked = true;
                    if (pushed) {
                        fluidInteraction.applyCurrentTo((TagKey<Fluid>) tag, entity, 0.014d);
                    }
                }
            }
            if (inside && !(entity.getVehicle() instanceof AbstractBoat)) {
                entity.fallDistance *= 0.5d;
            }
            if (tracked) {
                synchronized (touched) {
                    if (active.get()) {
                        WeakReference<Object> previous = touched.get(interaction);
                        if (previous == null || previous.get() != actor) {
                            touched.put(interaction, new WeakReference<>(actor));
                        }
                    }
                }
            }
        } catch (Throwable error) {
            disable(error);
        }
    }

    public static Map<Object, WeakReference<Object>> drain() {
        synchronized (touched) {
            Map<Object, WeakReference<Object>> result = new IdentityHashMap<>(touched);
            touched.clear();
            return result;
        }
    }

    private static void disable(Throwable error) {
        active.set(false);
        clearInOil();
        if (failed.compareAndSet(false, true)) {
            java.util.logging.Logger.getLogger("KaleidoscopeGrillingPlugin")
                    .log(java.util.logging.Level.SEVERE, "Native oil entity physics stopped after a binding failure", error);
        }
    }
}
