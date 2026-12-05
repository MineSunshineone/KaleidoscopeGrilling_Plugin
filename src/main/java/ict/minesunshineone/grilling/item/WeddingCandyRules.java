package ict.minesunshineone.grilling.item;

import java.time.*;
import java.util.*;

/** Source daily online counter. */
public final class WeddingCandyRules {
    public record Progress(String tracking,int seconds,String claimed){
        public Progress{Objects.requireNonNull(tracking);Objects.requireNonNull(claimed);if(seconds<0)throw new IllegalArgumentException("Negative online seconds");}
    }
    public record Window(LocalDate start,LocalDate end,ZoneId zone){
        public Window{Objects.requireNonNull(start);Objects.requireNonNull(end);Objects.requireNonNull(zone);if(end.isBefore(start))throw new IllegalArgumentException("Reversed candy event dates");}
        public boolean active(LocalDate day){return !day.isBefore(start)&&!day.isAfter(end);}
        public Progress second(LocalDate day,Progress before){
            String today=day.toString();if(!active(day)||today.equals(before.claimed))return before;
            int seconds=today.equals(before.tracking)?before.seconds:0;
            return new Progress(today,Math.min(day.getDayOfMonth()*60,seconds+Math.min(1,Integer.MAX_VALUE-seconds)),before.claimed);
        }
        public boolean due(LocalDate day,Progress state){return active(day)&&day.toString().equals(state.tracking)&&!day.toString().equals(state.claimed)&&state.seconds>=day.getDayOfMonth()*60;}
    }
    private WeddingCandyRules(){ }
}
