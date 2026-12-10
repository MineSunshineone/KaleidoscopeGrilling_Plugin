package ict.minesunshineone.grilling.item.compat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.bukkit.inventory.ItemStack;

/**
 * Multi-version (1.21.1-26.3) NMS bridge for DataComponents.CONTAINER and ItemStack.finishUsingItem.
 */
public final class GrillingComponentsCompat {
    private static volatile Method containerStreamMethod;
    private static volatile Method finishUsingMethod;
    private static volatile Method entityLevelMethod;

    private GrillingComponentsCompat() { }

    public static List<ItemStack> getContainer(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        net.minecraft.world.item.ItemStack nms = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(stack);
        ItemContainerContents contents = nms.get(DataComponents.CONTAINER);
        if (contents == null) {
            return null;
        }
        try {
            Method streamMethod = resolveContainerStreamMethod();
            @SuppressWarnings("unchecked")
            Stream<net.minecraft.world.item.ItemStack> stream = (Stream<net.minecraft.world.item.ItemStack>) streamMethod.invoke(contents);
            List<ItemStack> result = new ArrayList<>();
            stream.forEach(item -> result.add(item == null || item.isEmpty()
                    ? ItemStack.empty()
                    : ItemCompat.asBukkitCopy(item)));
            return result;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot read native container component", error);
        }
    }

    public static void setContainer(ItemStack stack, List<ItemStack> items) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        List<net.minecraft.world.item.ItemStack> nmsItems = new ArrayList<>(items.size());
        for (ItemStack item : items) {
            if (item == null || item.isEmpty()) {
                nmsItems.add(net.minecraft.world.item.ItemStack.EMPTY);
            } else {
                nmsItems.add((net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(item));
            }
        }
        net.minecraft.world.item.ItemStack nms = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(stack);
        nms.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(nmsItems));
        ItemStack updated = ItemCompat.asBukkitCopy(nms);
        stack.setItemMeta(updated.getItemMeta());
    }

    public static ItemStack finishUsingItem(org.bukkit.entity.LivingEntity actor, ItemStack food) {
        try {
            Object nmsEntity = net.momirealms.craftengine.bukkit.api.BukkitAdaptor.adapt(actor).minecraftEntity();
            Object nmsLevel = resolveEntityLevelMethod().invoke(nmsEntity);
            Object nmsStack = ItemCompat.asNMSCopy(food);
            Object result = resolveFinishUsingMethod().invoke(nmsStack, nmsLevel, nmsEntity);
            return result == null ? ItemStack.empty() : ItemCompat.asBukkitCopy(result);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Failed to invoke native finishUsingItem", error);
        }
    }

    public static ItemStack damageAutomationTool(ItemStack item, org.bukkit.entity.LivingEntity actor, org.bukkit.inventory.EquipmentSlot slot) {
        net.minecraft.world.item.ItemStack raw = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(item.clone());
        net.minecraft.world.entity.LivingEntity nativeActor = (net.minecraft.world.entity.LivingEntity) net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy.INSTANCE.getEntity(actor);
        raw.hurtAndBreak(1, nativeActor, toNmsSlot(slot));
        return ItemCompat.asBukkitCopy(raw);
    }

    public static int nativeItemId(ItemStack stack) {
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

    private static Method resolveContainerStreamMethod() throws NoSuchMethodException {
        Method cached = containerStreamMethod;
        if (cached != null) {
            return cached;
        }
        for (String name : new String[]{"itemCopies", "stream"}) {
            try {
                Method found = ItemContainerContents.class.getMethod(name);
                containerStreamMethod = found;
                return found;
            } catch (NoSuchMethodException ignored) {
                // Try next version's method name
            }
        }
        throw new NoSuchMethodException("ItemContainerContents.itemCopies/stream");
    }

    private static Method resolveFinishUsingMethod() throws NoSuchMethodException {
        Method cached = finishUsingMethod;
        if (cached != null) {
            return cached;
        }
        Method found = net.minecraft.world.item.ItemStack.class.getMethod(
                "finishUsingItem",
                net.minecraft.world.level.Level.class,
                net.minecraft.world.entity.LivingEntity.class
        );
        finishUsingMethod = found;
        return found;
    }

    private static Method resolveEntityLevelMethod() throws NoSuchMethodException {
        Method cached = entityLevelMethod;
        if (cached != null) {
            return cached;
        }
        Method found = net.minecraft.world.entity.Entity.class.getMethod("level");
        entityLevelMethod = found;
        return found;
    }
}
