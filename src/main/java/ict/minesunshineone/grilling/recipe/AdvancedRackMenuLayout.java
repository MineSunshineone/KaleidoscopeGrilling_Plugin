package ict.minesunshineone.grilling.recipe;

import java.util.List;

/** Vanilla chest slots have fixed client coordinates; storage remains nine physical compartments. */
public final class AdvancedRackMenuLayout {
    public static final int SIZE=54,DEPOSIT=22;
    public static final List<Integer> STORAGE=List.of(0,2,4,6,8,36,38,41,43);
    public static final List<Integer> FILTERS=List.of(9,11,13,15,17,45,47,50,52);
    private static final int[] CELLS=new int[SIZE],PREVIEWS=new int[SIZE];
    static{java.util.Arrays.fill(CELLS,-1);java.util.Arrays.fill(PREVIEWS,-1);for(int i=0;i<9;i++){CELLS[STORAGE.get(i)]=i;PREVIEWS[FILTERS.get(i)]=i;}}
    private AdvancedRackMenuLayout(){ }
    public static int storage(int raw){return raw<0||raw>=SIZE?-1:CELLS[raw];}
    public static int filter(int raw){return raw<0||raw>=SIZE?-1:PREVIEWS[raw];}
    public static boolean readonly(int raw){return raw>=0&&raw<SIZE&&storage(raw)<0;}
}
