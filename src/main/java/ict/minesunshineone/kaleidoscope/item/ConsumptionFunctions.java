package ict.minesunshineone.kaleidoscope.item;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.EventTrigger;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.context.SimpleContext;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.Cancellable;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.BiConsumer;

/** Same CE consume context as its player listener, with ENTITY fallback for non-player consumers. */
public final class ConsumptionFunctions {
    private static final ClassValue<MethodHandle> NESTED_HANDLER_CACHE = new ClassValue<>() {
        @Override
        protected MethodHandle computeValue(Class<?> type) {
            try {
                return MethodHandles.publicLookup()
                        .unreflect(type.getMethod("ictNestedFoodHandler"))
                        .asType(MethodType.methodType(Object.class, Object.class));
            } catch (NoSuchMethodException unrelated) {
                return null;
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot bind ictNestedFoodHandler in " + type.getName(), error);
            }
        }
    };

    private ConsumptionFunctions() {
    }

    public static boolean run(LivingEntity target, ItemStack food) {
        Item item = ItemStackUtils.wrap(food.clone());
        ItemDefinition definition = item.getDefinitionOrNull();
        if (definition == null) {
            return true;
        }
        boolean[] cancelled = {false};
        ContextHolder.Builder builder = ContextHolder.builder(
                DirectContextParameters.ITEM_IN_HAND, item,
                DirectContextParameters.EVENT, Cancellable.of(() -> cancelled[0], value -> cancelled[0] = value),
                DirectContextParameters.HAND, target.getActiveItemHand() == EquipmentSlot.OFF_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND
        );
        net.momirealms.craftengine.core.entity.player.Player player = target instanceof Player actor ? BukkitAdaptor.adapt(actor) : null;
        Context context;
        if (player != null) {
            context = PlayerOptionalContext.of(player, builder.withParameter(DirectContextParameters.PLAYER, player).build());
        } else {
            context = SimpleContext.of(builder.withParameter(DirectContextParameters.ENTITY, BukkitAdaptor.adapt(target)).build());
        }
        Function.execute(context, definition.eventFunctions(EventTrigger.CONSUME));
        return !cancelled[0];
    }

    @SuppressWarnings("unchecked")
    public static void nestedProfiles(LivingEntity target, ItemStack food) {
        for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
            if (!plugin.isEnabled() || !plugin.getName().startsWith("Kaleidoscope")) {
                continue;
            }
            MethodHandle handle = NESTED_HANDLER_CACHE.get(plugin.getClass());
            if (handle == null) {
                continue;
            }
            try {
                Object handler = handle.invokeExact((Object) plugin);
                if (handler instanceof BiConsumer<?, ?>) {
                    ((BiConsumer<LivingEntity, ItemStack>) handler).accept(target, food);
                }
            } catch (Throwable error) {
                if (error instanceof Error fatal) {
                    throw fatal;
                }
                if (error instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException("Cannot dispatch nested food to " + plugin.getName(), error);
            }
        }
    }
}
