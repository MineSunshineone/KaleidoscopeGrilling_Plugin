package ict.minesunshineone.grilling.block.entity.render;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ThreadLocalRandom;
import net.kaleidoscope.lib.block.DisplayTickSampling;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.EntityUtils;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundAddEntityPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityTypesProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Block owners publish snapshots; each player emits particles and sound packets on their own region. */
public final class GrillAmbience implements Listener, AutoCloseable {
    // Source Ogg: 1,363,968 samples at 48 kHz; checked against the bundled asset.
    public static final long LOOP_NANOS = 28_416_000_000L;

    private final KaleidoscopeGrillingPlugin plugin;
    private final GrillSoundPackets sounds = new GrillSoundPackets();
    private final ConcurrentMap<UUID, ConcurrentMap<Long, ConcurrentMap<BlockPos, Source>>> active = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, ScheduledTask> fallbackTasks = new ConcurrentHashMap<>();
    private final boolean nativeClientTick;
    private volatile boolean closed;

    private static final class Source {
        final Object owner;
        final int id = EntityUtils.ENTITY_COUNTER.incrementAndGet();
        final Object spawn;
        final Object remove;
        volatile boolean occupied;

        Source(Object owner, BlockPos pos, boolean occupied) {
            this.owner = owner;
            this.occupied = occupied;
            this.spawn = ClientboundAddEntityPacketProxy.INSTANCE.newInstance(
                    this.id, UUID.randomUUID(), pos.x() + 0.5, pos.y() + 0.35, pos.z() + 0.5,
                    0, 0, EntityTypesProxy.ITEM_DISPLAY, 0, Vec3Proxy.ZERO, 0);
            IntArrayList ids = new IntArrayList();
            ids.add(this.id);
            this.remove = ClientboundRemoveEntitiesPacketProxy.INSTANCE.newInstance(ids);
        }
    }

    private static final class Playback {
        long seen;
        long next;

        Playback(long seen, long next) {
            this.seen = seen;
            this.next = next;
        }
    }

    private final class Session {
        final Player player;
        final net.momirealms.craftengine.core.entity.player.Player client;
        final Map<Source, Playback> playing = new HashMap<>();
        long frame;

        Session(Player player) {
            this.player = player;
            this.client = BukkitAdaptor.adapt(player);
        }

        void play(Source source, long now) {
            Playback clip = this.playing.get(source);
            if (clip == null) {
                this.client.sendPackets(List.of(source.spawn, GrillAmbience.this.sounds.play(this.client, source.id)), false);
                this.playing.put(source, new Playback(this.frame, now + LOOP_NANOS));
            } else {
                // shortcut: vanilla sound packets have no looping flag; clip joins depend on client ticks and network timing.
                clip.seen = this.frame;
                if (now - clip.next >= 0) {
                    this.client.sendPacket(GrillAmbience.this.sounds.play(this.client, source.id), false);
                    clip.next = now + LOOP_NANOS;
                }
            }
        }

        void finish() {
            for (Iterator<Map.Entry<Source, Playback>> iterator = this.playing.entrySet().iterator(); iterator.hasNext(); ) {
                Map.Entry<Source, Playback> entry = iterator.next();
                if (entry.getValue().seen != this.frame) {
                    this.client.sendPacket(entry.getKey().remove, false);
                    iterator.remove();
                }
            }
        }

        synchronized void stop() {
            for (Source source : this.playing.keySet()) {
                this.client.sendPacket(source.remove, false);
            }
            this.playing.clear();
        }
    }

    public GrillAmbience(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
        this.nativeClientTick = registerClientTickHook(plugin);
        if (!this.nativeClientTick) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                startFallbackTicker(player);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private boolean registerClientTickHook(KaleidoscopeGrillingPlugin plugin) {
        try {
            Class<? extends Event> eventClass = (Class<? extends Event>) Class.forName("io.papermc.paper.event.packet.ClientTickEndEvent");
            MethodHandle getPlayer = MethodHandles.publicLookup()
                    .unreflect(eventClass.getMethod("getPlayer"))
                    .asType(MethodType.methodType(Player.class, Event.class));
            Bukkit.getPluginManager().registerEvent(eventClass, this, EventPriority.MONITOR, (listener, event) -> {
                if (!eventClass.isInstance(event)) {
                    return;
                }
                try {
                    Player player = (Player) getPlayer.invokeExact(event);
                    if (player != null) {
                        tickPlayer(player);
                    }
                } catch (Throwable error) {
                    if (error instanceof Error fatal) {
                        throw fatal;
                    }
                }
            }, plugin, false);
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
            tickPlayer(player);
        }, () -> this.fallbackTasks.remove(id), 1L, 1L);
        if (task != null) {
            ScheduledTask previous = this.fallbackTasks.put(id, task);
            if (previous != null) {
                previous.cancel();
            }
        }
    }

    private static long chunk(int x, int z) {
        return (x & 0xffffffffL) | ((long) z << 32);
    }

    public void update(UUID world, BlockPos pos, Object owner, boolean lit, boolean occupied) {
        if (this.closed) {
            return;
        }
        this.active.compute(world, (id, chunks) -> {
            if (chunks == null) {
                if (!lit) {
                    return null;
                }
                chunks = new ConcurrentHashMap<>();
            }
            chunks.compute(chunk(pos.x() >> 4, pos.z() >> 4), (key, positions) -> {
                if (positions == null) {
                    if (!lit) {
                        return null;
                    }
                    positions = new ConcurrentHashMap<>();
                }
                if (lit && !this.closed) {
                    Source previous = positions.get(pos);
                    if (previous == null || previous.owner != owner) {
                        positions.put(pos, new Source(owner, pos, occupied));
                    } else {
                        previous.occupied = occupied;
                    }
                } else {
                    Source previous = positions.get(pos);
                    if (previous != null && previous.owner == owner) {
                        positions.remove(pos, previous);
                    }
                }
                return positions.isEmpty() ? null : positions;
            });
            return chunks.isEmpty() ? null : chunks;
        });
        if (this.closed) {
            this.active.clear();
        }
    }

    private void tickPlayer(Player player) {
        if (this.closed || !this.plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        if (!this.active.containsKey(player.getWorld().getUID()) && !this.sessions.containsKey(player.getUniqueId())) {
            return;
        }
        Session session = this.sessions.compute(player.getUniqueId(),
                (id, old) -> old != null && old.player == player ? old : new Session(player));
        synchronized (session) {
            if (this.closed) {
                session.stop();
                this.sessions.remove(player.getUniqueId(), session);
                return;
            }
            session.frame++;
            long now = System.nanoTime();
            Location point = player.getLocation();
            int x = point.getBlockX();
            int y = point.getBlockY();
            int z = point.getBlockZ();
            ThreadLocalRandom random = ThreadLocalRandom.current();
            ConcurrentMap<Long, ConcurrentMap<BlockPos, Source>> chunks = this.active.get(player.getWorld().getUID());
            if (chunks != null) {
                for (int cx = (x - 31) >> 4; cx <= (x + 31) >> 4; cx++) {
                    for (int cz = (z - 31) >> 4; cz <= (z + 31) >> 4; cz++) {
                        long key = chunk(cx, cz);
                        ConcurrentMap<BlockPos, Source> positions = chunks.get(key);
                        if (positions == null || !player.isChunkSent(key)) {
                            continue;
                        }
                        for (Map.Entry<BlockPos, Source> entry : positions.entrySet()) {
                            BlockPos pos = entry.getKey();
                            Source source = entry.getValue();
                            int count = DisplayTickSampling.sample(pos.x() - x, pos.y() - y, pos.z() - z, random);
                            for (int i = 0; i < count; i++) {
                                if (random.nextInt(3) == 0) {
                                    player.spawnParticle(Particle.SMOKE,
                                            pos.x() + 0.25 + random.nextDouble() * 0.5, pos.y() + 0.22,
                                            pos.z() + 0.25 + random.nextDouble() * 0.5, 0, 0, 0.02, 0, 1);
                                }
                                if (random.nextInt(8) == 0) {
                                    player.spawnParticle(Particle.FLAME,
                                            pos.x() + 0.3 + random.nextDouble() * 0.4, pos.y() + 0.18,
                                            pos.z() + 0.3 + random.nextDouble() * 0.4, 0, 0, 0.01, 0, 1);
                                }
                            }
                            double dx = pos.x() + 0.5 - point.getX();
                            double dy = pos.y() + 0.35 - point.getY();
                            double dz = pos.z() + 0.5 - point.getZ();
                            if (source.occupied && dx * dx + dy * dy + dz * dz < 256) {
                                session.play(source, now);
                            }
                        }
                    }
                }
            }
            session.finish();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent event) {
        if (!this.nativeClientTick) {
            startFallbackTicker(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        ScheduledTask task = this.fallbackTasks.remove(id);
        if (task != null) {
            task.cancel();
        }
        this.sessions.computeIfPresent(id, (key, session) -> session.player == event.getPlayer() ? null : session);
    }

    @Override
    public void close() {
        this.closed = true;
        for (ScheduledTask task : this.fallbackTasks.values()) {
            task.cancel();
        }
        this.fallbackTasks.clear();
        this.active.clear();
        this.sessions.values().forEach(Session::stop);
        this.sessions.clear();
    }
}
