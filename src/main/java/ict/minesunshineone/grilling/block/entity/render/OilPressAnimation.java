package ict.minesunshineone.grilling.block.entity.render;

import ict.minesunshineone.grilling.item.GrillingItemComponents;
import java.nio.ByteBuffer;
import java.util.UUID;
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.ClientboundCustomPayloadPacketProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Accepted strikes only. Trackers and the actor get a short cosmetic cue, never a gameplay instruction. */
public final class OilPressAnimation {
    private static final Object CHANNEL = IdentifierCompat.of("ict_kaleidoscope", "oil_press_strike/v2");

    private OilPressAnimation() { }

    public static void start(Player actor, EquipmentSlot hand, boolean mainHandTool) {
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isOnline()) {
            return;
        }
        ItemStack tool = actor.getInventory().getItemInMainHand();
        int toolId = mainHandTool && !tool.isEmpty() ? GrillingItemComponents.nativeItemId(tool) : -1;
        UUID id = actor.getUniqueId();
        byte[] body = ByteBuffer.allocate(28)
                .putInt(actor.getEntityId())
                .putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits())
                .putInt(actor.getTicksLived())
                .putInt(toolId)
                .array();
        Object packet = ClientboundCustomPayloadPacketProxy.INSTANCE.newInstance(
                GrillingItemComponents.discardedPayload(CHANNEL, body));
        send(actor, packet);
        for (Player observer : actor.getTrackedBy()) {
            if (observer != actor) {
                send(observer, packet);
            }
        }
        // Vanilla clients discard the cue and still see the ordinary swing.
        if (hand == EquipmentSlot.HAND) {
            actor.swingMainHand();
        } else {
            actor.swingOffHand();
        }
    }

    private static void send(Player viewer, Object packet) {
        net.momirealms.craftengine.core.entity.player.Player adapted = BukkitAdaptor.adapt(viewer);
        if (adapted != null) {
            adapted.sendPacket(packet, false);
        }
    }
}
