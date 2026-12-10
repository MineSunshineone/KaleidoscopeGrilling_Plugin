package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.kaleidoscope.cookery.block.behavior.ChoppingBoardBehavior;
import net.kaleidoscope.cookery.block.behavior.PotBehavior;
import net.kaleidoscope.cookery.block.behavior.StockpotBehavior;
import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.kaleidoscope.cookery.recipe.ChoppingMode;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.is;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isStatic;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Only the absent kitchen extension points are hooked; the CE controller contract owns storage/ticking. */
public final class CookeryHooks implements AutoCloseable {
    private static final String BRIDGE_CLASS = CookeryHooksBridge.class.getName();
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Class<?> bridge;

    public CookeryHooks(KaleidoscopeGrillingPlugin plugin, CookeryIntegration integration) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(integration, "integration");
        final Method choppingCommit;
        try {
            PotBehavior.class.getDeclaredMethod("createBlockEntityController", BlockEntity.class);
            StockpotBehavior.class.getDeclaredMethod("createBlockEntityController", BlockEntity.class);
            PotBehavior.class.getDeclaredMethod("handleRecipe", UseOnContext.class, PotController.class, Player.class, InteractionHand.class, Item.class, boolean.class);
            StockpotBehavior.class.getDeclaredMethod("handleRecipe", StockpotController.class, Player.class, InteractionHand.class, Item.class);
            RecipeUtils.class.getMethod("setSourceRecipeItem", ItemStack.class, ApplianceType.class, Key.class, List.class);
            PotController.class.getDeclaredMethod("resetPot");
            PotController.class.getDeclaredMethod("peekResult");
            StockpotController.class.getDeclaredMethod("peekResult");
            StockpotController.class.getDeclaredMethod("takeOutResult");
            choppingCommit = ChoppingBoardController.class.getDeclaredMethod("cut", int.class);
            ChoppingBoardBehavior.class.getDeclaredMethod("playSound", World.class, Vec3d.class, Key.class, float.class);
            ChoppingBoardController.class.getDeclaredMethod("placedItem");
            ChoppingBoardRecipe.class.getDeclaredConstructor(Key.class, Key.class, int.class, List.class, ChoppingMode.class, List.class, List.class);
            for (String method : new String[]{"handleAddOil", "handleAddOilWithPot", "handleAddOilWithShovel"}) {
                if (Arrays.stream(PotBehavior.class.getDeclaredMethods()).noneMatch(value -> value.getName().equals(method) && value.getParameterCount() == 6)) {
                    throw new NoSuchMethodException(method);
                }
            }
            ClassLoader serverLoader = Bukkit.class.getClassLoader();
            Class<?> loaded;
            try {
                loaded = Class.forName(BRIDGE_CLASS, false, serverLoader);
            } catch (ClassNotFoundException missing) {
                ClassFileLocator locator = BridgeBytecode.locator(getClass().getClassLoader(), serverLoader);
                loaded = new ByteBuddy()
                        .redefine(TypePool.Default.of(locator).describe(BRIDGE_CLASS).resolve(), locator)
                        .make()
                        .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                        .getLoaded();
            }
            this.bridge = loaded;
            bindCallbacks(plugin, integration);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Kitchen extension methods have changed", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException unavailable) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> transformed = ConcurrentHashMap.newKeySet();
        try {
            this.transformer = new AgentBuilder.Default()
                    .disableClassFormatChanges()
                    .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                            failure.compareAndSet(null, error);
                        }

                        @Override
                        public void onTransformation(
                                net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,
                                ClassLoader loader,
                                JavaModule module,
                                boolean loaded,
                                net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamicType
                        ) {
                            transformed.add(type.getName());
                        }
                    })
                    .type(namedOneOf(
                            BlockEntity.class.getName(),
                            PotBehavior.class.getName(),
                            PotController.class.getName(),
                            StockpotController.class.getName(),
                            ChoppingBoardController.class.getName(),
                            ChoppingBoardRecipe.class.getName(),
                            ChoppingBoardBehavior.class.getName(),
                            StockpotBehavior.class.getName(),
                            FoodRecipeRegistry.class.getName()
                    ))
                    .transform((builder, type, loader, module, domain) -> {
                        if (type.getName().equals(FoodRecipeRegistry.class.getName())) {
                            return builder
                                    .visit(Advice.to(IngredientKeysAdvice.class).on(named("findExact").and(isStatic()).and(takesArguments(4))))
                                    .visit(Advice.to(IngredientPlanKeysAdvice.class).on(namedOneOf("planFlex", "cookFlex").and(takesArgument(1, List.class))))
                                    .visit(Advice.to(IngredientAllowedKeyAdvice.class).on(named("isAllowed").and(takesArguments(2))));
                        }
                        if (type.getName().equals(ChoppingBoardBehavior.class.getName())) {
                            return builder.visit(Advice.to(ChopSoundAdvice.class).on(named("playSound").and(takesArguments(4))));
                        }
                        if (type.getName().equals(ChoppingBoardRecipe.class.getName())) {
                            return builder.visit(Advice.to(ChopRecipeAdvice.class).on(isConstructor().and(takesArguments(7))));
                        }
                        if (type.getName().equals(ChoppingBoardController.class.getName())) {
                            return builder.visit(Advice.to(ChopAdvice.class).on(is(choppingCommit)));
                        }
                        if (type.getName().equals(PotController.class.getName())) {
                            return builder
                                    .visit(Advice.to(IngredientGuardAdvice.class).on(namedOneOf("addIngredient", "loadCustomData")))
                                    .visit(Advice.to(IngredientExtractGuardAdvice.class).on(named("extractItem")))
                                    .visit(Advice.to(ResetAdvice.class).on(named("resetPot").and(takesArguments(0))))
                                    .visit(Advice.to(ServeAdvice.class).on(named("peekResult").and(takesArguments(0))));
                        }
                        if (type.getName().equals(StockpotController.class.getName())) {
                            return builder
                                    .visit(Advice.to(IngredientGuardAdvice.class).on(namedOneOf("addIngredient", "loadCustomData")))
                                    .visit(Advice.to(IngredientExtractGuardAdvice.class).on(named("extractIngredient")))
                                    .visit(Advice.to(ServeAdvice.class).on(namedOneOf("peekResult", "takeOutResult").and(takesArguments(0))));
                        }
                        if (type.getName().equals(BlockEntity.class.getName())) {
                            return builder.visit(Advice.to(FactoryAdvice.class).on(isConstructor()));
                        }
                        return builder
                                .visit(Advice.to(RecipeUseAdvice.class).on(named("handleRecipe")))
                                .visit(Advice.to(IngredientUseAdvice.class).on(namedOneOf("handleAddIngredient", "handleTakeIngredient", "handleIngredient")))
                                .visit(Advice.to(IngredientTailAdvice.class).on(named("useOnBlock").and(takesArguments(2))))
                                .visit(Advice.to(OilAdvice.class).on(namedOneOf("handleAddOil", "handleAddOilWithPot", "handleAddOilWithShovel").and(takesArguments(6))));
                    })
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            clearCallbacks();
            throw error;
        }
        if (failure.get() != null || transformed.size() != 9) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            clearCallbacks();
            throw new IllegalStateException("Kitchen controller hooks were not fully installed: " + transformed, failure.get());
        }
    }

    @SuppressWarnings("unchecked")
    private void bindCallbacks(KaleidoscopeGrillingPlugin plugin, CookeryIntegration integration) throws ReflectiveOperationException {
        set("ingredientKeys", (Function<Object, Object>) inputs -> plugin.isEnabled() ? CookeryVinegar.normalize((List<Key>) inputs) : inputs);
        set("ingredientKey", (Function<Object, Object>) key -> plugin.isEnabled() ? CookeryVinegar.canonical((Key) key) : key);
        set("ingredientUse", (BiFunction<Object, Object[], Object>) (behavior, arguments) -> plugin.isEnabled() ? integration.ingredientUse(behavior, arguments) : null);
        set("ingredientGuard", (BiFunction<Object, String, Object>) (controller, method) -> plugin.isEnabled() && CookeryIngredientTransfers.guarded(controller, method));
        set("recipeUse", (BiFunction<Object, Object[], Object>) (behavior, arguments) ->
                plugin.isEnabled()
                        && plugin.getServer().getPluginManager().isPluginEnabled("KaleidoscopeCookeryPlugin")
                        && plugin.getServer().getPluginManager().isPluginEnabled("CraftEngine")
                        ? integration.recipeUse(behavior, arguments)
                        : null);
        set("chopSound", (Function<Object[], Object>) arguments -> plugin.isEnabled() ? integration.choppingSound(arguments) : arguments[2]);
        set("chopRecipe", (Function<Object[], Object>) arguments -> plugin.isEnabled() ? integration.choppingRecipe(arguments) : arguments);
        set("chopCapture", (Function<Object, Object>) controller -> plugin.isEnabled() ? integration.captureChop(controller) : null);
        set("controllerFactory", (BiFunction<Object, Object, Object>) integration::wrap);
        set("oilCapture", (BiFunction<Object, Object, Object>) (controller, item) -> plugin.isEnabled() ? integration.captureOil(controller, item) : null);
        set("reset", (Consumer<Object>) controller -> {
            if (plugin.isEnabled()) {
                integration.reset(controller);
            }
        });
        set("serve", (BiFunction<Object, Object, Object>) (controller, result) -> plugin.isEnabled() ? integration.serveItem(controller, result) : result);
    }

    private void set(String field, Object value) throws ReflectiveOperationException {
        this.bridge.getField(field).set(null, value);
    }

    private void clearCallbacks() {
        for (String field : new String[]{
                "ingredientKeys", "ingredientKey", "ingredientUse", "ingredientGuard",
                "recipeUse", "chopSound", "chopRecipe", "chopCapture",
                "controllerFactory", "oilCapture", "reset", "serve"
        }) {
            try {
                this.bridge.getField(field).set(null, null);
            } catch (ReflectiveOperationException ignored) {
            }
        }
    }

    @Override
    public void close() {
        clearCallbacks();
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Kitchen hook reset rejected");
        }
    }

    public static final class IngredientKeysAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.Argument(value = 2, readOnly = false, typing = Assigner.Typing.DYNAMIC) Object inputs) {
            Function<Object, Object> callback = CookeryHooksBridge.ingredientKeys;
            if (callback == null) {
                return;
            }
            for (Object value : (List<?>) inputs) {
                Key id = (Key) value;
                if (id.namespace().equals("kaleidoscope_grilling") && id.value().equals("vinegar_ingredient")) {
                    inputs = callback.apply(inputs);
                    return;
                }
            }
        }
    }

    public static final class IngredientPlanKeysAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.Argument(value = 1, readOnly = false, typing = Assigner.Typing.DYNAMIC) Object inputs) {
            Function<Object, Object> callback = CookeryHooksBridge.ingredientKeys;
            if (callback == null) {
                return;
            }
            for (Object value : (List<?>) inputs) {
                Key id = (Key) value;
                if (id.namespace().equals("kaleidoscope_grilling") && id.value().equals("vinegar_ingredient")) {
                    inputs = callback.apply(inputs);
                    return;
                }
            }
        }
    }

    public static final class IngredientAllowedKeyAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.Argument(value = 1, readOnly = false, typing = Assigner.Typing.DYNAMIC) Object value) {
            Key id = (Key) value;
            if (!id.namespace().equals("kaleidoscope_grilling") || !id.value().equals("vinegar_ingredient")) {
                return;
            }
            Function<Object, Object> callback = CookeryHooksBridge.ingredientKey;
            if (callback != null) {
                value = callback.apply(value);
            }
        }
    }

    public static final class IngredientUseAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static Object enter(@Advice.This Object behavior, @Advice.AllArguments Object[] arguments) {
            BiFunction<Object, Object[], Object> callback = CookeryHooksBridge.ingredientUse;
            return callback != null ? callback.apply(behavior, arguments) : null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object handled, @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) {
            if (handled != null) {
                result = handled;
            }
        }
    }

    public static final class IngredientTailAdvice {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.This Object behavior,
                @Advice.AllArguments Object[] arguments,
                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result
        ) {
            if (!(behavior instanceof PotBehavior) || result != InteractionResult.PASS) {
                return;
            }
            BiFunction<Object, Object[], Object> callback = CookeryHooksBridge.ingredientUse;
            if (callback != null) {
                Object handled = callback.apply(behavior, arguments);
                if (handled != null) {
                    result = handled;
                }
            }
        }
    }

    public static final class IngredientGuardAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.This Object controller, @Advice.Origin("#m") String method) {
            BiFunction<Object, String, Object> callback = CookeryHooksBridge.ingredientGuard;
            return callback != null && Boolean.TRUE.equals(callback.apply(controller, method));
        }
    }

    public static final class IngredientExtractGuardAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.This Object controller, @Advice.Origin("#m") String method) {
            BiFunction<Object, String, Object> callback = CookeryHooksBridge.ingredientGuard;
            return callback != null && Boolean.TRUE.equals(callback.apply(controller, method));
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean blocked, @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) {
            if (blocked) {
                result = Item.empty();
            }
        }
    }

    public static final class RecipeUseAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static Object enter(@Advice.This Object behavior, @Advice.AllArguments Object[] arguments) {
            BiFunction<Object, Object[], Object> callback = CookeryHooksBridge.recipeUse;
            return callback != null ? callback.apply(behavior, arguments) : null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object handled, @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) {
            if (handled != null) {
                result = handled;
            }
        }
    }

    public static final class ChopSoundAdvice {
        @Advice.OnMethodEnter
        public static void enter(
                @Advice.AllArguments Object[] arguments,
                @Advice.Argument(value = 2, readOnly = false, typing = Assigner.Typing.DYNAMIC) Object sound
        ) {
            Function<Object[], Object> callback = CookeryHooksBridge.chopSound;
            if (callback != null) {
                sound = callback.apply(arguments);
            }
        }
    }

    public static final class ChopRecipeAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.AllArguments(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object[] arguments) {
            Function<Object[], Object> callback = CookeryHooksBridge.chopRecipe;
            if (callback != null) {
                arguments = (Object[]) callback.apply(arguments);
            }
        }
    }

    public static final class ChopAdvice {
        @Advice.OnMethodEnter
        public static Object enter(@Advice.This Object controller) {
            Function<Object, Object> callback = CookeryHooksBridge.chopCapture;
            return callback != null ? callback.apply(controller) : null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object commit, @Advice.Return(typing = Assigner.Typing.DYNAMIC) Object result) {
            if (commit instanceof Runnable action && result != null && result.toString().equals("FINISHED")) {
                action.run();
            }
        }
    }

    public static final class FactoryAdvice {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.This Object entity,
                @Advice.FieldValue(value = "controller", readOnly = false, typing = Assigner.Typing.DYNAMIC) Object controller
        ) {
            BiFunction<Object, Object, Object> factory = CookeryHooksBridge.controllerFactory;
            if (factory != null) {
                controller = factory.apply(entity, controller);
            }
        }
    }

    public static final class OilAdvice {
        @Advice.OnMethodEnter
        public static Object enter(@Advice.Argument(1) Object controller, @Advice.Argument(4) Object item) {
            BiFunction<Object, Object, Object> capture = CookeryHooksBridge.oilCapture;
            return capture != null ? capture.apply(controller, item) : null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object commit) {
            if (commit instanceof Runnable action) {
                action.run();
            }
        }
    }

    public static final class ResetAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object controller) {
            Consumer<Object> reset = CookeryHooksBridge.reset;
            if (reset != null) {
                reset.accept(controller);
            }
        }
    }

    public static final class ServeAdvice {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.This Object controller,
                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result
        ) {
            BiFunction<Object, Object, Object> serve = CookeryHooksBridge.serve;
            if (serve != null) {
                result = serve.apply(controller, result);
            }
        }
    }
}
