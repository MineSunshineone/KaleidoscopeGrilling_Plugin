package ict.minesunshineone.grilling.item;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Shared source main-hand replacement for a single liquid-oil bucket. */
public record OilBucketReturn(ItemStack hand, List<ItemStack> overflow) {
    public static OilBucketReturn prepare(ItemStack sourceBucket, GameMode mode) {
        if (sourceBucket.isEmpty()) throw new IllegalArgumentException("Missing oil bucket");
        if (mode == GameMode.CREATIVE) return new OilBucketReturn(sourceBucket, List.of());
        var empty = new ItemStack(Material.BUCKET);
        if (sourceBucket.getAmount() == 1) return new OilBucketReturn(empty, List.of());
        // Commands or other plugins can create nonstandard stacks. Preserve their remaining input.
        return new OilBucketReturn(sourceBucket.asQuantity(sourceBucket.getAmount()-1), List.of(empty));
    }
}
