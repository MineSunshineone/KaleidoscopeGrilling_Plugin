package ict.minesunshineone.grilling.recipe;

import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.util.*;

/** Source color-grid algorithm; default sprites are sampled at pack generation, not during rendering. */
public final class SkewerPalette {
  private static final int GRID_SIZE=4,CELL_COUNT=16;
  public static final int FALLBACK=0xB86B45;
  public static int[] sample(BufferedImage image, int width, int height, int itemTint) {
    int minX = width / 4;
    int maxX = Math.max(minX + 1, width * 3 / 4);
    int minY = height / 4;
    int maxY = Math.max(minY + 1, height * 3 / 4);
    List<Integer> centerColors = collect(image, minX, maxX, minY, maxY, 0);
    if (centerColors.isEmpty()) {
      minX = 0;
      maxX = width;
      minY = 0;
      maxY = height;
      centerColors = collect(image, minX, maxX, minY, maxY, 0);
    }
    int fallback = centerColors.isEmpty() ? FALLBACK : average(centerColors);
    int medianLuminance = medianLuminance(centerColors);
    int darkCutoff = Math.min(36, Math.max(5, Math.round(medianLuminance * 0.24F)));
    Integer[] sampled = new Integer[CELL_COUNT];

    for (int gridZ = 0; gridZ < GRID_SIZE; gridZ++) {
      // Texture Y grows downward, while the food model's visual bottom is low Z.
      int sourceY = GRID_SIZE - 1 - gridZ;
      int fromY = minY + (maxY - minY) * sourceY / GRID_SIZE;
      int toY = Math.max(fromY + 1, minY + (maxY - minY) * (sourceY + 1) / GRID_SIZE);
      for (int gridX = 0; gridX < GRID_SIZE; gridX++) {
        int fromX = minX + (maxX - minX) * gridX / GRID_SIZE;
        int toX = Math.max(fromX + 1, minX + (maxX - minX) * (gridX + 1) / GRID_SIZE);
        List<Integer> block = collect(image, fromX, toX, fromY, toY, darkCutoff);
        if (block.isEmpty()) block = collect(image, fromX, toX, fromY, toY, 0);
        if (!block.isEmpty()) sampled[gridZ * GRID_SIZE + gridX] = average(block);
      }
    }
    fillTransparentCells(sampled, fallback);
    int[] result = new int[CELL_COUNT];
    for (int i = 0; i < CELL_COUNT; i++) {
      result[i] = itemTint < 0 ? sampled[i] : multiply(sampled[i], itemTint);
    }
    result = quantize(result, 8);
    cleanIsolatedCells(result);
    return result;
  }

  private static List<Integer> collect(
      BufferedImage image, int minX, int maxX, int minY, int maxY, int darkCutoff) {
    List<Integer> colors = new ArrayList<>();
    for (int y = minY; y < Math.min(maxY, image.getHeight()); y++) {
      for (int x = minX; x < Math.min(maxX, image.getWidth()); x++) {
        int abgr = image.getRGB(x, y);
        if ((abgr >>> 24) < 48) continue;
        int rgb = abgr & 0xFFFFFF;
        if (luminance(rgb) >= darkCutoff) colors.add(rgb);
      }
    }
    return colors;
  }

  private static int average(List<Integer> colors) {
    long red = 0;
    long green = 0;
    long blue = 0;
    for (int color : colors) {
      red += color >>> 16 & 0xFF;
      green += color >>> 8 & 0xFF;
      blue += color & 0xFF;
    }
    int size = Math.max(1, colors.size());
    return (int) (red / size) << 16 | (int) (green / size) << 8 | (int) (blue / size);
  }

  private static int medianLuminance(List<Integer> colors) {
    if (colors.isEmpty()) return luminance(FALLBACK);
    int[] values = colors.stream().mapToInt(SkewerPalette::luminance).sorted().toArray();
    return values[values.length / 2];
  }

  private static void fillTransparentCells(Integer[] colors, int fallback) {
    for (int index = 0; index < colors.length; index++) {
      if (colors[index] != null) continue;
      int x = index % GRID_SIZE;
      int z = index / GRID_SIZE;
      int nearest = -1;
      int nearestDistance = Integer.MAX_VALUE;
      for (int candidate = 0; candidate < colors.length; candidate++) {
        if (colors[candidate] == null) continue;
        int distance = Math.abs(x - candidate % GRID_SIZE) + Math.abs(z - candidate / GRID_SIZE);
        if (distance < nearestDistance) {
          nearest = candidate;
          nearestDistance = distance;
        }
      }
      colors[index] = nearest < 0 ? fallback : colors[nearest];
    }
  }

  private static int[] quantize(int[] colors, int maxColors) {
    List<ColorCluster> clusters = new ArrayList<>();
    for (int color : colors) clusters.add(new ColorCluster(color));
    while (clusters.size() > maxColors) {
      int first = 0;
      int second = 1;
      double nearest = Double.MAX_VALUE;
      for (int i = 0; i < clusters.size(); i++) {
        for (int j = i + 1; j < clusters.size(); j++) {
          double distance =
              labDistanceSquared(clusters.get(i).average(), clusters.get(j).average());
          if (distance < nearest) {
            nearest = distance;
            first = i;
            second = j;
          }
        }
      }
      clusters.get(first).merge(clusters.remove(second));
    }
    int[] result = new int[colors.length];
    for (int index = 0; index < colors.length; index++) {
      int nearestColor = clusters.get(0).average();
      double nearest = labDistanceSquared(colors[index], nearestColor);
      for (int i = 1; i < clusters.size(); i++) {
        int candidate = clusters.get(i).average();
        double distance = labDistanceSquared(colors[index], candidate);
        if (distance < nearest) {
          nearest = distance;
          nearestColor = candidate;
        }
      }
      result[index] = nearestColor;
    }
    return result;
  }

  private static void cleanIsolatedCells(int[] colors) {
    int[] original = colors.clone();
    Map<Integer, Integer> frequencies = new HashMap<>();
    for (int color : original) frequencies.merge(color, 1, Integer::sum);
    for (int index = 0; index < original.length; index++) {
      if (frequencies.getOrDefault(original[index], 0) > 1) continue;
      int x = index % GRID_SIZE;
      int z = index / GRID_SIZE;
      Map<Integer, Integer> neighbors = new HashMap<>();
      if (x > 0) neighbors.merge(original[index - 1], 1, Integer::sum);
      if (x + 1 < GRID_SIZE) neighbors.merge(original[index + 1], 1, Integer::sum);
      if (z > 0) neighbors.merge(original[index - GRID_SIZE], 1, Integer::sum);
      if (z + 1 < GRID_SIZE) neighbors.merge(original[index + GRID_SIZE], 1, Integer::sum);
      int majority = original[index];
      int majorityCount = 0;
      for (Map.Entry<Integer, Integer> entry : neighbors.entrySet()) {
        if (entry.getValue() > majorityCount) {
          majority = entry.getKey();
          majorityCount = entry.getValue();
        }
      }
      if (majorityCount >= 2 && labDistanceSquared(original[index], majority) > 30 * 30) {
        colors[index] = majority;
      }
    }
  }

  private static int shadeForFace(int color, int face) {
    float[] factors = {1.05F, 0.75F, 0.80F, 0.90F, 0.88F, 0.84F};
    float strength = Math.clamp(luminance(color) / 90.0F, 0.35F, 1.0F);
    return shade(color, (1.0F + (factors[face] - 1.0F) * strength) * 1.06F);
  }

  private static int stageColor(int stage, boolean cookedIngredients, int rgb, int cell) {
    if (stage == 0) return rgb;
    if (stage == 1) return blend(rgb, 0xFFD06A, 0.16F, 1.08F);
    int x = cell % GRID_SIZE;
    int z = cell / GRID_SIZE;
    boolean edge = x == 0 || x == GRID_SIZE - 1 || z == 0 || z == GRID_SIZE - 1;
    if (stage == 2) return blend(rgb, 0xB96A32, edge ? 0.27F : 0.18F, edge ? 0.96F : 1.0F);
    if (stage == 3) return blend(rgb, 0x9D4825, edge ? 0.40F : 0.28F, edge ? 0.88F : 0.94F);
    if (stage >= 5) return blend(rgb, 0x17110E, edge ? 0.88F : 0.76F, edge ? 0.42F : 0.52F);
    if (cookedIngredients) {
      int glazed = blend(rgb, 0xC84F3B, edge ? 0.04F : 0.08F, 1.02F);
      return blend(glazed, 0x713A22, edge ? 0.14F : 0.06F, edge ? 0.97F : 1.0F);
    }
    int glazed = blend(rgb, 0xB94A35, edge ? 0.10F : 0.16F, 1.0F);
    return blend(glazed, 0x713A22, edge ? 0.34F : 0.18F, edge ? 0.91F : 0.98F);
  }

  private static int luminance(int rgb) {
    return Math.round(
        ((rgb >>> 16) & 0xFF) * 0.2126F + ((rgb >>> 8) & 0xFF) * 0.7152F + (rgb & 0xFF) * 0.0722F);
  }

  private static double labDistanceSquared(int first, int second) {
    double[] a = toLab(first);
    double[] b = toLab(second);
    double dl = a[0] - b[0];
    double da = a[1] - b[1];
    double db = a[2] - b[2];
    return dl * dl + da * da + db * db;
  }

  private static double[] toLab(int rgb) {
    double r = linear((rgb >>> 16 & 0xFF) / 255.0);
    double g = linear((rgb >>> 8 & 0xFF) / 255.0);
    double b = linear((rgb & 0xFF) / 255.0);
    double x = pivotLab((r * 0.4124564 + g * 0.3575761 + b * 0.1804375) / 0.95047);
    double y = pivotLab(r * 0.2126729 + g * 0.7151522 + b * 0.0721750);
    double z = pivotLab((r * 0.0193339 + g * 0.1191920 + b * 0.9503041) / 1.08883);
    return new double[] {116 * y - 16, 500 * (x - y), 200 * (y - z)};
  }

  private static double linear(double value) {
    return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
  }

  private static double pivotLab(double value) {
    return value > 0.008856 ? Math.cbrt(value) : 7.787 * value + 16.0 / 116.0;
  }

  private static int blend(int rgb, int target, float amount, float brightness) {
    int r =
        Math.clamp(
            Math.round(
                (((rgb >>> 16) & 0xFF) * (1 - amount) + ((target >>> 16) & 0xFF) * amount)
                    * brightness),
            0,
            255);
    int g =
        Math.clamp(
            Math.round(
                (((rgb >>> 8) & 0xFF) * (1 - amount) + ((target >>> 8) & 0xFF) * amount)
                    * brightness),
            0,
            255);
    int b =
        Math.clamp(
            Math.round(((rgb & 0xFF) * (1 - amount) + (target & 0xFF) * amount) * brightness),
            0,
            255);
    return r << 16 | g << 8 | b;
  }

  private static int multiply(int first, int second) {
    int r = ((first >>> 16) & 0xFF) * ((second >>> 16) & 0xFF) / 255;
    int g = ((first >>> 8) & 0xFF) * ((second >>> 8) & 0xFF) / 255;
    int b = (first & 0xFF) * (second & 0xFF) / 255;
    return r << 16 | g << 8 | b;
  }

  private static int shade(int rgb, float factor) {
    int r = Math.clamp(Math.round(((rgb >>> 16) & 0xFF) * factor), 0, 255);
    int g = Math.clamp(Math.round(((rgb >>> 8) & 0xFF) * factor), 0, 255);
    int b = Math.clamp(Math.round((rgb & 0xFF) * factor), 0, 255);
    return r << 16 | g << 8 | b;
  }

  private static final class ColorCluster {
    private int count;
    private long red;
    private long green;
    private long blue;

    private ColorCluster(int color) {
      add(color);
    }

    private void add(int color) {
      count++;
      red += (color >>> 16) & 0xFF;
      green += (color >>> 8) & 0xFF;
      blue += color & 0xFF;
    }

    private void merge(ColorCluster other) {
      count += other.count;
      red += other.red;
      green += other.green;
      blue += other.blue;
    }

    private int average() {
      return (int) (red / count) << 16 | (int) (green / count) << 8 | (int) (blue / count);
    }
  }


  public static List<Integer> colors(List<int[]> palettes,int stage,boolean cookedIngredients) {
    if(stage<0||stage>5||palettes.size()>3||palettes.stream().anyMatch(palette->palette.length!=16))throw new IllegalArgumentException("Invalid skewer visual palette");
    Integer[] colors=new Integer[352];Arrays.fill(colors,0xFFFFFF);
    for(int slot=0;slot<palettes.size();slot++)for(int face=0;face<6;face++)for(int cell=0;cell<16;cell++)colors[slot*128+face*16+cell]=stageColor(stage,cookedIngredients,shadeForFace(palettes.get(slot)[cell],face),cell);
    return List.of(colors);
  }
  public static void main(String[] args)throws Exception {
    if(args.length!=1)throw new IllegalArgumentException("Expected sprite manifest");
    for(String line:Files.readAllLines(Path.of(args[0]))) {
      String[] row=line.split("\t");if(row.length!=5)throw new IllegalArgumentException("Invalid sprite row");
      var image=ImageIO.read(Path.of(row[1]).toFile());if(image==null)throw new IllegalArgumentException("Invalid sprite image");
      int[] colors=sample(image,Integer.parseInt(row[2]),Integer.parseInt(row[3]),Integer.parseInt(row[4]));
      System.out.print(row[0]);for(int color:colors)System.out.print(","+color);System.out.println();
    }
  }
  private SkewerPalette(){ }
}
