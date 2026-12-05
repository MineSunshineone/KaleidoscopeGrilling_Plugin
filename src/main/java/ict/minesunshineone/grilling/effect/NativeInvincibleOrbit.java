package ict.minesunshineone.grilling.effect;

import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Original InvincibleHandler uses the player's per-instance counter and own random source. */
final class NativeInvincibleOrbit {
    private static final MethodHandle TICK, RANDOM, NEXT_DOUBLE;
    static {
        try {
            var lookup = MethodHandles.publicLookup();
            var entity = Class.forName("net.minecraft.world.entity.Entity");
            var random = Class.forName("net.minecraft.util.RandomSource");
            TICK = lookup.findGetter(entity, "tickCount", int.class)
                    .asType(MethodType.methodType(int.class, Object.class));
            RANDOM = lookup.findVirtual(entity, "getRandom", MethodType.methodType(random))
                    .asType(MethodType.methodType(Object.class, Object.class));
            NEXT_DOUBLE = lookup.findVirtual(random, "nextDouble", MethodType.methodType(double.class))
                    .asType(MethodType.methodType(double.class, Object.class));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind native invincible particle cadence", error);
        }
    }

    private NativeInvincibleOrbit() { }
    static void validate() { /* Resolve the bindings at plugin startup, not at the first bite. */ }

    static InvincibleFeedback.Offset sample(Player player) {
        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) return null;
        var entity = CraftEntityProxy.INSTANCE.getEntity(player);
        try {
            // Bukkit getTicksLived returns persisted totalEntityAge, unlike the source's tickCount.
            if ((int) TICK.invokeExact(entity) % 10 != 0) return null;
            Object random = RANDOM.invokeExact(entity);
            return InvincibleFeedback.orbit((double) NEXT_DOUBLE.invokeExact(random), (double) NEXT_DOUBLE.invokeExact(random));
        } catch (Throwable error) { throw new IllegalStateException("Cannot sample invincible orbit", error); }
    }
}
