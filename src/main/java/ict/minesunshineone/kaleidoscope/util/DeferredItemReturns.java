package ict.minesunshineone.kaleidoscope.util;

import ict.minesunshineone.kaleidoscope.plugin.AddonPlugin;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;

/** Consume callbacks run before native hand writeback; return containers on the next owner tick. */
public final class DeferredItemReturns implements Listener {
    private final AddonPlugin plugin;
    private final ItemReturnLedger ledger;
    private final long activation;
    private final Set<UUID> scheduled=ConcurrentHashMap.newKeySet();
    public DeferredItemReturns(AddonPlugin plugin,Path file){
        this.plugin=plugin;activation=plugin.activation();
        try{ledger=new ItemReturnLedger(file);}catch(IOException failure){throw new IllegalStateException("Cannot load pending food containers; original file retained",failure);}
        Bukkit.getPluginManager().registerEvents(this,plugin);for(var player:Bukkit.getOnlinePlayers())retry(player);
    }
    public void defer(Player player,ItemStack item){
        if(item==null||item.isEmpty())return;
        // Native food has already committed; persist the owed item before scheduling.
        try{ledger.remember(UUID.randomUUID(),player.getUniqueId(),item.serializeAsBytes());}
        catch(IOException failure){plugin.getLogger().log(Level.SEVERE,"Food container remains in memory but could not be saved for "+player.getUniqueId(),failure);}
        retry(player);
    }
    private boolean active(){return plugin.isEnabled()&&plugin.activation()==activation;}
    public void retry(Player player){
        UUID id=player.getUniqueId();if(!active()||ledger.first(id)==null||!scheduled.add(id))return;
        try{
            if(player.getScheduler().run(plugin,task->{boolean delivered=false;try{delivered=claim(player);}finally{scheduled.remove(id);if(delivered&&ledger.first(id)!=null)retry(player);}},()->scheduled.remove(id))==null)scheduled.remove(id);
        }catch(org.bukkit.plugin.IllegalPluginAccessException stopping){scheduled.remove(id);}
        catch(RuntimeException failure){scheduled.remove(id);throw failure;}
    }
    private boolean claim(Player player){
        if(!active()||!Bukkit.isOwnedByCurrentRegion(player))return false;var entries=ledger.entries(player.getUniqueId());if(entries.isEmpty())return false;
        try{
            var outputs=entries.stream().map(entry->{var stack=ItemStack.deserializeBytes(entry.item());if(stack.isEmpty())throw new IllegalArgumentException("Empty saved food container");return stack;}).toList();
            return PreparedPlayerOutput.claim(player,outputs,plugin,()->active()&&entries.stream().allMatch(ledger::contains),()->{
                try{return active()&&ledger.acknowledgeAll(entries);}catch(IOException failure){throw new IllegalStateException("Cannot acknowledge food containers; delivery rolled back",failure);}
            });
        }catch(RuntimeException failure){plugin.getLogger().log(Level.WARNING,"Food containers retained for "+player.getUniqueId(),failure);return false;}
    }
    @EventHandler public void join(PlayerJoinEvent event){retry(event.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void interact(PlayerInteractEvent event){retry(event.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void held(PlayerItemHeldEvent event){retry(event.getPlayer());}
}
