package ict.minesunshineone.grilling.effect;

import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The original moves only the affected player's own crosshair; do not broadcast it to trackers. */
final class NumbProjection implements AutoCloseable {
    private static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("ict_kaleidoscope", "numb_crosshair/self_v1");
    private final Map<UUID, Player> active = new HashMap<>();
    private boolean closed;

    synchronized void update(Player actor, boolean on, boolean rebind) {
        if (closed || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isOnline()) return;
        UUID id = actor.getUniqueId();
        if (on) {
            if (active.put(id, actor) == actor && !rebind) return;
        } else if (!active.remove(id, actor)) return;
        byte[] data = ByteBuffer.allocate(Integer.BYTES + 2 * Long.BYTES + 1)
                .putInt(actor.getEntityId()).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits())
                .put((byte) (on ? 1 : 0)).array();
        send(actor, new ClientboundCustomPayloadPacket(new DiscardedPayload(CHANNEL, data)));
    }

    synchronized void departed(Player actor) { active.remove(actor.getUniqueId(), actor); }

    private static void send(Player actor, ClientboundCustomPayloadPacket packet) {
        if (BukkitAdaptor.adapt(actor).minecraftEntity() instanceof ServerPlayer player && player.connection != null)
            player.connection.send(packet);
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        var reset = new ClientboundCustomPayloadPacket(new DiscardedPayload(CHANNEL, new byte[0]));
        for (Player actor : active.values()) send(actor, reset);
        active.clear();
    }
}
