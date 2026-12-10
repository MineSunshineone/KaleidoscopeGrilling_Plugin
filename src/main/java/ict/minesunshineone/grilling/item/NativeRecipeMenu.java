package ict.minesunshineone.grilling.item;

import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Re-send only projected slots through vanilla's synchronizer/state counter, without inventory writes. */
final class NativeRecipeMenu {
    private static final String COMPAT = "ict.minesunshineone.grilling.item.compat.NativeRecipeMenuCompat";
    private static volatile Method verifyMethod;
    private static volatile Method refreshPlayerMethod;
    private static volatile Method refreshMenuMethod;

    private NativeRecipeMenu() { }

    static void verify() {
        try {
            Method method = verifyMethod;
            if (method == null) {
                method = Class.forName(COMPAT).getMethod("verify");
                verifyMethod = method;
            }
            method.invoke(null);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Unsupported native recipe menu synchronizer", error);
        }
    }

    static boolean refresh(Player viewer, Predicate<ItemStack> animated, BooleanSupplier active) {
        try {
            Method method = refreshPlayerMethod;
            if (method == null) {
                method = Class.forName(COMPAT).getMethod("refreshPlayer", Player.class, Predicate.class, BooleanSupplier.class);
                refreshPlayerMethod = method;
            }
            return (boolean) method.invoke(null, viewer, animated, active);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot refresh animated recipe slots", error);
        }
    }

    static boolean refresh(Object rawMenu, Predicate<ItemStack> animated, BooleanSupplier current) {
        try {
            Method method = refreshMenuMethod;
            if (method == null) {
                method = Class.forName(COMPAT).getMethod("refreshMenu", Object.class, Predicate.class, BooleanSupplier.class);
                refreshMenuMethod = method;
            }
            return (boolean) method.invoke(null, rawMenu, animated, current);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot refresh animated recipe slots", error);
        }
    }
}
