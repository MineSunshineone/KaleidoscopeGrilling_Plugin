package ict.minesunshineone.grilling.api;

import ict.minesunshineone.grilling.block.entity.AdvancedRackController;
import ict.minesunshineone.grilling.block.entity.AdvancedRackTransactions;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import java.util.*;
import java.util.function.Predicate;

/** Source automation contract. Call on the rack's Folia region; these methods never load chunks. */
public final class AdvancedRackApi {
    public record BorrowReceipt(UUID world,BlockPos pos,int slot) {
        public BorrowReceipt {Objects.requireNonNull(world);Objects.requireNonNull(pos);pos=new BlockPos(pos.x(),pos.y(),pos.z());}
    }
    public record BorrowResult(ItemStack stack,BorrowReceipt receipt){public boolean success(){return !stack.isEmpty()&&receipt!=null;}}
    public record ReturnResult(boolean success,ItemStack remainder) { }
    private AdvancedRackApi(){ }
    public static BorrowResult borrow(Location at,Predicate<ItemStack> predicate,boolean simulate) {
        Objects.requireNonNull(predicate);var position=at.clone();var rack=OilPressApi.controller(position,AdvancedRackController.class);
        var result=rack==null?null:AdvancedRackTransactions.borrow(rack,predicate,simulate);
        return result==null?new BorrowResult(ItemStack.empty(),null):new BorrowResult(result.item(),new BorrowReceipt(position.getWorld().getUID(),rack.pos(),result.slot()));
    }
    public static ReturnResult returnBorrowed(World world,BorrowReceipt receipt,ItemStack returned,boolean simulate) {
        Objects.requireNonNull(world);Objects.requireNonNull(returned);
        if(receipt==null||returned.isEmpty()||!world.getUID().equals(receipt.world))return new ReturnResult(false,returned.clone());
        var pos=receipt.pos;var rack=OilPressApi.controller(new Location(world,pos.x(),pos.y(),pos.z()),AdvancedRackController.class);
        boolean success=rack!=null&&AdvancedRackTransactions.returnBorrowed(rack,receipt.slot,returned.clone(),simulate);
        return new ReturnResult(success,success?ItemStack.empty():returned.clone());
    }
}
