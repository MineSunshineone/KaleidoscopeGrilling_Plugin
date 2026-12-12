package ict.minesunshineone.grilling.item.compat;

import ict.minesunshineone.grilling.item.GrillingItemComponents;
import java.util.List;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.inventory.ItemStack;

/**
 * Multi-version (1.21.1-26.3) NMS bridge for ItemStack.finishUsingItem, tool damage, and native item IDs.
 * Container read/write is handled directly via CraftEngine's cross-version ItemContainerContentsProxy.
 */
public final class GrillingComponentsCompat implements GrillingItemComponents.Compat {
    public GrillingComponentsCompat() { }

    @Override
    public List<ItemStack> getContainer(ItemStack stack) {
        return GrillingItemComponents.getContainer(stack);
    }

    @Override
    public void setContainer(ItemStack stack, List<ItemStack> items) {
        GrillingItemComponents.setContainer(stack, items);
    }

    @Override
    public ItemStack finishUsingItem(org.bukkit.entity.LivingEntity actor, ItemStack food) {
        LivingEntity nmsEntity = (LivingEntity) BukkitAdaptor.adapt(actor).minecraftEntity();
        net.minecraft.world.item.ItemStack nmsStack = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(food);
        // Upcast to Entity so bytecode references Entity.level()LLevel; (stable across 1.21.1-26.3).
        net.minecraft.world.item.ItemStack result = nmsStack.finishUsingItem(((Entity) nmsEntity).level(), nmsEntity);
        return result == null ? ItemStack.empty() : ItemCompat.asBukkitCopy(result);
    }

    @Override
    public ItemStack damageAutomationTool(ItemStack item, org.bukkit.entity.LivingEntity actor, org.bukkit.inventory.EquipmentSlot slot) {
        net.minecraft.world.item.ItemStack raw = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(item.clone());
        LivingEntity nativeActor = (LivingEntity) CraftEntityProxy.INSTANCE.getEntity(actor);
        raw.hurtAndBreak(1, nativeActor, toNmsSlot(slot));
        return ItemCompat.asBukkitCopy(raw);
    }

    @Override
    public int nativeItemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return -1;
        }
        net.minecraft.world.item.ItemStack raw = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(stack);
        return raw.isEmpty() ? -1 : net.minecraft.world.item.Item.getId(raw.getItem());
    }

    private static net.minecraft.world.entity.EquipmentSlot toNmsSlot(org.bukkit.inventory.EquipmentSlot slot) {
        return switch (slot) {
            case HAND -> net.minecraft.world.entity.EquipmentSlot.MAINHAND;
            case OFF_HAND -> net.minecraft.world.entity.EquipmentSlot.OFFHAND;
            case HEAD -> net.minecraft.world.entity.EquipmentSlot.HEAD;
            case CHEST -> net.minecraft.world.entity.EquipmentSlot.CHEST;
            case LEGS -> net.minecraft.world.entity.EquipmentSlot.LEGS;
            case FEET -> net.minecraft.world.entity.EquipmentSlot.FEET;
            case BODY -> net.minecraft.world.entity.EquipmentSlot.BODY;
            default -> net.minecraft.world.entity.EquipmentSlot.MAINHAND;
        };
    }
}
