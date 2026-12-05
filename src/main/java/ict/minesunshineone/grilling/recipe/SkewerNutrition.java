package ict.minesunshineone.grilling.recipe;

import java.util.List;

/** Nutrition and actual saturation points, matching SecretSkewerItem's weighted formula. */
public record SkewerNutrition(int nutrition, double saturation) {
    public static SkewerNutrition combine(List<SkewerNutrition> values, boolean duplicate, boolean cooked) {
        int total = values.stream().mapToInt(SkewerNutrition::nutrition).sum();
        if (total <= 0) return new SkewerNutrition(1, 0);
        float coefficient = 0.6f * (duplicate ? 0.8f : 1f);
        int nutrition = Math.max(1, (int) Math.floor(total * coefficient));
        double modifier = values.stream().mapToDouble(SkewerNutrition::saturation).sum() * 0.5 / total;
        if (!cooked) { nutrition = Math.max(1, (int) Math.floor(nutrition * 0.5)); modifier *= 0.5; }
        return new SkewerNutrition(nutrition, nutrition * 2 * modifier);
    }
}
