package ict.minesunshineone.grilling.compat;

import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/** Injected into the server loader; retains only JDK callback interfaces for Cookery advice hooks. */
public final class CookeryHooksBridge {
    public static volatile Function<Object, Object> ingredientKeys;
    public static volatile Function<Object, Object> ingredientKey;
    public static volatile BiFunction<Object, Object[], Object> ingredientUse;
    public static volatile BiFunction<Object, String, Object> ingredientGuard;
    public static volatile BiFunction<Object, Object[], Object> recipeUse;
    public static volatile Function<Object[], Object> chopSound;
    public static volatile Function<Object[], Object> chopRecipe;
    public static volatile Function<Object, Object> chopCapture;
    public static volatile BiFunction<Object, Object, Object> controllerFactory;
    public static volatile BiFunction<Object, Object, Object> oilCapture;
    public static volatile Consumer<Object> reset;
    public static volatile BiFunction<Object, Object, Object> serve;

    private CookeryHooksBridge() {
    }
}
