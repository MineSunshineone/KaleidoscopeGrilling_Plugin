package ict.minesunshineone.grilling.recipe;

public enum SkewerEatingProfile {
    ONE(90),TWO(90),THREE(100),THREE_ALT(90),THREE_RANDOM(100),FOUR(90);
    public final int ticks;
    SkewerEatingProfile(int ticks){this.ticks=ticks;}
    public SkewerEatingProfile choose(boolean first){return this==THREE_RANDOM?(first?THREE:THREE_ALT):this;}
    public String sound(){return switch(this){case ONE->"one_skewer_eat";case TWO->"two_skewer_eat";case FOUR->"four_skewer_eat";default->"three_skewer_eat";};}
    public long soundNanos(){return switch(this){case ONE->4_560_000_000L;case TWO->4_536_000_000L;default->6_048_000_000L;};}
    public static java.util.List<Boolean> restoreFlags(java.util.List<Boolean> current,int before,boolean expected){
        if(before!=0&&before!=4&&before!=5&&before!=6||current.isEmpty()||current.getFirst()!=expected)return null;
        var restored=new java.util.ArrayList<>(current);int original=before&3;
        if(original==0&&restored.size()==1)restored.clear();else restored.set(0,original==2);
        return restored;
    }
}
