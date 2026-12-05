package ict.minesunshineone.grilling.recipe;

import ict.minesunshineone.grilling.item.BowlFoods;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Patch owned legacy recipe files before CE reads them, retaining byte-exact backups. */
public final class BowlFoodMigration {
    private static final String PEPPER_HONEY="kaleidoscope_grilling:pepper_honey";
    private static final List<String> PEPPER_HONEY_COST=List.of("kaleidoscope_grilling:sichuan_pepper",
            "kaleidoscope_grilling:sichuan_pepper","kaleidoscope_grilling:sichuan_pepper","minecraft:honey_bottle");
    private BowlFoodMigration() { }
    public static int apply(Path pack) throws IOException {
        Path root = pack.toRealPath(); int changed = 0;
        for (String relative : List.of("configuration/recipe/crafting.yml", "configuration/compat/cookery.yml", "configuration/compat/grilling_bowls.yml")) {
            Path file = root.resolve(relative).normalize();
            if (!file.startsWith(root)) throw new IOException("Bowl migration path escapes the content pack");
            if (!Files.exists(file)) continue;
            if (!file.toRealPath().startsWith(root)) throw new IOException("Bowl migration target points outside the content pack");
            byte[] original = Files.readAllBytes(file);
            var yaml = ict.minesunshineone.kaleidoscope.util.CeYaml.load(new String(original, StandardCharsets.UTF_8));
            boolean update = false;
            ConfigurationSection recipes = yaml.getConfigurationSection("recipes");
            if (recipes != null) for (String id : recipes.getKeys(false)) {
                ConfigurationSection recipe = recipes.getConfigurationSection(id); if (recipe == null || !BowlFoods.IDS.contains(result(recipe))) continue;
                String type = recipe.getString("type", ""); type = type.substring(type.lastIndexOf(':') + 1);
                if (!type.equals("shapeless") && !type.equals("shapeless_transform")) continue;
                List<?> ingredients = recipe.getList("ingredients");
                if (PEPPER_HONEY.equals(result(recipe))) {
                    // It still returns a bowl on eating; that never made a bowl a source crafting input.
                    var former=new ArrayList<>(PEPPER_HONEY_COST);former.add("minecraft:bowl");
                    var output=recipe.getConfigurationSection("result");
                    if (id.equals(PEPPER_HONEY) && type.equals("shapeless") && former.equals(ingredients)
                            && output!=null && output.getInt("count",1)==1 && output.getKeys(false).equals(Set.of("id","count"))
                            && recipe.getKeys(false).equals(Set.of("type","ingredients","result"))) {
                        recipe.set("ingredients",PEPPER_HONEY_COST);update=true;
                    }
                    continue;
                }
                if (ingredients == null || ingredients.isEmpty() || ingredients.stream().anyMatch(BowlFoodMigration::bowl)) continue;
                var fixed = new ArrayList<Object>(ingredients); fixed.add("minecraft:bowl"); recipe.set("ingredients", fixed); update = true;
            }
            for (String section : List.of("pot_flex_foods", "stock_flex_foods")) {
                ConfigurationSection foods = yaml.getConfigurationSection(section); if (foods == null) continue;
                for (String id : foods.getKeys(false)) {
                    ConfigurationSection recipe = foods.getConfigurationSection(id);
                    if (recipe != null && BowlFoods.IDS.contains(result(recipe)) && !"minecraft:bowl".equals(recipe.getString("carrier"))) {
                        recipe.set("carrier", "minecraft:bowl"); update = true;
                    }
                }
            }
            if (relative.endsWith("grilling_bowls.yml")) for (String food : BowlFoods.IDS) {
                String path = "dish_carrier." + food;
                if (!"minecraft:air".equals(yaml.getString(path))) { yaml.set(path, "minecraft:air"); update = true; }
            }
            if (!update) continue;
            Path backup = file.resolveSibling(file.getFileName() + ".pre-bowl-fix-" + digest(original) + ".bak");
            if (Files.exists(backup)) {
                if (!Arrays.equals(Files.readAllBytes(backup), original)) throw new IOException("Conflicting bowl migration backup: " + backup);
            } else Files.write(backup, original, StandardOpenOption.CREATE_NEW);
            Path temp = Files.createTempFile(file.getParent(), "grilling-bowl-", ".tmp");
            try {
                Files.writeString(temp, yaml.saveToString(), StandardCharsets.UTF_8);
                try { Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                catch (AtomicMoveNotSupportedException unsupported) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(temp); }
            changed++;
        }
        return changed;
    }
    private static String result(ConfigurationSection recipe) {
        ConfigurationSection result = recipe.getConfigurationSection("result");
        return result == null ? recipe.getString("result", "") : result.getString("id", result.getString("item", ""));
    }
    private static boolean bowl(Object ingredient) {
        if ("minecraft:bowl".equals(ingredient)) return true;
        if (!(ingredient instanceof Map<?,?> map)) return false;
        return "minecraft:bowl".equals(map.get("item")) || List.of("minecraft:bowl").equals(map.get("items"));
    }
    private static String digest(byte[] value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)).substring(0, 16); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
