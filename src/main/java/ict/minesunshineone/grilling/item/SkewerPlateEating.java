package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.util.ArrayList;
import java.util.List;
import net.kaleidoscope.lib.consumption.ConsumptionFunctions;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.item.Items;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Skips the plate's generic food body; the selected real skewer supplies nutrition exactly once. */
public final class SkewerPlateEating {
    private final KaleidoscopeGrillingPlugin plugin;
    private final HotFoodConsumption hot;

    public SkewerPlateEating(KaleidoscopeGrillingPlugin plugin, HotFoodConsumption hot) {
        this.plugin = plugin;
        this.hot = hot;
    }

    public ItemStack finish(LivingEntity actor, ItemStack original) {
        if (!SkewerPlateData.plate(original)) {
            return null;
        }
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            return original;
        }
        List<ItemStack> values;
        try {
            this.plugin.skewerVisuals().refresh(original);
            values = SkewerPlateData.read(original, this.plugin);
        } catch (IllegalArgumentException invalid) {
            if (actor instanceof Player player) {
                player.sendActionBar(Component.text("盘中数据无效，已保留原物品"));
            }
            return original;
        }
        List<ItemStack> contents = new ArrayList<>(values);
        int selected = SkewerPlateData.highest(contents);
        if (selected < 0) {
            return original;
        }
        if (!GrillingItemComponents.hasConsumable(contents.get(selected))) {
            return original;
        }
        if (Items.id(contents.get(selected)).equals("kaleidoscope_grilling:ordinary_skewer")
                && !this.plugin.effects().cursedSkewerSupported()) {
            if (actor instanceof Player player) {
                player.sendActionBar(Component.text("烟火数据包未加载，无法食用普通串"));
            }
            return original;
        }
        ItemStack eaten = contents.remove(selected);
        ItemStack snapshot = eaten.asOne();
        // Build remaining metadata before any food/effect mutation, so unavailable data cannot lose contents.
        ItemStack remaining = contents.isEmpty() ? null : SkewerPlateData.write(original, contents, this.plugin);
        ItemStack remainder = this.hot.finishNested(actor, snapshot, () -> {
            try (AutoCloseable suppressed = ConsumptionService.instance().beginNested(actor)) {
                if (!ConsumptionFunctions.run(actor, snapshot)) {
                    return null;
                }
                ItemStack result = GrillingItemComponents.finishUsingItem(actor, eaten);
                ConsumptionService.instance().dispatchNested(actor, snapshot);
                return result;
            } catch (Exception error) {
                throw new IllegalStateException("Failed to consume plated skewer", error);
            }
        });
        if (remainder == null) {
            return original; // A cancelled child consume must retain its place and skip heat bonuses.
        }
        if (actor instanceof Player player && !remainder.isEmpty() && !remainder.isSimilar(snapshot)) {
            this.plugin.foodReturns().defer(player, remainder);
        }
        return remaining == null ? ItemStack.empty() : remaining;
    }
}
