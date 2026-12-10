package ict.minesunshineone.grilling.item;

import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.inventory.ItemStack;
import java.util.Set;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.util.VersionHelper;

/** Legacy stacks acquire the same native remainder as newly built CE dishes. */
public final class BowlFoods {
    public static final Set<String> IDS = Set.of("kaleidoscope_grilling:braised_chicken_wings", "kaleidoscope_grilling:green_pepper_squid_tentacles",
            "kaleidoscope_grilling:houttuynia_stir_fried_pork", "kaleidoscope_grilling:sugared_tomato",
            "kaleidoscope_grilling:pepper_honey", "kaleidoscope_grilling:potato_beef_stew", "kaleidoscope_grilling:red_sweet_potato_porridge",
            "kaleidoscope_grilling:sour_spicy_noodles");
    private static final Key BOWL = Key.of("minecraft:bowl");
    private BowlFoods() { }
    public static void hydrate(ItemStack stack) {
        if (!VersionHelper.isOrAbove1_21_2) return;
        var item = ItemStackUtils.wrap(stack);
        if (!IDS.contains(item.id().asString()) || item.hasComponent(DataComponentKeys.USE_REMAINDER)) return;
        Item bowl = Item.byId(BOWL);
        if (bowl == null || bowl.isEmpty()) throw new IllegalStateException("Native bowl item is unavailable");
        item.useRemainder(bowl, 1);
        stack.setItemMeta(ItemStackUtils.getBukkitStack(item).getItemMeta());
    }
}
