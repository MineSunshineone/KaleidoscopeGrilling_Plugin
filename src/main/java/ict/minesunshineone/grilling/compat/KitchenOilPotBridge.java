package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.block.entity.OilPotController;
import ict.minesunshineone.grilling.item.OilPotData;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import net.kaleidoscope.cookery.util.PlacementGuard;
import net.kaleidoscope.lib.util.NativeBlockUpdates;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.UpdateFlags;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/** Prepare a quiet conversion of a verified empty kitchen pot, then publish after inventory commit. */
public final class KitchenOilPotBridge {
    private KitchenOilPotBridge() { }

    private static boolean known(Location location) {
        return location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)
                && Bukkit.isOwnedByCurrentRegion(location);
    }

    public static Fill prepare(Location location, ImmutableBlockState previous, ItemStack filled, KaleidoscopeGrillingPlugin plugin) {
        if (!known(location) || !previous.owner().value().id().asString().equals(OilPotData.FILLED)) {
            return null;
        }
        Plugin kitchen = Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin");
        Plugin engine = Bukkit.getPluginManager().getPlugin("CraftEngine");
        if (kitchen == null || !kitchen.isEnabled() || engine == null || !engine.isEnabled()
                || !plugin.isEnabled() || CraftEngine.instance().isReloading()) {
            return null;
        }
        CEWorld level = BukkitAdaptor.adapt(location.getWorld()).storageWorld();
        BlockPos pos = new BlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ());
        BlockEntity old = level.getBlockEntityAtIfLoaded(pos, false);
        if (old == null || !old.isValid() || old.blockState != previous || level.getBlockStateAtIfLoaded(pos) != previous) {
            return null;
        }
        CompoundTag snapshot = new CompoundTag();
        old.controller.saveCustomData(snapshot);
        CompoundTag data = snapshot.getCompound(OilPotData.FILLED);
        if (data == null || !data.containsKey("oil_count") || data.getInt("oil_count", -1) != 0) {
            return null;
        }
        var definition = CraftEngineBlocks.byId(Key.of(OilPotData.FALLBACK));
        if (definition == null) {
            return null;
        }
        var contents = OilPotData.read(filled);
        if (contents.points() == 0) {
            return null;
        }
        ImmutableBlockState target = definition.defaultState();
        target = target.with(target.<Direction>getProperty("facing"), previous.get(previous.<Direction>getProperty("facing")))
                .with(target.<Integer>getProperty("oil"), contents.visual());
        return new Fill(location.clone(), previous, target, old, snapshot, filled.asOne(), plugin, kitchen, engine);
    }

    public static final class Fill {
        private final Location location;
        private final ImmutableBlockState previous;
        private final ImmutableBlockState target;
        private final BlockEntity old;
        private final CompoundTag snapshot;
        private final ItemStack filled;
        private final KaleidoscopeGrillingPlugin plugin;
        private final Plugin kitchen;
        private final Plugin engine;
        private final long activation;
        private final long generation;
        private final Object token = new Object();
        private boolean used;
        private boolean committed;
        private boolean published;
        private BlockEntity receiver;

        private Fill(Location location, ImmutableBlockState previous, ImmutableBlockState target, BlockEntity old,
                     CompoundTag snapshot, ItemStack filled, KaleidoscopeGrillingPlugin plugin, Plugin kitchen, Plugin engine) {
            this.location = location;
            this.previous = previous;
            this.target = target;
            this.old = old;
            this.snapshot = snapshot;
            this.filled = filled;
            this.plugin = plugin;
            this.kitchen = kitchen;
            this.engine = engine;
            this.activation = plugin.activation();
            this.generation = plugin.contentGeneration();
        }

        private boolean environment() {
            return known(this.location)
                    && this.plugin.isEnabled()
                    && this.plugin.activation() == this.activation
                    && this.plugin.contentGeneration() == this.generation
                    && !CraftEngine.instance().isReloading()
                    && this.kitchen.isEnabled()
                    && this.engine.isEnabled()
                    && Bukkit.getPluginManager().getPlugin(this.kitchen.getName()) == this.kitchen
                    && Bukkit.getPluginManager().getPlugin(this.engine.getName()) == this.engine;
        }

        private boolean unchanged() {
            if (!known(this.location) || !this.old.isValid()
                    || this.old.world.getBlockEntityAtIfLoaded(this.old.pos, false) != this.old
                    || this.old.blockState != this.previous
                    || this.old.world.getBlockStateAtIfLoaded(this.old.pos) != this.previous) {
                return false;
            }
            CompoundTag current = new CompoundTag();
            this.old.controller.saveCustomData(current);
            return this.snapshot.equals(current);
        }

        public boolean matches() {
            return !this.used && environment() && unchanged();
        }

        private OilPotController tentative() {
            if (!known(this.location)) {
                return null;
            }
            BlockEntity live = this.old.world.getBlockEntityAtIfLoaded(this.old.pos, false);
            if (live == null || !live.isValid() || live.blockState != this.target
                    || this.old.world.getBlockStateAtIfLoaded(this.old.pos) != this.target) {
                return null;
            }
            OilPotController controller = live.controller.get(OilPotController.class, 0);
            return controller != null && controller.preparing(this.token) ? controller : null;
        }

        public boolean commit(BooleanSupplier confirm, Runnable recover) {
            if (this.used) {
                return false;
            }
            this.used = true;
            boolean attempted = false;
            try {
                if (!environment() || !unchanged() || !confirm.getAsBoolean() || !environment() || !unchanged()) {
                    return false;
                }
                PlacementGuard.beginPlace(this.location);
                if (!environment() || !unchanged()) {
                    return false;
                }
                attempted = true;
                if (!OilPotController.placePrepared(this.location, this.target, this.token)) {
                    return false;
                }
                OilPotController controller = tentative();
                if (controller == null || !controller.seedPrepared(this.token, this.filled)) {
                    return false;
                }
                if (!environment() || !controller.prepared(this.token, this.target, this.filled)
                        || !confirm.getAsBoolean()
                        || !environment() || !controller.prepared(this.token, this.target, this.filled)) {
                    return false;
                }
                this.receiver = this.old.world.getBlockEntityAtIfLoaded(this.old.pos, false);
                if (!controller.acceptPrepared(this.token)) {
                    return false;
                }
                this.committed = true;
                return true;
            } finally {
                if (attempted && !this.committed) {
                    restore(recover);
                }
            }
        }

        private void restore(Runnable recover) {
            boolean restored = false;
            try {
                if (unchanged()) {
                    restored = true;
                } else if (tentative() != null && this.kitchen.isEnabled() && this.engine.isEnabled()) {
                    PlacementGuard.beginPlace(this.location);
                    if (CraftEngineBlocks.place(this.location, this.previous, UpdateFlags.UPDATE_SKIP_ALL_SIDEEFFECTS, false)) {
                        BlockEntity returned = this.old.world.getBlockEntityAtIfLoaded(this.old.pos, false);
                        if (returned != null && returned.isValid() && returned.blockState == this.previous
                                && this.old.world.getBlockStateAtIfLoaded(this.old.pos) == this.previous) {
                            returned.controller.loadCustomData(this.snapshot);
                            returned.world.blockEntityChanged(returned.pos);
                            restored = true;
                        }
                    }
                }
            } catch (RuntimeException failure) {
                this.plugin.getLogger().log(Level.WARNING, "Cannot restore original kitchen oil pot", failure);
            }
            if (!restored) {
                OilPotController own = tentative();
                if (own != null) {
                    own.discardPrepared(this.token);
                }
                recover.run();
            }
        }

        public boolean publish() {
            if (this.published || !this.committed || !known(this.location)
                    || this.receiver == null || !this.receiver.isValid()
                    || this.old.world.getBlockEntityAtIfLoaded(this.old.pos, false) != this.receiver
                    || this.old.world.getBlockStateAtIfLoaded(this.old.pos) != this.target) {
                return false;
            }
            this.published = true;
            return NativeBlockUpdates.publish(this.location,
                    this.previous.customBlockState().minecraftState(),
                    this.target.customBlockState().minecraftState());
        }
    }
}
