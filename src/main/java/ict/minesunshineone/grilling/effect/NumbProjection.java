package ict.minesunshineone.grilling.effect;

import ict.minesunshineone.grilling.item.GrillingItemComponents;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.ClientboundCustomPayloadPacketProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** The original moves only the affected player's own crosshair; do not broadcast it to trackers. */
final class NumbProjection implements AutoCloseable {
    private static final Object CHANNEL = IdentifierCompat.of("ict_kaleidoscope", "numb_crosshair/self_v1");
    private final Map<UUID, Player> active = new HashMap<>();
    private boolean closed;

    synchronized void update(Player actor, boolean on, boolean rebind) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isOnline()) {
            return;
        }
        UUID id = actor.getUniqueId();
        if (on) {
            if (this.active.put(id, actor) == actor && !rebind) {
                return;
            }
        } else if (!this.active.remove(id, actor)) {
            return;
        }
        byte[] data = ByteBuffer.allocate(Integer.BYTES + 2 * Long.BYTES + 1)
                .putInt(actor.getEntityId())
                .putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits())
                .put((byte) (on ? 1 : 0))
                .array();
        send(actor, createPacket(data));
    }

    synchronized void departed(Player actor) {
        this.active.remove(actor.getUniqueId(), actor);
    }

    private static Object createPacket(byte[] data) {
        Object payload = GrillingItemComponents.discardedPayload(CHANNEL, data);
        return ClientboundCustomPayloadPacketProxy.INSTANCE.newInstance(payload);
    }

    private static void send(Player actor, Object packet) {
        net.momirealms.craftengine.core.entity.player.Player adapted = BukkitAdaptor.adapt(actor);
        if (adapted != null) {
            adapted.sendPacket(packet, false);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        Object reset = createPacket(new byte[0]);
        for (Player actor : this.active.values()) {
            send(actor, reset);
        }
        this.active.clear();
    }
}
