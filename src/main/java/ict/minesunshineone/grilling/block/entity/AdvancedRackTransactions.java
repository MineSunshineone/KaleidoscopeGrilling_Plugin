package ict.minesunshineone.grilling.block.entity;

import ict.minesunshineone.grilling.item.AdvancedRackData.Contents;
import ict.minesunshineone.grilling.item.AdvancedRackMemory;
import ict.minesunshineone.grilling.item.AdvancedRackMemory.Binding;
import ict.minesunshineone.grilling.recipe.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.*;

public final class AdvancedRackTransactions {
    public record Borrowed(int slot,ItemStack item) { }
    private record Change(AdvancedRackController rack,Contents before,Contents after) { }
    private AdvancedRackTransactions(){ }
    private static List<ItemStack> inventory(Player player){return Arrays.stream(player.getInventory().getStorageContents()).map(item->item==null?ItemStack.empty():item.clone()).toList();}
    private static Contents draft(Contents before,List<ItemStack> items){var filters=new ArrayList<>(before.filters());for(int i=0;i<9;i++)if(filters.get(i).isEmpty()&&!items.get(i).isEmpty())filters.set(i,items.get(i).asOne());return new Contents(items,filters);}
    private static boolean fits(AdvancedRackController rack,int slot,ItemStack item,Contents before){return slot>=0&&slot<9&&rack.accepts(slot,item)&&AdvancedRackTransfers.room(before.items().get(slot),item)>=item.getAmount();}
    private static boolean commit(Player player,List<ItemStack> before,List<ItemStack> after,List<Change> changes) {
        for(var change:changes) {
            if(!change.rack.matches(change.before))return false;
            var modified=new HashMap<Integer,ItemStack>();for(int i=0;i<9;i++)if(!change.before.items().get(i).equals(change.after.items().get(i)))modified.put(i,change.after.items().get(i));
            if(!modified.isEmpty()&&!change.rack.preflight(modified))return false;
        }
        if(!Bukkit.isOwnedByCurrentRegion(player)||!AdvancedRackTransfers.same(inventory(player),before))return false;
        var applied=new ArrayList<Change>();
        try {
            for(var change:changes)if(!AdvancedRackTransfers.same(change.before.items(),change.after.items())){change.rack.applyDraft(change.before,change.after);applied.add(change);}
            if(!AdvancedRackTransfers.same(before,after))player.getInventory().setStorageContents(after.toArray(ItemStack[]::new));return true;
        } catch(RuntimeException error) {
            for(var change:applied.reversed())if(change.rack.matches(change.after))change.rack.applyDraft(change.after,change.before);
            if(Bukkit.isOwnedByCurrentRegion(player)) {
                var current=inventory(player);boolean ownPartial=true;for(int i=0;i<36;i++)if(!current.get(i).equals(before.get(i))&&!current.get(i).equals(after.get(i)))ownPartial=false;
                if(ownPartial)player.getInventory().setStorageContents(before.toArray(ItemStack[]::new));
            }
            throw error;
        }
    }
    public static boolean swap(Player player,AdvancedRackController rack,int compartment,AdvancedRackController previous,Binding binding) {
        if(!rack.accessible(player)||compartment<0||compartment>=9)return false;
        int selected=player.getInventory().getHeldItemSlot();if(!Objects.equals(binding,AdvancedRackMemory.get(player,selected)))return false;
        var before=inventory(player);var after=new ArrayList<>(before);var current=rack.contents();var next=new ArrayList<>(current.items());
        ItemStack requested=next.get(compartment),held=before.get(selected);if(requested.isEmpty())return false;
        var changes=new ArrayList<Change>();boolean sound=true;
        if(!held.isEmpty()&&held.isSimilar(requested)) {
            var merged=AdvancedRackTransfers.merge(held,requested);after.set(selected,merged.stored());next.set(compartment,merged.remainder());sound=merged.moved()>0;
        } else {
            AdvancedRackController returned=null;Contents returnBefore=null;int returnSlot=-1;
            if(!held.isEmpty()&&binding!=null&&previous!=null&&previous.accessible(player)&&binding.pointsTo(previous.location().getWorld().getUID(),previous.pos())&&(previous!=rack||binding.slot()!=compartment)) {
                var candidate=previous==rack?current:previous.contents();if(fits(previous,binding.slot(),held,candidate)){returned=previous;returnBefore=candidate;returnSlot=binding.slot();}
            }
            if(!held.isEmpty()&&returned==null)for(int slot=0;slot<9;slot++)if(slot!=compartment&&!current.filters().get(slot).isEmpty()&&fits(rack,slot,held,current)){returned=rack;returnBefore=current;returnSlot=slot;break;}
            next.set(compartment,requested.asQuantity(0));
            if(!held.isEmpty()) {
                if(returned!=null) {
                    var returnNext=returned==rack?next:new ArrayList<>(returnBefore.items());var merged=AdvancedRackTransfers.merge(returnNext.get(returnSlot),held);returnNext.set(returnSlot,merged.stored());
                    if(returned!=rack)changes.add(new Change(returned,returnBefore,draft(returnBefore,returnNext)));
                } else {
                    var stored=AdvancedRackTransfers.stow(before,selected,held);if(stored==null)return false;after=new ArrayList<>(stored);
                }
            }
            after.set(selected,requested.clone());
        }
        changes.add(new Change(rack,current,draft(current,next)));if(!commit(player,before,after,changes))return false;
        AdvancedRackMemory.set(player,selected,new Binding(player.getWorld().getUID(),rack.pos().asLong(),compartment));
        if(sound)rack.playPickupSound();return true;
    }
    public static boolean deposit(Player player,AdvancedRackController rack) {
        if(!rack.accessible(player))return false;var before=inventory(player);var after=new ArrayList<>(before);var current=rack.contents();var next=new ArrayList<>(current.items());var nextFilters=new ArrayList<>(current.filters());var clear=new ArrayList<Integer>();
        for(int hotbar=0;hotbar<9;hotbar++) {
            var binding=AdvancedRackMemory.get(player,hotbar);var item=after.get(hotbar);
            if(item.isEmpty()||binding==null||!binding.pointsTo(player.getWorld().getUID(),rack.pos())||!rack.accepts(binding.slot(),item))continue;
            var merged=AdvancedRackTransfers.merge(next.get(binding.slot()),item);if(merged.moved()==0)continue;
            next.set(binding.slot(),merged.stored());if(nextFilters.get(binding.slot()).isEmpty())nextFilters.set(binding.slot(),item.asOne());after.set(hotbar,merged.remainder());clear.add(hotbar);
        }
        for(int playerSlot=0;playerSlot<36;playerSlot++) {
            var item=after.get(playerSlot);if(item.isEmpty()||playerSlot<9&&!clear.contains(playerSlot)&&AdvancedRackMemory.get(player,playerSlot)!=null)continue;
            for(int slot=0;slot<9;slot++)if(!nextFilters.get(slot).isEmpty()&&rack.accepts(slot,item)) {
                var merged=AdvancedRackTransfers.merge(next.get(slot),item);if(merged.moved()==0)continue;
                next.set(slot,merged.stored());after.set(playerSlot,merged.remainder());break;
            }
        }
        if(AdvancedRackTransfers.same(before,after)||!commit(player,before,after,List.of(new Change(rack,current,draft(current,next)))))return false;
        for(int hotbar:clear)AdvancedRackMemory.clear(player,hotbar);rack.playPlaceSound();return true;
    }
    public static Borrowed borrow(AdvancedRackController rack,java.util.function.Predicate<ItemStack> predicate,boolean simulate) {
        if(!rack.valid())return null;var before=rack.contents();
        for(int slot=0;slot<9;slot++) {
            var item=before.items().get(slot);if(item.isEmpty()||!predicate.test(item.clone()))continue;if(!rack.matches(before))return null;
            var result=new Borrowed(slot,item.asOne());if(simulate)return result;
            var next=new ArrayList<>(before.items());next.set(slot,item.asQuantity(item.getAmount()-1));rack.applyDraft(before,draft(before,next));
            rack.playPickupSound();return result;
        }
        return null;
    }
    public static boolean returnBorrowed(AdvancedRackController rack,int preferred,ItemStack returned,boolean simulate) {
        if(!rack.valid()||returned.isEmpty())return false;var before=rack.contents();
        for(int index=-1;index<9;index++) {
            int slot=index<0?preferred:index;if(slot<0||slot>=9||index>=0&&slot==preferred||!fits(rack,slot,returned,before))continue;
            var merged=AdvancedRackTransfers.merge(before.items().get(slot),returned);boolean accepted=rack.preflight(Map.of(slot,merged.stored()));if(!rack.matches(before))return false;if(!accepted)continue;
            if(!simulate){var next=new ArrayList<>(before.items());next.set(slot,merged.stored());rack.applyDraft(before,draft(before,next));rack.playPlaceSound();}return true;
        }
        return false;
    }
}
