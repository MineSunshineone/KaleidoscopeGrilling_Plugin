package ict.minesunshineone.grilling.recipe;

import java.util.List;
import java.util.Set;

public final class SeasoningRules {
    public static final int CAPACITY = 8, MAX_USES = 16;
    private SeasoningRules() { }
    public static boolean hasBase(List<String> ingredients, Set<String> required) { return !required.isEmpty() && ingredients.containsAll(required); }
    public static int remainingLayers(int used) { return Math.min(8, (MAX_USES - Math.clamp(used, 0, MAX_USES) + 1) / 2); }
    public static int multiplier(long durationIngredients) { return durationIngredients >= 4 ? 4 : durationIngredients > 0 ? 2 : 1; }
    public static int amplifier(long ingredients) { return ingredients >= 4 ? 1 : 0; }
    public static int usedAfter(int used, int affected) {
        if (used < 0 || used > MAX_USES || affected < 1 || affected > MAX_USES - used) throw new IllegalArgumentException("Not enough seasoning for this operation");
        return used + affected;
    }
}
