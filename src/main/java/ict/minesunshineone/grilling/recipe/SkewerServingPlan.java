package ict.minesunshineone.grilling.recipe;

import org.bukkit.inventory.ItemStack;
import java.util.*;

/** The 36 storage cells plus offhand; no live inventory or drop callbacks run while planning. */
public record SkewerServingPlan(List<ItemStack> items,ItemStack dropped) {
    public static SkewerServingPlan split(List<ItemStack> before,int selected,boolean offhand,ItemStack serving){
        if(before.size()!=37||selected<0||selected>8)throw new IllegalArgumentException("Expected player storage and offhand");
        int hand=offhand?36:selected;var original=before.get(hand);if(original.isEmpty()||serving==null||serving.isEmpty())throw new IllegalArgumentException("Empty serving");
        var after=new ArrayList<>(before.stream().map(ItemStack::clone).toList());after.set(hand,serving.asQuantity(1));var rest=original.asQuantity(original.getAmount()-1);
        var order=new LinkedHashSet<Integer>();order.add(selected);order.add(36);for(int i=0;i<36;i++)order.add(i);
        for(int slot:order){if(slot==hand||after.get(slot).isEmpty()||rest.isEmpty())continue;var merged=AdvancedRackTransfers.merge(after.get(slot),rest);after.set(slot,merged.stored());rest=merged.remainder();}
        for(int slot=0;slot<36&&!rest.isEmpty();slot++){if(slot==hand||!after.get(slot).isEmpty())continue;var merged=AdvancedRackTransfers.merge(after.get(slot),rest);after.set(slot,merged.stored());rest=merged.remainder();}
        return new SkewerServingPlan(List.copyOf(after),rest);
    }
}
