package ict.minesunshineone.grilling.recipe;

import java.util.function.Function;

/** Injected into the server loader; holds only a JDK callback for CE recipe remainder dispatch. */
public final class SkewerBookRemainderBridge {
    public static volatile Function<Object, Object> handler;

    private SkewerBookRemainderBridge() {
    }
}
