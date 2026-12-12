package ict.minesunshineone.grilling.item;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.kaleidoscope.lib.compat.DataComponentCompat;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.custom.DiscardedPayloadProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackTemplateProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.component.ItemContainerContentsProxy;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * Multi-version (1.21.1-26.3) data component access for Grilling items without linking Paper 1.21.4+ DataComponentTypes.
 */
public final class GrillingItemComponents {
    public record CustomModelDataSnapshot(
            List<Float> floats,
            List<Boolean> flags,
            List<String> strings,
            List<Integer> colors
    ) { }

    public record ConsumableSnapshot(
            float consumeSeconds,
            String animation,
            String sound,
            boolean hasConsumeParticles
    ) { }

    public interface Compat {
        List<ItemStack> getContainer(ItemStack stack);

        void setContainer(ItemStack stack, List<ItemStack> items);

        ItemStack finishUsingItem(LivingEntity actor, ItemStack food);

        ItemStack damageAutomationTool(ItemStack item, LivingEntity actor, org.bukkit.inventory.EquipmentSlot slot);

        int nativeItemId(ItemStack stack);
    }

    private static final String COMPAT_CLASS = "ict.minesunshineone.grilling.item.compat.GrillingComponentsCompat";
    private static final Object COMPAT_LOCK = new Object();
    private static volatile Compat compat;
    private static final Object SHADOW_NONE;
    private static final MethodHandle SHADOW_SETTER;
    private static final MethodHandle WRAP_BUFFER;

    private static Compat compat() {
        Compat instance = compat;
        if (instance == null) {
            synchronized (COMPAT_LOCK) {
                instance = compat;
                if (instance == null) {
                    try {
                        instance = (Compat) Class.forName(COMPAT_CLASS).getConstructor().newInstance();
                        compat = instance;
                    } catch (ReflectiveOperationException error) {
                        throw new IllegalStateException("Cannot initialize GrillingComponentsCompat", error);
                    }
                }
            }
        }
        return instance;
    }

    static {
        Object none = null;
        MethodHandle setter = null;
        try {
            Class<?> shadowClass = Class.forName("net.kyori.adventure.text.format.ShadowColor");
            none = shadowClass.getMethod("none").invoke(null);
            Method withShadow = Component.class.getMethod("shadowColor", shadowClass);
            setter = MethodHandles.lookup().unreflect(withShadow);
        } catch (Throwable ignored) {
            // Adventure < 4.18 (Paper 1.21.1-1.21.3) has no ShadowColor API.
        }
        SHADOW_NONE = none;
        SHADOW_SETTER = setter;
        MethodHandle wrap = null;
        if (!DiscardedPayloadProxy.PAPER_PATCH) {
            try {
                Class<?> unpooled = Class.forName("io.netty.buffer.Unpooled");
                wrap = MethodHandles.lookup().unreflect(unpooled.getMethod("wrappedBuffer", byte[].class));
            } catch (Throwable ignored) {
                // Only needed when DiscardedPayload uses ByteBuf on Paper 1.21.1-1.21.3.
            }
        }
        WRAP_BUFFER = wrap;
    }

    private GrillingItemComponents() { }

    public static void editPdc(ItemStack stack, Consumer<PersistentDataContainer> action) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        stack.editMeta(meta -> action.accept(meta.getPersistentDataContainer()));
    }

    public static Component effectiveName(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Component.empty();
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            if (meta.hasDisplayName()) {
                Component display = meta.displayName();
                if (display != null) {
                    return display;
                }
            }
            if (meta.hasItemName()) {
                return meta.itemName();
            }
        }
        return Component.translatable(stack.translationKey());
    }

    public static Component noShadow(Component component) {
        if (component == null || SHADOW_SETTER == null || SHADOW_NONE == null) {
            return component;
        }
        try {
            return (Component) SHADOW_SETTER.invoke(component, SHADOW_NONE);
        } catch (Throwable ignored) {
            return component;
        }
    }

    public static boolean isRegionOwned(World world, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    public static Object discardedPayload(Object channel, byte[] data) {
        try {
            Object body = DiscardedPayloadProxy.PAPER_PATCH
                    ? data
                    : WRAP_BUFFER.invoke(data);
            return DiscardedPayloadProxy.CONSTRUCTOR.newInstance(channel, body);
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot create discarded custom payload", error);
        }
    }

    private static void syncBack(ItemStack target, Item wrapped) {
        ItemStack updated = (ItemStack) wrapped.platformItem();
        if (updated != target && updated != null) {
            target.setItemMeta(updated.getItemMeta());
        }
    }

    public static boolean hasContainer(ItemStack stack) {
        return DataComponentCompat.hasComponent(stack, DataComponentKeys.CONTAINER);
    }

    public static List<ItemStack> getContainer(Item wrapped) {
        if (wrapped == null || wrapped.isEmpty()) {
            return null;
        }
        Object contents = wrapped.getExactComponent(DataComponentKeys.CONTAINER);
        if (contents == null) {
            return null;
        }
        return readContainerContents(contents);
    }

    public static List<ItemStack> getContainer(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        return getContainer(ItemStackUtils.wrap(stack));
    }

    public static void setContainer(ItemStack stack, List<ItemStack> items) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        List<Object> nmsItems = new ArrayList<>(items.size());
        for (ItemStack item : items) {
            if (item == null || item.isEmpty()) {
                nmsItems.add(ItemStackProxy.EMPTY);
            } else {
                nmsItems.add(ItemCompat.asNMSCopy(item));
            }
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        wrapped.setExactComponent(DataComponentKeys.CONTAINER, ItemContainerContentsProxy.INSTANCE.fromItems(nmsItems));
        syncBack(stack, wrapped);
    }

    private static List<ItemStack> readContainerContents(Object contents) {
        List<Object> containerItems = ItemContainerContentsProxy.INSTANCE.getItems(contents);
        List<ItemStack> result = new ArrayList<>(containerItems.size());
        if (VersionHelper.isOrAbove26_1) {
            for (Object entry : containerItems) {
                Object nmsStack = null;
                if (entry instanceof Optional<?> optional) {
                    if (optional.isPresent()) {
                        nmsStack = ItemStackTemplateProxy.INSTANCE.create(optional.get());
                    }
                } else if (entry != null) {
                    nmsStack = ItemStackTemplateProxy.CLASS != null && ItemStackTemplateProxy.CLASS.isInstance(entry)
                            ? ItemStackTemplateProxy.INSTANCE.create(entry)
                            : entry;
                }
                result.add(nmsStack == null || ItemStackProxy.INSTANCE.isEmpty(nmsStack)
                        ? ItemStack.empty()
                        : ItemCompat.asBukkitCopy(nmsStack));
            }
        } else {
            for (Object nmsStack : containerItems) {
                result.add(nmsStack == null || ItemStackProxy.INSTANCE.isEmpty(nmsStack)
                        ? ItemStack.empty()
                        : ItemCompat.asBukkitCopy(nmsStack));
            }
        }
        return result;
    }

    public static void unsetContainer(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        wrapped.removeComponent(DataComponentKeys.CONTAINER);
        syncBack(stack, wrapped);
    }

    public static ItemStack finishUsingItem(LivingEntity actor, ItemStack food) {
        return compat().finishUsingItem(actor, food);
    }

    public static ItemStack damageAutomationTool(ItemStack item, LivingEntity actor, org.bukkit.inventory.EquipmentSlot slot) {
        return compat().damageAutomationTool(item, actor, slot);
    }

    public static int nativeItemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return -1;
        }
        return compat().nativeItemId(stack);
    }

    /** For type changes on the same carrier. Before 1.21.2 CE selects its model by integer CMD. */
    static void copyModel(Item source, Item target) {
        copyComponent(source, target, VersionHelper.isOrAbove1_21_2 ? DataComponentKeys.ITEM_MODEL : DataComponentKeys.CUSTOM_MODEL_DATA);
    }

    static void copyComponent(Item source, Item target, Key key) {
        Object value = source.getExactComponent(key);
        if (value == null) target.removeComponent(key);
        else target.setExactComponent(key, value);
    }

    /** In 1.21.1 nutrition and eating time share a component; rebuilding a plate must not reset its timer. */
    static void setNutrition(Item item, int nutrition, double saturation, boolean alwaysEat) {
        Map<String, Object> food = new LinkedHashMap<>();
        food.put("nutrition", nutrition);
        food.put("saturation", saturation);
        food.put("can_always_eat", alwaysEat);
        if (!VersionHelper.isOrAbove1_21_2 && item.getComponentAsJava(DataComponentKeys.FOOD) instanceof Map<?, ?> current
                && current.get("eat_seconds") instanceof Number seconds) {
            food.put("eat_seconds", seconds);
        }
        item.setJavaComponent(DataComponentKeys.FOOD, food);
    }

    public static CustomModelDataSnapshot getCustomModelData(ItemStack stack) {
        if (!VersionHelper.isOrAbove1_21_4 || stack == null || stack.isEmpty()) {
            return null;
        }
        Object raw = DataComponentCompat.getJavaComponent(stack, DataComponentKeys.CUSTOM_MODEL_DATA);
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        List<Float> floats = readFloats(map.get("floats"));
        List<Boolean> flags = readBooleans(map.get("flags"));
        List<String> strings = readStrings(map.get("strings"));
        List<Integer> colors = readInts(map.get("colors"));
        return new CustomModelDataSnapshot(floats, flags, strings, colors);
    }

    public static void setCustomModelData(ItemStack stack,
                                          List<Float> floats,
                                          List<Boolean> flags,
                                          List<String> strings,
                                          List<Integer> colors) {
        if (!VersionHelper.isOrAbove1_21_4 || stack == null || stack.isEmpty()) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        if (floats != null && !floats.isEmpty()) {
            data.put("floats", List.copyOf(floats));
        }
        if (flags != null && !flags.isEmpty()) {
            data.put("flags", List.copyOf(flags));
        }
        if (strings != null && !strings.isEmpty()) {
            data.put("strings", List.copyOf(strings));
        }
        if (colors != null && !colors.isEmpty()) {
            data.put("colors", List.copyOf(colors));
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        wrapped.setJavaComponent(DataComponentKeys.CUSTOM_MODEL_DATA, data);
        syncBack(stack, wrapped);
    }

    public static void unsetCustomModelData(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        wrapped.removeComponent(DataComponentKeys.CUSTOM_MODEL_DATA);
        syncBack(stack, wrapped);
    }

    public static boolean hasConsumable(ItemStack stack) {
        return DataComponentCompat.hasConsumable(stack);
    }

    public static ConsumableSnapshot getConsumable(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        if (VersionHelper.isOrAbove1_21_2) {
            Object raw = DataComponentCompat.getJavaComponent(stack, DataComponentKeys.CONSUMABLE);
            if (!(raw instanceof Map<?, ?> map)) {
                return null;
            }
            float seconds = map.get("consume_seconds") instanceof Number n ? n.floatValue() : 1.6f;
            String animation = map.get("animation") instanceof String s ? s : "eat";
            String sound = readSoundId(map.get("sound"));
            boolean particles = !(map.get("has_consume_particles") instanceof Boolean b) || b;
            return new ConsumableSnapshot(seconds, animation, sound, particles);
        }
        Object raw = DataComponentCompat.getJavaComponent(stack, DataComponentKeys.FOOD);
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        float seconds = map.get("eat_seconds") instanceof Number n ? n.floatValue() : 1.6f;
        return new ConsumableSnapshot(seconds, "eat", "minecraft:entity.generic.eat", true);
    }

    public static void setConsumable(ItemStack stack, float consumeSeconds, String animation, String sound, boolean hasConsumeParticles) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        if (VersionHelper.isOrAbove1_21_2) {
            Map<String, Object> map = copyMap(wrapped.getComponentAsJava(DataComponentKeys.CONSUMABLE));
            map.put("consume_seconds", consumeSeconds);
            if (animation != null) {
                map.put("animation", animation);
            }
            if (sound != null) {
                map.put("sound", sound);
            }
            map.put("has_consume_particles", hasConsumeParticles);
            wrapped.setJavaComponent(DataComponentKeys.CONSUMABLE, map);
        } else {
            Map<String, Object> map = copyMap(wrapped.getComponentAsJava(DataComponentKeys.FOOD));
            map.putIfAbsent("nutrition", 0);
            map.putIfAbsent("saturation", 0.0f);
            map.putIfAbsent("can_always_eat", true);
            map.put("eat_seconds", consumeSeconds);
            wrapped.setJavaComponent(DataComponentKeys.FOOD, map);
        }
        syncBack(stack, wrapped);
    }

    public static void updateConsumable(ItemStack stack, Float consumeSeconds, String sound, Boolean hasConsumeParticles) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        if (VersionHelper.isOrAbove1_21_2) {
            Map<String, Object> map = copyMap(wrapped.getComponentAsJava(DataComponentKeys.CONSUMABLE));
            if (consumeSeconds != null) {
                map.put("consume_seconds", consumeSeconds);
            }
            if (sound != null) {
                map.put("sound", sound);
            }
            if (hasConsumeParticles != null) {
                map.put("has_consume_particles", hasConsumeParticles);
            }
            wrapped.setJavaComponent(DataComponentKeys.CONSUMABLE, map);
        } else if (consumeSeconds != null) {
            Object existing = wrapped.getComponentAsJava(DataComponentKeys.FOOD);
            if (existing instanceof Map<?, ?>) {
                Map<String, Object> map = copyMap(existing);
                map.put("eat_seconds", consumeSeconds);
                wrapped.setJavaComponent(DataComponentKeys.FOOD, map);
            }
        }
        syncBack(stack, wrapped);
    }

    public static boolean hasFood(ItemStack stack) {
        return DataComponentCompat.hasFood(stack);
    }

    public static Boolean canAlwaysEat(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        Object raw = DataComponentCompat.getJavaComponent(stack, DataComponentKeys.FOOD);
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        return map.get("can_always_eat") instanceof Boolean b ? b : Boolean.FALSE;
    }

    public static void setCanAlwaysEat(ItemStack stack, boolean canAlwaysEat) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        Object raw = wrapped.getComponentAsJava(DataComponentKeys.FOOD);
        if (!(raw instanceof Map<?, ?>)) {
            return;
        }
        Map<String, Object> map = copyMap(raw);
        map.put("can_always_eat", canAlwaysEat);
        wrapped.setJavaComponent(DataComponentKeys.FOOD, map);
        syncBack(stack, wrapped);
    }

    public static void copyFood(ItemStack source, ItemStack target) {
        if (source == null || source.isEmpty() || target == null || target.isEmpty()) {
            return;
        }
        Item src = ItemStackUtils.wrap(source);
        var json = src.getComponentAsJson(DataComponentKeys.FOOD);
        if (json != null) {
            Item dst = ItemStackUtils.wrap(target);
            dst.setJsonComponent(DataComponentKeys.FOOD, json);
            syncBack(target, dst);
        }
    }

    public static void copyConsumable(ItemStack source, ItemStack target) {
        if (source == null || source.isEmpty() || target == null || target.isEmpty()) {
            return;
        }
        if (!VersionHelper.isOrAbove1_21_2) {
            return;
        }
        Item src = ItemStackUtils.wrap(source);
        var json = src.getComponentAsJson(DataComponentKeys.CONSUMABLE);
        if (json != null) {
            Item dst = ItemStackUtils.wrap(target);
            dst.setJsonComponent(DataComponentKeys.CONSUMABLE, json);
            syncBack(target, dst);
        }
    }

    public static void setMaxStackSize(ItemStack stack, int size) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        wrapped.setJavaComponent(DataComponentKeys.MAX_STACK_SIZE, size);
        syncBack(stack, wrapped);
    }

    public static boolean isDamageableTool(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        if (wrapped.maxDamage() <= 0 || wrapped.hasComponent(DataComponentKeys.UNBREAKABLE)) {
            return false;
        }
        return stack.getMaxStackSize() == 1 || wrapped.damage().orElse(0) > 0;
    }

    public static void damageToolWithoutActor(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item wrapped = ItemStackUtils.wrap(stack);
        int max = wrapped.maxDamage();
        if (max <= 0 || wrapped.hasComponent(DataComponentKeys.UNBREAKABLE)) {
            return;
        }
        int next = wrapped.damage().orElse(0) + 1;
        if (next >= max) {
            stack.subtract(1);
        } else {
            wrapped.damage(next);
            syncBack(stack, wrapped);
        }
    }

    private static String readSoundId(Object raw) {
        if (raw instanceof String s) {
            return s;
        }
        if (raw instanceof Map<?, ?> map && map.get("sound_id") instanceof String s) {
            return s;
        }
        return "minecraft:entity.generic.eat";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> copyMap(Object raw) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (raw instanceof Map<?, ?> existing) {
            for (Map.Entry<?, ?> entry : existing.entrySet()) {
                if (entry.getKey() != null) {
                    map.put(entry.getKey().toString(), entry.getValue());
                }
            }
        }
        return map;
    }

    private static List<Float> readFloats(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<Float> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Number n) {
                result.add(n.floatValue());
            }
        }
        return List.copyOf(result);
    }

    private static List<Boolean> readBooleans(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<Boolean> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Boolean b) {
                result.add(b);
            }
        }
        return List.copyOf(result);
    }

    private static List<String> readStrings(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof String s) {
                result.add(s);
            }
        }
        return List.copyOf(result);
    }

    private static List<Integer> readInts(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Number n) {
                result.add(n.intValue());
            }
        }
        return List.copyOf(result);
    }
}
