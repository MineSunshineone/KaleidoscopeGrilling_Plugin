package ict.minesunshineone.grilling.fluid.compat;

import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;

/** MC 26.3+ server-loader bridge (0 inner classes) for oil swimming, travel, jump, and FloatGoal. */
public final class NativeOilMotionBridge26_3 {
    private static final Vec3 RISE = new Vec3(0.0d, (double) 0.04f, 0.0d);

    public static volatile AtomicBoolean active = new AtomicBoolean();
    public static volatile AtomicBoolean failed = new AtomicBoolean();
    public static volatile AtomicBoolean anyInOil = new AtomicBoolean();
    public static volatile Set<UUID> inOil = Set.of();
    public static volatile Map<Object, Object> types = Map.of();
    public static MethodHandle interaction;
    public static MethodHandle trackers;
    public static MethodHandle height;
    public static MethodHandle fluidType;
    public static MethodHandle nativeJump;
    public static MethodHandle eyes;

    private NativeOilMotionBridge26_3() { }

    private static boolean tracked(Object actor) {
        return anyInOil.get() && inOil.contains(((Entity) actor).getUUID());
    }

    private static List<?> values(Object actor) throws Throwable {
        Object scan = interaction.invokeExact(actor);
        return (List<?>) (Object) trackers.invokeExact(scan);
    }

    private static double depth(Object actor) throws Throwable {
        List<?> list = values(actor);
        double result = 0;
        Map<Object, Object> oilTypes = types;
        for (int i = 0, n = list.size(); i < n; i++) {
            Object value = list.get(i);
            if (oilTypes.containsKey((Object) fluidType.invokeExact(value))) {
                double h = (double) height.invokeExact(value);
                if (h > result) {
                    result = h;
                }
            }
        }
        return result;
    }

    private static double maximum(Object actor) throws Throwable {
        List<?> list = values(actor);
        double result = 0;
        for (int i = 0, n = list.size(); i < n; i++) {
            double h = (double) height.invokeExact(list.get(i));
            if (h > result) {
                result = h;
            }
        }
        return result;
    }

    private static boolean eligible(LivingEntity actor, FluidState state) throws Throwable {
        Map<Object, Object> oilTypes = types;
        Object group = oilTypes.get(state.typeHolder());
        if (group == null || !actor.isAffectedByFluids() || actor.canStandOnFluid(state)) {
            return false;
        }
        List<?> list = values(actor);
        for (int i = 0, n = list.size(); i < n; i++) {
            Object value = list.get(i);
            if (oilTypes.get((Object) fluidType.invokeExact(value)) == group && (double) height.invokeExact(value) > 0) {
                return true;
            }
        }
        return false;
    }

    public static boolean should(boolean original, Object actor, Object state) {
        if (original || !active.get() || !tracked(actor)) {
            return original;
        }
        try {
            return eligible((LivingEntity) actor, (FluidState) state);
        } catch (Throwable error) {
            stop(error);
            return original;
        }
    }

    public static boolean water(boolean original, Object actor) {
        if (original || !active.get() || !tracked(actor)) {
            return original;
        }
        try {
            if (!(depth(actor) > 0)) {
                return false;
            }
            LivingEntity living = (LivingEntity) actor;
            Level level = living.level();
            int x = living.getBlockX();
            int z = living.getBlockZ();
            if (!level.hasChunk(x >> 4, z >> 4) || !Bukkit.isOwnedByCurrentRegion(level.getWorld(), x >> 4, z >> 4)) {
                return false;
            }
            return eligible(living, level.getFluidState(living.blockPosition()));
        } catch (Throwable error) {
            stop(error);
            return original;
        }
    }

    public static boolean jumpWater(boolean original, Object actor) {
        if (original || !active.get() || !tracked(actor)) {
            return original;
        }
        try {
            return depth(actor) > 0;
        } catch (Throwable error) {
            stop(error);
            return original;
        }
    }

    private static boolean oilEyes(Object actor) throws Throwable {
        List<?> list = values(actor);
        Map<Object, Object> oilTypes = types;
        for (int i = 0, n = list.size(); i < n; i++) {
            Object value = list.get(i);
            if (oilTypes.containsKey((Object) fluidType.invokeExact(value)) && (boolean) eyes.invokeExact(value)) {
                return true;
            }
        }
        return false;
    }

    public static boolean swimEye(boolean original, Object actor) {
        if (original || !active.get() || !tracked(actor)) {
            return original;
        }
        try {
            return oilEyes(actor);
        } catch (Throwable error) {
            stop(error);
            return original;
        }
    }

    public static boolean swimFoot(boolean original, Object state, Object actor) {
        if (!active.get() || !tracked(actor)) {
            return original;
        }
        try {
            if (original) {
                return !oilEyes(actor) || !(actor instanceof LivingEntity living) || !living.isSensitiveToWater();
            }
            return types.containsKey(((FluidState) state).typeHolder());
        } catch (Throwable error) {
            stop(error);
            return original;
        }
    }

    public static double jumpHeight(double original, Object actor) {
        if (!active.get() || !tracked(actor)) {
            return original;
        }
        try {
            return depth(actor) > 0 ? maximum(actor) : original;
        } catch (Throwable error) {
            stop(error);
            return original;
        }
    }

    public static boolean shallow(boolean original, Object actor) {
        if (!active.get() || !tracked(actor)) {
            return original;
        }
        try {
            return depth(actor) > 0 ? maximum(actor) <= ((Entity) actor).getFluidJumpThreshold() : original;
        } catch (Throwable error) {
            stop(error);
            return original;
        }
    }

    public static void jump(Object actor, Object tag) throws Throwable {
        if (active.get() && tracked(actor)) {
            try {
                if (depth(actor) > 0) {
                    ((Entity) actor).addDeltaMovement(RISE);
                    return;
                }
            } catch (Throwable error) {
                stop(error);
            }
        }
        nativeJump.invokeExact(actor, tag);
    }

    public static boolean goal(boolean original, Object actor, Object tag) {
        if (original || !active.get() || !tracked(actor) || tag != FluidTags.ENTITY_FLOATABLE) {
            return original;
        }
        try {
            return depth(actor) > ((Entity) actor).getFluidJumpThreshold();
        } catch (Throwable error) {
            stop(error);
            return original;
        }
    }

    private static void stop(Throwable error) {
        active.set(false);
        if (failed.compareAndSet(false, true)) {
            java.util.logging.Logger.getLogger("KaleidoscopeGrillingPlugin")
                    .log(java.util.logging.Level.SEVERE, "Native oil movement stopped after a binding failure", error);
        }
    }
}
