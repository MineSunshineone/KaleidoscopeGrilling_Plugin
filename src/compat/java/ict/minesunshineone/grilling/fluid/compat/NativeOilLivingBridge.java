package ict.minesunshineone.grilling.fluid.compat;

import java.lang.invoke.MethodHandle;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import org.bukkit.Bukkit;

/**
 * Single-class server-loader bridge (0 inner classes) for oil breathing across MC 1.21.1-26.3.
 * Short-circuits on anyInOil & per-entity inOil set (0 ThreadLocal/world overhead for dry mobs).
 */
public final class NativeOilLivingBridge {
    public static volatile AtomicBoolean active = new AtomicBoolean();
    public static volatile AtomicBoolean failed = new AtomicBoolean();
    public static volatile AtomicBoolean anyInOil = new AtomicBoolean();
    public static volatile Set<UUID> inOil = Set.of();
    public static volatile Map<Object, Object> types = Map.of();
    public static Class<?> boatClass;
    public static MethodHandle boatUnderWater;
    private static final ThreadLocal<Object[]> context = ThreadLocal.withInitial(() -> new Object[5]);

    private NativeOilLivingBridge() { }

    public static boolean begin(Object actor) {
        if (!active.get() || !anyInOil.get()) {
            return false;
        }
        Object[] frame = context.get();
        if (frame[0] != null) {
            Object[] child = (Object[]) frame[3];
            if (child == null) {
                child = new Object[5];
                child[2] = frame;
                frame[3] = child;
            }
            frame = child;
            context.set(frame);
        }
        frame[0] = actor;
        frame[1] = Boolean.FALSE;
        return true;
    }

    public static void end(Object actor) {
        Object[] frame = context.get();
        if (frame[0] != actor) {
            return;
        }
        frame[0] = null;
        frame[1] = Boolean.FALSE;
        if (frame[2] != null) {
            context.set((Object[]) frame[2]);
        }
    }

    public static void sample(Object actor) {
        if (!active.get() || !anyInOil.get()) {
            return;
        }
        LivingEntity living = (LivingEntity) actor;
        if (!inOil.contains(living.getUUID())) {
            return;
        }
        Object[] frame = context.get();
        if (frame[0] != actor) {
            return;
        }
        frame[1] = Boolean.FALSE;
        try {
            if (!living.isAlive()) {
                return;
            }
            double y = living.getEyeY();
            Entity mount = living.getVehicle();
            if (mount != null && boatClass != null && boatClass.isInstance(mount)
                    && !(boolean) boatUnderWater.invokeExact((Object) mount)) {
                AABB area = mount.getBoundingBox();
                if (area.minY <= y && area.maxY >= y) {
                    return;
                }
            }
            Level level = living.level();
            int x = living.getBlockX();
            int z = living.getBlockZ();
            int cy = (int) Math.floor(y);
            if (!level.hasChunk(x >> 4, z >> 4) || !Bukkit.isOwnedByCurrentRegion(level.getWorld(), x >> 4, z >> 4)) {
                return;
            }
            BlockPos.MutableBlockPos pos = (BlockPos.MutableBlockPos) frame[4];
            if (pos == null) {
                pos = new BlockPos.MutableBlockPos();
                frame[4] = pos;
            }
            pos.set(x, cy, z);
            FluidState state = level.getFluidState(pos);
            frame[1] = types.containsKey(state.getType().builtInRegistryHolder())
                    && cy + (double) state.getHeight(level, pos) > y;
        } catch (Throwable error) {
            active.set(false);
            if (failed.compareAndSet(false, true)) {
                java.util.logging.Logger.getLogger("KaleidoscopeGrillingPlugin")
                        .log(java.util.logging.Level.SEVERE, "Native oil breathing stopped after a binding failure", error);
            }
        }
    }

    private static boolean oil(Object actor) {
        if (!active.get() || !anyInOil.get()) {
            return false;
        }
        if (!inOil.contains(((Entity) actor).getUUID())) {
            return false;
        }
        Object[] frame = context.get();
        return frame[0] == actor && Boolean.TRUE.equals(frame[1]);
    }

    public static boolean eye(boolean original, Object actor) {
        return original || oil(actor);
    }

    public static boolean waterBreather(boolean original, Object actor) {
        return original && !oil(actor);
    }

    public static boolean refill(boolean original, Object actor) {
        return original && !oil(actor);
    }

    public static boolean dismount(boolean original, Object actor) {
        return original && !oil(actor);
    }
}
