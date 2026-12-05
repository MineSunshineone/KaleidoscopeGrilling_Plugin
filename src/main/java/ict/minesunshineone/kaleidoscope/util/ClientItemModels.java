package ict.minesunshineone.kaleidoscope.util;

import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.item.network.*;
import net.momirealms.craftengine.core.item.processor.*;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import java.util.Optional;

/** Resolve CE's constant client-bound model without running unrelated/player-dependent processors. */
public final class ClientItemModels {
    private ClientItemModels(){ }
    public static Optional<String> resolve(Item source){
        var definition=source.getDefinitionOrNull();var context=new NetworkItemBuildContext(null,source.copy(),ContextHolder.empty(),ItemPacketSource.GENERIC);
        if(definition!=null)for(var processor:definition.clientBoundProcessors())if(processor instanceof OverwritableItemModelProcessor||processor instanceof ItemModelProcessor)processor.applyNetworkItem(context,null);
        return context.item().hasNonDefaultComponent(DataComponentKeys.ITEM_MODEL)?context.item().itemModel():Optional.empty();
    }
}
