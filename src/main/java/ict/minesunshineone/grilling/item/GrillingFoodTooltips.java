package ict.minesunshineone.grilling.item;

import com.google.gson.JsonArray;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.kaleidoscope.lib.effect.EffectProfiles.Effect;
import net.kaleidoscope.lib.effect.EffectTooltipText;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.core.item.ItemBuildContext;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.item.network.*;
import net.momirealms.craftengine.core.item.processor.NetworkItemProcessor;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.event.*;
import org.bukkit.potion.PotionEffectType;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Add source food effect hints to client copies; inventory contents stay unchanged. */
public final class GrillingFoodTooltips implements NetworkItemProcessor,Listener,AutoCloseable {
    private static final Key ID=Key.of("kaleidoscope_grilling:food_tooltips");
    private static final GsonComponentSerializer JSON=GsonComponentSerializer.gson();
    private final KaleidoscopeGrillingPlugin plugin;
    private final Map<List<Effect>,List<Component>> cache=new ConcurrentHashMap<>();
    private final AtomicBoolean reported=new AtomicBoolean();
    private volatile boolean closed;
    public GrillingFoodTooltips(KaleidoscopeGrillingPlugin plugin){
        this.plugin=plugin;plugin.getServer().getPluginManager().registerEvents(this,plugin);
        CraftEngine.instance().itemManager().registerGlobalNetworkItemProcessor(ID,150,this);
    }
    @EventHandler public void reload(CraftEngineReloadEvent event){cache.clear();reported.set(false);}
    @Override public boolean shouldSkip(ItemPacketSource source){return source.canSkipLore;}
    @Override public void apply(ItemBuildContext context){if(context instanceof NetworkItemBuildContext network)applyNetworkItem(network,null);}
    @Override public boolean applyNetworkItem(NetworkItemBuildContext context,NetworkItemData data){
        if(closed||!plugin.isEnabled()||CraftEngine.instance().isReloading()||shouldSkip(context.source()))return false;
        try{
            var item=context.item();var effects=GrillingListener.effects(item,plugin);if(effects.isEmpty())return false;
            var generated=cache.computeIfAbsent(effects,GrillingFoodTooltips::describe);
            var previous=item.loreJson().orElseGet(JsonArray::new);if(previous.size()>256)return false;
            var current=new ArrayList<Component>();for(var line:previous)current.add(JSON.deserializeFromTree(line));
            var lines=append(current,generated);if(lines.equals(current)||lines.size()>256||closed)return false;
            var json=new JsonArray();for(var line:lines)json.add(JSON.serializeToTree(line));
            if(data!=null)data.saveComponent(DataComponentKeys.LORE);context.setItem(item.copy().loreJson(json));return true;
        }catch(RuntimeException|LinkageError error){if(reported.compareAndSet(false,true))plugin.getLogger().log(java.util.logging.Level.WARNING,"Food tooltip projection failed; original item retained",error);return false;}
    }
    private static List<Component> describe(List<Effect> effects){
        var descriptions=new ArrayList<EffectTooltipText.Effect>();
        for(var effect:effects){
            var type=PotionEffectType.getByKey(NamespacedKey.fromString(effect.id()));var bonuses=new ArrayList<EffectTooltipText.Bonus>();
            if(type!=null)type.getEffectAttributes().forEach((attribute,modifier)->bonuses.add(new EffectTooltipText.Bonus(((net.kyori.adventure.translation.Translatable)attribute).translationKey(),type.getAttributeModifierAmount(attribute,effect.amplifier()),modifier.getOperation().ordinal())));
            descriptions.add(new EffectTooltipText.Effect(effect.id(),effect.ticks(),effect.amplifier(),type!=null&&type.getCategory().name().equals("HARMFUL"),List.copyOf(bonuses)));
        }
        return EffectTooltipText.effects(descriptions);
    }
    static List<Component> append(List<Component> current,List<Component> effects){
        if(effects.isEmpty()||current.size()>effects.size()&&current.get(current.size()-effects.size()-1).equals(Component.empty())&&current.subList(current.size()-effects.size(),current.size()).equals(effects))return current;
        var lines=new ArrayList<>(current);lines.add(Component.empty());lines.addAll(effects);return List.copyOf(lines);
    }
    @Override public void close(){closed=true;cache.clear();HandlerList.unregisterAll(this);CraftEngine.instance().itemManager().unregisterGlobalNetworkItemProcessor(ID);}
}
