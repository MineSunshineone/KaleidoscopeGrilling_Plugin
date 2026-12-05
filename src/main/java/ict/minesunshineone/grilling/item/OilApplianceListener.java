package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.api.OilPressApi;
import ict.minesunshineone.grilling.block.entity.*;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockAttemptPlaceEvent;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;

public final class OilApplianceListener implements Listener {
    private final KaleidoscopeGrillingPlugin plugin;
    public OilApplianceListener(KaleidoscopeGrillingPlugin plugin) { this.plugin = plugin; }
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void place(CustomBlockAttemptPlaceEvent event) {
        String id = event.customBlock().id().asString();
        if (!id.equals(VatData.ID) && !id.equals("kaleidoscope_grilling:oil_press")) return;
        if (!Bukkit.isOwnedByCurrentRegion(event.player()) || !Bukkit.isOwnedByCurrentRegion(event.location())
                || !BukkitCraftEngine.instance().antiGriefProvider().test(event.player(), Flag.PLACE, event.location())) event.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void breaking(BlockBreakEvent event) {
        var location = event.getBlock().getLocation();
        boolean suppress = !event.isDropItems() || event.getPlayer().getGameMode() == GameMode.CREATIVE;
        var vat = OilPressApi.controller(location, VatController.class);
        var press = OilPressApi.controller(location, OilPressController.class);
        if (vat != null) { vat.suppressDrops(suppress); Bukkit.getRegionScheduler().run(plugin, location, task -> vat.suppressDrops(false)); }
        if (press != null) { press.suppressDrops(suppress); Bukkit.getRegionScheduler().run(plugin, location, task -> press.suppressDrops(false)); }
    }
}
