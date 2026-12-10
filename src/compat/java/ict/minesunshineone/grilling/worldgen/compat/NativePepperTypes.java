package ict.minesunshineone.grilling.worldgen.compat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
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
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.kaleidoscope.lib.compat.RegistryCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.MethodDelegation;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bind.annotation.AllArguments;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bind.annotation.Origin;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bind.annotation.RuntimeType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bind.annotation.This;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Server-lifetime native codecs across MC 1.21.1-26.3:
 * - MC >=26.3: Feature & PlacementFilter are interfaces (Proxy + BuiltInRegistries.FEATURE_TYPE).
 * - MC 1.21.1-26.2: Feature & PlacementFilter are abstract classes (ByteBuddy subclasses + BuiltInRegistries.FEATURE).
 */
public final class NativePepperTypes {
    public static final String FEATURE_ID = "kaleidoscope_grilling:pepper_tree";
    public static final String FILTER_ID = "kaleidoscope_grilling:pepper_biome_filter";

    private static Object registeredFeature;
    private static Object registeredFilter;
    private static MapCodec<?> featureCodec;
    private static MapCodec<?> filterCodec;
    private static Class<?> legacyFilterClass;
    private static final Map<Object, TagKey<Biome>> LEGACY_FILTER_TAGS = new java.util.IdentityHashMap<>();
    private static final Map<Object, String> LEGACY_FILTER_NAMES = new java.util.IdentityHashMap<>();
    private static volatile boolean installed;
    private static volatile boolean interfaceMode;
    private static volatile BiFunction<String, Object[], Boolean> handler;

    private NativePepperTypes() { }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static synchronized void register() {
        try {
            Registry features = resolveFeatureRegistry();
            Registry filters = BuiltInRegistries.PLACEMENT_MODIFIER_TYPE;
            Object featureKey = IdentifierCompat.parse(FEATURE_ID);
            Object filterKey = IdentifierCompat.parse(FILTER_ID);
            if (installed) {
                if (RegistryCompat.getValue(features, featureKey) != registeredFeature
                        || RegistryCompat.getValue(filters, filterKey) != registeredFilter) {
                    throw new IllegalStateException("Native pepper codec ownership changed");
                }
                return;
            }
            if (containsKey(features, featureKey) || containsKey(filters, filterKey)) {
                throw new IllegalStateException("Pepper native type already registered by another provider");
            }
            validate(features);
            validate(filters);
            if (Feature.class.isInterface() && PlacementFilter.class.isInterface()) {
                interfaceMode = true;
                featureCodec = codec("profile", FEATURE_ID, value -> createInterface(false, value), value -> node(value, false).name);
                filterCodec = codec("biome_tag", "minecraft:is_forest", value -> createInterface(true, value), value -> node(value, true).name);
                registeredFeature = featureCodec;
                registeredFilter = filterCodec;
                append(features, featureKey, featureCodec);
                append(filters, filterKey, filterCodec);
            } else {
                interfaceMode = false;
                Object legacyFeature = createLegacyFeature();
                filterCodec = codec("biome_tag", "minecraft:is_forest", NativePepperTypes::createLegacyFilter, NativePepperTypes::legacyFilterName);
                Class<?> modifierTypeClass = Class.forName("net.minecraft.world.level.levelgen.placement.PlacementModifierType");
                Object modifierType = Proxy.newProxyInstance(
                        modifierTypeClass.getClassLoader(),
                        new Class<?>[]{modifierTypeClass},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "codec" -> filterCodec;
                            case "toString" -> FILTER_ID;
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> throw new UnsupportedOperationException(method.toString());
                        }
                );
                registeredFeature = legacyFeature;
                registeredFilter = modifierType;
                append(features, featureKey, legacyFeature);
                append(filters, filterKey, modifierType);
            }
            installed = true;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot register native pepper codecs; cold startup required", error);
        }
    }

    public static boolean isInterfaceMode() {
        return interfaceMode;
    }

    public static Object legacyFeatureInstance() {
        requireInstalled();
        return registeredFeature;
    }

    private static Registry<?> resolveFeatureRegistry() throws ReflectiveOperationException {
        for (String fieldName : new String[]{"FEATURE_TYPE", "FEATURE"}) {
            try {
                return (Registry<?>) BuiltInRegistries.class.getField(fieldName).get(null);
            } catch (NoSuchFieldException ignored) {
                // Try older/newer registry field name
            }
        }
        throw new NoSuchFieldException("BuiltInRegistries.FEATURE_TYPE / FEATURE");
    }

    private static boolean containsKey(Registry<?> registry, Object nativeId) throws ReflectiveOperationException {
        Method method = Registry.class.getMethod("containsKey", IdentifierCompat.nativeClass());
        return (boolean) method.invoke(registry, nativeId);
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
    private static void append(Registry registry, Object nativeId, Object entry) throws ReflectiveOperationException {
        Field frozen = field(MappedRegistry.class, "frozen");
        Field temporary = RegistryCompat.temporaryUnfrozenMapField();
        Map<Object, Object> temp = temporary == null ? null : (Map<Object, Object>) temporary.get(registry);
        Map<Object, Object> before = temp == null ? null : new HashMap<>(temp);
        Method registerForHolder = Registry.class.getMethod("registerForHolder", Registry.class, IdentifierCompat.nativeClass(), Object.class);
        synchronized (registry) {
            frozen.setBoolean(registry, false);
            try {
                Holder.Reference<?> holder = (Holder.Reference<?>) registerForHolder.invoke(null, registry, nativeId, entry);
                Method bindValue = Holder.Reference.class.getDeclaredMethod("bindValue", Object.class);
                Method bindTags = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
                bindValue.setAccessible(true);
                bindTags.setAccessible(true);
                bindValue.invoke(holder, entry);
                bindTags.invoke(holder, List.of());
            } finally {
                frozen.setBoolean(registry, true);
                if (temp != null && before != null) {
                    temp.clear();
                    temp.putAll(before);
                }
            }
        }
    }

    public static Object feature(String profile) {
        requireInstalled();
        return interfaceMode ? createInterface(false, profile) : registeredFeature;
    }

    public static Object filter(String tag) {
        requireInstalled();
        return interfaceMode ? createInterface(true, tag) : createLegacyFilter(tag);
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

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object createInterface(boolean filter, String name) {
        Object parsed = IdentifierCompat.parse(name);
        String normalized = parsed.toString();
        TagKey<Biome> tag = filter ? createBiomeTag(parsed) : null;
        return Proxy.newProxyInstance(
                Feature.class.getClassLoader(),
                new Class<?>[]{filter ? PlacementFilter.class : Feature.class},
                new Node(filter, normalized, tag)
        );
    }

    @SuppressWarnings("unchecked")
    private static TagKey<Biome> createBiomeTag(Object nativeId) {
        try {
            Method create = TagKey.class.getMethod("create", net.minecraft.resources.ResourceKey.class, IdentifierCompat.nativeClass());
            return (TagKey<Biome>) create.invoke(null, Registries.BIOME, nativeId);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create biome TagKey", error);
        }
    }

    private static Object createLegacyFeature() throws ReflectiveOperationException {
        Class<?> noneConfigClass = Class.forName("net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration");
        Object noneCodec = noneConfigClass.getField("CODEC").get(null);
        Class<?> subClass = new ByteBuddy()
                .subclass(Feature.class)
                .method(named("place").and(takesArguments(1)))
                .intercept(MethodDelegation.to(LegacyFeatureInterceptor.class))
                .make()
                .load(NativePepperTypes.class.getClassLoader(), ClassLoadingStrategy.Default.WRAPPER)
                .getLoaded();
        Constructor<?> ctor = subClass.getDeclaredConstructor(Codec.class);
        ctor.setAccessible(true);
        return ctor.newInstance(noneCodec);
    }

    private static synchronized Object createLegacyFilter(String name) {
        Object parsed = IdentifierCompat.parse(name);
        String normalized = parsed.toString();
        TagKey<Biome> tag = createBiomeTag(parsed);
        try {
            if (legacyFilterClass == null) {
                legacyFilterClass = new ByteBuddy()
                        .subclass(PlacementFilter.class)
                        .method(named("shouldPlace").or(named("type")))
                        .intercept(MethodDelegation.to(LegacyFilterInterceptor.class))
                        .make()
                        .load(NativePepperTypes.class.getClassLoader(), ClassLoadingStrategy.Default.WRAPPER)
                        .getLoaded();
            }
            Constructor<?> ctor = legacyFilterClass.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object instance = ctor.newInstance();
            LEGACY_FILTER_TAGS.put(instance, tag);
            LEGACY_FILTER_NAMES.put(instance, normalized);
            return instance;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot construct legacy pepper PlacementFilter", error);
        }
    }

    private static synchronized String legacyFilterName(Object filter) {
        String name = LEGACY_FILTER_NAMES.get(filter);
        if (name == null) {
            throw new IllegalArgumentException("Foreign legacy pepper filter");
        }
        return name;
    }

    public static final class LegacyFeatureInterceptor {
        private static volatile MethodHandle levelHandle;
        private static volatile MethodHandle generatorHandle;
        private static volatile MethodHandle randomHandle;
        private static volatile MethodHandle originHandle;

        private LegacyFeatureInterceptor() { }

        private static void ensureHandles(Class<?> ctxClass) throws ReflectiveOperationException {
            if (originHandle != null) {
                return;
            }
            synchronized (LegacyFeatureInterceptor.class) {
                if (originHandle != null) {
                    return;
                }
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                MethodType getterType = MethodType.methodType(Object.class, Object.class);
                levelHandle = lookup.unreflect(ctxClass.getMethod("level")).asType(getterType);
                generatorHandle = lookup.unreflect(ctxClass.getMethod("chunkGenerator")).asType(getterType);
                randomHandle = lookup.unreflect(ctxClass.getMethod("random")).asType(getterType);
                originHandle = lookup.unreflect(ctxClass.getMethod("origin")).asType(getterType);
            }
        }

        @RuntimeType
        public static boolean place(@AllArguments Object[] args) throws Throwable {
            BiFunction<String, Object[], Boolean> current = handler;
            if (current == null || args == null || args.length == 0 || args[0] == null) {
                return false;
            }
            Object ctx = args[0];
            ensureHandles(ctx.getClass());
            Object level = levelHandle.invokeExact(ctx);
            Object generator = generatorHandle.invokeExact(ctx);
            Object random = randomHandle.invokeExact(ctx);
            Object origin = originHandle.invokeExact(ctx);
            return Boolean.TRUE.equals(current.apply(FEATURE_ID, new Object[]{level, generator, random, origin}));
        }
    }

    public static final class LegacyFilterInterceptor {
        private LegacyFilterInterceptor() { }

        @RuntimeType
        public static Object intercept(@This Object self, @Origin Method method, @AllArguments Object[] args) {
            if ("type".equals(method.getName())) {
                return registeredFilter;
            }
            TagKey<Biome> tag;
            synchronized (NativePepperTypes.class) {
                tag = LEGACY_FILTER_TAGS.get(self);
            }
            if (tag == null) {
                return false;
            }
            PlacementContext context = (PlacementContext) args[0];
            BlockPos pos = (BlockPos) args[2];
            return context.getLevel().getBiome(pos).is(tag);
        }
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
