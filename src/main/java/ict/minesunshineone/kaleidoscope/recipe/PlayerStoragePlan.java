package ict.minesunshineone.kaleidoscope.recipe;

import org.bukkit.inventory.ItemStack;
import java.util.*;

/** Native add order: selected/offhand/other merges, then empty main storage; no empty offhand or armor. */
public record PlayerStoragePlan(List<ItemStack> inventory,ItemStack excess) {
    public static PlayerStoragePlan add(List<ItemStack> before,int selected,ItemStack incoming){
        if(before.size()!=37||selected<0||selected>8||incoming==null||incoming.isEmpty())throw new IllegalArgumentException("Expected player storage, offhand and incoming item");
        var next=new ArrayList<>(before.stream().map(ItemStack::clone).toList());var rest=incoming.clone();var order=new LinkedHashSet<Integer>();order.add(selected);order.add(36);for(int slot=0;slot<36;slot++)order.add(slot);
        for(int slot:order){if(rest.isEmpty())break;if(!next.get(slot).isEmpty())rest=merge(next,slot,rest);}
        for(int slot=0;slot<36&&!rest.isEmpty();slot++)if(next.get(slot).isEmpty())rest=merge(next,slot,rest);
        return new PlayerStoragePlan(List.copyOf(next),rest);
    }
    private static ItemStack merge(List<ItemStack> next,int slot,ItemStack rest){
        var stored=next.get(slot);int room=!stored.isEmpty()&&!stored.isSimilar(rest)?0:Math.max(0,rest.getMaxStackSize()-(stored.isEmpty()?0:stored.getAmount()));int moved=Math.min(Math.max(0,rest.getAmount()),room);
        if(moved>0)next.set(slot,rest.asQuantity((stored.isEmpty()?0:stored.getAmount())+moved));return rest.asQuantity(rest.getAmount()-moved);
    }
}
