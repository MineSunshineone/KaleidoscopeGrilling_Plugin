package ict.minesunshineone.grilling.block.entity.compat;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.ObjLongConsumer;
import net.minecraft.core.BlockPos;

/** Single-class server-loader bridge (0 inner classes) for book support neighbor notifications. */
public final class BookSupportBridge {
    public static final AtomicBoolean installed = new AtomicBoolean();
    public static final AtomicBoolean failed = new AtomicBoolean();
    public static volatile Set<Object> worlds = Set.of();
    public static volatile ObjLongConsumer<Object>[] callbacks;

    private BookSupportBridge() { }

    public static void changed(Object level, Object side, Object pos) {
        ObjLongConsumer<Object>[] handlers = callbacks;
        if (handlers == null || !worlds.contains(level)) {
            return;
        }
        try {
            int direction = ((Enum<?>) side).ordinal();
            if (direction < 0 || direction >= handlers.length) {
                return;
            }
            handlers[direction].accept(level, ((BlockPos) pos).asLong());
        } catch (RuntimeException error) {
            callbacks = null;
            if (failed.compareAndSet(false, true)) {
                java.util.logging.Logger.getLogger("KaleidoscopeGrillingPlugin")
                        .log(java.util.logging.Level.SEVERE, "Book support physics stopped after a callback failure", error);
            }
        }
    }
}
