package ict.minesunshineone.grilling.fluid.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.kaleidoscope.lib.compat.RegistryCompat;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

/** Cold-start fluid registration across MC 1.21.1-26.3 (IdentifierCompat + optional temporaryUnfrozenMap). */
public final class NativeOilRegistry {
    public static final List<String> IDS = List.of("canola_oil", "secret_chili_oil", "premium_chili_oil");

    public record Pair(Object source, Object flowing) { }

    private NativeOilRegistry() { }

    @SuppressWarnings("unchecked")
    public static Map<String, Pair> register(ClassLoader server) throws ReflectiveOperationException {
        Registry<Fluid> registry = BuiltInRegistries.FLUID;
        Class<?> idClass = IdentifierCompat.nativeClass();
        Method containsKey = Registry.class.getMethod("containsKey", idClass);
        Method registerForHolder = Registry.class.getMethod("registerForHolder", Registry.class, idClass, Object.class);
        Map<String, Object> names = new LinkedHashMap<>();
        for (String id : IDS) {
            for (String prefix : List.of("", "flowing_")) {
                String name = "kaleidoscope_grilling:" + prefix + id;
                Object key = IdentifierCompat.parse(name);
                if ((boolean) containsKey.invoke(registry, key)) {
                    throw new IllegalStateException("Oil fluid already registered; refusing replacement: " + name);
                }
                names.put(name, key);
            }
        }
        Field frozen = field(MappedRegistry.class, "frozen");
        Field intrusive = field(MappedRegistry.class, "unregisteredIntrusiveHolders");
        Field temporary = RegistryCompat.temporaryUnfrozenMapField();
        if (!frozen.getBoolean(registry) || intrusive.get(registry) != null) {
            throw new IllegalStateException("Oil registration requires a frozen, fully bound fluid registry");
        }
        Method bindValue = Holder.Reference.class.getDeclaredMethod("bindValue", Object.class);
        Method bindTags = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
        bindValue.setAccessible(true);
        bindTags.setAccessible(true);
        Map<String, Class<?>> classes = NativeOilFluidTypes.loadPair(server);
        Map<String, Pair> pairs = new LinkedHashMap<>();
        Map<Object, Object> temp = temporary == null ? null : (Map<Object, Object>) temporary.get(registry);
        Map<Object, Object> previousTemp = temp == null ? null : new HashMap<>(temp);
        synchronized (registry) {
            // Do not call freeze(): it rejects the already-bound tags and would rebuild external registry views.
            frozen.setBoolean(registry, false);
            intrusive.set(registry, new IdentityHashMap<>());
            try {
                for (String id : IDS) {
                    Fluid source = (Fluid) classes.get("OilSource").getConstructor().newInstance();
                    Fluid flowing = (Fluid) classes.get("OilFlowing").getConstructor().newInstance();
                    for (Fluid fluid : List.of(source, flowing)) {
                        fluid.getClass().getField("oilSource").set(fluid, source);
                        fluid.getClass().getField("oilFlowing").set(fluid, flowing);
                    }
                    pairs.put(id, new Pair(source, flowing));
                }
                for (Map.Entry<String, Pair> entry : pairs.entrySet()) {
                    for (boolean source : new boolean[]{true, false}) {
                        Fluid fluid = (Fluid) (source ? entry.getValue().source : entry.getValue().flowing);
                        Holder.Reference<Fluid> holder = (Holder.Reference<Fluid>) registerForHolder.invoke(
                                null,
                                registry,
                                names.get("kaleidoscope_grilling:" + (source ? "" : "flowing_") + entry.getKey()),
                                fluid
                        );
                        bindValue.invoke(holder, fluid);
                        bindTags.invoke(holder, List.of());
                        for (FluidState state : fluid.getStateDefinition().getPossibleStates()) {
                            Fluid.FLUID_STATE_REGISTRY.add(state);
                        }
                    }
                }
                if (!((Map<?, ?>) intrusive.get(registry)).isEmpty()) {
                    throw new IllegalStateException("Unbound intrusive oil fluid holders");
                }
            } catch (ReflectiveOperationException | RuntimeException | Error failure) {
                throw new IllegalStateException("Oil registry installation failed; startup must abort and restart", failure);
            } finally {
                intrusive.set(registry, null);
                frozen.setBoolean(registry, true);
                if (temp != null && previousTemp != null) {
                    temp.clear();
                    temp.putAll(previousTemp);
                }
            }
        }
        return Collections.unmodifiableMap(pairs);
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field value = type.getDeclaredField(name);
        value.setAccessible(true);
        return value;
    }
}
