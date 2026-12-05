package ict.minesunshineone.grilling.item;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import java.util.*;

/** A vanilla lore layout for the source's recipe tooltip component. */
public final class SkewerBookTooltipText {
    private static final String MARKER="kaleidoscope_grilling:recipe_preview_v1";
    private SkewerBookTooltipText(){ }
    private static Component label(String key,String fallback){return Component.translatable().key(key).fallback(fallback).color(NamedTextColor.GRAY).build();}
    public static List<Component> preview(List<Component> inputs,Component output){
        if(inputs.isEmpty()||output==null)return List.of();
        Component ingredients=label("tooltip.kaleidoscope_cookery.recipe_item.ingredient","原料：");
        for(var input:inputs)ingredients=ingredients.append(input);
        ingredients=ingredients.append(Component.text(" "));
        return List.of(label("jei.kaleidoscope_cookery.strict_recipe","严格配方"),Component.text(" "),ingredients,
                label("tooltip.kaleidoscope_cookery.recipe_item.output","产物：").append(output),Component.text(" "))
                .stream().map(line->line.insertion(MARKER).decoration(TextDecoration.ITALIC,false)).toList();
    }
    public static List<Component> merge(List<Component> current,List<Component> preview,List<Component> legacyIngredients){
        var remaining=new ArrayList<Component>();for(var line:current)if(!MARKER.equals(line.insertion()))remaining.add(line);
        var usage=List.of(Component.translatable("tooltip.kaleidoscope_grilling.recipe_book.usage").color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC,false),
                Component.translatable("tooltip.kaleidoscope_grilling.recipe_book.wall_usage").color(NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC,false));
        // Only remove the exact old generated ingredient suffix, never arbitrary custom lore.
        if(!legacyIngredients.isEmpty()&&remaining.size()>=2+legacyIngredients.size()&&remaining.subList(0,2).equals(usage)&&remaining.subList(2,2+legacyIngredients.size()).equals(legacyIngredients))remaining.subList(2,2+legacyIngredients.size()).clear();
        var result=new ArrayList<Component>(preview);result.addAll(remaining);return List.copyOf(result);
    }
}
