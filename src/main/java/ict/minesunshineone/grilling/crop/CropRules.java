package ict.minesunshineone.grilling.crop;

public final class CropRules {
    private CropRules() { }

    /** Soil: -1 means no farmland, 0 dry, positive hydrated; both grids are 3 by 3. */
    public static int growthBound(int[] soil, boolean[] sameCrop) {
        if (soil.length != 9 || sameCrop.length != 9) throw new IllegalArgumentException("Expected 3x3 crop grids");
        float speed = 1;
        for (int i = 0; i < 9; i++) {
            float bonus = soil[i] < 0 ? 0 : soil[i] == 0 ? 1 : 3;
            speed += i == 4 ? bonus : bonus / 4;
        }
        if ((sameCrop[1] || sameCrop[7]) && (sameCrop[3] || sameCrop[5])
                || sameCrop[0] || sameCrop[2] || sameCrop[6] || sameCrop[8]) speed /= 2;
        return (int) (25 / speed) + 1;
    }
}
