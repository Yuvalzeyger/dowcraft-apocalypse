package gg.dowcraft.apoc.ai;

import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.script.LuaKit;
import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.Rgd;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/**
 * UA's Apex Director, read from the player's own UA files. We run its phase clock and use its ratios, weights and limits as they stand
 * in strategic_director.ai, and each race's build programme from its strategyinfo file. If UA changes them, we follow.
 */
public final class Apex {
    public enum Phase { BUILD, PROBE, STRIKE, RECOVER }

    /** One line of a build programme: how many of this to own at each tier. */
    public record Row(int tier, String name, int[] want) {
        public int at(int t) { return want.length == 0 ? 0 : want[Math.min(want.length, Math.max(1, t)) - 1]; }
    }

    public record Programme(List<Row> buildings, List<Row> units, double strength) {}

    /** Requisition, power and seconds, as UA charges them. */
    public record Price(double req, double power, double seconds) {}

    private static final Map<String, String> INFO = new HashMap<>(Map.of("space_marine_race", "space_marine_race/strategies/marinestrategyinfo.ai", "chaos_marine_race", "chaos_marine_race/strategies/chaosstrategyinfo.ai",
            "ork_race", "ork_race/strategies/orkstrategyinfo.ai", "eldar_race", "eldar_race/strategies/eldarstrategyinfo.ai", "guard_race", "guard_race/strategies/guardstrategyinfo.ai",
            "necron_race", "necron_race/strategies/necronstrategyinfo.ai", "tau_race", "tau_race/strategies/taustrategyinfo.ai", "sisters_race", "sisters_race/strategies/sistersstrategyinfo.ai",
            "dark_eldar_race", "dark_eldar_race/strategies/darkeldarstrategyinfo.ai"));
    static {
        INFO.put("tyranids_race", "tyranids_race/strategies/nidstrategyinfo.ai");
        INFO.put("deamons_race", "deamons_race/strategies/daemonstrategyinfo.ai");
        INFO.put("inquisition_daemonhunt_race", "inquisition_daemonhunt_race/strategies/daemonhuntstrategyinfo.ai");
    }
    private static final Map<String, Programme> programmes = new HashMap<>();
    private static final Map<String, Price> prices = new HashMap<>();
    private static Map<String, String> paths;
    private static Globals director;
    private static boolean tried;

    private Apex() {}

    private static synchronized Globals director() {
        if (tried) return director;
        tried = true;
        String src = UaFiles.source("ai/core/strategic_director.ai");
        if (src == null) { Apocalypse.LOG.warn("Apex AI: strategic_director.ai is not in the UA folder, so the enemy commander uses its last known numbers"); return null; }
        long t = System.nanoTime();
        Globals g = LuaKit.plain();
        g.set("class", LuaKit.fn(a -> {
            // the game makes a class here; we only need the name to exist
            LuaTable c = new LuaTable();
            g.set(a.arg1().tojstring(), c);
            return LuaKit.fn(b -> LuaValue.NIL);
        }));
        try {
            LuaKit.load(g, src, "strategic_director.ai").call();
            director = g;
        } catch (RuntimeException | StackOverflowError e) {
            // what was read before the error still counts
            Apocalypse.LOG.warn("Apex AI: stopped reading strategic_director.ai: {}", e.getMessage());
            if (g.get("APEX_RATIOS").istable()) director = g;
        }
        Apocalypse.LOG.info("Apex AI read in {} ms: {}", (System.nanoTime() - t) / 1_000_000, director != null ? "phases, ratios and weights come from your UA files" : "not usable");
        return director;
    }

    public static boolean ready() { return director() != null; }

    public static double num(String name, double or) {
        Globals g = director();
        LuaValue v = g == null ? LuaValue.NIL : g.get(name);
        return v.isnumber() ? v.todouble() : or;
    }

    /** Army over enemy: [0] enough to attack, [1] too little to stay. */
    public static double[] ratios(Phase p) {
        Globals g = director();
        double[] d = switch (p) { case BUILD -> new double[] {1.1, 0.8}; case PROBE -> new double[] {1, 0.6}; case STRIKE -> new double[] {0.8, 0.5}; default -> new double[] {1.2, 0.85}; };
        LuaValue v = g == null || !g.get("APEX_RATIOS").istable() ? LuaValue.NIL : g.get("APEX_RATIOS").get(p.name());
        if (v.istable()) { d[0] = v.get(1).optdouble(d[0]); d[1] = v.get(2).optdouble(d[1]); }
        return d;
    }

    /** Seconds of BUILD, PROBE, STRIKE and RECOVER in one cycle, from Apex's own dice. */
    public static synchronized int[] cycle(int seed, int n) {
        Globals g = director();
        if (g != null) try {
            LuaTable c = new LuaTable();
            c.set("seed", LuaValue.valueOf(seed));
            g.set("g_ApexConfig", c);
            LuaKit.budget(1_000_000);
            LuaValue r = g.get("Director_CycleDurations").call(LuaValue.valueOf(n));
            int[] d = new int[4];
            for (int i = 0; i < 4; i++) d[i] = Math.max(5, r.get(i + 1).toint());
            return d;
        } catch (RuntimeException e) { Apocalypse.LOG.warn("Apex AI: phase clock failed: {}", e.getMessage()); director = null; }
        java.util.Random q = new java.util.Random(seed * 31L + n);
        return new int[] {90 + q.nextInt(61), 24 + q.nextInt(19), 90 + q.nextInt(61), 45 + q.nextInt(31)};
    }

    /** The tier in which this squad first appears in its race's build programme, 0 if it isn't in there. */
    public static int tierOf(String squad, String race) {
        if (squad == null) return 0;
        for (var f : gg.dowcraft.Sheets.FACTIONS) if (f.id().equals(race)) for (Row r : programme(f.race()).units()) if (r.name().equalsIgnoreCase(squad)) return r.tier();
        return 0;
    }

    public static synchronized Programme programme(String name) {
        String race = name.equals("inquisition_race") ? "inquisition_daemonhunt_race" : name.equals("daemons_race") ? "deamons_race" : name;
        return programmes.computeIfAbsent(race, r -> {
            List<Row> b = new ArrayList<>(), u = new ArrayList<>();
            double s = 1;
            String src = INFO.containsKey(r) ? UaFiles.source("ai/races/" + INFO.get(r)) : null;
            if (src != null) try {
                Globals g = LuaKit.plain();
                LuaKit.load(g, src, INFO.get(r)).call();
                LuaValue i = g.get("BuildBaseStrategyInfo").get(r);
                s = i.get("ArmyStrengthModifier").optdouble(1);
                rows(i.get("BuildPrograms").get("Buildings"), b);
                rows(i.get("BuildPrograms").get("Units"), u);
            } catch (RuntimeException e) { Apocalypse.LOG.warn("Apex AI: can't read the build programme of {}: {}", r, e.getMessage()); }
            Apocalypse.LOG.info("Apex AI: {} has {} building rows and {} unit rows", r, b.size(), u.size());
            return new Programme(b, u, s);
        });
    }

    private static void rows(LuaValue t, List<Row> out) {
        if (!t.istable()) return;
        for (int i = 1; i <= t.length(); i++) {
            LuaValue r = t.get(i), w = r.get(4);
            if (!r.istable() || !r.get(3).isstring() || !w.istable()) continue;
            int[] n = new int[w.length()];
            for (int k = 0; k < n.length; k++) n[k] = w.get(k + 1).toint();
            out.add(new Row(r.get(1).optint(1), r.get(3).tojstring(), n));
        }
    }

    private static Rgd entity(String name) {
        if (paths == null) {
            paths = new LinkedHashMap<>();
            for (List<String> l : List.of(DowFiles.list("attrib/ebps"), UaFiles.list("attrib/ebps"))) for (String p : l) if (p.toLowerCase(Locale.ROOT).endsWith(".rgd")) paths.put(Blueprints.base(p), p);
        }
        String p = paths.get(Blueprints.base(name));
        if (p == null) return null;
        byte[] b = UaFiles.read(p);
        try { return b == null ? null : Rgd.parse(b); } catch (RuntimeException e) { return null; }
    }

    private static final Map<String, String> armour = new HashMap<>();
    private static final Map<String, Map<String, Double>> guns = new HashMap<>();

    /** UA's armour type of a unit, like tp_infantry_heavy_med. */
    public static synchronized String armour(String name) {
        return armour.computeIfAbsent(name, k -> {
            Rgd r = entity(name);
            String t = r == null ? null : r.str("type_ext", "type_armour", "$REF");
            return t == null ? "tp_infantry_med" : Blueprints.base(t);
        });
    }

    /** Damage a second of a unit's first gun and first blade against each armour type, from UA's weapon files. */
    public static synchronized Map<String, Double> guns(String name) {
        return guns.computeIfAbsent(name, k -> {
            Map<String, Double> out = new HashMap<>();
            Rgd r = entity(name);
            if (r != null) for (int h = 1; h <= 6; h++) {
                String w = r.str("combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", "weapon_01", "weapon");
                if (w == null || w.isBlank()) continue;
                byte[] b = UaFiles.read("attrib/weapon/" + Blueprints.base(w) + ".rgd");
                if (b == null) continue;
                Rgd g = Rgd.parse(b);
                String[] d = {"area_effect", "weapon_damage", "armour_damage"};
                double hit = (g.num(0, d[0], d[1], d[2], "min_damage") + g.num(0, d[0], d[1], d[2], "max_damage")) / 2 / Math.max(0.3, g.num(1, "reload_time"));
                for (int i = 1; i < 32; i++) {
                    String e = String.format("entry_%02d", i), t = g.str(d[0], d[1], d[2], "armour_piercing_types", e, "armour_type", "$REF");
                    if (t != null) out.merge(Blueprints.base(t), hit * g.num(0, d[0], d[1], d[2], "armour_piercing_types", e, "armour_piercing_value") / 100, Double::sum);
                }
            }
            return out;
        });
    }

    /** Price of a building or of a whole squad. */
    public static synchronized Price price(String name, int count) {
        return prices.computeIfAbsent(name + "x" + count, k -> {
            Rgd r = entity(name);
            if (r == null) return new Price(300, 100, 30);
            String[] c = {"cost_ext", "time_cost", "cost"};
            return new Price(r.num(0, c[0], c[1], c[2], "requisition") * count, r.num(0, c[0], c[1], c[2], "power") * count, Math.max(3, r.num(10, c[0], c[1], "time_seconds") * Math.max(1, Math.min(count, 6))));
        });
    }
}
