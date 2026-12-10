package ict.minesunshineone.grilling.effect;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import java.lang.reflect.Constructor;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.stream.Collectors;
import net.kaleidoscope.lib.effect.EffectCategory;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.effect.LivingEffects;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.EntityEffect;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

public final class GrillingEffects extends LivingEffects implements AutoCloseable {
    private static final String PREFIX = "kaleidoscope_grilling:";
    private static final String HEAVY_METAL = PREFIX + "heavy_metal";
    private static final String HEAVY_METAL_POISONING = PREFIX + "heavy_metal_poisoning";
    private static final String DRAGON_BLOOD = PREFIX + "dragon_blood";
    private static final String NUMB = PREFIX + "numb";
    private static final String INVINCIBLE = PREFIX + "invincible";
    private static final Set<String> IDS = Set.of(HEAVY_METAL, HEAVY_METAL_POISONING, DRAGON_BLOOD, NUMB, INVINCIBLE);
    private static final Key HEAVY_METAL_POISONING_KEY = Key.of(HEAVY_METAL_POISONING);
    private static final NamespacedKey DRAGON_BONUS = new NamespacedKey("kaleidoscope_grilling", "dragon_blood_health");
    private static final NamespacedKey HEALED = new NamespacedKey("kaleidoscope_grilling", "dragon_healed");
    private static final NamespacedKey HEALTH_ON_QUIT = new NamespacedKey("kaleidoscope_grilling", "dragon_quit_health");
    private static final NamespacedKey INVINCIBLE_FEEDBACK = new NamespacedKey("kaleidoscope_grilling", "invincible_feedback");
    private static final Attribute MAX_HEALTH = resolveMaxHealthAttribute();

    private final AutoCloseable healthSave;
    private final NumbProjection numb = new NumbProjection();
    private final AddonPlugin owner;
    private final AtomicBoolean healthFailure = new AtomicBoolean();
    private volatile boolean stopping;

    public GrillingEffects(AddonPlugin plugin) {
        super(plugin, "kaleidoscope_grilling");
        this.owner = plugin;
        NativeInvincibleOrbit.validate();
        this.healthSave = installHealthSave(this::prepareHealthSave);
    }

    private static AutoCloseable installHealthSave(Function<LivingEntity, Runnable> callback) {
        try {
            Class<?> compat = Class.forName("ict.minesunshineone.grilling.effect.compat.NativeDragonHealthSaveCompat");
            Constructor<?> ctor = compat.getConstructor(Function.class);
            return (AutoCloseable) ctor.newInstance(callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot install NativeDragonHealthSaveCompat", error);
        }
    }

    private static Attribute resolveMaxHealthAttribute() {
        Attribute attr = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("max_health"));
        if (attr == null) {
            attr = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("generic.max_health"));
        }
        return attr;
    }

    @Override
    protected Set<String> supported() {
        return IDS;
    }

    @Override
    public Set<String> fullySupportedIds() {
        return IDS.stream().filter(id -> !id.equals(NUMB)).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public EffectCategory effectCategory(String id) {
        return switch (id) {
            case HEAVY_METAL, DRAGON_BLOOD, INVINCIBLE -> EffectCategory.BENEFICIAL;
            case HEAVY_METAL_POISONING, NUMB -> EffectCategory.HARMFUL;
            default -> EffectCategory.NEUTRAL;
        };
    }

    @Override
    protected int effectColor(String id) {
        return switch (id) {
            case HEAVY_METAL -> 0x70757D;
            case HEAVY_METAL_POISONING -> 0x4F555D;
            case DRAGON_BLOOD -> 0x7D1738;
            case NUMB -> 0xD8A22A;
            case INVINCIBLE -> 0xFFD44A;
            default -> -1;
        };
    }

    @Override
    protected boolean curable(String id) {
        return !HEAVY_METAL_POISONING.equals(id);
    }

    /** Source MobEffect removal bypasses the list of item cures, unlike milk. */
    public void clearHeavyMetalPoisoning(LivingEntity actor) {
        if (Bukkit.isOwnedByCurrentRegion(actor)) {
            remove(actor, HEAVY_METAL_POISONING);
        }
    }

    public boolean cursedSkewerSupported() {
        return Registry.DAMAGE_TYPE.get(new NamespacedKey("kaleidoscope_grilling", "ordinary_skewer")) != null;
    }

    public void cursedSkewer(LivingEntity eater) {
        DamageType type = Registry.DAMAGE_TYPE.get(new NamespacedKey("kaleidoscope_grilling", "ordinary_skewer"));
        if (type == null) {
            throw new IllegalStateException("The Grilling server datapack is not loaded: ordinary_skewer damage type is missing");
        }
        boolean challenged = has(eater, INVINCIBLE);
        if (challenged) {
            remove(eater, INVINCIBLE);
        }
        World world = eater.getWorld();
        Location sound = eater.getLocation().toBlockLocation().add(0.5, 0.5, 0.5);
        Location position = eater.getLocation().add(0, 1, 0);
        if (challenged && ThreadLocalRandom.current().nextBoolean()) {
            world.playSound(sound, "minecraft:item.shield.block", SoundCategory.PLAYERS, 1, 0.8f);
            world.playSound(sound, "minecraft:block.amethyst_block.chime", SoundCategory.PLAYERS, 0.8f, 1.35f);
            world.spawnParticle(Particle.ELECTRIC_SPARK, position, 28, 0.55, 0.7, 0.55, 0.12);
            if (this.plugin instanceof ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin grilling) {
                grilling.advancements().award(eater, "strongest_shield");
            }
            return;
        }
        world.playSound(sound, "minecraft:entity.item.break", SoundCategory.PLAYERS, 1, 0.65f);
        world.playSound(sound, "minecraft:entity.lightning_bolt.impact", SoundCategory.PLAYERS, 0.7f, 0.55f);
        world.spawnParticle(Particle.DAMAGE_INDICATOR, position, 24, 0.45, 0.65, 0.45, 0.12);
        world.spawnParticle(Particle.LARGE_SMOKE, position.clone().subtract(0, 0.2, 0), 18, 0.4, 0.6, 0.4, 0.04);
        if (challenged && this.plugin instanceof ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin grilling) {
            grilling.advancements().award(eater, "strongest_spear");
        }
        eater.damage(Float.MAX_VALUE, DamageSource.builder(type).build());
    }

    public void goldenSkewer(LivingEntity eater) {
        eater.getWorld().playSound(eater.getLocation().toBlockLocation().add(0.5, 0.5, 0.5),
                "minecraft:block.beacon.power_select", SoundCategory.PLAYERS, 0.8f, 1.15f);
        for (int i = 0; i < 18; i++) {
            double angle = Math.PI * 2 * i / 18;
            eater.getWorld().spawnParticle(Particle.ELECTRIC_SPARK,
                    eater.getLocation().add(Math.cos(angle) * 0.65, 0.25 + i * 0.06, Math.sin(angle) * 0.65),
                    1, 0, 0.02, 0, 0.02);
        }
    }

    @Override
    protected void changed(LivingEntity player) {
        updateDragonHealth(player, false);
        if (player instanceof Player human) {
            this.numb.update(human, has(human, NUMB), false);
        }
    }

    @Override
    protected void departed(LivingEntity player) {
        if (player instanceof Player human) {
            this.numb.departed(human);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void numbChangedWorld(PlayerChangedWorldEvent event) {
        rebindNumb(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void numbRespawned(PlayerPostRespawnEvent event) {
        rebindNumb(event.getPlayer());
    }

    private void rebindNumb(Player actor) {
        actor.getScheduler().run(this.owner, task -> this.numb.update(actor, has(actor, NUMB), true), null);
    }

    private void updateDragonHealth(LivingEntity player, boolean sourceTick) {
        int amplifier = amplifier(player, DRAGON_BLOOD);
        if (sourceTick && amplifier < 0) {
            return;
        }
        AttributeInstance maximum = MAX_HEALTH == null ? null : player.getAttribute(MAX_HEALTH);
        if (maximum == null) {
            return;
        }
        double amount = amplifier < 0 ? 0 : (amplifier > 0 ? 10 : 6);
        PersistentDataContainer data = player.getPersistentDataContainer();
        double healed = data.getOrDefault(HEALED, PersistentDataType.DOUBLE, 0.0);
        if (this.stopping && amount == 0 && healed > 0 && !player.isDead()) {
            rememberHealth(player);
        }
        Double saved = data.get(HEALTH_ON_QUIT, PersistentDataType.DOUBLE);
        if (sourceTick) {
            AttributeModifier old = maximum.getModifier(DRAGON_BONUS);
            if (old == null
                    || old.getOperation() != AttributeModifier.Operation.ADD_NUMBER
                    || Double.compare(old.getAmount(), amount) != 0) {
                if (old != null) {
                    maximum.removeModifier(old);
                }
                maximum.addTransientModifier(new AttributeModifier(DRAGON_BONUS, amount, AttributeModifier.Operation.ADD_NUMBER));
            }
        } else {
            attribute(player, MAX_HEALTH, DRAGON_BONUS.getKey(), amount);
        }
        if (amount > 0) {
            if (!player.isDead() && player.getHealth() > 0 && amount > healed
                    && (saved == null || !Double.isFinite(saved) || saved <= 0)) {
                player.heal((float) (amount - healed), EntityRegainHealthEvent.RegainReason.CUSTOM);
            }
            if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid()) {
                return;
            }
            if (!this.stopping && Double.compare(amount, healed) != 0 && amplifier(player, DRAGON_BLOOD) == amplifier) {
                data.set(HEALED, PersistentDataType.DOUBLE, amount);
            }
        } else if (healed != 0.0 || data.has(HEALED)) {
            data.remove(HEALED);
        }
        if (!player.isDead() && player.getHealth() > maximum.getValue()) {
            player.setHealth(maximum.getValue());
        }
    }

    @Override
    protected void tick(LivingEntity player, int tick) {
        updateDragonHealth(player, true);
        if (!(player instanceof Player human) || !has(human, INVINCIBLE)) {
            return;
        }
        InvincibleFeedback.Offset offset = NativeInvincibleOrbit.sample(human);
        if (offset != null) {
            human.getWorld().spawnParticle(Particle.ELECTRIC_SPARK,
                    human.getLocation().add(offset.x(), offset.y(), offset.z()), 1, 0, 0, 0, 0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        if (event.getEntity() instanceof LivingEntity player
                && Bukkit.isOwnedByCurrentRegion(player)
                && has(player, INVINCIBLE)
                && !event.getDamageSource().getDamageType().equals(DamageType.GENERIC_KILL)) {
            event.setCancelled(true);
            long now = player.getWorld().getGameTime();
            PersistentDataContainer data = player.getPersistentDataContainer();
            long previous = data.getOrDefault(INVINCIBLE_FEEDBACK, PersistentDataType.LONG, 0L);
            if (!InvincibleFeedback.due(now, previous)) {
                return;
            }
            data.set(INVINCIBLE_FEEDBACK, PersistentDataType.LONG, now);
            Location point = player.getLocation().add(0, player.getHeight() * 0.55, 0);
            World world = player.getWorld();
            world.playSound(player.getLocation().toBlockLocation().add(0.5, 0.5, 0.5),
                    "minecraft:item.shield.block", SoundCategory.PLAYERS, 0.7f, 1.25f);
            world.spawnParticle(Particle.ELECTRIC_SPARK, point, 8, 0.35, 0.45, 0.35, 0.08);
            world.spawnParticle(Particle.END_ROD, point, 4, 0.25, 0.35, 0.25, 0.03);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void resurrect(EntityDeathEvent event) {
        LivingEntity player = event.getEntity();
        if (!has(player, HEAVY_METAL) || has(player, HEAVY_METAL_POISONING)) {
            return;
        }
        event.setCancelled(true);
        event.setReviveHealth(1);
        remove(player, HEAVY_METAL);
        // Bukkit rejects new effects at zero health; restore life before adding the source cooldown.
        player.setHealth(1);
        apply(player, HEAVY_METAL_POISONING, 12000, 0);
        player.playEffect(EntityEffect.TOTEM_RESURRECT);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void saveHealth(PlayerQuitEvent event) {
        rememberHealth(event.getPlayer());
    }

    private static void rememberHealth(LivingEntity entity) {
        if (!entity.isDead() && entity.getHealth() > 0 && entity.getPersistentDataContainer().has(HEALED)) {
            entity.getPersistentDataContainer().set(HEALTH_ON_QUIT, PersistentDataType.DOUBLE, entity.getHealth());
        }
    }

    public Runnable prepareHealthSave(LivingEntity entity) {
        if (this.stopping || !Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid() || entity.isDead() || entity.getHealth() <= 0) {
            return null;
        }
        try {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (data.getOrDefault(HEALED, PersistentDataType.DOUBLE, 0.0) <= 0 || data.has(HEALTH_ON_QUIT)) {
                return null;
            }
            double health = entity.getHealth();
            data.set(HEALTH_ON_QUIT, PersistentDataType.DOUBLE, health);
            return () -> {
                try {
                    if (Bukkit.isOwnedByCurrentRegion(entity)
                            && Objects.equals(data.get(HEALTH_ON_QUIT, PersistentDataType.DOUBLE), health)) {
                        data.remove(HEALTH_ON_QUIT);
                    }
                } catch (RuntimeException error) {
                    healthFailure(error);
                }
            };
        } catch (RuntimeException error) {
            healthFailure(error);
            return null;
        }
    }

    private void healthFailure(RuntimeException error) {
        if (this.healthFailure.compareAndSet(false, true)) {
            this.plugin.getLogger().log(Level.WARNING, "Dragon health snapshot failed; native entity saving continues", error);
        }
    }

    @Override
    protected void restored(LivingEntity entity) {
        if (has(entity, HEAVY_METAL_POISONING)
                && !EffectService.instance().allowApply(entity, HEAVY_METAL_POISONING_KEY, 1, 0)) {
            clearHeavyMetalPoisoning(entity);
        }
        Double saved = entity.getPersistentDataContainer().get(HEALTH_ON_QUIT, PersistentDataType.DOUBLE);
        entity.getPersistentDataContainer().remove(HEALTH_ON_QUIT);
        if (saved == null || !Double.isFinite(saved) || saved <= 0) {
            return;
        }
        AttributeInstance attribute = MAX_HEALTH == null ? null : entity.getAttribute(MAX_HEALTH);
        if (attribute == null) {
            return;
        }
        AttributeModifier bonus = attribute.getModifier(DRAGON_BONUS);
        if (bonus == null) {
            return;
        }
        double withBonus = attribute.getValue();
        attribute.removeModifier(bonus);
        double withoutBonus = attribute.getValue();
        attribute.addTransientModifier(bonus);
        if (Math.abs(entity.getHealth() - Math.min(saved, withoutBonus)) < 0.001) {
            entity.setHealth(Math.min(saved, withBonus));
        }
    }

    @Override
    public void close() {
        if (this.stopping) {
            return;
        }
        this.stopping = true;
        try {
            this.numb.close();
        } finally {
            try {
                super.close();
            } finally {
                try {
                    this.healthSave.close();
                } catch (Exception error) {
                    throw new IllegalStateException("Cannot close dragon health save hook", error);
                }
            }
        }
    }
}
