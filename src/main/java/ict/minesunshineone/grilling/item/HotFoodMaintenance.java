package ict.minesunshineone.grilling.item;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.grilling.recipe.SkewerDataFood;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.logging.Level;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/** Expiry runs on entity regions; furnace heat is temporary until native inventory transfer commits. */
public final class HotFoodMaintenance implements Listener, AutoCloseable {
    private static final String STORAGE_COMPAT = "ict.minesunshineone.grilling.item.compat.HotFoodStorageBridgeCompat";

    private static final class Watch {
        final Entity entity;
        volatile ScheduledTask task;
        int ticks;

        Watch(Entity entity) {
            this.entity = entity;
        }
    }

    private record FurnaceScope(Object menu, Object nativeStack, ItemStack before, ItemStack heated, Location location) { }

    private final KaleidoscopeGrillingPlugin plugin;
    private final Map<UUID, Watch> watching = new ConcurrentHashMap<>();
    private final ThreadLocal<Set<Object>> furnaceScopes = ThreadLocal.withInitial(() -> Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Method furnaceLocationMethod;
    private final Method readResultMethod;
    private final Method replaceResultMethod;
    private final Method restoreResultMethod;
    private AutoCloseable bridge;
    private volatile HotFoodBadge badge;
    private final MachineHud machineHud;
    private volatile boolean closed;

    public MachineHud machineHud() {
        return this.machineHud;
    }

    public HotFoodBadgeClock itemClock(net.momirealms.craftengine.core.entity.player.Player player) {
        return this.badge == null ? null : this.badge.clock(player);
    }

    public HotFoodMaintenance(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
        this.machineHud = new MachineHud(plugin);
        try {
            Class<?> compat = Class.forName(STORAGE_COMPAT);
            this.furnaceLocationMethod = compat.getMethod("furnaceLocation", Object.class);
            this.readResultMethod = compat.getMethod("readFurnaceResult", Object.class);
            this.replaceResultMethod = compat.getMethod("replaceFurnaceResult", Object.class, ItemStack.class);
            this.restoreResultMethod = compat.getMethod("restoreFurnaceResult", Object.class, Object.class, ItemStack.class, ItemStack.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native furnace slot API changed", error);
        }
    }

    public void install() {
        try {
            Class<?> compat = Class.forName(STORAGE_COMPAT);
            Constructor<?> ctor = compat.getConstructor(BiFunction.class);
            BiFunction<String, Object[], Object> callback = (action, values) ->
                    this.plugin.isEnabled() && this.plugin.getConfig().getBoolean("hot-food.smelted-food", false)
                            ? handle(action, values)
                            : null;
            this.bridge = (AutoCloseable) ctor.newInstance(callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot install HotFoodStorageBridgeCompat", error);
        }
        this.badge = new HotFoodBadge(this.plugin);
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(this.plugin, task -> watch(player), null);
        }
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                int x = chunk.getX();
                int z = chunk.getZ();
                Bukkit.getRegionScheduler().execute(this.plugin, world, x, z, () -> {
                    if (!world.isChunkLoaded(x, z)) {
                        return;
                    }
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (entity instanceof Item item && Bukkit.isOwnedByCurrentRegion(item)) {
                            maintainDroppedItem(item);
                        }
                    }
                });
            }
        }
    }

    private void watch(Entity entity) {
        if (this.closed || !this.plugin.isEnabled()) {
            return;
        }
        Watch previous = this.watching.get(entity.getUniqueId());
        if (previous != null && previous.entity == entity) {
            return;
        }
        Watch value = new Watch(entity);
        previous = this.watching.put(entity.getUniqueId(), value);
        if (previous != null && previous.task != null) {
            previous.task.cancel();
        }
        value.task = entity.getScheduler().runAtFixedRate(this.plugin, task -> {
            if (this.closed || this.watching.get(entity.getUniqueId()) != value) {
                task.cancel();
                return;
            }
            if (entity instanceof Player player) {
                this.plugin.knifeSources().publish(player, task);
                this.plugin.seasoningUse().tick(player);
                this.plugin.grillActions().tick(player);
                this.badge.tick(player);
                this.machineHud.tick(player);
                this.plugin.weddingCandy().tick(player);
                this.plugin.advancements().tick(player);
                if (value.ticks++ % 20 == 0) {
                    clear(player.getInventory(), player.getWorld());
                    clear(player.getEnderChest(), player.getWorld());
                }
            } else if (entity instanceof Item item) {
                ItemStack stack = maintainItemStack(item);
                if (HotFoodData.expiry(stack) == null) {
                    if (this.watching.remove(entity.getUniqueId(), value)) {
                        task.cancel();
                    }
                }
            }
        }, () -> {
            if (this.watching.remove(entity.getUniqueId(), value) && entity instanceof Player player) {
                this.plugin.seasoningUse().stop(player);
                this.plugin.grillActions().stop(player);
                this.badge.forget(player);
            }
        }, 1, entity instanceof Player ? 1 : 20);
        if (value.task == null || this.closed || this.watching.get(entity.getUniqueId()) != value) {
            this.watching.remove(entity.getUniqueId(), value);
            if (value.task != null) {
                value.task.cancel();
            }
        }
    }

    private void clear(Inventory inventory, World world) {
        boolean checkVanilla = this.plugin.skewerEating().hasVanillaProfiles();
        for (int index = 0; index < inventory.getSize(); index++) {
            ItemStack stack = inventory.getItem(index);
            if (stack == null || stack.isEmpty() || (!checkVanilla && !stack.hasItemMeta())) {
                continue;
            }
            if (this.plugin.skewerEating().live(stack, inventory, index)) {
                continue;
            }
            boolean changed = HotFoodData.clearExpired(stack, world);
            changed |= OilBucketItems.repair(stack);
            changed |= this.plugin.grillActions().repair(stack);
            changed |= this.plugin.skewerEating().hydrate(stack);
            changed |= this.plugin.skewerVisuals().refresh(stack);
            if (changed) {
                inventory.setItem(index, stack);
            }
        }
    }

    @EventHandler
    public void joined(PlayerJoinEvent event) {
        watch(event.getPlayer());
    }

    @EventHandler
    public void reload(CraftEngineReloadEvent event) {
        OilBucketItems.reload();
    }

    private void restart(Player player) {
        this.badge.forget(player);
        this.machineHud.restart(player);
        player.getScheduler().run(this.plugin, task -> {
            if (Bukkit.getPlayer(player.getUniqueId()) != player) {
                return;
            }
            Watch previous = this.watching.remove(player.getUniqueId());
            if (previous != null && previous.task != null) {
                previous.task.cancel();
            }
            watch(player);
        }, null);
    }

    @EventHandler
    public void respawned(PlayerPostRespawnEvent event) {
        restart(event.getPlayer());
    }

    @EventHandler
    public void changedWorld(PlayerChangedWorldEvent event) {
        restart(event.getPlayer());
    }

    private ItemStack maintainItemStack(Item item) {
        ItemStack stack = item.getItemStack();
        if (stack.isEmpty() || (!stack.hasItemMeta() && !this.plugin.skewerEating().hasVanillaProfiles())) {
            return stack;
        }
        boolean changed = HotFoodData.clearExpired(stack, item.getWorld());
        changed |= OilBucketItems.repair(stack);
        changed |= this.plugin.grillActions().repair(stack);
        changed |= this.plugin.skewerEating().hydrate(stack);
        changed |= this.plugin.skewerVisuals().refresh(stack);
        if (changed) {
            item.setItemStack(stack);
        }
        return stack;
    }

    private void maintainDroppedItem(Item item) {
        if (this.closed || !this.plugin.isEnabled() || !item.isValid()) {
            return;
        }
        ItemStack stack = item.getItemStack();
        if (stack.isEmpty() || (!stack.hasItemMeta() && !this.plugin.skewerEating().hasVanillaProfiles())) {
            return;
        }
        stack = maintainItemStack(item);
        if (HotFoodData.expiry(stack) != null) {
            watch(item);
        }
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof Item item) {
            if (Bukkit.isOwnedByCurrentRegion(item)) {
                maintainDroppedItem(item);
            } else {
                SafeScheduler.runEntity(this.plugin, item, () -> maintainDroppedItem(item));
            }
        }
    }

    @EventHandler
    public void removed(EntityRemoveFromWorldEvent event) {
        if (event.getEntity() instanceof Player player) {
            this.badge.forget(player);
            this.plugin.weddingCandy().departed(player);
        }
        Watch value = this.watching.get(event.getEntity().getUniqueId());
        if (value != null && value.entity == event.getEntity()
                && this.watching.remove(event.getEntity().getUniqueId(), value)
                && value.task != null) {
            value.task.cancel();
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        this.plugin.seasoningUse().stop(event.getPlayer());
        this.plugin.grillActions().stop(event.getPlayer());
        this.badge.forget(event.getPlayer());
        this.plugin.weddingCandy().departed(event.getPlayer());
        this.machineHud.forget(event.getPlayer());
        Watch value = this.watching.get(event.getPlayer().getUniqueId());
        if (value != null && value.entity == event.getPlayer()
                && this.watching.remove(event.getPlayer().getUniqueId(), value)
                && value.task != null) {
            value.task.cancel();
        }
    }

    private boolean owned(Location location, Player player) {
        return location != null && location.getWorld() == player.getWorld() && Bukkit.isOwnedByCurrentRegion(location);
    }

    private boolean storage(Inventory inventory, Player player) {
        if (!owned(inventory.getLocation(), player)) {
            return false;
        }
        if (inventory instanceof DoubleChestInventory pair
                && (!owned(pair.getLeftSide().getLocation(), player) || !owned(pair.getRightSide().getLocation(), player))) {
            return false;
        }
        InventoryHolder holder = inventory.getHolder(false);
        return holder instanceof Chest || holder instanceof Barrel || holder instanceof DoubleChest;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void merge(InventoryClickEvent event) {
        if (this.closed || event.getClick() != ClickType.SWAP_OFFHAND
                || !(event.getWhoClicked() instanceof Player player)
                || event.getClickedInventory() == null
                || player.getGameMode() == GameMode.SPECTATOR
                || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (top.getType() != InventoryType.CRAFTING && !storage(top, player)) {
            return;
        }
        boolean personal = player.getInventory().equals(event.getClickedInventory());
        if (personal) {
            if (event.getSlot() < 0 || event.getSlot() >= 36) {
                return;
            }
        } else if (top.getType() == InventoryType.CRAFTING || !top.equals(event.getClickedInventory())) {
            return;
        }
        ItemStack target = event.getCurrentItem();
        ItemStack carried = event.getCursor();
        try {
            this.plugin.skewerVisuals().refresh(target);
            this.plugin.skewerVisuals().refresh(carried);
            HotFoodData.Merge merged = HotFoodData.merge(target, carried, player.getWorld());
            if (merged == null) {
                return;
            }
            event.setCancelled(true);
            if (merged.moved() == 0) {
                return;
            }
            event.setCurrentItem(merged.target());
            player.setItemOnCursor(merged.carried());
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.3f, 1.0f);
            player.getScheduler().run(this.plugin, task -> player.updateInventory(), null);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("物品数据无法合并，已保留两组物品"));
        }
    }

    public Object handle(String action, Object[] values) {
        try {
            if (action.equals("end")) {
                if (values[0] instanceof FurnaceScope scope) {
                    end(scope);
                }
                return null;
            }
            if (!action.equals("begin")) {
                throw new IllegalArgumentException("Unknown furnace scope action");
            }
            if (this.closed || !this.plugin.getConfig().getBoolean("hot-food.smelted-food", false)) {
                return null;
            }
            Object menu = values[0];
            Player player = (Player) values[1];
            if (!Bukkit.isOwnedByCurrentRegion(player) || this.furnaceScopes.get().contains(menu)) {
                return null;
            }
            Location location = (Location) this.furnaceLocationMethod.invoke(null, menu);
            if (!owned(location, player)) {
                return null;
            }
            ItemStack before = (ItemStack) this.readResultMethod.invoke(null, menu);
            if (!SkewerDataFood.edible(before)) {
                return null;
            }
            int seconds = this.plugin.getConfig().getInt("hot-food.smelted-seconds", 30);
            if (seconds < 1 || seconds > 86400) {
                throw new IllegalArgumentException("Smelted-food duration must be 1..86400 seconds");
            }
            ItemStack heated = before.clone();
            HotFoodData.heat(heated, player.getWorld().getGameTime() + seconds * 20L);
            Object nativeStack = this.replaceResultMethod.invoke(null, menu, heated);
            FurnaceScope scope = new FurnaceScope(menu, nativeStack, before, heated.clone(), location);
            this.furnaceScopes.get().add(menu);
            return scope;
        } catch (ReflectiveOperationException | RuntimeException error) {
            this.plugin.getLogger().log(Level.SEVERE, "Furnace heat scope failed", error);
            return null;
        }
    }

    private void end(FurnaceScope scope) {
        Set<Object> running = this.furnaceScopes.get();
        running.remove(scope.menu);
        if (running.isEmpty()) {
            this.furnaceScopes.remove();
        }
        if (Bukkit.isOwnedByCurrentRegion(scope.location)) {
            restore(scope);
        } else {
            Plugin owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
            if (owner != null && owner.isEnabled()) {
                Bukkit.getRegionScheduler().execute(owner, scope.location, () -> restore(scope));
            }
        }
    }

    private void restore(FurnaceScope scope) {
        if (!scope.location.getWorld().isChunkLoaded(scope.location.getBlockX() >> 4, scope.location.getBlockZ() >> 4)) {
            return;
        }
        try {
            this.restoreResultMethod.invoke(null, scope.menu, scope.nativeStack, scope.before, scope.heated);
        } catch (ReflectiveOperationException error) {
            this.plugin.getLogger().log(Level.SEVERE, "Failed to restore furnace result", error);
        }
    }

    @Override
    public void close() {
        this.closed = true;
        try {
            if (this.bridge != null) {
                AutoCloseable active = this.bridge;
                this.bridge = null;
                active.close();
            }
        } catch (Exception error) {
            throw new IllegalStateException("Cannot close HotFoodStorageBridgeCompat", error);
        } finally {
            try {
                if (this.badge != null) {
                    this.badge.close();
                }
            } finally {
                try {
                    this.machineHud.close();
                } finally {
                    for (Watch value : this.watching.values()) {
                        if (value.task != null) {
                            value.task.cancel();
                        }
                    }
                    this.watching.clear();
                }
            }
        }
    }
}
