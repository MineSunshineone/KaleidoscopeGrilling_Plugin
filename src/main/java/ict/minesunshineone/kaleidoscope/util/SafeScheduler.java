package ict.minesunshineone.kaleidoscope.util;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

/** Folia region-safe scheduling helpers that tolerate plugin shutdown races. */
public final class SafeScheduler {
    private SafeScheduler() {
    }

    public static void runOnEntity(Entity entity, Plugin owner, Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(entity)) {
            action.run();
            return;
        }
        scheduleOnEntity(entity, owner, action);
    }

    public static void runOnEntityOrCraftEngine(Entity entity, Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(entity)) {
            action.run();
            return;
        }
        scheduleOnEntity(entity, Bukkit.getPluginManager().getPlugin("CraftEngine"), action);
    }

    public static void runOnRegionOrCraftEngine(World world, int chunkX, int chunkZ, Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ)) {
            action.run();
            return;
        }
        Plugin owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
        if (owner == null || !owner.isEnabled()) {
            return;
        }
        try {
            Bukkit.getRegionScheduler().execute(owner, world, chunkX, chunkZ, action);
        } catch (IllegalPluginAccessException ignored) {
            // Plugin or CraftEngine is shutting down; skip deferred cleanup.
        }
    }

    public static void scheduleOnEntity(Entity entity, Plugin owner, Runnable action) {
        if (owner == null || !owner.isEnabled()) {
            return;
        }
        try {
            entity.getScheduler().run(owner, task -> action.run(), null);
        } catch (IllegalPluginAccessException ignored) {
            // Plugin or CraftEngine is shutting down; skip deferred task.
        }
    }
}
