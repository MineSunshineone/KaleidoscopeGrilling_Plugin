package ict.minesunshineone.grilling.fluid;

import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.material.Fluid;

import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Injected into the server loader: all retained values are JDK/native objects, never plugin callbacks. */
public final class NativeOilEntityBridge {
    public static final AtomicBoolean installed = new AtomicBoolean();
    public static final AtomicBoolean active = new AtomicBoolean();
    public static final AtomicBoolean failed = new AtomicBoolean();
    public static volatile Map<Object, Object> types = Map.of();
    public static volatile Object[] tags = new Object[0];
    public static MethodHandle factory;
    public static MethodHandle height;
    public static MethodHandle fluidType;
    public static MethodHandle trackers;
    public static MethodHandle currents;
    private static final Map<Object, WeakReference<Object>> touched = new WeakHashMap<>();

    private NativeOilEntityBridge() {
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
            EntityFluidInteraction fluidInteraction = (EntityFluidInteraction) interaction;
            boolean inside = false;
            boolean tracked = false;
            Map<?, ?> values = (Map<?, ?>) (Object) currents.invokeExact(interaction);
            for (Object tracker : (Iterable<?>) (Object) trackers.invokeExact(interaction)) {
                if (types.containsKey((Object) fluidType.invokeExact(tracker)) && (double) height.invokeExact(tracker) > 0) {
                    inside = true;
                    break;
                }
            }
            for (Object tag : tags) {
                if (values.containsKey(tag)) {
                    tracked = true;
                    if (inside && entity.isPushedByFluid()) {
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
        if (failed.compareAndSet(false, true)) {
            java.util.logging.Logger.getLogger("KaleidoscopeGrillingPlugin")
                    .log(java.util.logging.Level.SEVERE, "Native oil entity physics stopped after a binding failure", error);
        }
    }
}
