package ict.minesunshineone.grilling.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kaleidoscope.lib.effect.EffectProfiles.Effect;
import net.kaleidoscope.lib.effect.EffectTooltipText;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.core.item.ItemBuildContext;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.item.network.ItemPacketSource;
import net.momirealms.craftengine.core.item.network.NetworkItemBuildContext;
import net.momirealms.craftengine.core.item.network.NetworkItemData;
import net.momirealms.craftengine.core.item.processor.NetworkItemProcessor;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.potion.PotionEffectType;

/** Add source food effect hints to client copies; inventory contents stay unchanged. */
public final class GrillingFoodTooltips implements NetworkItemProcessor, Listener, AutoCloseable {
    private static final Key ID = Key.of("kaleidoscope_grilling:food_tooltips");
    private static final GsonComponentSerializer JSON = GsonComponentSerializer.gson();
    private static final JsonElement EMPTY_LINE_JSON = JSON.serializeToTree(Component.empty());

    private record CachedLore(List<Component> components, List<JsonElement> jsonLines) { }

    private final KaleidoscopeGrillingPlugin plugin;
    private final Map<List<Effect>, CachedLore> cache = new ConcurrentHashMap<>();
    private final AtomicBoolean reported = new AtomicBoolean();
    private volatile boolean closed;

    public GrillingFoodTooltips(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        CraftEngine.instance().itemManager().registerGlobalNetworkItemProcessor(ID, 150, this);
    }

    @EventHandler
    public void reload(CraftEngineReloadEvent event) {
        this.cache.clear();
        this.reported.set(false);
    }

    @Override
    public boolean shouldSkip(ItemPacketSource source) {
        return source.canSkipLore;
    }

    @Override
    public void apply(ItemBuildContext context) {
        if (context instanceof NetworkItemBuildContext network) {
            applyNetworkItem(network, null);
        }
    }

    @Override
    public boolean applyNetworkItem(NetworkItemBuildContext context, NetworkItemData data) {
        if (this.closed || !this.plugin.isEnabled() || CraftEngine.instance().isReloading() || shouldSkip(context.source())) {
            return false;
        }
        try {
            var item = context.item();
            List<Effect> effects = GrillingListener.effects(item, this.plugin);
            if (effects.isEmpty()) {
                return false;
            }
            CachedLore generated = this.cache.computeIfAbsent(effects, GrillingFoodTooltips::describeCached);
            if (generated.jsonLines.isEmpty()) {
                return false;
            }
            JsonArray previous = item.loreJson().orElseGet(JsonArray::new);
            int effectSize = generated.jsonLines.size();
            if (previous.size() > 256 || previous.size() + 1 + effectSize > 256) {
                return false;
            }
            if (alreadyAppended(previous, generated)) {
                return false;
            }
            if (this.closed) {
                return false;
            }
            JsonArray json = new JsonArray(previous.size() + 1 + effectSize);
            for (JsonElement line : previous) {
                json.add(line);
            }
            json.add(EMPTY_LINE_JSON);
            for (JsonElement line : generated.jsonLines) {
                json.add(line);
            }
            if (data != null) {
                data.saveComponent(DataComponentKeys.LORE);
            }
            context.setItem(item.copy().loreJson(json));
            return true;
        } catch (RuntimeException | LinkageError error) {
            if (this.reported.compareAndSet(false, true)) {
                this.plugin.getLogger().log(java.util.logging.Level.WARNING, "Food tooltip projection failed; original item retained", error);
            }
            return false;
        }
    }

    private static boolean alreadyAppended(JsonArray previous, CachedLore generated) {
        int size = generated.jsonLines.size();
        if (previous.size() <= size) {
            return false;
        }
        int separatorIndex = previous.size() - size - 1;
        if (previous.get(separatorIndex).equals(EMPTY_LINE_JSON)) {
            boolean exactMatch = true;
            for (int i = 0; i < size; i++) {
                if (!previous.get(separatorIndex + 1 + i).equals(generated.jsonLines.get(i))) {
                    exactMatch = false;
                    break;
                }
            }
            if (exactMatch) {
                return true;
            }
        }
        if (!JSON.deserializeFromTree(previous.get(separatorIndex)).equals(Component.empty())) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (!JSON.deserializeFromTree(previous.get(separatorIndex + 1 + i)).equals(generated.components.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static CachedLore describeCached(List<Effect> effects) {
        List<Component> components = describe(effects);
        List<JsonElement> jsonLines = new ArrayList<>(components.size());
        for (Component line : components) {
            jsonLines.add(JSON.serializeToTree(line));
        }
        return new CachedLore(List.copyOf(components), List.copyOf(jsonLines));
    }

    private static List<Component> describe(List<Effect> effects) {
        List<EffectTooltipText.Effect> descriptions = new ArrayList<>();
        for (Effect effect : effects) {
            PotionEffectType type = PotionEffectType.getByKey(NamespacedKey.fromString(effect.id()));
            List<EffectTooltipText.Bonus> bonuses = new ArrayList<>();
            if (type != null) {
                type.getEffectAttributes().forEach((attribute, modifier) -> bonuses.add(new EffectTooltipText.Bonus(
                        ((net.kyori.adventure.translation.Translatable) attribute).translationKey(),
                        type.getAttributeModifierAmount(attribute, effect.amplifier()),
                        modifier.getOperation().ordinal())));
            }
            descriptions.add(new EffectTooltipText.Effect(
                    effect.id(),
                    effect.ticks(),
                    effect.amplifier(),
                    type != null && type.getCategory().name().equals("HARMFUL"),
                    List.copyOf(bonuses)));
        }
        return EffectTooltipText.effects(descriptions);
    }

    static List<Component> append(List<Component> current, List<Component> effects) {
        if (effects.isEmpty()
                || current.size() > effects.size()
                && current.get(current.size() - effects.size() - 1).equals(Component.empty())
                && current.subList(current.size() - effects.size(), current.size()).equals(effects)) {
            return current;
        }
        List<Component> lines = new ArrayList<>(current);
        lines.add(Component.empty());
        lines.addAll(effects);
        return List.copyOf(lines);
    }

    @Override
    public void close() {
        this.closed = true;
        this.cache.clear();
        HandlerList.unregisterAll(this);
        CraftEngine.instance().itemManager().unregisterGlobalNetworkItemProcessor(ID);
    }
}
