package ict.minesunshineone.grilling.item;

import ict.minesunshineone.kaleidoscope.util.Items;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.entity.Player;
import org.bukkit.entity.LivingEntity;
import ict.minesunshineone.kaleidoscope.item.ConsumptionFunctions;
import ict.minesunshineone.kaleidoscope.item.NativeConsumptionBridge;
import org.bukkit.GameMode;
import org.bukkit.inventory.ItemStack;
import java.lang.reflect.Method;

/** Runs the actual native ingredient finish path, retaining containers and restoring food only. */
public final class IngredientConsumption {
    private final KaleidoscopeGrillingPlugin plugin;
    private final Method finish;
    private final Method level;
    private final Method extraItems;
    public IngredientConsumption(KaleidoscopeGrillingPlugin plugin) {
        this.plugin=plugin;
        try {
            Class<?> living = Class.forName("net.minecraft.world.entity.LivingEntity");
            finish = Class.forName("net.minecraft.world.item.ItemStack").getMethod("finishUsingItem", Class.forName("net.minecraft.world.level.Level"), living);
            level = Class.forName("net.minecraft.world.entity.Entity").getMethod("level");
            extraItems = living.getMethod("handleExtraItemsCreatedOnUse", Class.forName("net.minecraft.world.item.ItemStack"));
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Native secret-skewer food bridge is unavailable on this server", error); }
    }
    public void consume(LivingEntity player, ItemStack ingredient) {
        if (!org.bukkit.Bukkit.isOwnedByCurrentRegion(player)) throw new IllegalStateException("Ingredient consumption requires the entity region");
        ItemStack single = ingredient.asOne();
        BowlFoods.hydrate(single);
        ItemStack before = single.clone();
        var item = ItemStackUtils.wrap(single);
        var definition = item.getDefinitionOrNull();
        Player foodOwner = player instanceof Player actor ? actor : null;
        int food = foodOwner == null ? 0 : foodOwner.getFoodLevel();
        float saturation = foodOwner == null ? 0 : foodOwner.getSaturation(), exhaustion = foodOwner == null ? 0 : foodOwner.getExhaustion();
        ItemStack remainder;
        Object entity = BukkitAdaptor.adapt(player).minecraftEntity();
        try (var suppressed = NativeConsumptionBridge.nested(player)) {
            if (!ConsumptionFunctions.run(player, ingredient)) return;
            remainder = ItemStackUtils.asCraftMirror(finish.invoke(item.minecraftItem(), level.invoke(entity), entity));
            ConsumptionFunctions.nestedProfiles(player, ingredient);
        } catch (Exception error) { throw new IllegalStateException("Failed to consume stored secret-skewer ingredient " + Items.id(ingredient), error); }
        finally {
            if (foodOwner != null) {
                foodOwner.setFoodLevel(food);
                foodOwner.setSaturation(saturation);
                foodOwner.setExhaustion(exhaustion);
            }
        }
        if (foodOwner != null && foodOwner.getGameMode() == GameMode.CREATIVE) return;
        if (definition != null && definition.settings().consumeReplacement() != null) {
            if (definition.settings().consumeReplacement().asString().equals("minecraft:air")) return;
            remainder = Items.create(definition.settings().consumeReplacement().asString(), 1);
            if (remainder == null) throw new IllegalStateException("Unregistered CE ingredient consume replacement: " + definition.settings().consumeReplacement());
        }
        if (!remainder.isEmpty() && !remainder.isSimilar(before)) {
            if(foodOwner!=null){plugin.foodReturns().defer(foodOwner,remainder);return;}
            try { extraItems.invoke(entity, ItemStackUtils.wrap(remainder).minecraftItem()); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot return consumed ingredient container", error); }
        }
    }
}
