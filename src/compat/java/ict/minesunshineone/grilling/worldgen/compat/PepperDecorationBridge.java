package ict.minesunshineone.grilling.worldgen.compat;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Consumer;

/** Single-class server-loader entry point (0 inner classes) for pepper feature decoration weaving. */
public final class PepperDecorationBridge {
    public static volatile Consumer<Object[]> handler;
    public static volatile int step = -1;
    private static final ThreadLocal<ArrayDeque<Boolean>> CAPTURE = new ThreadLocal<>();

    private PepperDecorationBridge() { }

    public static void begin() {
        ArrayDeque<Boolean> stack = CAPTURE.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            CAPTURE.set(stack);
        }
        stack.addLast(Boolean.FALSE);
    }

    public static void capture(Object save) {
        ArrayDeque<Boolean> stack = CAPTURE.get();
        if (stack != null && !stack.isEmpty()) {
            stack.removeLast();
            stack.addLast(save instanceof Runnable);
        }
    }

    public static void end() {
        ArrayDeque<Boolean> stack = CAPTURE.get();
        if (stack == null) {
            return;
        }
        stack.pollLast();
        if (stack.isEmpty()) {
            CAPTURE.remove();
        }
    }

    public static void decorate(Object level, Object origin, List<?> features, Object random, Object placer, long seed, int stage) {
        Consumer<Object[]> callback = handler;
        if (stage != step || callback == null) {
            return;
        }
        ArrayDeque<Boolean> stack = CAPTURE.get();
        boolean captured = stack != null && Boolean.TRUE.equals(stack.peekLast());
        callback.accept(new Object[]{level, origin, features, random, placer, seed, stage, captured});
    }
}
