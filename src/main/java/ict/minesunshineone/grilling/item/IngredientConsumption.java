package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.lang.reflect.Method;
import net.kaleidoscope.lib.consumption.ConsumptionFunctions;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.item.Items;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Runs the actual native ingredient finish path, retaining containers and restoring food only. */
public final class IngredientConsumption {
    private final KaleidoscopeGrillingPlugin plugin;
    private final Method extraItems;

    public IngredientConsumption(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
        Method foundExtra = null;
        try {
            Class<?> living = Class.forName("net.minecraft.world.entity.LivingEntity");
            Class<?> nmsStack = Class.forName("net.minecraft.world.item.ItemStack");
            foundExtra = living.getMethod("handleExtraItemsCreatedOnUse", nmsStack);
        } catch (ReflectiveOperationException ignoredOnOlderPaper) {
            // Optional on MC 1.21.1; falls back to natural drop for non-players.
        }
        this.extraItems = foundExtra;
    }

    public void consume(LivingEntity player, ItemStack ingredient) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            throw new IllegalStateException("Ingredient consumption requires the entity region");
        }
        ItemStack single = ingredient.asOne();
        BowlFoods.hydrate(single);
        ItemStack before = single.clone();
        Item item = ItemStackUtils.wrap(single);
        ItemDefinition definition = item.getDefinitionOrNull();
        Player foodOwner = player instanceof Player actor ? actor : null;
        int food = foodOwner == null ? 0 : foodOwner.getFoodLevel();
        float saturation = foodOwner == null ? 0 : foodOwner.getSaturation();
        float exhaustion = foodOwner == null ? 0 : foodOwner.getExhaustion();
        ItemStack remainder;
        try (AutoCloseable suppressed = ConsumptionService.instance().beginNested(player)) {
            if (!ConsumptionFunctions.run(player, ingredient)) {
                return;
            }
            remainder = GrillingItemComponents.finishUsingItem(player, single);
            ConsumptionService.instance().dispatchNested(player, ingredient);
        } catch (Exception error) {
            throw new IllegalStateException("Failed to consume stored secret-skewer ingredient " + Items.id(ingredient), error);
        } finally {
            if (foodOwner != null) {
                foodOwner.setFoodLevel(food);
                foodOwner.setSaturation(saturation);
                foodOwner.setExhaustion(exhaustion);
            }
        }
        if (foodOwner != null && foodOwner.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        if (definition != null && definition.settings().consumeReplacement() != null) {
            if (definition.settings().consumeReplacement().asString().equals("minecraft:air")) {
                return;
            }
            remainder = Items.create(definition.settings().consumeReplacement().asString(), 1);
            if (remainder == null) {
                throw new IllegalStateException("Unregistered CE ingredient consume replacement: " + definition.settings().consumeReplacement());
            }
        }
        if (!remainder.isEmpty() && !remainder.isSimilar(before)) {
            if (foodOwner != null) {
                this.plugin.foodReturns().defer(foodOwner, remainder);
                return;
            }
            if (this.extraItems != null) {
                try {
                    Object entity = BukkitAdaptor.adapt(player).minecraftEntity();
                    this.extraItems.invoke(entity, ItemStackUtils.wrap(remainder).minecraftItem());
                    return;
                } catch (ReflectiveOperationException error) {
                    throw new IllegalStateException("Cannot return consumed ingredient container", error);
                }
            }
            player.getWorld().dropItemNaturally(player.getLocation(), remainder);
        }
    }
}
