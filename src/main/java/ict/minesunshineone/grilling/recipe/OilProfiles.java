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

public final class OilProfiles extends RetainingSectionParser {
    public record Profile(OilPotState.Type type, String bucket, int bucketPoints, int heatTicks, String heldModel) { }
    private final AddonPlugin plugin;
    private final LoadingStage stage = new LoadingStage("grilling oil profiles");
    private final Map<OilPotState.Type, Profile> pending = new LinkedHashMap<>();
    private volatile Map<OilPotState.Type, Profile> profiles = Map.of();
    private boolean failed;
    public OilProfiles(AddonPlugin plugin) { this.plugin = plugin; }
    @Override public Key type() { return Key.of("kaleidoscope_grilling:oils"); }
    @Override public String[] sectionId() { return new String[]{type().asString()}; }
    @Override public LoadingStage loadingStage() { return stage; }
    @Override public List<LoadingStage> dependencies() { return List.of(LoadingStages.ITEM); }
    @Override public int count() { return pending.size(); }
    @Override public void preProcess() { pending.clear(); clearIdToPath(); failed = false; }
    @Override public void setErrorHandler(Consumer<ResourceException> handler) { super.setErrorHandler(error -> { failed = true; handler.accept(error); }); }
    @Override protected void parseSection(Pack pack, Path path, Key id, ConfigSection data) {

        OilPotState.Type type = OilPotState.Type.of(data.getString("oil_type", ""));
        int points = data.getInt("bucket_points", 8), heat = data.getInt("heat_ticks", 1200);
        if (type == OilPotState.Type.FAT || points < 1 || points > 64 || heat < 1 || heat > 1_728_000 || pending.containsKey(type)) throw new IllegalArgumentException("Invalid or duplicate liquid oil profile");
        pending.put(type, new Profile(type, data.getNonNullIdentifier("bucket").asString(), points, heat,
                data.getNonNullIdentifier("held_model").asString()));
    }
    @Override public void postProcess() {
        if (pending.size() != 3 || pending.values().stream().map(Profile::bucket).distinct().count() != pending.size()) failed = true;
        if (!failed) profiles = Map.copyOf(pending);
        else plugin.getLogger().warning("CE oil reload failed; retaining previous profiles.");
    }
    public Profile bucket(String item) { return profiles.values().stream().filter(profile -> profile.bucket.equals(item)).findFirst().orElse(null); }
    public Profile get(OilPotState.Type type) { return profiles.get(type); }
    public Collection<Profile> all() { return profiles.values(); }
    public int heatTicks(OilPotState.Type type) { if (type == OilPotState.Type.FAT) return 1200; var value = profiles.get(type); if (value == null) throw new IllegalStateException("Oil profile not loaded: " + type); return value.heatTicks; }
}
