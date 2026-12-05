package ict.minesunshineone.grilling.item;

import java.util.*;

public record GrillingAdvancementRules(List<Inventory> inventory,Set<String> feast,Set<String> base,int fullBottle,Map<String,String> shaking) {
    private static final String NS="kaleidoscope_grilling:";
    public record Inventory(String advancement,Set<String> items,boolean netherOnly){
        public Inventory{items=Set.copyOf(items);if(items.isEmpty())throw new IllegalArgumentException("Empty advancement inventory selector");}
        public boolean matches(Set<String> held,boolean nether){return (!netherOnly||nether)&&!Collections.disjoint(items,held);}
    }
    public record Food(Set<String> eaten,List<String> awards){ }
    public GrillingAdvancementRules{inventory=List.copyOf(inventory);feast=feast.stream().map(value->{if(!value.startsWith(NS))throw new IllegalArgumentException("Expected source feast item");return value.substring(NS.length());}).collect(java.util.stream.Collectors.toUnmodifiableSet());base=Set.copyOf(base);shaking=Map.copyOf(shaking);if(base.isEmpty()||fullBottle<1||fullBottle>8)throw new IllegalArgumentException("Invalid seasoning advancement selectors");}
    public Food food(String id,boolean hot,Set<String> eaten){
        if(!id.startsWith(NS))return new Food(eaten,List.of());
        // The source uses one secret_skewer item; the port has separate raw/cooked model IDs.
        String path=id.substring(NS.length());if(path.equals("raw_secret_skewer"))path="secret_skewer";
        var awards=new ArrayList<String>();if(hot&&(path.startsWith("grilled_")||path.equals("secret_skewer")))awards.add("eat_it_hot");
        if(path.equals("raw_caterpillar_skewer"))awards.add("mental_preparation_failed");
        if(feast.contains(path)){if(!eaten.contains(path)){var next=new HashSet<>(eaten);next.add(path);eaten=Set.copyOf(next);}if(eaten.containsAll(feast))awards.add("fireworks_feast");}
        return new Food(eaten,List.copyOf(awards));
    }
    public List<String> added(List<String> ingredients){var result=new ArrayList<String>();if(ingredients.containsAll(base))result.add("three_flavors_base");if(ingredients.size()>=fullBottle)result.add("world_in_a_bottle");return List.copyOf(result);}
    public List<String> shaken(List<String> ingredients){return shaking.entrySet().stream().filter(entry->ingredients.contains(entry.getKey())).map(Map.Entry::getValue).distinct().sorted().toList();}
}
