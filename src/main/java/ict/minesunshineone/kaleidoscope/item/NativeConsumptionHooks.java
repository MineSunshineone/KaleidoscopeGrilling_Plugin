package ict.minesunshineone.kaleidoscope.item;

import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/** Injected into the server loader; retains only JDK/Bukkit types and caches Kitchen hook handles. */
public final class NativeConsumptionHooks {
    public static volatile BiFunction<LivingEntity, ItemStack, Boolean> gate;
    public static volatile BiConsumer<LivingEntity, ItemStack> dispatcher;

    private static final ClassValue<KitchenAccess> KITCHEN_CACHE = new ClassValue<>() {
        @Override
        protected KitchenAccess computeValue(Class<?> type) {
            return new KitchenAccess(
                    findMethod(type, "ictLunchBagHandler"),
                    findMethod(type, "ictNativeConsumptionBefore")
            );
        }
    };

    private NativeConsumptionHooks() {
    }

    private record KitchenAccess(MethodHandle lunchBag, MethodHandle before) {
    }

    private static MethodHandle findMethod(Class<?> type, String name) {
        try {
            return MethodHandles.publicLookup()
                    .unreflect(type.getMethod(name))
                    .asType(MethodType.methodType(Object.class, Object.class));
        } catch (NoSuchMethodException olderKitchen) {
            return null;
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot bind kitchen consumption hook " + name, error);
        }
    }

    public static boolean gateAllows(LivingEntity actor, ItemStack food) {
        BiFunction<LivingEntity, ItemStack, Boolean> active = gate;
        return active == null || !Boolean.FALSE.equals(active.apply(actor, food));
    }

    @SuppressWarnings("unchecked")
    public static ItemStack beforeKitchenConsume(LivingEntity actor, ItemStack food) {
        Plugin kitchen = Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin");
        if (kitchen == null || !kitchen.isEnabled()) {
            return null;
        }
        KitchenAccess access = KITCHEN_CACHE.get(kitchen.getClass());
        try {
            if (access.lunchBag != null) {
                Object lunchBag = access.lunchBag.invokeExact((Object) kitchen);
                if (lunchBag instanceof BiFunction<?, ?, ?> handler) {
                    ItemStack replacement = ((BiFunction<LivingEntity, ItemStack, ItemStack>) handler).apply(actor, food);
                    if (replacement != null) {
                        return replacement;
                    }
                }
            }
            if (access.before != null) {
                Object before = access.before.invokeExact((Object) kitchen);
                if (before instanceof BiConsumer<?, ?> consumer) {
                    ((BiConsumer<LivingEntity, ItemStack>) consumer).accept(actor, food);
                }
            }
        } catch (Throwable error) {
            if (error instanceof Error fatal) {
                throw fatal;
            }
            if (error instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Kitchen native consumption hook failed", error);
        }
        return null;
    }

    public static void dispatch(LivingEntity actor, ItemStack food) {
        BiConsumer<LivingEntity, ItemStack> active = dispatcher;
        if (active != null) {
            active.accept(actor, food);
        }
    }
}
