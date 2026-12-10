package ict.minesunshineone.grilling.item.compat;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;

/** Single-class server-loader bridge (0 inner classes) for skewer use clock and food-use hooks. */
public final class SkewerUseClock {
    public static final ConcurrentMap<UUID, Integer> offsets = new ConcurrentHashMap<>();
    public static final AtomicBoolean installed = new AtomicBoolean();
    public static volatile BiFunction<String, Object[], Object> handler;

    private SkewerUseClock() { }

    public static int elapsed(UUID actor, int original) {
        return Math.max(0, original - offsets.getOrDefault(actor, 0));
    }
}
