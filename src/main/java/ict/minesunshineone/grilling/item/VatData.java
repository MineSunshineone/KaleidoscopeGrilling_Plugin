package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.recipe.VatTank;
import ict.minesunshineone.kaleidoscope.util.Items;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

public final class VatData {
    public static final String ID = "kaleidoscope_grilling:big_vat";
    private static final NamespacedKey FLUID = new NamespacedKey("kaleidoscope_grilling", "vat_fluid");
    private static final NamespacedKey AMOUNT = new NamespacedKey("kaleidoscope_grilling", "vat_amount");
    private static final NamespacedKey LEGACY = new NamespacedKey("kaleidoscope_grilling", "vat_buckets");
    private VatData() { }
    public static String legacyFluid(String id) { return id.endsWith("_bucket") ? id.substring(0, id.length() - 7) : id; }
    public static VatTank read(ItemStack stack) {
        if (!Items.id(stack).equals(ID) || stack.getAmount() != 1) throw new IllegalArgumentException("Expected one vat");
        if (stack.serializeAsBytes().length > 2_097_152) throw new IllegalArgumentException("Vat data is too large");
        var data = stack.getPersistentDataContainer();
        if (data.has(AMOUNT) && !data.has(AMOUNT, PersistentDataType.INTEGER) || data.has(LEGACY) && !data.has(LEGACY, PersistentDataType.INTEGER)) throw new IllegalArgumentException("Invalid vat volume tag");
        boolean legacy = !data.has(AMOUNT, PersistentDataType.INTEGER);
        String fluid = data.getOrDefault(FLUID, PersistentDataType.STRING, "");
        int amount = legacy ? Math.clamp(data.getOrDefault(LEGACY, PersistentDataType.INTEGER, 0), 0, 8) * 1000 : data.getOrDefault(AMOUNT, PersistentDataType.INTEGER, 0);
        VatTank tank = new VatTank(); tank.restore(legacy ? legacyFluid(fluid) : fluid, amount); return tank;
    }
    public static ItemStack write(ItemStack template, VatTank tank) {
        ItemStack stack = template == null ? Items.create(ID, 1) : template.asOne();
        if (stack == null) return null;
        stack.editMeta(meta -> {
            var data = meta.getPersistentDataContainer(); data.remove(LEGACY);
            if (tank.amount() == 0) { data.remove(FLUID); data.remove(AMOUNT); }
            else { data.set(FLUID, PersistentDataType.STRING, tank.fluid()); data.set(AMOUNT, PersistentDataType.INTEGER, tank.amount()); }
        });
        return stack;
    }
}
