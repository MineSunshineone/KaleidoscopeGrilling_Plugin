package ict.minesunshineone.grilling.recipe;

import java.util.*;

/** Immutable indexes retain configuration order without expanding ingredient alternatives. */
public final class SkewerIndex {
    private final Map<String, SkewerRecipe> raw = new HashMap<>(), any = new HashMap<>();
    private final Map<String, List<SkewerRecipe>> first = new HashMap<>();
    private final Set<String> ingredients = new HashSet<>(), uncooked = new HashSet<>();
    public SkewerIndex(List<SkewerRecipe> recipes) {
        for (SkewerRecipe recipe : recipes) {
            raw.putIfAbsent(recipe.raw(), recipe); any.putIfAbsent(recipe.raw(), recipe);
            if (!recipe.cooked().isEmpty()) { uncooked.add(recipe.raw()); any.putIfAbsent(recipe.cooked(), recipe); }
            for (Set<String> group : recipe.ingredients()) ingredients.addAll(group);
            for (String id : recipe.ingredients().getFirst()) first.computeIfAbsent(id, unused -> new ArrayList<>()).add(recipe);
        }
        first.replaceAll((id, candidates) -> List.copyOf(candidates));
    }
    public SkewerRecipe match(List<String> input) {
        if (input.isEmpty() || input.size() > 3) return null;
        for (SkewerRecipe recipe : first.getOrDefault(input.getFirst(), List.of())) if (recipe.matches(input)) return recipe;
        return null;
    }
    public boolean accepts(String id) { return ingredients.contains(id); }
    public boolean raw(String id) { return uncooked.contains(id); }
    public boolean skewer(String id) { return any.containsKey(id); }
    public List<Set<String>> ingredients(String id) { SkewerRecipe recipe = raw.get(id); return recipe == null ? List.of() : recipe.ingredients(); }
    public SkewerRecipe display(String id) { return any.get(id); }
    public Collection<SkewerRecipe> recipes() { return List.copyOf(raw.values()); }
}
