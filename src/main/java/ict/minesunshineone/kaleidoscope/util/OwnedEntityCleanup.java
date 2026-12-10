package ict.minesunshineone.kaleidoscope.util;

import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Roll back transient entities even after plugin schedulers stop; no chunk loading or foreign-region removal. */
public final class OwnedEntityCleanup {
    private static EntityRollbackRecovery recovery;

    private OwnedEntityCleanup() {
    }

    public static synchronized void install(Plugin plugin) {
        try {
            EntityRollbackRecovery next = new EntityRollbackRecovery(
                    new EntityRollbackLedger(plugin.getDataFolder().toPath().resolve("rollback-entities-v1.txt")),
                    plugin.getLogger()
            );
            if (recovery != null) {
                HandlerList.unregisterAll(recovery);
            }
            Bukkit.getPluginManager().registerEvents(next, plugin);
            recovery = next;
            next.recoverLoaded(plugin);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read entity rollback records; original file retained", error);
        }
    }

    private static synchronized void remember(UUID id, Logger logger) {
        if (recovery == null) {
            logger.severe("Entity rollback recovery is not installed: " + id);
            return;
        }
        try {
            recovery.remember(id);
        } catch (IOException error) {
            logger.log(Level.SEVERE, "Cannot persist entity rollback UUID " + id + "; only in-memory recovery is available", error);
        }
    }

    public static boolean discard(Entity entity, Logger logger) {
        try {
            if (Bukkit.isOwnedByCurrentRegion(entity)) {
                entity.remove();
                boolean removed = terminal(((CraftEntity) entity).getHandleRaw(), logger);
                if (!removed) {
                    remember(entity.getUniqueId(), logger);
                }
                return removed;
            }
            remember(entity.getUniqueId(), logger);
            return queue(entity, logger);
        } catch (RuntimeException error) {
            remember(entity.getUniqueId(), logger);
            logger.log(Level.SEVERE, "Cannot roll back an uncommitted entity", error);
            return false;
        }
    }

    static boolean queue(Entity entity, Logger logger) {
        try {
            CraftEntity craft = (CraftEntity) entity;
            net.minecraft.world.entity.Entity original = craft.getHandleRaw();
            UUID id = original.getUUID();
            Consumer<net.minecraft.world.entity.Entity> run = actor -> {
                try {
                    actor.getBukkitEntity().remove();
                    terminal(actor, logger);
                } catch (RuntimeException error) {
                    logger.log(Level.SEVERE, "Deferred entity rollback failed: " + id, error);
                }
            };
            Consumer<net.minecraft.world.entity.Entity> retired = actor -> {
                try {
                    terminal(actor, logger);
                } catch (RuntimeException error) {
                    logger.log(Level.SEVERE, "Cannot inspect retired rollback entity: " + id, error);
                }
            };
            if (craft.taskScheduler.schedule(run, retired, 1L)) {
                return true;
            }
            return terminal(craft.getHandleRaw(), logger);
        } catch (RuntimeException error) {
            logger.log(Level.SEVERE, "Cannot enqueue an uncommitted entity rollback", error);
            return false;
        }
    }

    private static boolean terminal(net.minecraft.world.entity.Entity actor, Logger logger) {
        net.minecraft.world.entity.Entity.RemovalReason reason = actor.getRemovalReason();
        if (reason == net.minecraft.world.entity.Entity.RemovalReason.DISCARDED
                || reason == net.minecraft.world.entity.Entity.RemovalReason.KILLED) {
            return true;
        }
        UUID id = actor.getUUID();
        logger.warning("Uncommitted entity rollback retired without destruction: " + id + " ("
                + (reason == null ? "unknown" : reason.name()) + "); recovery remains pending on entity load");
        return false;
    }
}
