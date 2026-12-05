package ict.minesunshineone.kaleidoscope.effect;

import ict.minesunshineone.kaleidoscope.plugin.AddonPlugin;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;
import org.bukkit.persistence.PersistentDataType;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.*;

/** Kitchen effects referenced by addon food; one CE-registered provider shares state across JARs. */
public final class CookeryEffects extends LivingEffects {
    private static final String PREFIX = "kaleidoscopecookery:";
    private static final Set<String> IDS = Set.of(PREFIX + "flatulence", PREFIX + "vigor", PREFIX + "warmth", PREFIX + "sulfur",
            PREFIX + "preservation", PREFIX + "hinder", PREFIX + "projectile_dodge", PREFIX + "mustard", PREFIX + "tundra_strider");
    private final Set<UUID> teleporting = ConcurrentHashMap.newKeySet();
    record Position(UUID world, double x, double y, double z) { }
    private final Map<UUID, Position> mustard = new ConcurrentHashMap<>();
    private final PowderSnowWalk powder;
    private final PowderSnowPhysicsPatch snowPhysics;

    private CookeryEffects(AddonPlugin plugin) {
        super(plugin, new NamespacedKey("kaleidoscope_addons", "cookery_effects"));
        powder = new PowderSnowWalk(this, plugin);
        PowderSnowPhysicsPatch installed = null;
        try { installed = new PowderSnowPhysicsPatch(); }
        catch (RuntimeException | LinkageError error) { plugin.getLogger().severe("Cannot install Tundra Strider physics: " + error); }
        snowPhysics = installed;
    }
    public static CookeryEffects claim(AddonPlugin plugin) {
        if(CEEffectFunctions.registered(PREFIX+"vigor")&&!CEEffectFunctions.ownedBy(PREFIX+"vigor",plugin.getName()))return null;
        CookeryEffects effects = new CookeryEffects(plugin);
        try{effects.start();}catch(RuntimeException|Error failure){try{effects.close();}catch(RuntimeException|Error cleanup){failure.addSuppressed(cleanup);}throw failure;}
        return effects;
    }
    @Override protected int effectColor(String id){return switch(id){case PREFIX+"flatulence"->0xFFC6C6;case PREFIX+"tundra_strider"->0xA1F8FC;case PREFIX+"warmth"->0xFF5F0E;case PREFIX+"vigor"->0x84C322;case PREFIX+"sulfur"->0xE8B75E;case PREFIX+"mustard"->0x5A6D09;case PREFIX+"preservation"->0xAEC639;case PREFIX+"hinder"->0x9E7E5A;case PREFIX+"projectile_dodge"->0x8E27F7;default->-1;};}
    protected Set<String> supported() {
        if (snowPhysics != null) return IDS;
        Set<String> available = new HashSet<>(IDS);
        available.remove(PREFIX + "tundra_strider");
        return Set.copyOf(available);
    }
    protected void changed(LivingEntity player) {
        if (!has(player, PREFIX + "mustard")) mustard.remove(player.getUniqueId());
        if (!has(player, PREFIX + "tundra_strider")) {
            player.getPersistentDataContainer().remove(PowderSnowPhysicsPatch.WALK);
            attribute(player, Attribute.MOVEMENT_SPEED, "tundra_speed", 0, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
            if (player instanceof Player human) powder.clear(human);
        } else player.getPersistentDataContainer().set(PowderSnowPhysicsPatch.WALK, PersistentDataType.BYTE, (byte) 1);
    }
    protected void departed(LivingEntity player) { mustard.remove(player.getUniqueId()); if (player instanceof Player human) powder.quit(human); }
    boolean running() { return plugin.isEnabled(); }
    Collection<Position> mustardPositions() { return mustard.values(); }

    @Override
    protected void tick(LivingEntity player, int tick) {
        if (has(player, PREFIX + "mustard")) {
            Location position = player.getLocation();
            mustard.put(player.getUniqueId(), new Position(position.getWorld().getUID(), position.getX(), position.getY(), position.getZ()));
            if (tick % 10 == 0) nearby(position, 6, entity -> { if (entity instanceof Creeper creeper) attach(creeper); });
        }
        if (has(player, PREFIX + "tundra_strider")) {
            Location feet = player.getLocation();
            Material ground = feet.clone().subtract(0, 0.5000001, 0).getBlock().getType();
            boolean snow = Set.of(Material.SNOW, Material.SNOW_BLOCK, Material.POWDER_SNOW, Material.ICE, Material.PACKED_ICE, Material.FROSTED_ICE, Material.BLUE_ICE).contains(ground);
            if (player instanceof Player human) {
                attribute(player, Attribute.MOVEMENT_SPEED, "tundra_speed", snow ? 0.1 + Math.max(1 - ground.getSlipperiness(), 0) * 0.5 : 0, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
                if (!human.isSneaking() && human.getCurrentInput().isJump() && human.getLocation().getBlock().getType() == Material.POWDER_SNOW) {
                    Vector velocity = human.getVelocity();
                    human.setVelocity(velocity.setY(Math.max(0.1, velocity.getY())));
                }
                if (tick % 5 == 0) powder.update(human);
            }
        }
        if (player instanceof Player human && has(player, PREFIX + "vigor") && human.isSprinting()) human.setExhaustion(0);
        if (tick % 20 == 0 && has(player, PREFIX + "warmth") && player.getHealth() < player.getAttribute(Attribute.MAX_HEALTH).getValue()) warmth(player);
        if (tick % 5 == 0 && has(player, PREFIX + "sulfur")) {
            Location origin = player.getLocation();
            UUID uuid = player.getUniqueId();
            nearby(origin, 16, entity -> {
                if (!(entity instanceof Phantom phantom) || !has(uuid, PREFIX + "sulfur")) return;
                Location position = phantom.getLocation();
                if (Math.abs(position.getX() - origin.getX()) > 8 || Math.abs(position.getZ() - origin.getZ()) > 8) return;
                if (phantom.getTarget() != null && phantom.getTarget().getUniqueId().equals(uuid)) phantom.setTarget(null);
            });
        }
    }

    @Override public void close() { super.close(); if (snowPhysics != null) snowPhysics.close(); }

    @EventHandler(ignoreCancelled = true)
    public void spawn(CreatureSpawnEvent event) { if (event.getEntity() instanceof Creeper creeper) attach(creeper); }
    private void attach(Creeper creeper) {
        if (!Bukkit.getMobGoals().hasGoal(creeper, MustardAvoidGoal.KEY)) Bukkit.getMobGoals().addGoal(creeper, 3, new MustardAvoidGoal(creeper, this));
    }

    private void warmth(LivingEntity player) {
        Location origin = player.getLocation();
        World world = origin.getWorld();
        AtomicBoolean found = new AtomicBoolean();
        int minX = (origin.getBlockX() - 2) >> 4, maxX = (origin.getBlockX() + 2) >> 4;
        int minZ = (origin.getBlockZ() - 2) >> 4, maxZ = (origin.getBlockZ() + 2) >> 4;
        AtomicInteger remaining = new AtomicInteger((maxX - minX + 1) * (maxZ - minZ + 1));
        for (int cx = minX; cx <= maxX; cx++) for (int cz = minZ; cz <= maxZ; cz++) {
            int chunkX = cx, chunkZ = cz;
            Bukkit.getRegionScheduler().execute(plugin, world, cx, cz, () -> {
                boolean heat = false;
                if (world.isChunkLoaded(chunkX, chunkZ)) {
                    for (int x = Math.max(origin.getBlockX() - 2, chunkX * 16); x <= Math.min(origin.getBlockX() + 2, chunkX * 16 + 15); x++) {
                        for (int z = Math.max(origin.getBlockZ() - 2, chunkZ * 16); z <= Math.min(origin.getBlockZ() + 2, chunkZ * 16 + 15); z++) {
                            for (int y = origin.getBlockY() - 1; y <= origin.getBlockY() + 1; y++) {
                                if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
                                Block block = world.getBlockAt(x, y, z);
                                if (block.getBlockData() instanceof Lightable light && light.isLit()
                                        || Set.of(Material.FIRE, Material.SOUL_FIRE, Material.LAVA, Material.MAGMA_BLOCK).contains(block.getType())) heat = true;
                            }
                        }
                    }
                }
                if (heat && found.compareAndSet(false, true)) healNearOrigin(player, origin, 1);
                if (remaining.decrementAndGet() == 0 && !found.get() && world.getEnvironment() == World.Environment.NETHER
                        && ThreadLocalRandom.current().nextInt(4) == 0) healNearOrigin(player, origin, 0.5);
            });
        }
    }

    private void healNearOrigin(LivingEntity player, Location origin, double amount) {
        player.getScheduler().run(plugin, task -> {
            if (has(player, PREFIX + "warmth") && player.getWorld().equals(origin.getWorld()) && player.getLocation().distanceSquared(origin) <= 9) heal(player, amount);
        }, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void flatulence(PlayerToggleSneakEvent event) {
        Player player = event.getPlayer();
        if (!event.isSneaking() || !has(player, PREFIX + "flatulence")) return;
        player.setVelocity(player.getVelocity().add(new Vector(0, 0.75, 0)));
        player.getWorld().spawnParticle(Particle.CLOUD, player.getLocation().add(0, 0.25, 0), 10, 0.25, 0.25, 0.25, 0.1);
        player.playSound(player.getLocation(), plugin.namespace() + ":base_fart", 1, (float) (0.8 + ThreadLocalRandom.current().nextDouble() * 0.4));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void hinder(EntityDamageByEntityEvent event) {
        Entity attacker = event.getDamageSource().getCausingEntity();
        if (attacker != null && has(attacker.getUniqueId(), PREFIX + "hinder") && event.getEntity() instanceof LivingEntity target && event.getFinalDamage() > 0) {
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 1));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void preservation(EntityPotionEffectEvent event) {
        if (has(event.getEntity(), PREFIX + "preservation") && event.getCause() == EntityPotionEffectEvent.Cause.FOOD
                && event.getNewEffect() != null && event.getNewEffect().getType().getEffectCategory() == PotionEffectType.Category.HARMFUL) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dodge(ProjectileHitEvent event) {
        if (!(event.getHitEntity() instanceof LivingEntity player) || !has(player.getUniqueId(), PREFIX + "projectile_dodge")) return;
        event.setCancelled(true);
        UUID uuid = player.getUniqueId();
        if (!teleporting.add(uuid)) return;
        player.getScheduler().run(plugin, task -> {
            if (!has(player, PREFIX + "projectile_dodge")) { teleporting.remove(uuid); return; }
            spend(player, PREFIX + "projectile_dodge", 200);
            attempt(player, player.getLocation(), 16);
        }, () -> teleporting.remove(uuid));
    }

    private void attempt(LivingEntity player, Location origin, int remaining) {
        UUID uuid = player.getUniqueId();
        if (remaining == 0 || !player.isValid() || player.isDead()) { teleporting.remove(uuid); return; }
        World world = origin.getWorld();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int x = (int) Math.floor(origin.getX() + (random.nextDouble() - 0.5) * 3);
        int z = (int) Math.floor(origin.getZ() + (random.nextDouble() - 0.5) * 3);
        int startY = Math.clamp((int) Math.floor(origin.getY() + (random.nextDouble() - 0.5) * 3), world.getMinHeight() + 1, world.getMaxHeight() - 2);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) { attempt(player, origin, remaining - 1); return; }
        Bukkit.getRegionScheduler().execute(plugin, world, x >> 4, z >> 4, () -> {
            Location target = null;
            if (world.isChunkLoaded(x >> 4, z >> 4)) for (int y = startY; y > world.getMinHeight(); y--) {
                Block ground = world.getBlockAt(x, y - 1, z), feet = world.getBlockAt(x, y, z), head = world.getBlockAt(x, y + 1, z);
                if (ground.getType().isSolid() && feet.isPassable() && head.isPassable() && !feet.isLiquid() && !head.isLiquid()) {
                    target = new Location(world, x + 0.5, y, z + 0.5, origin.getYaw(), origin.getPitch());
                    break;
                }
            }
            Location destination = target;
            player.getScheduler().run(plugin, task -> {
                if (!player.getWorld().equals(world)) { teleporting.remove(uuid); return; }
                if (destination == null) { attempt(player, origin, remaining - 1); return; }
                player.leaveVehicle();
                player.teleportAsync(destination).thenAccept(success -> player.getScheduler().run(plugin, completed -> {
                    if (success) {
                        player.getWorld().playSound(player.getLocation(), "minecraft:entity.enderman.teleport", 1, 1);
                        teleporting.remove(uuid);
                    } else attempt(player, origin, remaining - 1);
                }, () -> teleporting.remove(uuid)));
            }, () -> teleporting.remove(uuid));
        });
    }
}
