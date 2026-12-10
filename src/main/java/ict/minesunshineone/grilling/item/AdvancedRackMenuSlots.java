package ict.minesunshineone.grilling.item;

import java.lang.reflect.Method;

/** Protect display-only slots at the native layer as well as the Bukkit event boundary. */
public final class AdvancedRackMenuSlots {
    private static volatile Method protectMethod;

    private AdvancedRackMenuSlots() { }

    public static void protect(Object menu) {
        try {
            Method method = protectMethod;
            if (method == null) {
                method = Class.forName("ict.minesunshineone.grilling.item.compat.AdvancedRackMenuSlotsCompat")
                        .getMethod("protect", Object.class);
                protectMethod = method;
            }
            method.invoke(null, menu);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot protect rack preview slots", error);
        }
    }
}
