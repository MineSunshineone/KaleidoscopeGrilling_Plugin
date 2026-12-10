package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.plugin.RetainingSectionParser;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.ResourceException;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStages;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.advancement.Advancement;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** Native criteria/XP/toasts; event-driven inventory checks with zero reflection. */
public final class GrillingAdvancements extends RetainingSectionParser implements Listener, AutoCloseable {
    private static final String NS = "kaleidoscope_grilling:";
    private static final NamespacedKey EATEN = new NamespacedKey("kaleidoscope_grilling", "advancement_foods");
    private static final List<LoadingStage> DEPENDENCIES = List.of(LoadingStages.ITEM);

    private final KaleidoscopeGrillingPlugin plugin;
    private final LoadingStage stage = new LoadingStage("grilling advancement conditions");
    private final Map<String, NamespacedKey> keys = new ConcurrentHashMap<>();
    private final Set<UUID> dirty = ConcurrentHashMap.newKeySet();
    private volatile GrillingAdvancementRules rules;
    private GrillingAdvancementRules pending;
    private boolean failed;
    private volatile boolean closed;

    public GrillingAdvancements(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public Key type() {
        return Key.of(NS + "advancements");
    }

    @Override
    public String[] sectionId() {
        return new String[]{type().asString()};
    }

    @Override
    public LoadingStage loadingStage() {
        return this.stage;
    }

    @Override
    public List<LoadingStage> dependencies() {
        return this.closed ? List.of() : DEPENDENCIES;
    }

    @Override
    public int count() {
        return this.pending == null ? 0 : 1;
    }

    @Override
    public void preProcess() {
        this.pending = null;
        this.failed = false;
        clearIdToPath();
    }

    @Override
    public void setErrorHandler(Consumer<ResourceException> handler) {
        super.setErrorHandler(error -> {
            this.failed = true;
            handler.accept(error);
        });
    }

    private static String own(String value) {
        if (!value.startsWith(NS)) {
            throw new IllegalArgumentException("Expected source Grilling identifier: " + value);
        }
        Key.of(value);
        return value;
    }

    @Override
    protected void parseSection(Pack pack, Path path, Key id, ConfigSection data) {
        if (!id.asString().equals(NS + "source") || this.pending != null) {
            throw new IllegalArgumentException("Expected one source advancement profile");
        }
        this.pending = parseRules(data);
    }

    static GrillingAdvancementRules parseRules(ConfigSection data) {
        List<GrillingAdvancementRules.Inventory> inventory = data.getNonEmptyList("inventory", value -> {
            ConfigSection rule = value.getAsSection();
            return new GrillingAdvancementRules.Inventory(
                    own(rule.getNonNullIdentifier("advancement").asString()),
                    Set.copyOf(rule.getNonEmptyList("items", item -> own(item.getAsIdentifier().asString()))),
                    rule.getBoolean("nether_only", false)
            );
        });
        Set<String> feast = Set.copyOf(data.getNonEmptyList("feast_foods", value -> own(value.getAsIdentifier().asString())));
        Set<String> base = Set.copyOf(data.getNonEmptyList("base_seasonings", value -> own(value.getAsIdentifier().asString())));
        Map<String, String> shaking = new LinkedHashMap<>();
        for (ConfigSection entry : data.getNonEmptyList("shaking_rewards", value -> value.getAsSection())) {
            if (shaking.put(own(entry.getNonNullIdentifier("item").asString()),
                    own(entry.getNonNullIdentifier("advancement").asString())) != null) {
                throw new IllegalArgumentException("Duplicate shaking ingredient selector");
            }
        }
        if (inventory.stream().map(GrillingAdvancementRules.Inventory::advancement).distinct().count() != inventory.size()) {
            throw new IllegalArgumentException("Duplicate inventory advancement");
        }
        return new GrillingAdvancementRules(inventory, feast, base, data.getInt("full_bottle_count", 8), shaking);
    }

    @Override
    public void postProcess() {
        if (!this.failed) {
            this.rules = this.pending;
            for (Player player : Bukkit.getOnlinePlayers()) {
                this.dirty.add(player.getUniqueId());
            }
        } else {
            this.plugin.getLogger().warning("Advancement condition reload failed; retaining previous selectors.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        this.dirty.add(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        this.dirty.add(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSlotChange(PlayerInventorySlotChangeEvent event) {
        ItemStack next = event.getNewItemStack();
        if (next != null && !next.isEmpty() && next.hasItemMeta()) {
            this.dirty.add(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        this.dirty.remove(event.getPlayer().getUniqueId());
    }

    private boolean active(LivingEntity actor) {
        return !this.closed && this.plugin.isEnabled() && !CraftEngine.instance().isReloading()
                && actor instanceof Player && Bukkit.isOwnedByCurrentRegion(actor);
    }

    private Advancement resolveAdvancement(String path) {
        String id = path.contains(":") ? own(path) : NS + path;
        NamespacedKey key = this.keys.computeIfAbsent(id, value -> Objects.requireNonNull(NamespacedKey.fromString(value)));
        return Bukkit.getAdvancement(key);
    }

    public boolean award(LivingEntity actor, String path) {
        if (!active(actor)) {
            return false;
        }
        Advancement advancement = resolveAdvancement(path);
        if (advancement == null) {
            return false;
        }
        return ((Player) actor).getAdvancementProgress(advancement).awardCriteria("event");
    }

    private static Set<String> held(Player player) {
        Set<String> result = new HashSet<>();
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && !item.isEmpty() && item.hasItemMeta()) {
                result.add(Items.id(item));
            }
        }
        return result;
    }

    public void tick(Player player) {
        GrillingAdvancementRules current = this.rules;
        if (current == null || !active(player) || !this.dirty.remove(player.getUniqueId())) {
            return;
        }
        boolean inNether = player.getWorld().getEnvironment() == World.Environment.NETHER;
        Set<String> held = null;
        for (GrillingAdvancementRules.Inventory rule : current.inventory()) {
            if (!active(player) || this.rules != current) {
                return;
            }
            if (rule.netherOnly() && !inNether) {
                continue;
            }
            Advancement advancement = resolveAdvancement(rule.advancement());
            if (advancement == null || player.getAdvancementProgress(advancement).isDone()) {
                continue;
            }
            if (held == null) {
                held = held(player);
                if (held.isEmpty()) {
                    return;
                }
            }
            if (rule.matches(held, inNether) && player.getAdvancementProgress(advancement).awardCriteria("event")) {
                if (!active(player) || this.rules != current) {
                    return;
                }
                held = held(player);
            }
        }
    }

    public void food(LivingEntity actor, ItemStack food) {
        GrillingAdvancementRules current = this.rules;
        if (current == null || !active(actor)) {
            return;
        }
        Player player = (Player) actor;
        String id = Items.id(food);
        if (!id.startsWith(NS)) {
            return;
        }
        PersistentDataContainer data = player.getPersistentDataContainer();
        String saved = data.getOrDefault(EATEN, PersistentDataType.STRING, "");
        Set<String> before = saved.isEmpty() ? Set.of() : new HashSet<>(Arrays.asList(saved.split(",")));
        GrillingAdvancementRules.Food result = current.food(id, HotFoodData.hot(food, player.getWorld()), before);
        for (String path : result.awards()) {
            if (!path.equals("fireworks_feast")) {
                award(player, path);
            }
        }
        if (!active(player) || this.rules != current) {
            return;
        }
        // Earlier native advancement callbacks may change the saved feast record.
        String latest = data.getOrDefault(EATEN, PersistentDataType.STRING, "");
        if (!saved.equals(latest)) {
            before = latest.isEmpty() ? Set.of() : new HashSet<>(Arrays.asList(latest.split(",")));
            result = current.food(id, false, before);
        }
        if (!before.equals(result.eaten())) {
            data.set(EATEN, PersistentDataType.STRING, String.join(",", result.eaten().stream().sorted().toList()));
        }
        if (result.awards().contains("fireworks_feast")) {
            award(player, "fireworks_feast");
        }
        if (id.equals(NS + "pending_seasoning")) {
            for (String path : current.shaken(SeasoningData.ingredients(food))) {
                award(player, path);
            }
        }
    }

    public void seasoningAdded(Player player, List<String> ingredients) {
        GrillingAdvancementRules current = this.rules;
        if (current == null || !active(player)) {
            return;
        }
        for (String path : current.added(ingredients)) {
            award(player, path);
        }
    }

    @Override
    public void close() {
        this.closed = true;
        this.rules = null;
        this.keys.clear();
        this.dirty.clear();
        HandlerList.unregisterAll(this);
        CraftEngine.instance().packManager().unregisterConfigSectionParser(this);
    }
}
