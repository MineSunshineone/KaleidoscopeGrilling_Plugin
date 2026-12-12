package ict.minesunshineone.grilling.block.entity.render;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.LongPredicate;
import java.util.random.RandomGenerator;
import net.kaleidoscope.lib.block.DisplayTickSampling;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.ChunkPos;
import net.momirealms.craftengine.core.world.SectionPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

/** Oil owners publish positions; only the viewer's region samples and sends display particles. */
public final class NativeOilParticles implements AutoCloseable {
    private static final int[] DENSE_RANGES = {16, 32};
    private final KaleidoscopeGrillingPlugin plugin;
    private final ConcurrentMap<UUID, ConcurrentMap<Long, ConcurrentMap<BlockPos, Object>>> active = new ConcurrentHashMap<>();
    private final PlayerTickDispatcher dispatcher;
    private volatile boolean closed;

    public NativeOilParticles(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
        this.dispatcher = new PlayerTickDispatcher(plugin, this::tickPlayer, null);
    }

    public void update(UUID world, BlockPos pos, Object owner, boolean visible) {
        if (this.closed) {
            return;
        }
        this.active.compute(world, (id, sections) -> {
            if (sections == null) {
                if (!visible) {
                    return null;
                }
                sections = new ConcurrentHashMap<>();
            }
            sections.compute(SectionPos.of(pos).asLong(), (key, positions) -> {
                if (positions == null) {
                    if (!visible) {
                        return null;
                    }
                    positions = new ConcurrentHashMap<>();
                }
                if (visible && !this.closed) {
                    positions.put(pos, owner);
                } else {
                    positions.remove(pos, owner);
                }
                return positions.isEmpty() ? null : positions;
            });
            return sections.isEmpty() ? null : sections;
        });
        if (this.closed) {
            this.active.clear();
        }
    }

    record Burst(double x, double y, double z, boolean flame) { }

    private static Burst burst(BlockPos pos, RandomGenerator random) {
        return new Burst(
                pos.x() + 0.15 + random.nextDouble() * 0.7,
                pos.y() + 0.75 + random.nextDouble() * 0.2,
                pos.z() + 0.15 + random.nextDouble() * 0.7,
                random.nextBoolean()
        );
    }

    void visit(UUID world, int x, int y, int z, LongPredicate sent, RandomGenerator random, Consumer<Burst> emit) {
        if (this.closed) {
            return;
        }
        ConcurrentMap<Long, ConcurrentMap<BlockPos, Object>> sections = this.active.get(world);
        if (sections == null) {
            return;
        }
        List<ConcurrentMap<BlockPos, Object>> nearby = null;
        int count = 0;
        for (int cx = (x - 31) >> 4; cx <= (x + 31) >> 4; cx++) {
            for (int cz = (z - 31) >> 4; cz <= (z + 31) >> 4; cz++) {
                if (!sent.test(ChunkPos.asLong(cx, cz))) {
                    continue;
                }
                for (int cy = (y - 31) >> 4; cy <= (y + 31) >> 4; cy++) {
                    ConcurrentMap<BlockPos, Object> positions = sections.get(new SectionPos(cx, cy, cz).asLong());
                    if (positions != null) {
                        if (nearby == null) {
                            nearby = new ArrayList<>();
                        }
                        nearby.add(positions);
                        count += positions.size();
                    }
                }
            }
        }
        if (nearby == null) {
            return;
        }
        if (count <= 1334) {
            for (ConcurrentMap<BlockPos, Object> positions : nearby) {
                for (BlockPos pos : positions.keySet()) {
                    int visits = DisplayTickSampling.sample(pos.x() - x, pos.y() - y, pos.z() - z, 0.2, random);
                    for (int i = 0; i < visits && !this.closed; i++) {
                        emit.accept(burst(pos, random));
                    }
                    if (this.closed) {
                        return;
                    }
                }
            }
        } else {
            // Dense pools use vanilla's bounded 667 trials per radius rather than scanning every oil cell.
            for (int range : DENSE_RANGES) {
                for (int i = 0; i < 667 && !this.closed; i++) {
                    if (random.nextInt(5) != 0) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(
                            x + random.nextInt(range) - random.nextInt(range),
                            y + random.nextInt(range) - random.nextInt(range),
                            z + random.nextInt(range) - random.nextInt(range)
                    );
                    if (!sent.test(ChunkPos.asLong(pos.x() >> 4, pos.z() >> 4))) {
                        continue;
                    }
                    ConcurrentMap<BlockPos, Object> positions = sections.get(SectionPos.of(pos).asLong());
                    if (positions != null && positions.containsKey(pos)) {
                        emit.accept(burst(pos, random));
                    }
                }
            }
        }
    }

    private void tickPlayer(Player player) {
        if (this.closed || !this.plugin.isEnabled() || !this.plugin.worldOilsReady()
                || !Bukkit.isOwnedByCurrentRegion(player) || this.active.isEmpty()) {
            return;
        }
        Location point = player.getLocation();
        visit(player.getWorld().getUID(), point.getBlockX(), point.getBlockY(), point.getBlockZ(),
                player::isChunkSent, ThreadLocalRandom.current(), burst -> {
                    player.spawnParticle(Particle.LAVA, burst.x, burst.y, burst.z, 0, 0, 0.05, 0, 1);
                    if (burst.flame) {
                        player.spawnParticle(Particle.FLAME, burst.x, burst.y, burst.z, 0, 0, 0.035, 0, 1);
                    }
                });
    }

    @Override
    public void close() {
        this.closed = true;
        this.dispatcher.close();
        this.active.clear();
    }
}
