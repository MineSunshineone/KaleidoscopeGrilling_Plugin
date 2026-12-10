package ict.minesunshineone.grilling.fluid.compat;

import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import org.bukkit.Bukkit;

/** MC 26.3+ server-loader helper (0 inner classes) for oil item buoyancy. */
public final class NativeOilItemBridge26_3 {
    public static volatile AtomicBoolean active = new AtomicBoolean();
    public static volatile AtomicBoolean failed = new AtomicBoolean();
    public static volatile AtomicBoolean anyInOil = new AtomicBoolean();
    public static volatile Set<UUID> inOil = Set.of();
    public static volatile Map<Object, Object> groups = Map.of();
    public static volatile Set<Object> oils = Set.of();
    public static MethodHandle interaction;
    public static MethodHandle trackers;
    public static MethodHandle height;
    public static MethodHandle fluidType;
    public static MethodHandle buoyancy;

    private NativeOilItemBridge26_3() { }

    private static Object group(Object holder) {
        Object value = groups.get(holder);
        return value == null ? holder : value;
    }

    public static boolean move(Object actor) {
        if (!active.get() || !anyInOil.get()) {
            return false;
        }
        Entity entity = (Entity) actor;
        if (!inOil.contains(entity.getUUID())) {
            return false;
        }
        try {
            Object scan = interaction.invokeExact(actor);
            List<?> values = (List<?>) (Object) trackers.invokeExact(scan);
            int size = values.size();
            double maximum = 0;
            Object selected = null;
            boolean mixed = false;
            for (int i = 0; i < size; i++) {
                Object tracker = values.get(i);
                double depth = (double) height.invokeExact(tracker);
                Object group = group((Object) fluidType.invokeExact(tracker));
                if (depth > maximum) {
                    maximum = depth;
                    selected = group;
                    mixed = false;
                } else if (depth > 0 && depth == maximum && selected != null && group != selected
                        && oils.contains(group) != oils.contains(selected)) {
                    mixed = true;
                }
            }
            if (!(maximum > (double) 0.1f)) {
                return false;
            }
            if (mixed) {
                selected = first(entity, values, maximum);
            }
            if (selected == null || !oils.contains(selected)) {
                return false;
            }
            buoyancy.invokeExact(actor);
            return true;
        } catch (Throwable error) {
            active.set(false);
            if (failed.compareAndSet(false, true)) {
                java.util.logging.Logger.getLogger("KaleidoscopeGrillingPlugin")
                        .log(java.util.logging.Level.SEVERE, "Native oil item buoyancy stopped after a binding failure", error);
            }
            return false;
        }
    }

    private static boolean winner(List<?> trackerList, Object group, double maximum) throws Throwable {
        for (int i = 0, n = trackerList.size(); i < n; i++) {
            Object tracker = trackerList.get(i);
            if (group((Object) fluidType.invokeExact(tracker)) == group && (double) height.invokeExact(tracker) == maximum) {
                return true;
            }
        }
        return false;
    }

    private static Object first(Entity actor, List<?> trackerList, double maximum) throws Throwable {
        // Native trackers persist across frames; equal-depth types must use this frame's XYZ encounter order.
        AABB area = actor.getFluidInteractionBox();
        if (area == null) {
            return null;
        }
        Level level = actor.level();
        int x0 = (int) Math.floor(area.minX);
        int y0 = (int) Math.floor(area.minY);
        int z0 = (int) Math.floor(area.minZ);
        int x1 = (int) Math.ceil(area.maxX) - 1;
        int y1 = (int) Math.ceil(area.maxY) - 1;
        int z1 = (int) Math.ceil(area.maxZ) - 1;
        org.bukkit.World world = level.getWorld();
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                if (!level.hasChunk(cx, cz) || !Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                    return null;
                }
            }
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double bottom = area.minY;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    pos.set(x, y, z);
                    FluidState state = level.getFluidState(pos);
                    Object group = group(state.typeHolder());
                    if (winner(trackerList, group, maximum) && y + (double) state.getHeight(level, pos) >= bottom) {
                        return group;
                    }
                }
            }
        }
        return null;
    }
}
