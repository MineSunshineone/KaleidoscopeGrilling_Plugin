package ict.minesunshineone.grilling.item.compat;

import ict.minesunshineone.grilling.item.GrillingItemComponents;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.ItemContainerContents;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.inventory.ItemStack;

/**
 * Multi-version (1.21.1-26.3) NMS bridge for DataComponents.CONTAINER and ItemStack.finishUsingItem.
 */
public final class GrillingComponentsCompat implements GrillingItemComponents.Compat {
    private static final MethodHandle CONTAINER_STREAM = resolveContainerStreamHandle();

    public GrillingComponentsCompat() { }

    @Override
    @SuppressWarnings("unchecked")
    public List<ItemStack> getContainer(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        net.minecraft.world.item.ItemStack nms = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(stack);
        ItemContainerContents contents = nms.get(DataComponents.CONTAINER);
        if (contents == null) {
            return null;
        }
        try {
            Stream<net.minecraft.world.item.ItemStack> stream = (Stream<net.minecraft.world.item.ItemStack>) CONTAINER_STREAM.invokeExact(contents);
            List<ItemStack> result = new ArrayList<>();
            stream.forEach(item -> result.add(item == null || item.isEmpty()
                    ? ItemStack.empty()
                    : ItemCompat.asBukkitCopy(item)));
            return result;
        } catch (Throwable error) {
            if (error instanceof Error fatal) {
                throw fatal;
            }
            throw new IllegalStateException("Cannot read native container component", error);
        }
    }

    @Override
    public void setContainer(ItemStack stack, List<ItemStack> items) {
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

    private static MethodHandle resolveContainerStreamHandle() {
        for (String name : new String[]{"itemCopies", "stream"}) {
            try {
                Method found = ItemContainerContents.class.getMethod(name);
                return MethodHandles.publicLookup()
                        .unreflect(found)
                        .asType(MethodType.methodType(Stream.class, ItemContainerContents.class));
            } catch (ReflectiveOperationException ignored) {
                // Try next version's method name
            }
        }
        throw new ExceptionInInitializerError("ItemContainerContents.itemCopies/stream not found");
    }
}
