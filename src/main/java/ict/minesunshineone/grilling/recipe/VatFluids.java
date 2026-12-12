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

public final class VatFluids extends RetainingSectionParser {
    public record Container(String filled, String empty, String fluid, int amount, OilPotState.Type oil, String surface, boolean glowing, boolean lavaSound) { }
    private final AddonPlugin plugin;
    private final LoadingStage stage = new LoadingStage("grilling vat fluid containers");
    private final List<Container> pending = new ArrayList<>();
    private volatile List<Container> containers = List.of();
    private boolean failed;
    public VatFluids(AddonPlugin plugin) { this.plugin = plugin; }
    @Override public Key type() { return Key.of("kaleidoscope_grilling:vat_fluids"); }
    @Override public String[] sectionId() { return new String[]{type().asString()}; }
    @Override public LoadingStage loadingStage() { return stage; }
    @Override public List<LoadingStage> dependencies() { return List.of(LoadingStages.ITEM); }
    @Override public int count() { return pending.size(); }
    @Override public void preProcess() { pending.clear(); clearIdToPath(); failed = false; }
    @Override public void setErrorHandler(Consumer<ResourceException> handler) { super.setErrorHandler(error -> { failed = true; handler.accept(error); }); }
    @Override protected void parseSection(Pack pack, Path path, Key id, ConfigSection data) {

        int amount = data.getInt("amount", 1000);
        if (amount < 1 || amount > VatTank.CAPACITY) throw new IllegalArgumentException("Invalid vat container volume");
        pending.add(new Container(id.asString(), data.getNonNullIdentifier("empty").asString(), data.getNonNullIdentifier("fluid").asString(), amount,
                OilPotState.Type.of(data.getString("oil_type", "")), data.getNonNullIdentifier("surface").asString(), data.getBoolean("glowing", false), data.getBoolean("lava_sound", false)));
    }
    @Override public void postProcess() {
        for (Container value : pending) for (String id : List.of(value.filled, value.empty, value.surface))
            if (net.kaleidoscope.lib.item.Items.create(id, 1) == null) { failed = true; plugin.getLogger().warning("Unregistered vat container/surface: " + id); }
        if (!failed) containers = List.copyOf(pending); else plugin.getLogger().warning("CE vat reload failed; retaining previous fluid definitions.");
    }
    public Container filled(String id) { return containers.stream().filter(value -> value.filled.equals(id)).findFirst().orElse(null); }
    public Container empty(String id, String fluid, int amount) { return containers.stream().filter(value -> value.empty.equals(id) && value.fluid.equals(fluid) && value.amount <= amount).findFirst().orElse(null); }
    public Container fluid(String fluid) { return containers.stream().filter(value -> value.fluid.equals(fluid)).findFirst().orElse(null); }
    public List<Container> all() { return containers; }
}
