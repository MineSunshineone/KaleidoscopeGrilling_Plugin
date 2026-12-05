package ict.minesunshineone.grilling.recipe;

import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.inventory.ItemStack;

/** Numeric rules from SecretSkewerItem; saturation is stored as points in modern food components. */
public final class SkewerDataFood {
    private SkewerDataFood() { }
    public static SkewerNutrition food(ItemStack stack) {
        var component = ItemStackUtils.wrap(stack).getComponentAsJson("minecraft:food");
        if (component == null || !component.isJsonObject()) return null;
        var data = component.getAsJsonObject();
        return new SkewerNutrition(data.has("nutrition") ? data.get("nutrition").getAsInt() : 0,
                data.has("saturation") ? data.get("saturation").getAsDouble() : 0);
    }
    public static boolean edible(ItemStack stack) { return stack != null && !stack.isEmpty() && food(stack) != null; }
}
