package ict.minesunshineone.grilling.fluid;

import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Cold-start registration only: callers must run before worlds/tick threads can observe new fluids. */
public final class NativeOilRegistry {
    public static final List<String> IDS = List.of("canola_oil", "secret_chili_oil", "premium_chili_oil");

    public record Pair(Object source, Object flowing) {
    }

    private NativeOilRegistry() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Pair> register(ClassLoader server) throws ReflectiveOperationException {
        Registry<Fluid> registry = BuiltInRegistries.FLUID;
        Map<String, Identifier> names = new LinkedHashMap<>();
        for (String id : IDS) {
            for (String prefix : List.of("", "flowing_")) {
                String name = "kaleidoscope_grilling:" + prefix + id;
                Identifier key = Identifier.parse(name);
                if (registry.containsKey(key)) {
                    throw new IllegalStateException("Oil fluid already registered; refusing replacement: " + name);
                }
                names.put(name, key);
            }
        }
        Field frozen = field(MappedRegistry.class, "frozen");
        Field intrusive = field(MappedRegistry.class, "unregisteredIntrusiveHolders");
        Field temporary = field(MappedRegistry.class, "temporaryUnfrozenMap");
        if (!frozen.getBoolean(registry) || intrusive.get(registry) != null) {
            throw new IllegalStateException("Oil registration requires a frozen, fully bound fluid registry");
        }
        Method bindValue = Holder.Reference.class.getDeclaredMethod("bindValue", Object.class);
        Method bindTags = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
        bindValue.setAccessible(true);
        bindTags.setAccessible(true);
        Map<String, Class<?>> classes = NativeOilFluidTypes.loadPair(server);
        Map<String, Pair> pairs = new LinkedHashMap<>();
        Map<Object, Object> temp = (Map<Object, Object>) temporary.get(registry);
        Map<Object, Object> previousTemp = new HashMap<>(temp);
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
                        Holder.Reference<Fluid> holder = Registry.registerForHolder(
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
                // Registry IDs cannot be removed safely once exposed: abort startup rather than continue partially enabled.
                throw new IllegalStateException("Oil registry installation failed; startup must abort and restart", failure);
            } finally {
                intrusive.set(registry, null);
                frozen.setBoolean(registry, true);
                temp.clear();
                temp.putAll(previousTemp);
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
