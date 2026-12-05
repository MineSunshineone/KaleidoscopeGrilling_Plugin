package ict.minesunshineone.grilling.recipe;

import java.util.*;

/** The source reserves inventory slots in order; it does not backtrack overlapping selectors. */
public final class SkewerBookRules {
    private SkewerBookRules() { }
    public record Reservation(Map<Integer, Integer> amounts, int missing) {
        public Reservation { amounts = Map.copyOf(amounts); }
        public boolean complete() { return missing < 0; }
    }
    public static Reservation reserve(List<Set<String>> ingredients, List<String> inventory, List<Integer> counts, int selected) {
        if (ingredients.isEmpty() || ingredients.size() > 3 || inventory.size() != counts.size() || inventory.size() > 41)
            throw new IllegalArgumentException("Invalid skewer recipe inventory");
        Map<Integer, Integer> reserved = new LinkedHashMap<>();
        for (int ingredient = 0; ingredient < ingredients.size(); ingredient++) {
            boolean found = false;
            for (int slot = 0; slot < inventory.size(); slot++) {
                if (slot == selected || slot == 40) continue;
                int taken = reserved.getOrDefault(slot, 0);
                if (counts.get(slot) > taken && ingredients.get(ingredient).contains(inventory.get(slot))) {
                    reserved.put(slot, taken + 1); found = true; break;
                }
            }
            if (!found) return new Reservation(Map.of(), ingredient);
        }
        return new Reservation(reserved, -1);
    }
}
