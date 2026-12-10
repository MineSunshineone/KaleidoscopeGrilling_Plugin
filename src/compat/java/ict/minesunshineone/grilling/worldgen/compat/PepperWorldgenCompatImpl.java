package ict.minesunshineone.grilling.worldgen.compat;

import ict.minesunshineone.grilling.worldgen.PepperWorldgen;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.momirealms.craftengine.core.util.Key;

public final class PepperWorldgenCompatImpl implements PepperWorldgen.Compat {
    @Override
    public void bindNativeHandler(BiFunction<String, Object[], Boolean> handler) {
        NativePepperTypes.bind(handler);
    }

    @Override
    public void unbindNativeHandler(BiFunction<String, Object[], Boolean> handler) {
        NativePepperTypes.unbind(handler);
    }

    @Override
    public AutoCloseable installDecoration(int stage, Consumer<Object[]> callback) {
        return new NativePepperDecorationCompat(stage, callback);
    }

    @Override
    public int vegetalStage() {
        return PepperGenerationAccess.stage();
    }

    @Override
    public Object createPlaced(Key id, int rarity, int depth, String heightmap, Key biomeTag) {
        return PepperGenerationAccess.placed(id, rarity, depth, heightmap, biomeTag);
    }

    @Override
    public Object registeredPlaced(Key id) {
        return PepperGenerationAccess.registeredPlaced(id);
    }

    @Override
    public boolean containsFeature(Object stepData, Object placed) {
        return PepperGenerationAccess.contains(stepData, placed);
    }

    @Override
    public int featureCount(Object stepData) {
        return PepperGenerationAccess.featureCount(stepData);
    }

    @Override
    public void seedFeature(Object level, Object placed, Object random, Object origin, long normal, int index, int step) {
        NativeFeatureSeeds.seed(level, placed, random, origin, normal, index, step);
    }

    @Override
    public void setGenerating(Object level, Supplier<String> label) {
        PepperGenerationAccess.generating(level, label);
    }

    @Override
    public boolean placeFeature(Object level, Object placer, Object placed, Object random, Object origin) {
        return PepperGenerationAccess.place(level, placer, placed, random, origin);
    }

    @Override
    public boolean areaReady(Object level, int x, int z) {
        return PepperGenerationAccess.area(level, x, z);
    }

    @Override
    public boolean readable(Object level, Object pos, int x, int z) {
        return PepperGenerationAccess.readable(level, pos, x, z);
    }

    @Override
    public boolean writable(Object level, Object pos) {
        return PepperGenerationAccess.writable(level, pos);
    }

    @Override
    public boolean tracked(Object level, int x, int y, int z, Map<Long, Object[]> chunks) {
        return PepperGenerationAccess.tracked(level, x, y, z, chunks);
    }

    @Override
    public boolean isBlockEntity(Object state) {
        return PepperGenerationAccess.blockEntity(state);
    }
}
