package ict.minesunshineone.grilling.item.compat;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Single-class server-loader bridge (0 inner classes) for advanced rack click feedback & validity. */
public final class AdvancedRackFeedbackBridge {
    public static final ConcurrentMap<Object, Supplier<Runnable>> menus = new ConcurrentHashMap<>();
    public static final ConcurrentMap<Object, BooleanSupplier> guards = new ConcurrentHashMap<>();

    private AdvancedRackFeedbackBridge() { }

    public static Runnable begin(Object menu) {
        Supplier<Runnable> callback = menus.get(menu);
        if (callback == null) {
            return null;
        }
        try {
            return callback.get();
        } catch (RuntimeException error) {
            return null;
        }
    }

    public static void finish(Runnable callback, Throwable failure) {
        if (callback != null && failure == null) {
            try {
                callback.run();
            } catch (RuntimeException error) {
                // Sound failure must not break a committed inventory operation.
            }
        }
    }

    public static boolean valid(Object menu, boolean original) {
        if (!original) {
            return false;
        }
        BooleanSupplier guard = guards.get(menu);
        if (guard == null) {
            return true;
        }
        try {
            return guard.getAsBoolean();
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
