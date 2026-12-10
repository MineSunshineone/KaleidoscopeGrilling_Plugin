package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.util.*;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import java.util.*;

/** Stored liquid has no bottle; its full source stack survives saves, drops and addon removal. */
public final class CookeryVinegar implements Listener {
    public static final Key FULL=Key.of("kaleidoscope_tavern:vinegar"),CONTENTS=Key.of("kaleidoscope_grilling:vinegar_ingredient");
    public static final String BOTTLE="kaleidoscope_tavern:empty_bottle",DATA="kaleidoscope_grilling:vinegar_contents";
    private static final int MAX_BYTES=1_048_576;
    private final KaleidoscopeGrillingPlugin plugin;
    public CookeryVinegar(KaleidoscopeGrillingPlugin plugin){this.plugin=plugin;}
    public static Item ingredient(ItemStack full){
        if(!Items.id(full).equals(FULL.asString())||full.isEmpty())throw new IllegalArgumentException("Expected bottled vinegar");
        byte[] bytes=full.asQuantity(1).serializeAsBytes();if(bytes.length>MAX_BYTES)throw new IllegalArgumentException("Vinegar item exceeds storage limit");
        ItemStack stack=Items.create(CONTENTS.asString(),1);if(stack==null)throw new IllegalStateException("Vinegar ingredient definition is missing");
        Item item=ItemStackUtils.wrap(stack);var data=new CompoundTag();data.putInt("version",1);data.putByteArray("original",bytes);item.setSparrowTag(data,DATA);return item;
    }
    public static ItemStack bottle(Item item){
        if(!item.id().equals(CONTENTS))throw new IllegalArgumentException("Expected vinegar contents");
        var value=item.getSparrowTag(DATA);if(!(value instanceof CompoundTag data)||data.getInt("version",0)!=1)throw new IllegalArgumentException("Invalid vinegar contents version");
        byte[] bytes=data.getByteArray("original");if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES)throw new IllegalArgumentException("Invalid stored vinegar size");
        ItemStack full;try{full=ItemStack.deserializeBytes(bytes);}catch(RuntimeException invalid){throw new IllegalArgumentException("Malformed stored vinegar",invalid);}if(full.getAmount()!=1||!Items.id(full).equals(FULL.asString()))throw new IllegalArgumentException("Stored item is not one vinegar");return full;
    }
    public static Key canonical(Key input){return input.equals(CONTENTS)?FULL:input;}
    public static List<Key> normalize(List<Key> inputs){return inputs.contains(CONTENTS)?inputs.stream().map(id->id.equals(CONTENTS)?FULL:id).toList():inputs;}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void refill(PlayerInteractEvent event){
        if(event.getHand()!=EquipmentSlot.HAND||(event.getAction()!=Action.RIGHT_CLICK_AIR&&event.getAction()!=Action.RIGHT_CLICK_BLOCK)||!plugin.isEnabled()||CraftEngine.instance().isReloading()||!Bukkit.isOwnedByCurrentRegion(event.getPlayer()))return;
        var actor=event.getPlayer();var inventory=actor.getInventory();var main=inventory.getItemInMainHand().clone();var off=inventory.getItemInOffHand().clone();
        boolean first=Items.id(main).equals(CONTENTS.asString())&&Items.id(off).equals(BOTTLE),second=Items.id(off).equals(CONTENTS.asString())&&Items.id(main).equals(BOTTLE);if(!first&&!second)return;
        event.setCancelled(true);
        try{
            var output=bottle(ItemStackUtils.wrap(first?main:off));boolean creative=actor.getGameMode()==GameMode.CREATIVE;
            var nextMain=creative?main:main.asQuantity(main.getAmount()-1);var nextOff=creative?off:off.asQuantity(off.getAmount()-1);
            PreparedPlayerOutput.replaceHands(actor,main,off,nextMain,nextOff,List.of(output),plugin,()->plugin.isEnabled()&&!CraftEngine.instance().isReloading(),()->plugin.isEnabled()&&!CraftEngine.instance().isReloading());
        }catch(IllegalArgumentException invalid){actor.sendActionBar(net.kyori.adventure.text.Component.text("这份醋的数据无效，未消耗空瓶"));}
    }
}
