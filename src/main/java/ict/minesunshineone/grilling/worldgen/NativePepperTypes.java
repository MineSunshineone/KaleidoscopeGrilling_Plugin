package ict.minesunshineone.grilling.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** Server-lifetime native codecs; plugin-owned placement callbacks are detached when the module stops. */
public final class NativePepperTypes {
    public static final String FEATURE_ID = "kaleidoscope_grilling:pepper_tree";
    public static final String FILTER_ID = "kaleidoscope_grilling:pepper_biome_filter";

    private static MapCodec<?> featureCodec;
    private static MapCodec<?> filterCodec;
    private static volatile boolean installed;
    private static volatile BiFunction<String, Object[], Boolean> handler;

    private NativePepperTypes() {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static synchronized void register() {
        try {
            Registry features = BuiltInRegistries.FEATURE_TYPE;
            Registry filters = BuiltInRegistries.PLACEMENT_MODIFIER_TYPE;
            Identifier featureKey = Identifier.parse(FEATURE_ID);
            Identifier filterKey = Identifier.parse(FILTER_ID);
            if (installed) {
                if (features.getValue(featureKey) != featureCodec || filters.getValue(filterKey) != filterCodec) {
                    throw new IllegalStateException("Native pepper codec ownership changed");
                }
                return;
            }
            if (features.containsKey(featureKey) || filters.containsKey(filterKey)) {
                throw new IllegalStateException("Pepper native type already registered by another provider");
            }
            if (!Feature.class.isInterface() || !PlacementFilter.class.isInterface()) {
                throw new IllegalStateException("Unsupported native feature API");
            }
            featureCodec = codec("profile", FEATURE_ID, value -> create(false, value), value -> node(value, false).name);
            filterCodec = codec("biome_tag", "minecraft:is_forest", value -> create(true, value), value -> node(value, true).name);
            // Validate both frozen registries before either irreversible ID is published.
            validate(features);
            validate(filters);
            append(features, featureKey, featureCodec);
            append(filters, filterKey, filterCodec);
            installed = true;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot register native pepper codecs; cold startup required", error);
        }
    }

    private static MapCodec<Object> codec(String field, String fallback, Function<String, Object> decode, Function<Object, String> encode) {
        return Codec.STRING.optionalFieldOf(field, fallback).flatXmap(
                input -> result(() -> decode.apply(input)),
                input -> result(() -> encode.apply(input))
        );
    }

    private static <T> DataResult<T> result(Supplier<T> value) {
        try {
            return DataResult.success(value.get());
        } catch (RuntimeException error) {
            return DataResult.error(error::getMessage);
        }
    }

    private static void validate(Registry<?> registry) throws ReflectiveOperationException {
        if (!field(MappedRegistry.class, "frozen").getBoolean(registry)
                || field(MappedRegistry.class, "unregisteredIntrusiveHolders").get(registry) != null) {
            throw new IllegalStateException("Pepper types require fully frozen native registries");
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void append(Registry registry, Identifier name, Object codec) throws ReflectiveOperationException {
        Field frozen = field(MappedRegistry.class, "frozen");
        Field temporary = field(MappedRegistry.class, "temporaryUnfrozenMap");
        Map<Object, Object> temp = (Map<Object, Object>) temporary.get(registry);
        Map<Object, Object> before = new HashMap<>(temp);
        synchronized (registry) {
            frozen.setBoolean(registry, false);
            try {
                Holder.Reference<?> holder = Registry.registerForHolder(registry, name, codec);
                Method bindValue = Holder.Reference.class.getDeclaredMethod("bindValue", Object.class);
                Method bindTags = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
                bindValue.setAccessible(true);
                bindTags.setAccessible(true);
                bindValue.invoke(holder, codec);
                bindTags.invoke(holder, List.of());
            } finally {
                frozen.setBoolean(registry, true);
                temp.clear();
                temp.putAll(before);
            }
        }
    }

    public static Object feature(String profile) {
        requireInstalled();
        return create(false, profile);
    }

    public static Object filter(String tag) {
        requireInstalled();
        return create(true, tag);
    }

    public static synchronized void bind(BiFunction<String, Object[], Boolean> callback) {
        requireInstalled();
        if (handler != null) {
            throw new IllegalStateException("Pepper placement handler is already bound");
        }
        handler = Objects.requireNonNull(callback);
    }

    public static synchronized void unbind(BiFunction<String, Object[], Boolean> callback) {
        if (handler == callback) {
            handler = null;
        }
    }

    private static void requireInstalled() {
        if (!installed) {
            throw new IllegalStateException("Pepper native codecs were not bootstrapped before datapack discovery");
        }
    }

    private static Object create(boolean filter, String name) {
        Identifier parsed = Identifier.parse(name);
        String normalized = parsed.toString();
        TagKey<Biome> tag = filter ? TagKey.create(Registries.BIOME, parsed) : null;
        return Proxy.newProxyInstance(
                Feature.class.getClassLoader(),
                new Class<?>[]{filter ? PlacementFilter.class : Feature.class},
                new Node(filter, normalized, tag)
        );
    }

    private static Node node(Object value, boolean filter) {
        if (!Proxy.isProxyClass(value.getClass())
                || !(Proxy.getInvocationHandler(value) instanceof Node node)
                || node.filter != filter) {
            throw new IllegalArgumentException("Foreign pepper feature/filter");
        }
        return node;
    }

    private record Node(boolean filter, String name, TagKey<Biome> tag) implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            return switch (method.getName()) {
                case "place" -> {
                    BiFunction<String, Object[], Boolean> current = handler;
                    yield current != null && Boolean.TRUE.equals(current.apply(this.name, args));
                }
                case "shouldPlace" -> {
                    PlacementContext context = (PlacementContext) args[0];
                    BlockPos pos = (BlockPos) args[2];
                    yield context.getLevel().getBiome(pos).is(this.tag);
                }
                case "codec" -> this.filter ? filterCodec : featureCodec;
                case "toString" -> (this.filter ? FILTER_ID : FEATURE_ID) + "[" + this.name + "]";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> {
                    if (method.isDefault()) {
                        yield InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.toString());
                }
            };
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
