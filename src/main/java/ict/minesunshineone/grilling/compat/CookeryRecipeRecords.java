package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.kaleidoscope.util.Items;
import ict.minesunshineone.kaleidoscope.util.PreparedPlayerOutput;
import net.kaleidoscope.cookery.block.behavior.*;
import net.kaleidoscope.cookery.block.entity.*;
import net.kaleidoscope.cookery.recipe.*;
import net.kaleidoscope.cookery.item.ItemMatch;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Feed source exact/fuzzy dishes into the kitchen's existing record, display and auto-fill format. */
public final class CookeryRecipeRecords {
    private final KaleidoscopeGrillingPlugin plugin;
    private final CookeryIngredientTransfers transfers;
    public CookeryRecipeRecords(KaleidoscopeGrillingPlugin plugin,CookeryIngredientTransfers transfers){this.plugin=plugin;this.transfers=transfers;}
    public Object use(Object behavior,Object[] arguments){
        BlockEntityController controller;net.momirealms.craftengine.core.entity.player.Player user;InteractionHand hand;Item held;Key blank,written;ApplianceType appliance;List<Key> ingredients;Key liquid;boolean cooked;boolean heat=false;
        if(behavior instanceof PotBehavior pot){
            var value=(PotController)arguments[1];controller=value;user=(net.momirealms.craftengine.core.entity.player.Player)arguments[2];hand=(InteractionHand)arguments[3];held=(Item)arguments[4];blank=pot.recipeItemNoRecipe;written=pot.recipeItemHasRecipe;appliance=ApplianceType.POT;heat=(boolean)arguments[5];
        }else if(behavior instanceof StockpotBehavior stockpot){
            var value=(StockpotController)arguments[0];controller=value;user=(net.momirealms.craftengine.core.entity.player.Player)arguments[1];hand=(InteractionHand)arguments[2];held=(Item)arguments[3];blank=stockpot.recipeItemNoRecipe;written=stockpot.recipeItemHasRecipe;appliance=ApplianceType.STOCKPOT;
        }else return null;
        if(!(user.platformPlayer() instanceof Player actor))return null;
        long activation=plugin.activation(),generation=plugin.contentGeneration();
        if(!ready(actor,controller,activation,generation))return InteractionResult.SUCCESS_AND_CANCEL;
        if(held.isEmpty())return null;
        ItemStack original=((ItemStack)held.platformItem()).clone();if(RecipeUtils.hasRecipe(original))return transfers.autoFill(controller,user,hand,original,heat);
        if(!ItemMatch.is(held,blank))return null;
        if(controller instanceof PotController value){
            if(value.stage()!=PotStage.DONE)return null;
            ingredients=value.ingredients().stream().map(Item::id).toList();liquid=null;cooked=true;
        }else{
            var value=(StockpotController)controller;if(value.stage()!=StockpotStage.PUT_INGREDIENT&&value.stage()!=StockpotStage.FINISHED)return null;
            cooked=value.stage()==StockpotStage.FINISHED;ingredients=cooked?List.copyOf(value.lastCookedIngredients()):value.ingredients().stream().map(Item::id).toList();liquid=value.soupBaseId();
        }
        var recipe=FoodRecipeRegistry.instance().findExactRecipe(appliance,ingredients,liquid).orElse(null);
        if(recipe==null||!recipe.id().namespace().equals("kaleidoscope_grilling"))return null;
        if(cooked){var result=controller instanceof PotController pot?pot.peekResult():((StockpotController)controller).peekResult();if(result==null||result.isEmpty()||!result.id().equals(recipe.result()))return null;}
        var entity=controller.blockEntity();
        if(!ready(actor,controller,activation,generation))return InteractionResult.SUCCESS_AND_CANCEL;
        var point=entity.pos;var location=new Location(actor.getWorld(),point.x(),point.y(),point.z());
        if(!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.INTERACT,location)||!ready(actor,controller,activation,generation))return InteractionResult.SUCCESS_AND_CANCEL;
        var before=snapshot(controller);var origin=actor.getLocation();EquipmentSlot slot=hand==InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;
        BooleanSupplier stable=()->ready(actor,controller,activation,generation)&&origin.equals(actor.getLocation())&&before.equals(snapshot(controller));
        boolean transferred;
        try{
            ItemStack output=create(written,recipe,ingredients);
            transferred=PreparedPlayerOutput.exchange(actor,slot,output,plugin,()->stable.getAsBoolean()
                    &&actor.getInventory().getItem(slot).equals(original)&&BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.INTERACT,location)&&stable.getAsBoolean(),stable);
        }catch(RuntimeException failure){plugin.getLogger().log(java.util.logging.Level.WARNING,"Kitchen source recipe recording failed",failure);return InteractionResult.SUCCESS_AND_CANCEL;}
        if(transferred)try{user.swingHand(hand);user.sendActionBar(net.kaleidoscope.cookery.util.Localization.component(appliance==ApplianceType.POT?net.kaleidoscope.cookery.util.MessageKeys.POT_RECIPE_SAVED:net.kaleidoscope.cookery.util.MessageKeys.STOCKPOT_RECIPE_SAVED));}
        catch(RuntimeException feedback){plugin.getLogger().log(java.util.logging.Level.FINE,"Kitchen source recipe was recorded; feedback failed",feedback);}
        // A recognized source record must not fall through to the old flex-only lookup.
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
    public static ItemStack create(Key written,ExactFoodRecipe recipe,List<Key> ingredients){
        if(!recipe.id().namespace().equals("kaleidoscope_grilling"))throw new IllegalArgumentException("Expected a Grilling source recipe");
        ItemStack output=Items.create(written.asString(),1);if(output==null||output.isEmpty())throw new IllegalStateException("Kitchen written recipe item is unavailable");
        RecipeUtils.setSourceRecipeItem(output,recipe.cook(),recipe.result(),CookeryVinegar.normalize(ingredients));return output;
    }
    private boolean ready(Player actor,BlockEntityController controller,long activation,long generation){
        if(!plugin.isEnabled()||plugin.activation()!=activation||plugin.contentGeneration()!=generation||CraftEngine.instance().isReloading()||!Bukkit.isOwnedByCurrentRegion(actor)||!actor.isValid()||actor.isDead()||actor.getGameMode()==GameMode.SPECTATOR)return false;
        var entity=controller.blockEntity();if(entity.world==null||!entity.isValid()||entity.world.world().platformWorld()!=actor.getWorld())return false;
        var pos=entity.pos;return Bukkit.isOwnedByCurrentRegion(actor.getWorld(),pos.x()>>4,pos.z()>>4)&&entity.world.getBlockEntityAtIfLoaded(pos,false)==entity
                &&entity.controller.get(controller.getClass(),0)==controller;
    }
    private static CompoundTag snapshot(BlockEntityController controller){var data=new CompoundTag();controller.saveCustomData(data);return data;}
}
