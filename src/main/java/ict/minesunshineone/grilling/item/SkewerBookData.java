package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.kaleidoscope.lib.item.Items;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import net.momirealms.craftengine.core.item.Item;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import java.util.*;

public final class SkewerBookData {
    public static final String ID = "kaleidoscope_grilling:skewer_recipe_book";
    public static final String RECIPE = "kaleidoscope_grilling:record_skewer_recipe";
    public static final String BLANK = "kaleidoscopecookery:recipe_item_no_recipe";
    private static final NamespacedKey RESULT = new NamespacedKey("kaleidoscope_grilling", "recipe_result");
    private static final NamespacedKey KITCHEN_RECORDED = new NamespacedKey("kaleidoscopecookeryplugin", "has_recipe");
    private SkewerBookData() { }
    public static boolean blank(ItemStack stack) {
        return Items.id(stack).equals(BLANK) && !stack.getPersistentDataContainer().has(KITCHEN_RECORDED, PersistentDataType.BYTE);
    }
    public static boolean recordable(ItemStack stack, KaleidoscopeGrillingPlugin plugin) {
        if (SkewerData.secret(stack)) return SkewerData.raw(stack).size() == 3;
        String id = Items.id(stack);
        return id.equals("kaleidoscope_grilling:ordinary_skewer")
                || net.momirealms.craftengine.bukkit.util.ItemStackUtils.wrap(stack).hasPluginTag(ict.minesunshineone.grilling.api.SkewerCompatApi.RAW_SKEWERS)
                || id.startsWith("kaleidoscope_grilling:raw_") && SkewerEating.animated(stack) || plugin.skewers().raw(id);
    }
    public static ItemStack read(ItemStack book) {
        if (!Items.id(book).equals(ID) || book.getAmount() != 1) {
            throw new IllegalArgumentException("Expected one skewer book");
        }
        if (book.serializeAsBytes().length > 2_097_152) {
            throw new IllegalArgumentException("Skewer book data is too large");
        }
        return readFast(book);
    }

    public static ItemStack readFast(ItemStack book) {
        if (book == null || !Items.id(book).equals(ID) || book.getAmount() != 1) {
            throw new IllegalArgumentException("Expected one skewer book");
        }
        return extractRecorded(GrillingItemComponents.getContainer(book), book);
    }

    public static ItemStack readFast(Item item) {
        if (item == null || item.isEmpty() || !item.id().asString().equals(ID)) {
            return null;
        }
        if (item.count() != 1) {
            return null;
        }
        List<ItemStack> container = GrillingItemComponents.getContainer(item);
        return extractRecorded(container, (ItemStack) item.platformItem());
    }

    private static ItemStack extractRecorded(List<ItemStack> container, ItemStack fallbackBook) {
        if (container != null) {
            ItemStack single = null;
            for (ItemStack entry : container) {
                if (entry == null || entry.isEmpty()) {
                    continue;
                }
                if (single != null || entry.getAmount() != 1) {
                    throw new IllegalArgumentException("Invalid recorded skewer");
                }
                single = entry;
            }
            if (single != null) {
                ItemStack recorded = single.asOne();
                if (SkewerData.secret(recorded)) {
                    SkewerData.raw(recorded);
                }
                return recorded;
            }
        }
        if (fallbackBook == null || fallbackBook.isEmpty()) {
            return null;
        }
        String result = fallbackBook.getPersistentDataContainer().getOrDefault(RESULT, PersistentDataType.STRING, "");
        return result.isEmpty() ? null : Items.create(result, 1);
    }
    public static void record(ItemStack book, ItemStack skewer, KaleidoscopeGrillingPlugin plugin) {
        if (!recordable(skewer, plugin)) throw new IllegalArgumentException("Skewer cannot be recorded");
        ItemStack recorded = skewer.asOne();
        if (recorded.serializeAsBytes().length > 2_097_152) throw new IllegalArgumentException("Recorded skewer is too large");
        GrillingItemComponents.setContainer(book, List.of(recorded));
        book.editMeta(meta -> {
            meta.getPersistentDataContainer().set(RESULT, PersistentDataType.STRING, Items.id(recorded));
            meta.itemName(Component.translatable("item.kaleidoscope_grilling.skewer_recipe_book.recorded", recipeName(recorded)));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.translatable("tooltip.kaleidoscope_grilling.recipe_book.usage").color(NamedTextColor.GRAY));
            lore.add(Component.translatable("tooltip.kaleidoscope_grilling.recipe_book.wall_usage").color(NamedTextColor.DARK_GRAY));
            List<ItemStack> ingredients = SkewerData.secret(recorded) ? SkewerData.raw(recorded) : plugin.skewers().display(Items.id(recorded));
            for (ItemStack ingredient : ingredients) lore.add(Component.text("- ", NamedTextColor.GRAY).append(GrillingItemComponents.effectiveName(ingredient)));
            meta.lore(lore.stream().map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
        });
        if (book.serializeAsBytes().length > 2_097_152) throw new IllegalArgumentException("Skewer book data is too large");
    }
    private static Component recipeName(ItemStack skewer) {
        String id = Items.id(skewer);
        if (SkewerData.secret(skewer)) {
            String author = SkewerData.creator(skewer);
            return author.isEmpty() ? GrillingItemComponents.effectiveName(skewer) : Component.translatable("item.kaleidoscope_grilling.skewer_recipe_name.custom", Component.text(author));
        }
        String prefix = "kaleidoscope_grilling:raw_";
        return id.startsWith(prefix) && id.endsWith("_skewer")
                ? Component.translatable("item.kaleidoscope_grilling.skewer_recipe_name." + id.substring(prefix.length(), id.length() - 7)) : GrillingItemComponents.effectiveName(skewer);
    }
}
