package dev.droptracker;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Decides what counts as gear, and which tier it is. Plain strings only, so it can be tested without the game. */
public final class TierRules {
    /** Gear whose tier could not be determined. */
    public static final int OTHER = 0;
    public static final int NOT_GEAR = -1;

    private static final Pattern GEAR = Pattern.compile(
        "(^|[_/])(helmet|chestplate|leggings|boots|sword|axe|hoe|shovel|spear|bow|crossbow|trident|mace|shield|staff|polearm|scythe)\\d*($|[_/])");
    private static final Pattern MATERIAL = Pattern.compile(
        "(^|[_/])(leather|wooden|chainmail|stone|iron|diamond|golden|gold)[_/]");
    private static final Pattern MODEL_TIER = Pattern.compile("(^|[_/])(?:t|tier_?)([1-5])($|[_/])");
    private static final Pattern LORE_TIER = Pattern.compile("(?i)\\b(?:tier\\s*:?\\s*|t)([1-5])\\b");
    private static final Pattern RARITY = Pattern.compile(
        "(?i)^\\W*(common|uncommon|rare|exquisite|epic|unique|legendary|mythic)\\b");
    private static final Pattern FORMAT_CODE = Pattern.compile("(?i)§[0-9a-fk-orx]");

    private TierRules() {}

    public static String strip(String s) {
        return FORMAT_CODE.matcher(s).replaceAll("");
    }

    /**
     * @param itemPath  item id path such as "golden_helmet" (empty if unknown)
     * @param modelPath item model path (custom server models), empty if none
     * @param nameColor colour of the item's name as RGB, or -1
     */
    public static int classify(String itemPath, String modelPath, int nameColor, List<String> lore) {
        if (!GEAR.matcher(itemPath).find() && !GEAR.matcher(modelPath).find()) return NOT_GEAR;
        int byMaterial = material(itemPath);
        if (byMaterial != OTHER) return byMaterial;
        return withoutMaterial(modelPath, nameColor, lore);
    }

    /** For announcements that only carry tooltip text, with no item id. */
    public static int classifyText(String name, int nameColor, List<String> lore) {
        int byName = material(name.toLowerCase(Locale.ROOT).replace(' ', '_') + "_");
        return byName != OTHER ? byName : withoutMaterial("", nameColor, lore);
    }

    /** For things that are not gear: tier from the item's model, its text, or the colour of its name. */
    public static int itemTier(String modelPath, int nameColor, List<String> lore) {
        return withoutMaterial(modelPath, nameColor, lore);
    }

    private static int withoutMaterial(String modelPath, int nameColor, List<String> lore) {
        Matcher model = MODEL_TIER.matcher(modelPath);
        if (model.find()) return Integer.parseInt(model.group(2));
        int modelMaterial = material(modelPath);
        if (modelMaterial != OTHER) return modelMaterial;
        for (String line : lore) {
            Matcher m = LORE_TIER.matcher(line);
            if (m.find()) return Integer.parseInt(m.group(1));
        }
        // Bows and crossbows have no material; the server colours names by tier.
        return switch (nameColor) {
            case 0xFFFFFF -> 1;
            case 0x55FF55 -> 2;
            case 0x55FFFF -> 3;
            case 0xFF55FF -> 4;
            case 0xFFFF55 -> 5;
            default -> OTHER;
        };
    }

    private static int material(String path) {
        Matcher m = MATERIAL.matcher(path);
        if (!m.find()) return OTHER;
        return switch (m.group(2)) {
            case "leather", "wooden" -> 1;
            case "chainmail", "stone" -> 2;
            case "iron" -> 3;
            case "diamond" -> 4;
            default -> 5;
        };
    }

    /** Item text without the parts the server rewrites: roll ranges such as "(3203-3451)", durability, blank lines. */
    public static List<String> stable(List<String> lore) {
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            String s = line.replaceAll("\\s*\\([^)]*\\)", "").strip();
            if (!s.isEmpty() && !s.toLowerCase(Locale.ROOT).startsWith("durability")) out.add(s);
        }
        return out;
    }

    /** The rolled stats: what tells two pieces with the same name apart. */
    public static List<String> stats(List<String> lore) {
        List<String> out = stable(lore);
        out.removeIf(s -> s.contains("[Lv") || s.chars().noneMatch(Character::isDigit));
        return out;
    }

    /** Whether two sightings with the same name are one item: no roll differs, though one may list fewer lines. */
    public static boolean sameStats(List<String> a, List<String> b) {
        List<String> x = stats(a);
        List<String> y = stats(b);
        return !x.isEmpty() && !y.isEmpty() && (x.containsAll(y) || y.containsAll(x));
    }

    public static String rarity(List<String> lore) {
        for (String line : lore) {
            if (line.length() > 30) continue;
            Matcher m = RARITY.matcher(line);
            if (m.find()) {
                String w = m.group(1).toLowerCase(Locale.ROOT);
                return Character.toUpperCase(w.charAt(0)) + w.substring(1);
            }
        }
        return "";
    }
}
