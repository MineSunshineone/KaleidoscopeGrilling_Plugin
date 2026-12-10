package ict.minesunshineone.grilling.effect;

import org.bukkit.entity.LivingEntity;

import java.util.function.Function;

/** Injected into the server loader as a single class; holds dragon-health save callback. */
public final class DragonHealthSaveBridge {
    public static volatile Function<LivingEntity, Runnable> handler;

    private DragonHealthSaveBridge() {
    }
}
