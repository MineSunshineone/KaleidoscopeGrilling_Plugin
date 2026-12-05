package ict.minesunshineone.grilling.recipe;

import java.util.List;

/** Pot reset clears seasoning; the upstream stockpot deliberately retains it between batches. */
public final class CookerySeasoningState {
    private String oil = "";
    private List<String> seasoning = List.of();
    public String oil() { return oil; }
    public List<String> seasoning() { return seasoning; }
    public void oil(String value) {
        if (!value.equals("default")) OilPotState.Type.of(value);
        oil = value;
    }
    public void seasoning(List<String> values) {
        if (values.size() > SeasoningRules.CAPACITY || values.stream().anyMatch(value -> !value.matches("[a-z0-9_]+:[a-z0-9_./-]+")))
            throw new IllegalArgumentException("Invalid saved cookery seasoning");
        seasoning = List.copyOf(values);
    }
    public void resetPot() { oil = ""; seasoning = List.of(); }
    public static long bucketHeat(long expiry) { return expiry - Math.floorMod(expiry, 100); }
}
