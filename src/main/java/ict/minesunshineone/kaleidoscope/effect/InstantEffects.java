package ict.minesunshineone.kaleidoscope.effect;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.craftbukkit.potion.CraftPotionEffectType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.potion.PotionEffectType;

/** Drink effects must invoke native instantaneous effects once, never add a repeating potion. */
final class InstantEffects {
    private InstantEffects() {
    }

    static void apply(LivingEntity target, PotionEffectType type, int amplifier) {
        net.minecraft.world.entity.LivingEntity entity = (net.minecraft.world.entity.LivingEntity) BukkitAdaptor.adapt(target).minecraftEntity();
        MobEffect effect = CraftPotionEffectType.bukkitToMinecraft(type);
        effect.applyInstantaneousEffect((ServerLevel) entity.level(), entity, entity, entity, amplifier, 1.0);
    }
}
