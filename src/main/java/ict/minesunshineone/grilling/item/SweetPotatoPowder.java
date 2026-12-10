package ict.minesunshineone.grilling.item;

import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.SoundCategory;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

/** Original 30-tick kneading converts the complete held stack, including in creative. */
public final class SweetPotatoPowder implements Listener {
    private static final String SOURCE = "kaleidoscope_grilling:sweet_potato_powder";
    private static final String RESULT = "kaleidoscope_grilling:raw_sweet_potato_sheet";

    private final AddonPlugin plugin;

    public SweetPotatoPowder(AddonPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void prepare(PlayerInteractEvent event) {
        if (!this.plugin.isEnabled() || CraftEngine.instance().isReloading()
                || event.getHand() == null || event.useItemInHand() == Event.Result.DENY
                || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        Player player = event.getPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(player) || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        ItemStack held = player.getInventory().getItem(event.getHand());
        if (!Items.id(held).equals(SOURCE) || GrillingItemComponents.hasConsumable(held)) {
            return;
        }
        GrillingItemComponents.setConsumable(held, 1.5f, "bow", "minecraft:intentionally_empty", false);
    }

    public ItemStack finish(LivingEntity actor, ItemStack original) {
        if (!Items.id(original).equals(SOURCE)) {
            return null;
        }
        if (!this.plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(actor) || CraftEngine.instance().isReloading()) {
            return original;
        }
        ItemStack result = Items.create(RESULT, original.getAmount());
        if (result == null || result.getAmount() != original.getAmount()) {
            return original;
        }
        actor.getWorld().playSound(actor.getLocation().toBlockLocation().add(0.5, 0.5, 0.5),
                "minecraft:item.armor.equip_leather", SoundCategory.PLAYERS, 0.8f, 1.1f);
        return result;
    }
}
