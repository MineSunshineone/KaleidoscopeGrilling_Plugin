package ict.minesunshineone.grilling.item;

import java.util.function.BiFunction;

/** Injected into the server loader as a single class; holds furnace transfer callback. */
public final class HotFoodStorageHooks {
    public static volatile BiFunction<String, Object[], Object> handler;

    private HotFoodStorageHooks() {
    }
}
