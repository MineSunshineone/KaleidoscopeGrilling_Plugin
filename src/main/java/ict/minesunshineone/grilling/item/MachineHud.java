package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.block.entity.GrillController;
import ict.minesunshineone.grilling.block.entity.OilPotController;
import ict.minesunshineone.grilling.block.entity.OilPressController;
import ict.minesunshineone.grilling.block.entity.VatController;
import ict.minesunshineone.grilling.compat.CookeryCompanionController;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Opt-in source HUD. Existing player maintenance owns its tick; no action-bar or scoreboard writes. */
public final class MachineHud implements AutoCloseable {
    private static final Key CAKE = Key.of("kaleidoscope_grilling:machine/oil_cake");

    private static final class View {
        final Player actor;
        final Object nativeActor;
        final UUID world;
        final BossBar first = BossBar.bossBar(Component.empty(), 0, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        final BossBar second = BossBar.bossBar(Component.empty(), 0, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        MachineHudText.Frame frame;
        boolean visible;

        View(Player actor) {
            this.actor = actor;
            this.nativeActor = CraftEntityProxy.INSTANCE.getEntity(actor);
            this.world = actor.getWorld().getUID();
        }
    }

    private record Cake(long generation, Component value) {
    }

    private final KaleidoscopeGrillingPlugin plugin;
    private final Map<UUID, View> views = new ConcurrentHashMap<>();
    private final AtomicBoolean reported = new AtomicBoolean();
    private volatile Cake cake = new Cake(Long.MIN_VALUE, Component.text("▪", NamedTextColor.WHITE));
    private volatile boolean closed;

    public MachineHud(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
    }

    public void enabled(Player player, boolean enabled) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            throw new IllegalStateException("Machine HUD must change on the player region");
        }
        if (!this.plugin.isEnabled() || Bukkit.getPlayer(player.getUniqueId()) != player) {
            return;
        }
        if (!enabled) {
            forget(player);
            return;
        }
        View old;
        synchronized (this.views) {
            if (this.closed) {
                return;
            }
            old = this.views.get(player.getUniqueId());
            if (old != null && old.actor == player) {
                return;
            }
            this.views.put(player.getUniqueId(), new View(player));
        }
        if (old != null) {
            hide(old);
        }
        tick(player);
    }

    public void restart(Player player) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        if (Bukkit.getPlayer(player.getUniqueId()) != player) {
            return;
        }
        View old = this.views.get(player.getUniqueId());
        if (old == null) {
            return;
        }
        synchronized (this.views) {
            if (this.closed || this.views.get(player.getUniqueId()) != old) {
                return;
            }
            this.views.put(player.getUniqueId(), new View(player));
        }
        hide(old);
    }

    public void forget(Player player) {
        View old = this.views.get(player.getUniqueId());
        if (old != null && old.actor == player && this.views.remove(player.getUniqueId(), old)) {
            hide(old);
        }
    }

    public void tick(Player player) {
        View view = this.views.get(player.getUniqueId());
        if (this.closed || !this.plugin.isEnabled() || view == null || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        if (Bukkit.getPlayer(player.getUniqueId()) != player) {
            forget(player);
            return;
        }
        if (view.actor != player || CraftEntityProxy.INSTANCE.getEntity(player) != view.nativeActor || !player.getWorld().getUID().equals(view.world)) {
            restart(player);
            return;
        }
        try {
            MachineHudText.Frame next = target(player);
            if (next == null) {
                if (view.visible) {
                    player.hideBossBar(view.first);
                    player.hideBossBar(view.second);
                    view.visible = false;
                }
                view.frame = null;
                return;
            }
            if (!next.equals(view.frame)) {
                view.first.name(next.first()).progress(next.progress()).color(next.color());
                view.second.name(next.second()).color(next.color());
                view.frame = next;
            }
            if (this.closed || this.views.get(player.getUniqueId()) != view) {
                return;
            }
            if (!view.visible) {
                player.showBossBar(view.first);
                player.showBossBar(view.second);
                view.visible = true;
            }
            if (this.closed || this.views.get(player.getUniqueId()) != view) {
                hide(view);
            }
        } catch (RuntimeException | LinkageError error) {
            forget(player);
            if (this.reported.compareAndSet(false, true)) {
                this.plugin.getLogger().log(java.util.logging.Level.WARNING, "Machine HUD stopped for this viewer; gameplay is unchanged", error);
            }
        }
    }

    private static final String COMPAT = "ict.minesunshineone.grilling.item.compat.MachineHudCompat";
    private static volatile java.lang.reflect.Method blockRangeMethod;
    private static volatile java.lang.reflect.Method entityRangeMethod;
    private static volatile java.lang.reflect.Method rootVehicleMethod;
    private static volatile java.lang.reflect.Method pickableMethod;

    private static double blockInteractionRange(Player player) {
        try {
            java.lang.reflect.Method m = blockRangeMethod;
            if (m == null) {
                m = Class.forName(COMPAT).getMethod("blockInteractionRange", Player.class);
                blockRangeMethod = m;
            }
            return (double) m.invoke(null, player);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot read blockInteractionRange", error);
        }
    }

    private static double entityInteractionRange(Player player) {
        try {
            java.lang.reflect.Method m = entityRangeMethod;
            if (m == null) {
                m = Class.forName(COMPAT).getMethod("entityInteractionRange", Player.class);
                entityRangeMethod = m;
            }
            return (double) m.invoke(null, player);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot read entityInteractionRange", error);
        }
    }

    private static Object rootVehicle(Player player) {
        try {
            java.lang.reflect.Method m = rootVehicleMethod;
            if (m == null) {
                m = Class.forName(COMPAT).getMethod("rootVehicle", Player.class);
                rootVehicleMethod = m;
            }
            return m.invoke(null, player);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot read rootVehicle", error);
        }
    }

    private static boolean pickable(Entity entity, Object vehicle) {
        try {
            java.lang.reflect.Method m = pickableMethod;
            if (m == null) {
                m = Class.forName(COMPAT).getMethod("isPickable", Entity.class, Object.class);
                pickableMethod = m;
            }
            return (boolean) m.invoke(null, entity, vehicle);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot check entity pickable state", error);
        }
    }

    private MachineHudText.Frame target(Player player) {
        double blocks = blockInteractionRange(player);
        double entities = entityInteractionRange(player);
        double range = Math.max(blocks, entities);
        if (!Double.isFinite(range) || range <= 0 || range > 64 || blocks <= 0) {
            return null;
        }
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection();
        Location end = eye.clone().add(direction.clone().multiply(range));
        World world = player.getWorld();
        int minX = (int) Math.floor(Math.min(eye.getX(), end.getX()) - 1) >> 4;
        int maxX = (int) Math.floor(Math.max(eye.getX(), end.getX()) + 1) >> 4;
        int minZ = (int) Math.floor(Math.min(eye.getZ(), end.getZ()) - 1) >> 4;
        int maxZ = (int) Math.floor(Math.max(eye.getZ(), end.getZ()) + 1) >> 4;
        if (!GrillingItemComponents.isRegionOwned(world, minX, minZ, maxX, maxZ)) {
            return null;
        }
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!world.isChunkLoaded(x, z)) {
                    return null;
                }
            }
        }
        RayTraceResult hit = world.rayTraceBlocks(eye, direction, blocks, FluidCollisionMode.NEVER, false);
        if (hit == null || hit.getHitBlock() == null) {
            return null;
        }
        Object vehicle = rootVehicle(player);
        RayTraceResult actor = entities > 0
                ? world.rayTraceEntities(eye, direction, entities, 0.1, entity -> entity != player && pickable(entity, vehicle))
                : null;
        if (actor != null && actor.getHitPosition().distanceSquared(eye.toVector()) < hit.getHitPosition().distanceSquared(eye.toVector())) {
            return null;
        }
        Block block = hit.getHitBlock();
        if (!Bukkit.isOwnedByCurrentRegion(block.getLocation())) {
            return null;
        }
        var storage = BukkitAdaptor.adapt(world).storageWorld();
        BlockEntity be = storage == null ? null : storage.getBlockEntityAtIfLoaded(new BlockPos(block.getX(), block.getY(), block.getZ()));
        if (be == null || !be.isValid()) {
            return null;
        }
        OilPressController press = be.controller.get(OilPressController.class, 0);
        if (press != null) {
            OilPressController.HudData data = press.hudData();
            if (data == null) {
                return null;
            }
            OilPressController.HudTarget container = press.hudContainer();
            return MachineHudText.press(data, container.result(), container.amount(), cake());
        }
        GrillController grill = be.controller.get(GrillController.class, 0);
        if (grill != null) {
            GrillController.HudData data = grill.hudData();
            return data == null ? null : MachineHudText.grill(data);
        }
        VatController vat = be.controller.get(VatController.class, 0);
        if (vat != null && vat.owned()) {
            return MachineHudText.vat(vat.fluid(), vat.amount());
        }
        if (Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin") != null) {
            CookeryCompanionController cooking = be.controller.get(CookeryCompanionController.class, 0);
            CookeryCompanionController.HudData state = cooking == null ? null : cooking.hudData();
            if (state != null) {
                return MachineHudText.cooking(state);
            }
        }
        OilPotController pot = be.controller.get(OilPotController.class, 0);
        OilPotController.HudData data = pot == null ? null : pot.hudData();
        return data == null ? null : MachineHudText.pot(data);
    }

    private Component cake() {
        long generation = this.plugin.contentGeneration();
        Cake cached = this.cake;
        if (cached.generation != generation) {
            var bitmap = CraftEngine.instance().fontManager().bitmapImageById(CAKE);
            cached = new Cake(
                    generation,
                    bitmap.<Component>map(image -> Component.text(new String(Character.toChars(image.codepointAt(0, 0))))
                                    .font(net.kyori.adventure.key.Key.key(image.font().asString()))
                                    .color(NamedTextColor.WHITE))
                            .orElse(Component.text("▪", NamedTextColor.WHITE))
            );
            this.cake = cached;
        }
        return cached.value;
    }

    private void hide(View view) {
        Runnable task = () -> {
            try {
                view.actor.hideBossBar(view.first);
                view.actor.hideBossBar(view.second);
                view.visible = false;
            } catch (RuntimeException | LinkageError error) {
                if (this.reported.compareAndSet(false, true)) {
                    this.plugin.getLogger().log(java.util.logging.Level.WARNING, "Cannot hide a retired machine HUD", error);
                }
            }
        };
        SafeScheduler.runEntityOrNow(Bukkit.getPluginManager().getPlugin("CraftEngine"), view.actor, task);
    }

    @Override
    public void close() {
        List<View> old;
        synchronized (this.views) {
            this.closed = true;
            old = List.copyOf(this.views.values());
            this.views.clear();
        }
        for (View view : old) {
            hide(view);
        }
    }
}
