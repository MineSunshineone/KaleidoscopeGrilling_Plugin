package ict.minesunshineone.grilling.block.entity.render;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/** Shared Paper 1.21.4+ ClientTickEndEvent / 1.21.1 entity-scheduler player tick dispatcher. */
final class PlayerTickDispatcher implements Listener, AutoCloseable {
    private final Plugin plugin;
    private final Consumer<Player> onTick;
    private final Consumer<Player> onQuit;
    private final ConcurrentMap<UUID, ScheduledTask> fallbackTasks = new ConcurrentHashMap<>();
    private final boolean nativeClientTick;
    private volatile boolean closed;

    PlayerTickDispatcher(Plugin plugin, Consumer<Player> onTick, Consumer<Player> onQuit) {
        this.plugin = plugin;
        this.onTick = onTick;
        this.onQuit = onQuit;
        this.nativeClientTick = registerClientTickHook();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (!this.nativeClientTick) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                startFallbackTicker(player);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private boolean registerClientTickHook() {
        try {
            Class<? extends Event> eventClass = (Class<? extends Event>) Class.forName("io.papermc.paper.event.packet.ClientTickEndEvent");
            MethodHandle getPlayer = MethodHandles.publicLookup()
                    .unreflect(eventClass.getMethod("getPlayer"))
                    .asType(MethodType.methodType(Player.class, Event.class));
            Bukkit.getPluginManager().registerEvent(eventClass, this, EventPriority.MONITOR, (listener, event) -> {
                if (this.closed || !eventClass.isInstance(event)) {
                    return;
                }
                try {
                    Player player = (Player) getPlayer.invokeExact(event);
                    if (player != null) {
                        this.onTick.accept(player);
                    }
                } catch (Throwable error) {
                    if (error instanceof Error fatal) {
                        throw fatal;
                    }
                }
            }, this.plugin, false);
            return true;
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException legacyPaper1211) {
            return false;
        }
    }

    private void startFallbackTicker(Player player) {
        if (this.closed || this.nativeClientTick) {
            return;
        }
        UUID id = player.getUniqueId();
        ScheduledTask task = SafeScheduler.runEntityAtFixedRate(this.plugin, player, scheduled -> {
            if (this.closed || !player.isOnline()) {
                scheduled.cancel();
                this.fallbackTasks.remove(id, scheduled);
                return;
            }
            this.onTick.accept(player);
        }, () -> this.fallbackTasks.remove(id), 1L, 1L);
        if (task != null) {
            ScheduledTask previous = this.fallbackTasks.put(id, task);
            if (previous != null) {
                previous.cancel();
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (!this.nativeClientTick) {
            startFallbackTicker(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        ScheduledTask task = this.fallbackTasks.remove(event.getPlayer().getUniqueId());
        if (task != null) {
            task.cancel();
        }
        if (this.onQuit != null) {
            this.onQuit.accept(event.getPlayer());
        }
    }

    @Override
    public void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        for (ScheduledTask task : this.fallbackTasks.values()) {
            task.cancel();
        }
        this.fallbackTasks.clear();
    }
}
