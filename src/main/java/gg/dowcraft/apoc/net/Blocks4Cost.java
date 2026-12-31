package gg.dowcraft.apoc.net;

import gg.dowcraft.apoc.ai.Apex;
import gg.dowcraft.apoc.files.Blueprints;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Real blocks on top of Requisition and Power: the race's own materials, more and rarer the more UA charges. */
final class Blocks4Cost {
    /** Common, metal, rare, precious. */
    private static final Map<String, String[]> THEME = new HashMap<>();
    static {
        THEME.put("tyranids", new String[] {"bone_block", "hay_block", "slime_block", "emerald_block"});
        THEME.put("daemons", new String[] {"netherrack", "crying_obsidian", "gold_block", "diamond_block"});
        THEME.put("inquisition", new String[] {"stone_bricks", "iron_block", "gold_block", "diamond_block"});
        THEME.put("space_marines", new String[] {"stone_bricks", "iron_block", "gold_block", "diamond_block"});
        THEME.put("chaos", new String[] {"blackstone", "iron_block", "crying_obsidian", "diamond_block"});
        THEME.put("orks", new String[] {"oak_log", "copper_block", "iron_block", "gold_block"});
        THEME.put("eldar", new String[] {"bone_block", "amethyst_block", "lapis_block", "emerald_block"});
        THEME.put("dark_eldar", new String[] {"cobbled_deepslate", "amethyst_block", "obsidian", "diamond_block"});
        THEME.put("necrons", new String[] {"cobbled_deepslate", "copper_block", "redstone_block", "emerald_block"});
        THEME.put("tau", new String[] {"smooth_stone", "iron_block", "redstone_block", "diamond_block"});
        THEME.put("guard", new String[] {"cobblestone", "iron_block", "redstone_block", "diamond_block"});
        THEME.put("sisters", new String[] {"stone_bricks", "iron_block", "gold_block", "diamond_block"});
    }
    private static final Map<String, Map<String, Integer>> known = new HashMap<>();

    private Blocks4Cost() {}

    /** level 1 = buildings only, 2 = strong units too. */
    static synchronized Map<String, Integer> of(String id, String ebps, int level, double scale) {
        boolean building = ebps.contains("/structures/") || ebps.contains("\\structures\\");
        if (level <= 0 || !building && level < 2 || id.contains(".dc_")) return Map.of();
        Map<String, Integer> m = new LinkedHashMap<>(known.computeIfAbsent(level + id, k -> make(id, ebps, building, level)));
        if (scale != 1) m.replaceAll((k, n) -> (int) Math.max(1, Math.round(n * (first(m).equals(k) && building ? scale : Math.sqrt(scale)))));
        return m;
    }

    /** A new tier, by the number people see (1 to 5). */
    static Map<String, Integer> tier(String race, int t, double scale) {
        String[] b = THEME.get(race);
        Map<String, Integer> m = new LinkedHashMap<>();
        if (b == null || t < 1) return m;
        switch (t) {
            case 1 -> { put(m, b[0], 16); put(m, b[1], 4); }
            case 2 -> { put(m, b[0], 32); put(m, b[1], 8); }
            case 3 -> { put(m, b[1], 12); put(m, b[2], 2); }
            case 4 -> { put(m, b[1], 16); put(m, b[2], 4); put(m, b[3], 2); }
            default -> { put(m, b[2], 6); put(m, b[3], 4); put(m, "netherite_block", 1); }
        }
        return grow(m, "minecraft:" + b[0], scale);
    }

    /** Research that UA itself makes dear. */
    static Map<String, Integer> research(String race, double price, double scale) {
        String[] b = THEME.get(race);
        Map<String, Integer> m = new LinkedHashMap<>();
        if (b == null || price < 2000) return m;
        put(m, b[1], price < 4000 ? 4 : 8);
        put(m, b[2], price < 4000 ? 2 : 4);
        put(m, b[3], price < 4000 ? 0 : 2);
        return grow(m, "", scale);
    }

    private static Map<String, Integer> grow(Map<String, Integer> m, String common, double scale) { if (scale != 1) m.replaceAll((k, n) -> (int) Math.max(1, Math.round(n * (k.equals(common) ? scale : Math.sqrt(scale))))); return m; }

    private static String first(Map<String, Integer> m) { return m.keySet().iterator().next(); }

    private static Map<String, Integer> make(String id, String ebps, boolean building, int level) {
        String[] t = THEME.get(id.substring(0, Math.max(0, id.indexOf('.'))));
        if (t == null) return Map.of();
        Apex.Price c = Apex.price(Blueprints.base(ebps), 1);
        double v = c.req() + c.power();
        Map<String, Integer> m = new LinkedHashMap<>();
        if (building) {
            put(m, t[0], v < 150 ? 8 : v < 350 ? 16 : 32);
            put(m, t[1], v < 150 ? 0 : v < 350 ? 2 : v < 700 ? 4 : 8);
            put(m, t[2], v < 500 ? 0 : v < 900 ? 1 : 3);
            put(m, t[3], v < 900 ? 0 : v < 1500 ? 1 : 2);
            put(m, "netherite_block", v < 1500 ? 0 : v < 4000 ? 1 : 3);
        } else {
            boolean car = level > 2 && gg.dowcraft.Sheets.VEHICLES.stream().anyMatch(r -> r.id().equals(id));
            put(m, t[1], v < 250 ? car ? 1 : 0 : v < 600 ? 1 : 3);
            put(m, t[2], v < 600 ? 0 : v < 1200 ? 1 : 2);
            put(m, t[3], v < 1200 ? 0 : v < 2500 ? 1 : 2);
            put(m, "netherite_block", v < 2500 ? 0 : 1);
        }
        return m;
    }

    private static void put(Map<String, Integer> m, String b, int n) { if (n > 0) m.merge("minecraft:" + b, n, Integer::sum); }
}
