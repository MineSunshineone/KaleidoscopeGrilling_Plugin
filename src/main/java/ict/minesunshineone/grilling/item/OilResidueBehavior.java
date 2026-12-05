package ict.minesunshineone.grilling.item;

import java.util.function.BooleanSupplier;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.InteractUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.InteractionHandProxy;
import net.momirealms.craftengine.proxy.minecraft.world.InteractionResultProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.context.UseOnContextProxy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** The original oil residue tries bone meal twice and charges one item on success. */
public final class OilResidueBehavior extends ItemBehavior {
    private static final class Native {
        static final java.lang.reflect.Method USE_ON=bind();
        private static java.lang.reflect.Method bind(){
            try{return Class.forName("net.minecraft.world.item.ItemStack").getMethod("useOn",UseOnContextProxy.CLASS);}
            catch(ReflectiveOperationException error){throw new IllegalStateException("Native fertilizer use API changed",error);}
        }
    }
    private final BooleanSupplier ready;
    public OilResidueBehavior(BooleanSupplier ready){this.ready=ready;}

    @Override public InteractionResult useOnBlock(UseOnContext context){
        if(!ready.getAsBoolean()||context.getPlayer()==null)return InteractionResult.FAIL;
        var player=(org.bukkit.entity.Player)context.getPlayer().platformPlayer();
        var world=(org.bukkit.World)context.getLevel().platformWorld();var pos=context.getClickedPos();
        if(!Bukkit.isOwnedByCurrentRegion(player)||player.getWorld()!=world||player.getGameMode()==GameMode.SPECTATOR
                ||!world.isChunkLoaded(pos.x()>>4,pos.z()>>4)||!Bukkit.isOwnedByCurrentRegion(world,pos.x()>>4,pos.z()>>4))return InteractionResult.FAIL;
        var block=world.getBlockAt(pos.x(),pos.y(),pos.z());
        if(!BukkitCraftEngine.instance().antiGriefProvider().test(player,Flag.INTERACT,block.getLocation()))return InteractionResult.FAIL;
        var hand=context.getHand()==InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;
        var held=player.getInventory().getItem(hand);var before=held.clone();if(before.isEmpty())return InteractionResult.FAIL;
        // Native ItemStack use keeps the real player on fertilize/grow events and owns Paper's capture rollback.
        var meal=ItemStackUtils.wrap(new ItemStack(Material.BONE_MEAL,2));
        Object nativeContext=UseOnContextProxy.INSTANCE.newInstance(context.getLevel().minecraftWorld(),context.getPlayer().minecraftPlayer(),
                hand==EquipmentSlot.HAND?InteractionHandProxy.MAIN_HAND:InteractionHandProxy.OFF_HAND,meal.minecraftItem(),InteractUtils.toNMSHitResult(context.getHitResult()));
        boolean success=false;
        for(int attempt=0;attempt<2;attempt++){
            if(!ready.getAsBoolean()||!Bukkit.isOwnedByCurrentRegion(player)||player.getWorld()!=world
                    ||!Bukkit.isOwnedByCurrentRegion(world,pos.x()>>4,pos.z()>>4)||!before.equals(player.getInventory().getItem(hand)))break;
            int count=meal.count();
            try{Object result=Native.USE_ON.invoke(meal.minecraftItem(),nativeContext);success|=InteractionResultProxy.INSTANCE.consumesAction(result)&&meal.count()<count;}
            catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot apply oil residue fertilizer",error);}
        }
        if(success&&player.getGameMode()!=GameMode.CREATIVE&&Bukkit.isOwnedByCurrentRegion(player)
                &&before.equals(player.getInventory().getItem(hand)))player.getInventory().getItem(hand).setAmount(before.getAmount()-1);
        return success?InteractionResult.SUCCESS_AND_CANCEL:InteractionResult.FAIL;
    }
}
