package ict.minesunshineone.grilling.block.entity.render;

import net.minecraft.world.item.Item;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;

import java.nio.ByteBuffer;

/** Accepted strikes only. Trackers and the actor get a short cosmetic cue, never a gameplay instruction. */
public final class OilPressAnimation {
    private static final Identifier CHANNEL=Identifier.fromNamespaceAndPath("ict_kaleidoscope","oil_press_strike/v2");
    private OilPressAnimation() { }

    public static void start(Player actor, EquipmentSlot hand, boolean mainHandTool) {
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isOnline()) return;
        if(!(BukkitAdaptor.adapt(actor).minecraftEntity() instanceof ServerPlayer nativeActor))return;
        var tool=nativeActor.getMainHandItem();
        int toolId=mainHandTool&&!tool.isEmpty()?Item.getId(tool.getItem()):-1;
        var id=actor.getUniqueId();
        byte[] body=ByteBuffer.allocate(28).putInt(actor.getEntityId()).putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits()).putInt(actor.getTicksLived()).putInt(toolId).array();
        var packet=new ClientboundCustomPayloadPacket(new DiscardedPayload(CHANNEL,body));
        send(actor,packet);
        for(var observer:actor.getTrackedBy())if(observer!=actor)send(observer,packet);
        // Vanilla clients discard the cue and still see the ordinary swing.
        if(hand==EquipmentSlot.HAND)actor.swingMainHand();else actor.swingOffHand();
    }

    private static void send(Player viewer, ClientboundCustomPayloadPacket packet) {
        if(BukkitAdaptor.adapt(viewer).minecraftEntity() instanceof ServerPlayer player && player.connection!=null)
            player.connection.send(packet);
    }
}
