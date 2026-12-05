package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.kaleidoscope.item.*;
import ict.minesunshineone.kaleidoscope.util.Items;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** Skips the plate's generic food body; the selected real skewer supplies nutrition exactly once. */
public final class SkewerPlateEating {
    private final KaleidoscopeGrillingPlugin plugin;
    private final HotFoodConsumption hot;
    private final Method finish, level;
    public SkewerPlateEating(KaleidoscopeGrillingPlugin plugin, HotFoodConsumption hot) {
        this.plugin = plugin; this.hot = hot;
        try { finish = Class.forName("net.minecraft.world.item.ItemStack").getMethod("finishUsingItem", Class.forName("net.minecraft.world.level.Level"), Class.forName("net.minecraft.world.entity.LivingEntity"));
            level = Class.forName("net.minecraft.world.entity.Entity").getMethod("level"); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Native plate consumption API changed", error); }
    }
    public Object finish(LivingEntity actor, Object nativePlate) {
        ItemStack original = ItemStackUtils.asCraftMirror(nativePlate);
        if (!SkewerPlateData.plate(original)) return null;
        if (!org.bukkit.Bukkit.isOwnedByCurrentRegion(actor)) return nativePlate;
        java.util.List<ItemStack> values;
        try { plugin.skewerVisuals().refresh(original);values = SkewerPlateData.read(original, plugin); }
        catch (IllegalArgumentException invalid) {
            if (actor instanceof Player player) player.sendActionBar(net.kyori.adventure.text.Component.text("盘中数据无效，已保留原物品"));
            return nativePlate;
        }
        var contents = new ArrayList<>(values); int selected = SkewerPlateData.highest(contents);
        if (selected < 0) return nativePlate;
        if(contents.get(selected).getData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE)==null)return nativePlate;
        if (Items.id(contents.get(selected)).equals("kaleidoscope_grilling:ordinary_skewer") && !plugin.effects().cursedSkewerSupported()) {
            if (actor instanceof Player player) player.sendActionBar(net.kyori.adventure.text.Component.text("烟火数据包未加载，无法食用普通串"));
            return nativePlate;
        }
        ItemStack eaten = contents.remove(selected), snapshot = eaten.asOne();
        // Build remaining metadata before any food/effect mutation, so unavailable data cannot lose contents.
        ItemStack remaining = contents.isEmpty() ? null : SkewerPlateData.write(original, contents, plugin);
        ItemStack remainder = hot.finishNested(actor, snapshot, () -> {
            try (var suppressed = NativeConsumptionBridge.nested(actor)) {
                if (!ConsumptionFunctions.run(actor, snapshot)) return null;
                Object entity = BukkitAdaptor.adapt(actor).minecraftEntity();
                ItemStack result = ItemStackUtils.asCraftMirror(finish.invoke(ItemStackUtils.wrap(eaten).minecraftItem(), level.invoke(entity), entity));
                ConsumptionFunctions.nestedProfiles(actor, snapshot); return result;
            } catch (Exception error) { throw new IllegalStateException("Failed to consume plated skewer", error); }
        });
        if (remainder == null) return nativePlate; // A cancelled child consume must retain its place and skip heat bonuses.
        if (remaining != null) original.setItemMeta(remaining.getItemMeta());
        if (actor instanceof Player player && !remainder.isEmpty() && !remainder.isSimilar(snapshot)) plugin.foodReturns().defer(player, remainder);
        if (remaining == null) return Item.empty().minecraftItem();
        return nativePlate;
    }
}
