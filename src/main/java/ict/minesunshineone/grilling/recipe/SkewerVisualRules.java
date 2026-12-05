package ict.minesunshineone.grilling.recipe;

public final class SkewerVisualRules {
    private SkewerVisualRules(){ }
    public static int stage(int phase,int flips){if(phase<0||phase>3||flips<0||flips>4)throw new IllegalArgumentException("Invalid grill phase");return phase==0?0:phase==1?Math.min(4,1+flips):phase==2?4:5;}
    public static int variant(int value){return value>=4&&value<10?(value-4)%3+1:value>=1&&value<=3?value:0;}
    public static <T> java.util.List<T> prefix(java.util.List<T> previous,java.util.List<T> owned){var next=new java.util.ArrayList<>(owned);if(previous.size()>owned.size())next.addAll(previous.subList(owned.size(),previous.size()));return next;}
    public static int state(String id,int ingredients,int[] variants) {
        if(ingredients<0||ingredients>3||variants.length>3)throw new IllegalArgumentException("Invalid skewer visual size");
        String canonical=id.equals("kaleidoscope_grilling:raw_secret_skewer")?"kaleidoscope_grilling:secret_skewer":id;
        int colon=canonical.indexOf(':');if(colon<1)throw new IllegalArgumentException("Invalid item identifier");
        int hash=31*canonical.substring(0,colon).hashCode()+canonical.substring(colon+1).hashCode(),state=0;
        for(int slot=0;slot<3;slot++){int value=variants.length==0?slot<ingredients?1+Math.floorMod(hash+slot*31,3):0:slot<variants.length?variant(variants[slot]):0;state=state*4+value;}
        return state;
    }
}
