package ict.minesunshineone.grilling.item.compat;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;

/** Single-class server-loader bridge (0 inner classes) for skewer use clock and food-use hooks. */
public final class SkewerUseClock {
    public static final ConcurrentMap<UUID, Integer> offsets = new ConcurrentHashMap<>();
    public static final Set<UUID> activeUsers = ConcurrentHashMap.newKeySet();
    public static final AtomicBoolean installed = new AtomicBoolean();
    public static volatile boolean anyActive;
    public static volatile boolean hasVanillaProfiles;
    public static volatile BiFunction<String, Object[], Object> handler;

    private SkewerUseClock() { }

    public static void markActive(UUID id) {
        if (id != null && activeUsers.add(id)) {
            anyActive = true;
        }
    }

    public static void clearActive(UUID id) {
        if (id != null && activeUsers.remove(id) && activeUsers.isEmpty()) {
            anyActive = false;
        }
    }

    public static boolean isActive(UUID id) {
        return anyActive && id != null && activeUsers.contains(id);
    }

    public static void clearAll() {
        activeUsers.clear();
        anyActive = false;
        hasVanillaProfiles = false;
        offsets.clear();
    }

    public static int elapsed(UUID actor, int original) {
        if (offsets.isEmpty()) {
            return original;
        }
        return Math.max(0, original - offsets.getOrDefault(actor, 0));
    }
}
