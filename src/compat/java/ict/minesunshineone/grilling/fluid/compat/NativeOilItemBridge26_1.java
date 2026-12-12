package ict.minesunshineone.grilling.fluid.compat;

import java.lang.invoke.MethodHandle;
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

/** MC 26.1-26.2 server-loader helper (0 inner classes) for oil item buoyancy using trackerByFluid. */
public final class NativeOilItemBridge26_1 {
    public static volatile AtomicBoolean active = new AtomicBoolean();
    public static volatile AtomicBoolean failed = new AtomicBoolean();
    public static volatile AtomicBoolean anyInOil = new AtomicBoolean();
    public static volatile Set<UUID> inOil = Set.of();
    public static volatile Map<Object, Object> types = Map.of();
    public static volatile Set<Object> oils = Set.of();
    public static MethodHandle interaction;
    public static MethodHandle trackers;
    public static MethodHandle height;
    public static MethodHandle buoyancy;

    private NativeOilItemBridge26_1() { }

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
            Map<?, ?> values = (Map<?, ?>) (Object) trackers.invokeExact(scan);
            double maxOil = 0.0d;
            double maxOther = 0.0d;
            for (Map.Entry<?, ?> entry : values.entrySet()) {
                double depth = (double) height.invokeExact(entry.getValue());
                if (oils.contains(entry.getKey())) {
                    if (depth > maxOil) {
                        maxOil = depth;
                    }
                } else if (depth > maxOther) {
                    maxOther = depth;
                }
            }
            if (!(maxOil > (double) 0.1f)) {
                return false;
            }
            if (maxOther > maxOil) {
                return false;
            }
            if (maxOther == maxOil && !oilWinsTie(entity, maxOil)) {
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

    private static boolean oilWinsTie(Entity actor, double maximum) {
        AABB area = actor.getFluidInteractionBox();
        if (area == null) {
            return false;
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
                    return false;
                }
            }
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double bottom = actor.getBoundingBox().minY;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    pos.set(x, y, z);
                    FluidState state = level.getFluidState(pos);
                    if (state.isEmpty()) {
                        continue;
                    }
                    double depth = y + (double) state.getHeight(level, pos) - bottom;
                    if (depth >= 0.0d && Math.abs(depth - maximum) < 1.0e-6d) {
                        return types.containsKey(state.getType().builtInRegistryHolder());
                    }
                }
            }
        }
        return true;
    }
}
