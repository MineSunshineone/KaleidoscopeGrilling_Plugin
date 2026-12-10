package ict.minesunshineone.grilling.item.compat;

import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** Multi-version (1.21.1-26.3) native player interaction range and pickable checks for MachineHud. */
public final class MachineHudCompat {
    private MachineHudCompat() { }

    public static double blockInteractionRange(Player player) {
        net.minecraft.world.entity.player.Player raw = (net.minecraft.world.entity.player.Player) CraftEntityProxy.INSTANCE.getEntity(player);
        return raw.blockInteractionRange();
    }

    public static double entityInteractionRange(Player player) {
        net.minecraft.world.entity.player.Player raw = (net.minecraft.world.entity.player.Player) CraftEntityProxy.INSTANCE.getEntity(player);
        return raw.entityInteractionRange();
    }

    public static Object rootVehicle(Player player) {
        net.minecraft.world.entity.Entity raw = (net.minecraft.world.entity.Entity) CraftEntityProxy.INSTANCE.getEntity(player);
        return raw.getRootVehicle();
    }

    public static boolean isPickable(Entity entity, Object vehicle) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            return false;
        }
        net.minecraft.world.entity.Entity raw = (net.minecraft.world.entity.Entity) CraftEntityProxy.INSTANCE.getEntity(entity);
        return raw.getRootVehicle() != vehicle && raw.isPickable() && !raw.isSpectator();
    }
}
