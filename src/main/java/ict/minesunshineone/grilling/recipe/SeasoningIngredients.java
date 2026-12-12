package ict.minesunshineone.grilling.recipe;

import net.kaleidoscope.lib.plugin.RetainingSectionParser;

import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.*;
import net.momirealms.craftengine.core.plugin.config.lifecycle.*;
import net.momirealms.craftengine.core.util.Key;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/** Source ingredient kinds and sampled default resource colors, loaded together by CE. */
public final class SeasoningIngredients extends RetainingSectionParser {
    public record Ingredient(String kind, boolean base, List<Integer> colors) { public Ingredient { colors = List.copyOf(colors); } }
    private record Snapshot(Map<String, Ingredient> items, Set<String> base, long revision) { }
    private final AddonPlugin plugin;
    private final LoadingStage stage = new LoadingStage("grilling seasoning ingredients");
    private final Map<String, Ingredient> pending = new LinkedHashMap<>();
    private volatile Snapshot snapshot = new Snapshot(Map.of(), Set.of(), 0);
    private boolean failed;
    public SeasoningIngredients(AddonPlugin plugin) { this.plugin = plugin; }
    @Override public Key type() { return Key.of("kaleidoscope_grilling:seasoning_ingredients"); }
    @Override public String[] sectionId() { return new String[]{type().asString()}; }
    @Override public LoadingStage loadingStage() { return stage; }
    @Override public List<LoadingStage> dependencies() { return List.of(LoadingStages.ITEM); }
    @Override public int count() { return pending.size(); }
    @Override public void preProcess() { pending.clear(); clearIdToPath(); failed = false; }
    @Override public void setErrorHandler(Consumer<ResourceException> handler) { super.setErrorHandler(error -> { failed = true; handler.accept(error); }); }
    @Override protected void parseSection(Pack pack, Path path, Key id, ConfigSection data) {

        String kind = data.getString("kind", "none");
        if (!Set.of("none", "speed", "strength", "duration", "totem", "vitality", "numbness").contains(kind)) throw new IllegalArgumentException("Unknown seasoning kind: " + kind);
        List<Integer> colors = data.getList("colors", value -> value.getAsInt());
        if (colors.size() != 2 || colors.stream().anyMatch(color -> color < 0 || color > 0xffffff)) throw new IllegalArgumentException("Seasoning needs two RGB colors");
        pending.put(id.asString(), new Ingredient(kind, data.getBoolean("base", false), colors));
    }
    @Override public void postProcess() {
        Set<String> bases = new LinkedHashSet<>(); pending.forEach((id, ingredient) -> { if (ingredient.base) bases.add(id); });
        if (bases.isEmpty() || bases.size() > SeasoningRules.CAPACITY) failed = true;
        if (!failed) snapshot = new Snapshot(Map.copyOf(pending), Set.copyOf(bases), snapshot.revision + 1);
        else plugin.getLogger().warning("CE seasoning reload failed; retaining previous ingredient/base snapshot.");
    }
    public boolean accepts(String item) { return snapshot.items.containsKey(item); }
    public boolean hasBase(List<String> ingredients) { return SeasoningRules.hasBase(ingredients, snapshot.base); }
    public long count(List<String> ingredients, String kind) { var data = snapshot; return ingredients.stream().filter(id -> { var value = data.items.get(id); return value != null && value.kind.equals(kind); }).count(); }
    public Set<String> bases() { return snapshot.base; }
    public Map<String, Ingredient> all() { return snapshot.items; }
    public long revision() { return snapshot.revision; }
    public List<Integer> colors(String ingredient) { var value = snapshot.items.get(ingredient); return value == null ? List.of(0xb86b45, 0xe0a56a) : value.colors; }
}
