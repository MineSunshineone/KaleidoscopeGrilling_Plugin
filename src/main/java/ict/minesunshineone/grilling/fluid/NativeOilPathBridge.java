package ict.minesunshineone.grilling.fluid;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Immutable native-state membership; cache refreshes run only from their owning pathfinding context. */
public final class NativeOilPathBridge {
    public static volatile AtomicBoolean active = new AtomicBoolean();
    public static volatile AtomicBoolean failed = new AtomicBoolean();
    public static volatile Map<Object, Boolean> states = Map.of();
    public static MethodHandle entries;
    private static volatile Object enabledEpoch = new Object();
    private static volatile Object disabledEpoch = new Object();
    private static final Map<Object, Object[]> owners = new WeakHashMap<>();

    private NativeOilPathBridge() {
    }

    public static boolean allows(boolean original, Object state) {
        return original || (active.get() && states.containsKey(state));
    }

    public static void invalidate() {
        enabledEpoch = new Object();
        disabledEpoch = new Object();
    }

    public static void context(Object cache, Object actor) {
        if (cache == null) {
            return;
        }
        Object epoch = active.get() ? enabledEpoch : disabledEpoch;
        try {
            Entity entity = (Entity) actor;
            Level world = entity.level();
            int x = entity.getBlockX();
            int z = entity.getBlockZ();
            synchronized (owners) {
                Object[] previous = owners.get(cache);
                if (previous == null || previous[0] != epoch) {
                    Arrays.fill((Object[]) (Object) entries.invokeExact(cache), null);
                    previous = new Object[4];
                    owners.put(cache, previous);
                    previous[0] = epoch;
                }
                if (previous[1] == null || ((WeakReference<?>) previous[1]).get() != world) {
                    previous[1] = new WeakReference<>(world);
                }
                previous[2] = x >> 4;
                previous[3] = z >> 4;
            }
        } catch (Throwable error) {
            active.set(false);
            if (failed.compareAndSet(false, true)) {
                java.util.logging.Logger.getLogger("KaleidoscopeGrillingPlugin")
                        .log(java.util.logging.Level.SEVERE, "Native oil path cache stopped after a binding failure", error);
            }
        }
    }

    public static Map<Object, Object[]> drain() {
        synchronized (owners) {
            Map<Object, Object[]> result = new IdentityHashMap<>(owners);
            owners.clear();
            return result;
        }
    }
}
