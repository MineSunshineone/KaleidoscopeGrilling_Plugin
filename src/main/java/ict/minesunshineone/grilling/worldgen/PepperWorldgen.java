package ict.minesunshineone.grilling.worldgen;

import ict.minesunshineone.grilling.crop.PepperNative;
import ict.minesunshineone.grilling.crop.PepperTreePlan;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.kaleidoscope.lib.plugin.RetainingSectionParser;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.util.BlockTags;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.Config;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.ResourceException;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStages;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelWriterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/** Native vegetation-stage placement; block I/O stays inside the supplied WorldGenLevel. */
public final class PepperWorldgen extends RetainingSectionParser implements Listener, AutoCloseable {
    public interface Compat {
        void bindNativeHandler(BiFunction<String, Object[], Boolean> handler);

        void unbindNativeHandler(BiFunction<String, Object[], Boolean> handler);

        AutoCloseable installDecoration(int stage, Consumer<Object[]> callback);

        int vegetalStage();

        Object createPlaced(Key id, int rarity, int depth, String heightmap, Key biomeTag);

        Object registeredPlaced(Key id);

        boolean containsFeature(Object stepData, Object placed);

        int featureCount(Object stepData);

        void seedFeature(Object level, Object placed, Object random, Object origin, long normal, int index, int step);

        void setGenerating(Object level, Supplier<String> label);

        boolean placeFeature(Object level, Object placer, Object placed, Object random, Object origin);

        boolean areaReady(Object level, int x, int z);

        boolean readable(Object level, Object pos, int x, int z);

        boolean writable(Object level, Object pos);

        boolean tracked(Object level, int x, int y, int z, Map<Long, Object[]> chunks);

        boolean isBlockEntity(Object state);
    }

    private record Profile(Key id, int rarity, int maxWaterDepth, String heightmap, Key biomeTag, Key log, Key leaves) { }

    private record Palette(Object log, Object[][] leaves) { }

    private record Resolved(Profile profile, Palette palette, Object placed, Object registered, Supplier<String> label) { }

    private static final Object DIRT = BlockTags.getOrCreate(Key.of(PepperTreePlan.SOIL_TAG));

    private final KaleidoscopeGrillingPlugin plugin;
    private final Consumer<Object[]> beforeDecoration;
    private final Compat compat;
    private final LoadingStage stage = new LoadingStage("grilling pepper worldgen");
    private final Map<Key, Profile> pending = new LinkedHashMap<>();
    private volatile Map<Key, Profile> profiles = Map.of();
    private volatile Map<Key, Resolved> snapshot = Map.of();
    private volatile Map<String, Resolved> nativeSnapshot = Map.of();
    private final BiFunction<String, Object[], Boolean> nativeHandler = this::nativePlace;
    private volatile boolean ready;
    private volatile boolean closed;
    private boolean failed;
    private AutoCloseable hook;

    public PepperWorldgen(KaleidoscopeGrillingPlugin plugin, Consumer<Object[]> beforeDecoration) {
        this.plugin = plugin;
        this.beforeDecoration = Objects.requireNonNull(beforeDecoration);
        this.compat = loadCompat();
    }

    private static Compat loadCompat() {
        try {
            Class<?> impl = Class.forName("ict.minesunshineone.grilling.worldgen.compat.PepperWorldgenCompatImpl");
            return (Compat) impl.getConstructor().newInstance();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot initialize PepperWorldgenCompatImpl", error);
        }
    }

    public void install() {
        this.compat.bindNativeHandler(this.nativeHandler);
        try {
            this.hook = this.compat.installDecoration(this.compat.vegetalStage(), this::decorate);
        } catch (RuntimeException | Error failure) {
            this.compat.unbindNativeHandler(this.nativeHandler);
            throw failure;
        }
    }

    private boolean contentReady() {
        return this.ready && !this.closed && !this.snapshot.isEmpty()
                && this.plugin.isEnabled() && !CraftEngine.instance().isReloading();
    }

    public boolean generationReady() {
        return contentReady() && this.hook != null && Config.generationFeature();
    }

    public int profileCount() {
        return this.profiles.size();
    }

    @Override
    public Key type() {
        return Key.of("kaleidoscope_grilling:pepper_worldgen");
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
        return List.of(LoadingStages.BLOCK);
    }

    @Override
    public int count() {
        return this.pending.size();
    }

    @Override
    public void preProcess() {
        this.ready = false;
        this.pending.clear();
        clearIdToPath();
        this.failed = false;
    }

    @Override
    public void setErrorHandler(Consumer<ResourceException> handler) {
        super.setErrorHandler(error -> {
            this.failed = true;
            handler.accept(error);
        });
    }

    @Override
    protected void parseSection(Pack pack, Path path, Key id, ConfigSection data) {
        int rarity = data.getInt("rarity", 16);
        int depth = data.getInt("max_water_depth", 0);
        if (rarity < 1 || depth < 0 || !data.getString("step", "vegetal_decoration").equals("vegetal_decoration")) {
            throw new IllegalArgumentException("Invalid pepper placement limits or decoration step");
        }
        this.pending.put(id, new Profile(id, rarity, depth, data.getString("heightmap", "OCEAN_FLOOR"),
                data.getNonNullIdentifier("biome_tag"), data.getNonNullIdentifier("log"), data.getNonNullIdentifier("leaves")));
    }

    @Override
    public void postProcess() {
        if (!this.failed) {
            this.profiles = Collections.unmodifiableMap(new LinkedHashMap<>(this.pending));
        } else {
            this.plugin.getLogger().warning("Pepper worldgen configuration failed; retaining previous profiles.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reload(CraftEngineReloadEvent event) {
        bind();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reload(ServerResourcesReloadedEvent event) {
        if (!CraftEngine.instance().isReloading()) {
            bind();
        }
    }

    private void bind() {
        this.ready = false;
        if (this.closed || !this.plugin.isEnabled()) {
            return;
        }
        Map<Key, Resolved> next = new LinkedHashMap<>();
        Map<String, Resolved> named = new LinkedHashMap<>();
        for (Profile profile : this.profiles.values()) {
            var log = Objects.requireNonNull(CraftEngineBlocks.byId(profile.log), "Missing pepper log: " + profile.log);
            var leaves = Objects.requireNonNull(CraftEngineBlocks.byId(profile.leaves), "Missing pepper leaves: " + profile.leaves).defaultState();
            Object[][] states = new Object[2][8];
            for (int fruit = 0; fruit < 2; fruit++) {
                for (int distance = 1; distance <= 7; distance++) {
                    states[fruit][distance] = leaves.with(leaves.<Integer>getProperty("distance"), distance)
                            .with(leaves.<Boolean>getProperty("persistent"), false)
                            .with(leaves.<Boolean>getProperty("waterlogged"), false)
                            .with(leaves.<Boolean>getProperty("has_pepper"), fruit == 1)
                            .customBlockState().minecraftState();
                }
            }
            Palette palette = new Palette(log.defaultState().customBlockState().minecraftState(), states);
            Object placed = this.compat.createPlaced(profile.id, profile.rarity, profile.maxWaterDepth, profile.heightmap, profile.biomeTag);
            Resolved resolved = new Resolved(profile, palette, placed, this.compat.registeredPlaced(profile.id), profile.id::asString);
            next.put(profile.id, resolved);
            named.put(profile.id.asString(), resolved);
        }
        this.snapshot = Collections.unmodifiableMap(next);
        this.nativeSnapshot = Collections.unmodifiableMap(named);
        this.ready = true;
    }

    private void decorate(Object[] args) {
        if (!this.closed && this.plugin.isEnabled()) {
            this.beforeDecoration.accept(args);
        }
        if (args.length < 8 || !Boolean.TRUE.equals(args[7]) || !generationReady()) {
            return;
        }
        @SuppressWarnings("unchecked")
        List<Object> steps = (List<Object>) args[2];
        int step = (int) args[6];
        if (step >= steps.size()) {
            return;
        }
        Map<Key, Resolved> current = this.snapshot;
        int index = this.compat.featureCount(steps.get(step));
        try {
            for (Resolved resolved : current.values()) {
                if (!generationReady() || current != this.snapshot) {
                    return;
                }
                if (this.compat.containsFeature(steps.get(step), resolved.registered)) {
                    continue;
                }
                this.compat.seedFeature(args[0], resolved.placed, args[3], args[1], (long) args[5], index++, step);
                this.compat.setGenerating(args[0], resolved.label);
                this.compat.placeFeature(args[0], args[4], resolved.placed, args[3], args[1]);
            }
        } finally {
            this.compat.setGenerating(args[0], null);
        }
    }

    private boolean nativePlace(String profile, Object[] args) {
        Resolved resolved = this.nativeSnapshot.get(profile);
        return resolved != null && place(resolved.profile, resolved.palette, args[0], args[2], args[3]);
    }

    private boolean current(Profile profile, Palette palette) {
        Resolved resolved = this.snapshot.get(profile.id);
        return contentReady() && resolved != null && resolved.palette == palette;
    }

    private boolean place(Profile profile, Palette palette, Object level, Object random, Object nativeOrigin) {
        if (!current(profile, palette)) {
            return false;
        }
        var origin = LocationUtils.fromBlockPos(nativeOrigin);
        if (!this.compat.areaReady(level, origin.x(), origin.z())) {
            return false;
        }
        Map<PepperTreePlan.Pos, Object> positions = new HashMap<>();
        Map<PepperTreePlan.Pos, Object> reads = new LinkedHashMap<>();
        Function<PepperTreePlan.Pos, Object> nativePos = pos -> positions.computeIfAbsent(pos,
                value -> BlockPosProxy.INSTANCE.newInstance(origin.x() + value.x(), origin.y() + value.y(), origin.z() + value.z()));
        Predicate<PepperTreePlan.Pos> readable = pos -> this.compat.readable(level, nativePos.apply(pos), origin.x() + pos.x(), origin.z() + pos.z());
        Function<PepperTreePlan.Pos, Object> read = pos -> reads.computeIfAbsent(pos,
                value -> BlockGetterProxy.INSTANCE.getBlockState(level, nativePos.apply(value)));
        PepperTreePlan.Pos below = new PepperTreePlan.Pos(0, -1, 0);
        if (!readable.test(below)) {
            return false;
        }
        List<PepperTreePlan.Cell> plan = PepperTreePlan.create(
                bound -> PepperNative.nextInt(random, bound),
                () -> PepperNative.nextFloat(random),
                y -> {
                    PepperTreePlan.Pos pos = new PepperTreePlan.Pos(0, y, 0);
                    if (!readable.test(pos)) {
                        return false;
                    }
                    Object state = read.apply(pos);
                    return !this.compat.isBlockEntity(state)
                            && (BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isAir(state)
                            || BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isReplaceable(state));
                },
                pos -> readable.test(pos) && BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isAir(read.apply(pos)),
                BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.is$1(read.apply(below), DIRT)
        );
        if (plan.isEmpty()) {
            return false;
        }
        Map<Long, Object[]> chunks = new HashMap<>();
        for (PepperTreePlan.Cell cell : plan) {
            if (!this.compat.writable(level, nativePos.apply(cell.pos()))
                    || !this.compat.tracked(level, origin.x() + cell.pos().x(), origin.y() + cell.pos().y(), origin.z() + cell.pos().z(), chunks)) {
                return false;
            }
        }
        if (!current(profile, palette)) {
            return false;
        }
        record Written(Object pos, Object before, Object after) { }
        List<Written> written = new ArrayList<>();
        try {
            for (PepperTreePlan.Cell cell : plan) {
                if (!current(profile, palette)) {
                    throw new CancellationException("Pepper definitions changed during generation");
                }
                if (!this.compat.tracked(level, origin.x() + cell.pos().x(), origin.y() + cell.pos().y(), origin.z() + cell.pos().z(), chunks)) {
                    throw new CancellationException("CE storage detached during pepper generation");
                }
                Object pos = nativePos.apply(cell.pos());
                Object before = read.apply(cell.pos());
                Object after = cell.log() ? palette.log : palette.leaves[cell.pepper() ? 1 : 0][cell.distance()];
                if (BlockGetterProxy.INSTANCE.getBlockState(level, pos) != before) {
                    throw new CancellationException("Pepper target changed during generation");
                }
                written.add(new Written(pos, before, after));
                if (!LevelWriterProxy.INSTANCE.setBlock(level, pos, after, 3)
                        && BlockGetterProxy.INSTANCE.getBlockState(level, pos) != after) {
                    throw new IllegalStateException("Native pepper write rejected");
                }
            }
            return true;
        } catch (RuntimeException error) {
            for (int index = written.size() - 1; index >= 0; index--) {
                Written value = written.get(index);
                if (BlockGetterProxy.INSTANCE.getBlockState(level, value.pos) == value.after) {
                    try {
                        if (!LevelWriterProxy.INSTANCE.setBlock(level, value.pos, value.before, 3)) {
                            error.addSuppressed(new IllegalStateException("Native pepper rollback rejected"));
                        }
                    } catch (RuntimeException rollback) {
                        error.addSuppressed(rollback);
                    }
                }
            }
            if (error instanceof CancellationException && error.getSuppressed().length == 0) {
                return false;
            }
            throw error;
        }
    }

    @Override
    public void close() {
        this.closed = true;
        this.ready = false;
        this.snapshot = Map.of();
        this.nativeSnapshot = Map.of();
        this.compat.unbindNativeHandler(this.nativeHandler);
        if (this.hook != null) {
            AutoCloseable active = this.hook;
            this.hook = null;
            try {
                active.close();
            } catch (Exception error) {
                throw new IllegalStateException("Cannot close pepper decoration hook", error);
            }
        }
    }
}
