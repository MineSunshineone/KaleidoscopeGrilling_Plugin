package ict.minesunshineone.kaleidoscope.effect;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import java.text.*;
import java.util.*;

/** Shared vanilla-style status names, durations and attribute lines. */
public final class EffectTooltipText {
    public record Bonus(String name,double amount,int operation){ }
    public record Effect(String id,int ticks,int amplifier,boolean harmful,List<Bonus> bonuses){ }
    private EffectTooltipText(){ }
    private static Component plain(Component value){return value.decoration(TextDecoration.ITALIC,false);}
    public static List<Component> effects(List<Effect> effects){
        var lines=new ArrayList<Component>();var bonuses=new ArrayList<Bonus>();
        for(var effect:effects){
            Component name=Component.translatable("effect."+effect.id.replace(':','.'));
            if(effect.amplifier>0)name=Component.translatable("potion.withAmplifier",name,Component.translatable("potion.potency."+effect.amplifier));
            if(effect.ticks>20)name=Component.translatable("potion.withDuration",name,Component.text(duration(effect.ticks)));
            lines.add(plain(name.color(effect.harmful?NamedTextColor.RED:NamedTextColor.BLUE)));bonuses.addAll(effect.bonuses);
        }
        if(!bonuses.isEmpty()){
            lines.add(Component.empty());lines.add(plain(Component.translatable("potion.whenDrank").color(NamedTextColor.DARK_PURPLE)));
            var format=new DecimalFormat("#.##",DecimalFormatSymbols.getInstance(Locale.ROOT));
            for(var bonus:bonuses)if(bonus.amount!=0){
                double amount=Math.abs(bonus.amount)*(bonus.operation==0?1:100);
                lines.add(plain(Component.translatable("attribute.modifier."+(bonus.amount>0?"plus.":"take.")+bonus.operation,
                        Component.text(format.format(amount)),Component.translatable(bonus.name)).color(bonus.amount>0?NamedTextColor.BLUE:NamedTextColor.RED)));
            }
        }
        return List.copyOf(lines);
    }
    public static String duration(int ticks){int seconds=ticks/20;return seconds/60+":"+String.format(Locale.ROOT,"%02d",seconds%60);}
}
