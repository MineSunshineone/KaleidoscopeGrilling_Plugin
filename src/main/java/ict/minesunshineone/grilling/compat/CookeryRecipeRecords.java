package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import net.kaleidoscope.cookery.block.behavior.PotBehavior;
import net.kaleidoscope.cookery.block.behavior.StockpotBehavior;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.PotStage;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.block.entity.StockpotStage;
import net.kaleidoscope.cookery.item.ItemMatch;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ExactFoodRecipe;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.util.Localization;
import net.kaleidoscope.cookery.util.MessageKeys;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.util.PreparedPlayerOutput;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Feed source exact/fuzzy dishes into the kitchen's existing record, display and auto-fill format. */
public final class CookeryRecipeRecords {
    private final KaleidoscopeGrillingPlugin plugin;
    private final CookeryIngredientTransfers transfers;

    public CookeryRecipeRecords(KaleidoscopeGrillingPlugin plugin, CookeryIngredientTransfers transfers) {
        this.plugin = plugin;
        this.transfers = transfers;
    }

    public InteractionResult usePot(PotController controller,
                                    net.momirealms.craftengine.core.entity.player.Player user,
                                    InteractionHand hand,
                                    Item held,
                                    boolean heat) {
        PotBehavior behavior = controller.blockEntity().blockState.behavior().getFirst(PotBehavior.class);
        if (behavior == null) {
            return null;
        }
        return useInternal(controller, user, hand, held, behavior.recipeItemNoRecipe, behavior.recipeItemHasRecipe, ApplianceType.POT, heat);
    }

    public InteractionResult useStockpot(StockpotController controller,
                                         net.momirealms.craftengine.core.entity.player.Player user,
                                         InteractionHand hand,
                                         Item held) {
        StockpotBehavior behavior = controller.blockEntity().blockState.behavior().getFirst(StockpotBehavior.class);
        if (behavior == null) {
            return null;
        }
        return useInternal(controller, user, hand, held, behavior.recipeItemNoRecipe, behavior.recipeItemHasRecipe, ApplianceType.STOCKPOT, false);
    }

    private InteractionResult useInternal(BlockEntityController controller,
                                          net.momirealms.craftengine.core.entity.player.Player user,
                                          InteractionHand hand,
                                          Item held,
                                          Key blank,
                                          Key written,
                                          ApplianceType appliance,
                                          boolean heat) {
        if (!(user.platformPlayer() instanceof Player actor)) {
            return null;
        }
        long activation = this.plugin.activation();
        long generation = this.plugin.contentGeneration();
        if (!ready(actor, controller, activation, generation)) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (held.isEmpty()) {
            return null;
        }
        ItemStack original = ((ItemStack) held.platformItem()).clone();
        if (RecipeUtils.hasRecipe(original)) {
            return this.transfers.autoFill(controller, user, hand, original, heat);
        }
        if (!ItemMatch.is(held, blank)) {
            return null;
        }
        List<Key> ingredients;
        Key liquid;
        boolean cooked;
        if (controller instanceof PotController value) {
            if (value.stage() != PotStage.DONE) {
                return null;
            }
            ingredients = value.ingredients().stream().map(Item::id).toList();
            liquid = null;
            cooked = true;
        } else {
            StockpotController value = (StockpotController) controller;
            if (value.stage() != StockpotStage.PUT_INGREDIENT && value.stage() != StockpotStage.FINISHED) {
                return null;
            }
            cooked = value.stage() == StockpotStage.FINISHED;
            ingredients = cooked
                    ? List.copyOf(value.lastCookedIngredients())
                    : value.ingredients().stream().map(Item::id).toList();
            liquid = value.soupBaseId();
        }
        ExactFoodRecipe recipe = FoodRecipeRegistry.instance().findExactRecipe(appliance, ingredients, liquid).orElse(null);
        if (recipe == null || !recipe.id().namespace().equals("kaleidoscope_grilling")) {
            return null;
        }
        if (cooked) {
            Item result = controller instanceof PotController pot
                    ? pot.peekResult()
                    : ((StockpotController) controller).peekResult();
            if (result == null || result.isEmpty() || !result.id().equals(recipe.result())) {
                return null;
            }
        }
        BlockEntity entity = controller.blockEntity();
        if (!ready(actor, controller, activation, generation)) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        BlockPos point = entity.pos;
        Location location = new Location(actor.getWorld(), point.x(), point.y(), point.z());
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, location)
                || !ready(actor, controller, activation, generation)) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        CompoundTag before = snapshot(controller);
        Location origin = actor.getLocation();
        EquipmentSlot slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        BooleanSupplier stable = () -> ready(actor, controller, activation, generation)
                && origin.equals(actor.getLocation())
                && before.equals(snapshot(controller));
        boolean transferred;
        try {
            ItemStack output = create(written, recipe, ingredients);
            transferred = PreparedPlayerOutput.exchange(actor, slot, output, this.plugin,
                    () -> stable.getAsBoolean()
                            && actor.getInventory().getItem(slot).equals(original)
                            && BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, location)
                            && stable.getAsBoolean(),
                    stable);
        } catch (RuntimeException failure) {
            this.plugin.getLogger().log(Level.WARNING, "Kitchen source recipe recording failed", failure);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (transferred) {
            try {
                user.swingHand(hand);
                user.sendActionBar(Localization.component(appliance == ApplianceType.POT
                        ? MessageKeys.POT_RECIPE_SAVED
                        : MessageKeys.STOCKPOT_RECIPE_SAVED));
            } catch (RuntimeException feedback) {
                this.plugin.getLogger().log(Level.FINE, "Kitchen source recipe was recorded; feedback failed", feedback);
            }
        }
        // A recognized source record must not fall through to the old flex-only lookup.
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    public static ItemStack create(Key written, ExactFoodRecipe recipe, List<Key> ingredients) {
        if (!recipe.id().namespace().equals("kaleidoscope_grilling")) {
            throw new IllegalArgumentException("Expected a Grilling source recipe");
        }
        ItemStack output = Items.create(written.asString(), 1);
        if (output == null || output.isEmpty()) {
            throw new IllegalStateException("Kitchen written recipe item is unavailable");
        }
        RecipeUtils.setSourceRecipeItem(output, recipe.cook(), recipe.result(), CookeryVinegar.normalize(ingredients));
        return output;
    }

    private boolean ready(Player actor, BlockEntityController controller, long activation, long generation) {
        if (!this.plugin.isEnabled()
                || this.plugin.activation() != activation
                || this.plugin.contentGeneration() != generation
                || CraftEngine.instance().isReloading()
                || !Bukkit.isOwnedByCurrentRegion(actor)
                || !actor.isValid()
                || actor.isDead()
                || actor.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        BlockEntity entity = controller.blockEntity();
        if (entity.world == null || !entity.isValid() || entity.world.world().platformWorld() != actor.getWorld()) {
            return false;
        }
        BlockPos pos = entity.pos;
        return Bukkit.isOwnedByCurrentRegion(actor.getWorld(), pos.x() >> 4, pos.z() >> 4)
                && entity.world.getBlockEntityAtIfLoaded(pos, false) == entity
                && entity.controller.get(controller.getClass(), 0) == controller;
    }

    private static CompoundTag snapshot(BlockEntityController controller) {
        CompoundTag data = new CompoundTag();
        controller.saveCustomData(data);
        return data;
    }
}
