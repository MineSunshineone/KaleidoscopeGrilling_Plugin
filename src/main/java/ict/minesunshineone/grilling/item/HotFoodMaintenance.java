package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Expiry runs on entity regions; furnace heat is temporary until native inventory transfer commits. */
public final class HotFoodMaintenance implements Listener, AutoCloseable {
    private static final class Watch { final Entity entity; volatile ScheduledTask task;int ticks; Watch(Entity entity) { this.entity = entity; } }
    private record FurnaceScope(Object menu, Object slot, Object nativeStack, ItemStack before, ItemStack heated, Location location) { }
    private final KaleidoscopeGrillingPlugin plugin;
    private final Map<UUID, Watch> watching = new ConcurrentHashMap<>();
    private final ThreadLocal<Set<Object>> furnaceScopes = ThreadLocal.withInitial(() -> Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Class<?> furnaceMenu;
    private final Class<?> furnaceBlock;
    private final Field furnaceContainer;
    private final Method view, slot, getItem, setItem;
    private HotFoodStorageBridge bridge;
    private volatile HotFoodBadge badge;
    private final MachineHud machineHud;
    public MachineHud machineHud(){return machineHud;}
    public HotFoodBadgeClock itemClock(net.momirealms.craftengine.core.entity.player.Player player){return badge==null?null:badge.clock(player);}
    private volatile boolean closed;
    public HotFoodMaintenance(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
        machineHud=new MachineHud(plugin);
        try {
            furnaceMenu = Class.forName("net.minecraft.world.inventory.AbstractFurnaceMenu");
            furnaceBlock = Class.forName("net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity");
            furnaceContainer = furnaceMenu.getDeclaredField("container"); furnaceContainer.setAccessible(true);
            Class<?> menu = Class.forName("net.minecraft.world.inventory.AbstractContainerMenu"), slotType = Class.forName("net.minecraft.world.inventory.Slot");
            view = menu.getMethod("getBukkitView"); slot = menu.getMethod("getSlot", int.class);
            getItem = slotType.getMethod("getItem"); setItem = slotType.getMethod("set", Class.forName("net.minecraft.world.item.ItemStack"));
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Native furnace slot API changed", error); }
    }
    public void install() {
        bridge = new HotFoodStorageBridge();badge=new HotFoodBadge(plugin); Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player player : Bukkit.getOnlinePlayers()) player.getScheduler().run(plugin, task -> watch(player), null);
        for (World world : Bukkit.getWorlds()) for (Chunk chunk : world.getLoadedChunks()) {
            int x = chunk.getX(), z = chunk.getZ();
            Bukkit.getRegionScheduler().execute(plugin, world, x, z, () -> {
                if (!world.isChunkLoaded(x, z)) return;
                for (Entity entity : world.getChunkAt(x, z).getEntities()) if (entity instanceof org.bukkit.entity.Item && Bukkit.isOwnedByCurrentRegion(entity)) watch(entity);
            });
        }
    }
    private void watch(Entity entity) {
        if (closed || !plugin.isEnabled()) return;
        Watch previous = watching.get(entity.getUniqueId()); if (previous != null && previous.entity == entity) return;
        Watch value = new Watch(entity); previous = watching.put(entity.getUniqueId(), value);
        if (previous != null && previous.task != null) previous.task.cancel();
        value.task = entity.getScheduler().runAtFixedRate(plugin, task -> {
            if (closed || watching.get(entity.getUniqueId()) != value) { task.cancel(); return; }
            if (entity instanceof Player player) {plugin.knifeSources().publish(player,task);plugin.seasoningUse().tick(player);plugin.grillActions().tick(player);badge.tick(player);machineHud.tick(player);plugin.weddingCandy().tick(player);plugin.advancements().tick(player);if(value.ticks++%20==0){ clear(player.getInventory(), player.getWorld()); clear(player.getEnderChest(), player.getWorld()); }}
            else if (entity instanceof org.bukkit.entity.Item item) {
                ItemStack stack = item.getItemStack(); boolean changed=HotFoodData.clearExpired(stack,item.getWorld());changed|=OilBucketItems.repair(stack);changed|=plugin.grillActions().repair(stack);changed|=plugin.skewerEating().hydrate(stack);changed|=plugin.skewerVisuals().refresh(stack);if(changed)item.setItemStack(stack);
            }
        }, () -> {if(watching.remove(entity.getUniqueId(), value)&&entity instanceof Player player){plugin.seasoningUse().stop(player);plugin.grillActions().stop(player);badge.forget(player);}}, 1, entity instanceof Player?1:20);
        if (value.task == null || closed || watching.get(entity.getUniqueId()) != value) {
            watching.remove(entity.getUniqueId(), value); if (value.task != null) value.task.cancel();
        }
    }
    private void clear(Inventory inventory, World world) {
        for (int index = 0; index < inventory.getSize(); index++) {
            ItemStack stack = inventory.getItem(index);if(plugin.skewerEating().live(stack,inventory,index))continue;boolean changed=HotFoodData.clearExpired(stack,world);changed|=OilBucketItems.repair(stack);changed|=plugin.grillActions().repair(stack);changed|=plugin.skewerEating().hydrate(stack);changed|=plugin.skewerVisuals().refresh(stack);if(changed)inventory.setItem(index,stack);
        }
    }
    @EventHandler public void joined(PlayerJoinEvent event) { watch(event.getPlayer()); }
    @EventHandler public void reload(net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent event){OilBucketItems.reload();}
    private void restart(Player player) {
        badge.forget(player);
        machineHud.restart(player);
        player.getScheduler().run(plugin, task -> {
            if (Bukkit.getPlayer(player.getUniqueId()) != player) return;
            Watch previous = watching.remove(player.getUniqueId()); if (previous != null && previous.task != null) previous.task.cancel();
            watch(player);
        }, null);
    }
    @EventHandler public void respawned(PlayerPostRespawnEvent event) { restart(event.getPlayer()); }
    @EventHandler public void changedWorld(PlayerChangedWorldEvent event) { restart(event.getPlayer()); }
    @EventHandler public void added(EntityAddToWorldEvent event) { if (event.getEntity() instanceof org.bukkit.entity.Item) watch(event.getEntity()); }
    @EventHandler public void removed(EntityRemoveFromWorldEvent event) {
        if(event.getEntity() instanceof Player player){badge.forget(player);plugin.weddingCandy().departed(player);}
        Watch value = watching.get(event.getEntity().getUniqueId());
        if (value != null && value.entity == event.getEntity() && watching.remove(event.getEntity().getUniqueId(), value) && value.task != null) value.task.cancel();
    }
    @EventHandler public void quit(PlayerQuitEvent event) {
        plugin.seasoningUse().stop(event.getPlayer());
        plugin.grillActions().stop(event.getPlayer());
        badge.forget(event.getPlayer());
        plugin.weddingCandy().departed(event.getPlayer());
        machineHud.forget(event.getPlayer());
        Watch value = watching.get(event.getPlayer().getUniqueId());
        if (value != null && value.entity == event.getPlayer() && watching.remove(event.getPlayer().getUniqueId(), value) && value.task != null) value.task.cancel();
    }
    private boolean owned(Location location, Player player) { return location != null && location.getWorld() == player.getWorld() && Bukkit.isOwnedByCurrentRegion(location); }
    private boolean storage(Inventory inventory, Player player) {
        if (!owned(inventory.getLocation(), player)) return false;
        if (inventory instanceof DoubleChestInventory pair && (!owned(pair.getLeftSide().getLocation(), player) || !owned(pair.getRightSide().getLocation(), player))) return false;
        var holder = inventory.getHolder(false); return holder instanceof Chest || holder instanceof Barrel || holder instanceof DoubleChest;
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void merge(InventoryClickEvent event) {
        if (closed || event.getClick() != ClickType.SWAP_OFFHAND || !(event.getWhoClicked() instanceof Player player) || event.getClickedInventory() == null
                || player.getGameMode() == GameMode.SPECTATOR || !Bukkit.isOwnedByCurrentRegion(player)) return;
        var top = event.getView().getTopInventory();
        if (top.getType() != InventoryType.CRAFTING && !storage(top, player)) return;
        boolean personal = player.getInventory().equals(event.getClickedInventory());
        if (personal) {
            if (event.getSlot() < 0 || event.getSlot() >= 36) return;
        } else if (top.getType() == InventoryType.CRAFTING || !top.equals(event.getClickedInventory())) return;
        ItemStack target = event.getCurrentItem(), carried = event.getCursor();
        try {
            plugin.skewerVisuals().refresh(target);plugin.skewerVisuals().refresh(carried);
            var merged = HotFoodData.merge(target, carried, player.getWorld()); if (merged == null) return;
            event.setCancelled(true); if (merged.moved() == 0) return;
            event.setCurrentItem(merged.target()); player.setItemOnCursor(merged.carried());
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, .3f, 1);
            player.getScheduler().run(plugin, task -> player.updateInventory(), null);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            event.setCancelled(true); player.sendActionBar(net.kyori.adventure.text.Component.text("物品数据无法合并，已保留两组物品"));
        }
    }
    public Object handle(String action, Object[] values) {
        try {
            if (action.equals("end")) { if (values[0] instanceof FurnaceScope scope) end(scope); return null; }
            if (!action.equals("begin")) throw new IllegalArgumentException("Unknown furnace scope action");
            if (closed || !plugin.getConfig().getBoolean("hot-food.smelted-food", false)) return null;
            Object menu = values[0]; Player player = (Player) values[1];
            if (!furnaceMenu.isInstance(menu) || !Bukkit.isOwnedByCurrentRegion(player) || furnaceScopes.get().contains(menu)) return null;
            if (!furnaceBlock.isInstance(furnaceContainer.get(menu))) return null;
            InventoryView inventory = (InventoryView) view.invoke(menu); Location location = inventory.getTopInventory().getLocation();
            if (!owned(location, player)) return null;
            Object resultSlot = slot.invoke(menu, 2); ItemStack before = ItemStackUtils.asCraftMirror(getItem.invoke(resultSlot)).clone();
            if (!ict.minesunshineone.grilling.recipe.SkewerDataFood.edible(before)) return null;
            int seconds = plugin.getConfig().getInt("hot-food.smelted-seconds", 30);
            if (seconds < 1 || seconds > 86400) throw new IllegalArgumentException("Smelted-food duration must be 1..86400 seconds");
            ItemStack heated = before.clone(); HotFoodData.heat(heated, player.getWorld().getGameTime() + seconds * 20L);
            Object nativeStack = ItemStackUtils.wrap(heated).minecraftItem();
            FurnaceScope scope = new FurnaceScope(menu, resultSlot, nativeStack, before, heated.clone(), location);
            furnaceScopes.get().add(menu);
            try { setItem.invoke(resultSlot, nativeStack); return scope; }
            catch (ReflectiveOperationException failure) { end(scope); throw failure; }
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Furnace heat scope failed", error); return null;
        }
    }
    private void end(FurnaceScope scope) {
        Set<Object> running = furnaceScopes.get(); running.remove(scope.menu); if (running.isEmpty()) furnaceScopes.remove();
        if (Bukkit.isOwnedByCurrentRegion(scope.location)) restore(scope);
        else {
            var owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
            if (owner != null && owner.isEnabled()) Bukkit.getRegionScheduler().execute(owner, scope.location, () -> restore(scope));
        }
    }
    private void restore(FurnaceScope scope) {
        if (!scope.location.getWorld().isChunkLoaded(scope.location.getBlockX() >> 4, scope.location.getBlockZ() >> 4)) return;
        try {
            Object current = getItem.invoke(scope.slot); if (current != scope.nativeStack) return;
            ItemStack remaining = ItemStackUtils.asCraftMirror(current).clone();
            if (remaining.isEmpty() || !remaining.isSimilar(scope.heated)) return;
            remaining.setItemMeta(scope.before.getItemMeta()); setItem.invoke(scope.slot, ItemStackUtils.wrap(remaining).minecraftItem());
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Could not restore unextracted furnace output", error); }
    }
    @Override public void close() {
        closed = true;try{if (bridge != null) { bridge.close(); bridge = null; }}finally{try{if(badge!=null)badge.close();}finally{try{machineHud.close();}finally{for (Watch value : watching.values()) if (value.task != null) value.task.cancel(); watching.clear();}}}
    }
}
