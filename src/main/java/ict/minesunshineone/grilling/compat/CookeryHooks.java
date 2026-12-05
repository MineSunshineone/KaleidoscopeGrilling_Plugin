package ict.minesunshineone.grilling.compat;

import net.kaleidoscope.cookery.block.behavior.PotBehavior;
import net.kaleidoscope.cookery.block.behavior.ChoppingBoardBehavior;
import net.kaleidoscope.cookery.block.behavior.StockpotBehavior;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Only the absent kitchen extension points are hooked; the CE controller contract owns storage/ticking. */
public final class CookeryHooks implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    public CookeryHooks() {
        final Method choppingCommit;
        try {
            PotBehavior.class.getDeclaredMethod("createBlockEntityController", BlockEntity.class);
            StockpotBehavior.class.getDeclaredMethod("createBlockEntityController", BlockEntity.class);
            PotBehavior.class.getDeclaredMethod("handleRecipe",net.momirealms.craftengine.core.world.context.UseOnContext.class,PotController.class,net.momirealms.craftengine.core.entity.player.Player.class,net.momirealms.craftengine.core.entity.player.InteractionHand.class,net.momirealms.craftengine.core.item.Item.class,boolean.class);
            StockpotBehavior.class.getDeclaredMethod("handleRecipe",StockpotController.class,net.momirealms.craftengine.core.entity.player.Player.class,net.momirealms.craftengine.core.entity.player.InteractionHand.class,net.momirealms.craftengine.core.item.Item.class);
            net.kaleidoscope.cookery.util.RecipeUtils.class.getMethod("setSourceRecipeItem",org.bukkit.inventory.ItemStack.class,net.kaleidoscope.cookery.recipe.ApplianceType.class,net.momirealms.craftengine.core.util.Key.class,java.util.List.class);
            PotController.class.getDeclaredMethod("resetPot");
            PotController.class.getDeclaredMethod("peekResult");
            StockpotController.class.getDeclaredMethod("peekResult");
            StockpotController.class.getDeclaredMethod("takeOutResult");
            choppingCommit = choppingCommitMethod(ChoppingBoardController.class);
            ChoppingBoardBehavior.class.getDeclaredMethod("playSound",net.momirealms.craftengine.core.world.World.class,net.momirealms.craftengine.core.world.Vec3d.class,net.momirealms.craftengine.core.util.Key.class,float.class);
            ChoppingBoardController.class.getDeclaredMethod("placedItem");
            ChoppingBoardRecipe.class.getDeclaredConstructor(net.momirealms.craftengine.core.util.Key.class,net.momirealms.craftengine.core.util.Key.class,int.class,java.util.List.class,net.kaleidoscope.cookery.recipe.ChoppingMode.class,java.util.List.class,java.util.List.class);
            for (String method : new String[]{"handleAddOil", "handleAddOilWithPot", "handleAddOilWithShovel"}) {
                if (java.util.Arrays.stream(PotBehavior.class.getDeclaredMethods()).noneMatch(value -> value.getName().equals(method) && value.getParameterCount() == 6))
                    throw new NoSuchMethodException(method);
            }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Kitchen extension methods have changed", error); }
        Instrumentation agent;
        try { agent = ByteBuddyAgent.getInstrumentation(); }
        catch (IllegalStateException unavailable) { agent = ByteBuddyAgent.install(); }
        instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>(); Set<String> transformed = ConcurrentHashMap.newKeySet();
        transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded,
                                                          net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamicType) { transformed.add(type.getName()); }
                })
                .type(namedOneOf(BlockEntity.class.getName(), PotBehavior.class.getName(), PotController.class.getName(), StockpotController.class.getName(),ChoppingBoardController.class.getName(),ChoppingBoardRecipe.class.getName(),ChoppingBoardBehavior.class.getName(),StockpotBehavior.class.getName(),net.kaleidoscope.cookery.recipe.FoodRecipeRegistry.class.getName()))
                .transform((builder, type, loader, module, domain) -> {
                    if(type.getName().equals(net.kaleidoscope.cookery.recipe.FoodRecipeRegistry.class.getName()))return builder
                            .visit(Advice.to(IngredientKeysAdvice.class).on(named("findExact").and(isStatic()).and(takesArguments(4))))
                            .visit(Advice.to(IngredientPlanKeysAdvice.class).on(namedOneOf("planFlex","cookFlex").and(takesArgument(1,java.util.List.class))))
                            .visit(Advice.to(IngredientAllowedKeyAdvice.class).on(named("isAllowed").and(takesArguments(2))));
                    if(type.getName().equals(ChoppingBoardBehavior.class.getName()))return builder.visit(Advice.to(ChopSoundAdvice.class).on(named("playSound").and(takesArguments(4))));
                    if(type.getName().equals(ChoppingBoardRecipe.class.getName()))return builder.visit(Advice.to(ChopRecipeAdvice.class).on(isConstructor().and(takesArguments(7))));
                    if(type.getName().equals(ChoppingBoardController.class.getName()))return builder.visit(Advice.to(ChopAdvice.class).on(is(choppingCommit)));
                    if (type.getName().equals(PotController.class.getName())) return builder
                            .visit(Advice.to(IngredientGuardAdvice.class).on(namedOneOf("addIngredient","loadCustomData")))
                            .visit(Advice.to(IngredientExtractGuardAdvice.class).on(named("extractItem")))
                            .visit(Advice.to(ResetAdvice.class).on(named("resetPot").and(takesArguments(0))))
                            .visit(Advice.to(ServeAdvice.class).on(named("peekResult").and(takesArguments(0))));
                    if (type.getName().equals(StockpotController.class.getName())) return builder
                            .visit(Advice.to(IngredientGuardAdvice.class).on(namedOneOf("addIngredient","loadCustomData")))
                            .visit(Advice.to(IngredientExtractGuardAdvice.class).on(named("extractIngredient")))
                            .visit(Advice.to(ServeAdvice.class).on(namedOneOf("peekResult", "takeOutResult").and(takesArguments(0))));
                    if (type.getName().equals(BlockEntity.class.getName())) return builder.visit(Advice.to(FactoryAdvice.class).on(isConstructor()));
                    return builder.visit(Advice.to(RecipeUseAdvice.class).on(named("handleRecipe")))
                            .visit(Advice.to(IngredientUseAdvice.class).on(namedOneOf("handleAddIngredient","handleTakeIngredient","handleIngredient")))
                            .visit(Advice.to(IngredientTailAdvice.class).on(named("useOnBlock").and(takesArguments(2))))
                            .visit(Advice.to(OilAdvice.class)
                            .on(namedOneOf("handleAddOil", "handleAddOilWithPot", "handleAddOilWithShovel").and(takesArguments(6))));
                }).installOn(instrumentation);
        if (failure.get() != null || transformed.size() != 9) {
            transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Kitchen controller hooks were not fully installed: " + transformed, failure.get());
        }
    }
    /** Advise only the implementation: the newer zero-argument method delegates to cut(int). */
    static Method choppingCommitMethod(Class<?> controller) throws NoSuchMethodException {
        try {
            return controller.getDeclaredMethod("cut", int.class);
        } catch (NoSuchMethodException legacy) {
            return controller.getDeclaredMethod("cut");
        }
    }

    public static final class IngredientKeysAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.Argument(value=2,readOnly=false,typing=Assigner.Typing.DYNAMIC) Object inputs)throws ReflectiveOperationException{
            boolean contains=false;for(Object value:(java.util.List<?>)inputs){var id=(net.momirealms.craftengine.core.util.Key)value;if(id.namespace().equals("kaleidoscope_grilling")&&id.value().equals("vinegar_ingredient")){contains=true;break;}}if(!contains)return;
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return;
            Object callback=plugin.getClass().getMethod("ictCookeryIngredientKeys").invoke(plugin);if(callback instanceof Function<?,?>)inputs=((Function<Object,Object>)callback).apply(inputs);
        }
    }
    public static final class IngredientPlanKeysAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.Argument(value=1,readOnly=false,typing=Assigner.Typing.DYNAMIC) Object inputs)throws ReflectiveOperationException{
            boolean contains=false;for(Object value:(java.util.List<?>)inputs){var id=(net.momirealms.craftengine.core.util.Key)value;if(id.namespace().equals("kaleidoscope_grilling")&&id.value().equals("vinegar_ingredient")){contains=true;break;}}if(!contains)return;
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return;
            Object callback=plugin.getClass().getMethod("ictCookeryIngredientKeys").invoke(plugin);if(callback instanceof Function<?,?>)inputs=((Function<Object,Object>)callback).apply(inputs);
        }
    }
    public static final class IngredientAllowedKeyAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.Argument(value=1,readOnly=false,typing=Assigner.Typing.DYNAMIC) Object value)throws ReflectiveOperationException{
            var id=(net.momirealms.craftengine.core.util.Key)value;if(!id.namespace().equals("kaleidoscope_grilling")||!id.value().equals("vinegar_ingredient"))return;
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return;
            Object callback=plugin.getClass().getMethod("ictCookeryIngredientKey").invoke(plugin);if(callback instanceof Function<?,?>)value=((Function<Object,Object>)callback).apply(value);
        }
    }
    public static final class IngredientUseAdvice {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class)
        public static Object enter(@Advice.This Object behavior,@Advice.AllArguments Object[] arguments)throws ReflectiveOperationException{
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return null;
            Object callback=plugin.getClass().getMethod("ictCookeryIngredientUse").invoke(plugin);return callback instanceof BiFunction<?,?,?>?((BiFunction<Object,Object[],Object>)callback).apply(behavior,arguments):null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object handled,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object result){if(handled!=null)result=handled;}
    }
    public static final class IngredientTailAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object behavior,@Advice.AllArguments Object[] arguments,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object result)throws ReflectiveOperationException{
            if(!(behavior instanceof net.kaleidoscope.cookery.block.behavior.PotBehavior)||result!=net.momirealms.craftengine.core.entity.player.InteractionResult.PASS)return;
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return;
            Object callback=plugin.getClass().getMethod("ictCookeryIngredientUse").invoke(plugin);if(callback instanceof BiFunction<?,?,?>){Object handled=((BiFunction<Object,Object[],Object>)callback).apply(behavior,arguments);if(handled!=null)result=handled;}
        }
    }
    public static final class IngredientGuardAdvice {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.This Object controller,@Advice.Origin("#m") String method)throws ReflectiveOperationException{
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return false;
            Object callback=plugin.getClass().getMethod("ictCookeryIngredientGuard").invoke(plugin);return callback instanceof BiFunction<?,?,?>&&Boolean.TRUE.equals(((BiFunction<Object,String,Object>)callback).apply(controller,method));
        }
    }
    public static final class IngredientExtractGuardAdvice {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.This Object controller,@Advice.Origin("#m") String method)throws ReflectiveOperationException{
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return false;
            Object callback=plugin.getClass().getMethod("ictCookeryIngredientGuard").invoke(plugin);return callback instanceof BiFunction<?,?,?>&&Boolean.TRUE.equals(((BiFunction<Object,String,Object>)callback).apply(controller,method));
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean blocked,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object result){if(blocked)result=net.momirealms.craftengine.core.item.Item.empty();}
    }
    public static final class RecipeUseAdvice {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class)
        public static Object enter(@Advice.This Object behavior,@Advice.AllArguments Object[] arguments)throws ReflectiveOperationException{
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return null;
            Object callback=plugin.getClass().getMethod("ictCookeryRecipeUse").invoke(plugin);
            return callback instanceof BiFunction<?,?,?>?((BiFunction<Object,Object[],Object>)callback).apply(behavior,arguments):null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object handled,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object result){if(handled!=null)result=handled;}
    }
    public static final class ChopSoundAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.AllArguments Object[] arguments,@Advice.Argument(value=2,readOnly=false,typing=Assigner.Typing.DYNAMIC) Object sound)throws ReflectiveOperationException{
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return;
            Object callback=plugin.getClass().getMethod("ictCookeryChopSound").invoke(plugin);
            if(callback instanceof Function<?,?>)sound=((Function<Object[],Object>)callback).apply(arguments);
        }
    }
    public static final class ChopRecipeAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.AllArguments(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object[] arguments)throws ReflectiveOperationException{
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return;
            Object callback=plugin.getClass().getMethod("ictCookeryChopRecipe").invoke(plugin);
            if(callback instanceof Function<?,?>)arguments=(Object[])((Function<Object[],Object>)callback).apply(arguments);
        }
    }
    public static final class ChopAdvice {
        @Advice.OnMethodEnter
        public static Object enter(@Advice.This Object controller)throws ReflectiveOperationException{
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return null;
            Object callback=plugin.getClass().getMethod("ictCookeryChopCapture").invoke(plugin);
            return callback instanceof Function<?,?>?((Function<Object,Object>)callback).apply(controller):null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object commit,@Advice.Return(typing=Assigner.Typing.DYNAMIC) Object result){
            if(commit instanceof Runnable action&&result!=null&&result.toString().equals("FINISHED"))action.run();
        }
    }
    @Override public void close() {
        if (!transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) throw new IllegalStateException("Kitchen hook reset rejected");
    }
    public static final class FactoryAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"unchecked", "rawtypes"})
        public static void exit(@Advice.This Object entity, @Advice.FieldValue(value = "controller", readOnly = false, typing = Assigner.Typing.DYNAMIC) Object controller) throws ReflectiveOperationException {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");
            if (plugin == null) return;
            Object callback = plugin.getClass().getMethod("ictCookeryControllerFactory").invoke(plugin);
            if (callback instanceof BiFunction factory) controller = factory.apply(entity, controller);
        }
    }
    public static final class OilAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"unchecked", "rawtypes"})
        public static Object enter(@Advice.Argument(1) Object controller, @Advice.Argument(4) Object item) throws ReflectiveOperationException {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");
            if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin.getClass().getMethod("ictCookeryOilCapture").invoke(plugin);
            return callback instanceof BiFunction capture ? capture.apply(controller, item) : null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object commit) { if (commit instanceof Runnable action) action.run(); }
    }
    public static final class ResetAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"unchecked", "rawtypes"})
        public static void exit(@Advice.This Object controller) throws ReflectiveOperationException {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");
            if (plugin == null || !plugin.isEnabled()) return;
            Object callback = plugin.getClass().getMethod("ictCookeryReset").invoke(plugin);
            if (callback instanceof Consumer reset) reset.accept(controller);
        }
    }
    public static final class ServeAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"unchecked", "rawtypes"})
        public static void exit(@Advice.This Object controller, @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) throws ReflectiveOperationException {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");
            if (plugin == null || !plugin.isEnabled()) return;
            Object callback = plugin.getClass().getMethod("ictCookeryServe").invoke(plugin);
            if (callback instanceof BiFunction serve) result = serve.apply(controller, result);
        }
    }
}
