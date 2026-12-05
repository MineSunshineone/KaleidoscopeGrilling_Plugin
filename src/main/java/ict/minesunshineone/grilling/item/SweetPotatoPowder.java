package ict.minesunshineone.grilling.item;

import ict.minesunshineone.kaleidoscope.plugin.AddonPlugin;
import ict.minesunshineone.kaleidoscope.util.Items;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import net.kyori.adventure.key.Key;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import org.bukkit.*;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

/** Original 30-tick kneading converts the complete held stack, including in creative. */
public final class SweetPotatoPowder implements Listener {
    private static final String SOURCE="kaleidoscope_grilling:sweet_potato_powder",RESULT="kaleidoscope_grilling:raw_sweet_potato_sheet";
    private final AddonPlugin plugin;
    public SweetPotatoPowder(AddonPlugin plugin){this.plugin=plugin;}
    @EventHandler(priority=EventPriority.LOW)
    public void prepare(PlayerInteractEvent event) {
        if(!plugin.isEnabled()||CraftEngine.instance().isReloading()||event.getHand()==null||event.useItemInHand()==Event.Result.DENY
                ||event.getAction()!=Action.RIGHT_CLICK_AIR&&event.getAction()!=Action.RIGHT_CLICK_BLOCK)return;
        var player=event.getPlayer();if(!Bukkit.isOwnedByCurrentRegion(player)||player.getGameMode()==GameMode.SPECTATOR)return;
        ItemStack held=player.getInventory().getItem(event.getHand());
        if(!Items.id(held).equals(SOURCE)||held.hasData(DataComponentTypes.CONSUMABLE))return;
        held.setData(DataComponentTypes.CONSUMABLE,Consumable.consumable().consumeSeconds(1.5f).animation(ItemUseAnimation.BOW)
                .hasConsumeParticles(false).sound(Key.key("minecraft:intentionally_empty")).build());
    }
    public Object finishNative(LivingEntity actor,Object stack) {
        ItemStack original=ItemStackUtils.asCraftMirror(stack);if(!Items.id(original).equals(SOURCE))return null;
        if(!plugin.isEnabled()||!Bukkit.isOwnedByCurrentRegion(actor)||CraftEngine.instance().isReloading())return stack;
        ItemStack result=Items.create(RESULT,original.getAmount());
        if(result==null||result.getAmount()!=original.getAmount())return stack;
        actor.getWorld().playSound(actor.getLocation().toBlockLocation().add(.5,.5,.5),"minecraft:item.armor.equip_leather",SoundCategory.PLAYERS,.8f,1.1f);
        return ItemStackUtils.wrap(result).minecraftItem();
    }
}
