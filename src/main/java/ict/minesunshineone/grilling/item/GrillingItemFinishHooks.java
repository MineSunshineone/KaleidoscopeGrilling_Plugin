package ict.minesunshineone.grilling.item;

import org.bukkit.entity.LivingEntity;

import java.util.function.BiFunction;

/** Injected into the server loader as a single class; holds item-finish dispatch callback. */
public final class GrillingItemFinishHooks {
    public static volatile BiFunction<LivingEntity, Object, Object> handler;

    private GrillingItemFinishHooks() {
    }
}
