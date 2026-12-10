package ict.minesunshineone.grilling.crop;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.plugin.Plugin;

/** Propose a tree to Paper's existing region-local capture; the native caller owns events and final placement. */
public final class NativeTreeCapture {
    /** Keep the original proposal checks when the native caller fires its deferred events. */
    public static final class Guard implements Listener, AutoCloseable {
        private record Spot(UUID world, int x, int y, int z) { }

        private static final class Pending {
            final BooleanSupplier valid;

            Pending(BooleanSupplier valid) {
                this.valid = valid;
            }
        }

        private final Plugin plugin;
        private final Map<Spot, Pending> pending = new ConcurrentHashMap<>();
        private volatile boolean closed;

        public Guard(Plugin plugin) {
            this.plugin = Objects.requireNonNull(plugin);
        }

        private static Spot spot(Location origin) {
            return new Spot(origin.getWorld().getUID(), origin.getBlockX(), origin.getBlockY(), origin.getBlockZ());
        }

        public boolean watch(Location origin, BooleanSupplier valid) {
            World world = origin.getWorld();
            if (this.closed || !this.plugin.isEnabled() || !valid.getAsBoolean() || world == null
                    || !world.isChunkLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4)
                    || !Bukkit.isOwnedByCurrentRegion(world, origin.getBlockX() >> 4, origin.getBlockZ() >> 4)) {
                return false;
            }
            Spot key = spot(origin);
            Pending token = new Pending(valid);
            this.pending.put(key, token);
            try {
                Bukkit.getRegionScheduler().execute(this.plugin, world, origin.getBlockX() >> 4, origin.getBlockZ() >> 4,
                        () -> this.pending.remove(key, token));
                return true;
            } catch (RuntimeException error) {
                this.pending.remove(key, token);
                if (this.plugin.isEnabled()) {
                    this.plugin.getLogger().log(Level.WARNING, "Cannot watch native pepper tree capture", error);
                }
                return false;
            }
        }

        boolean allowed(Location origin, List<BlockState> blocks) {
            if (origin.getWorld() == null) {
                return false;
            }
            Pending token = this.pending.get(spot(origin));
            if (token == null) {
                return true;
            }
            try {
                if (this.closed || !this.plugin.isEnabled() || !token.valid.getAsBoolean()) {
                    return false;
                }
                World world = origin.getWorld();
                for (BlockState block : blocks) {
                    if (block == null || block.getWorld() != world
                            || block.getY() < world.getMinHeight() || block.getY() >= world.getMaxHeight()
                            || !world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                            || !Bukkit.isOwnedByCurrentRegion(world, block.getX() >> 4, block.getZ() >> 4)) {
                        return false;
                    }
                }
                return true;
            } catch (RuntimeException | LinkageError error) {
                this.plugin.getLogger().log(Level.WARNING, "Invalid pepper tree event proposal", error);
                return false;
            }
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void grow(StructureGrowEvent event) {
            if (!allowed(event.getLocation(), event.getBlocks())) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void fertilize(BlockFertilizeEvent event) {
            if (!allowed(event.getBlock().getLocation(), event.getBlocks())) {
                event.setCancelled(true);
            }
        }

        @Override
        public void close() {
            this.closed = true;
            this.pending.clear();
        }
    }

    public record Change(Object pos, Object state) {
        public Change {
            Objects.requireNonNull(pos);
            Objects.requireNonNull(state);
        }
    }

    private static final String COMPAT_CLASS = "ict.minesunshineone.grilling.crop.compat.NativeTreeCaptureCompat";
    private static volatile Method activeMethod;
    private static volatile Method proposeMethod;

    private NativeTreeCapture() { }

    public static boolean active(Object level) {
        try {
            Method method = activeMethod;
            if (method == null) {
                method = Class.forName(COMPAT_CLASS).getMethod("active", Object.class);
                activeMethod = method;
            }
            return (boolean) method.invoke(null, level);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native tree capture active check failed", error);
        }
    }

    public static boolean propose(Object level, List<Change> changes, BooleanSupplier valid) {
        try {
            Method method = proposeMethod;
            if (method == null) {
                method = Class.forName(COMPAT_CLASS).getMethod("propose", Object.class, List.class, BooleanSupplier.class);
                proposeMethod = method;
            }
            return (boolean) method.invoke(null, level, changes, valid);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native tree capture propose failed", error);
        }
    }
}
