package ict.minesunshineone.grilling.recipe;

import org.bukkit.inventory.ItemStack;
import java.util.*;

/** Plans only: callers validate both inventories before committing on their shared owning region. */
public final class AdvancedRackTransfers {
    public record Merge(ItemStack stored,ItemStack remainder,int moved) { }
    private AdvancedRackTransfers(){ }
    public static int room(ItemStack stored,ItemStack incoming){return incoming.isEmpty()||!stored.isEmpty()&&!stored.isSimilar(incoming)?0:Math.max(0,incoming.getMaxStackSize()-(stored.isEmpty()?0:stored.getAmount()));}
    public static Merge merge(ItemStack stored,ItemStack incoming) {
        int move=Math.min(Math.max(0,incoming.getAmount()),room(stored,incoming));
        return new Merge(move==0?stored.clone():incoming.asQuantity((stored.isEmpty()?0:stored.getAmount())+move),incoming.asQuantity(incoming.getAmount()-move),move);
    }
    public static List<ItemStack> stow(List<ItemStack> inventory,int excluded,ItemStack stack) {
        if(inventory.size()!=36||excluded<0||excluded>=9)throw new IllegalArgumentException("Expected a player storage inventory and selected hotbar cell");
        var next=new ArrayList<>(inventory.stream().map(ItemStack::clone).toList());ItemStack remaining=stack.clone();
        for(int pass=0;pass<2&&!remaining.isEmpty();pass++)for(int slot=0;slot<36&&!remaining.isEmpty();slot++) {
            var stored=next.get(slot);if(slot==excluded||stored.isEmpty()!=(pass==1))continue;
            var merge=merge(stored,remaining);if(merge.moved>0){next.set(slot,merge.stored);remaining=merge.remainder;}
        }
        return remaining.isEmpty()?List.copyOf(next):null;
    }
    public static boolean same(List<ItemStack> first,List<ItemStack> second){if(first.size()!=second.size())return false;for(int i=0;i<first.size();i++)if(!first.get(i).equals(second.get(i)))return false;return true;}
}
