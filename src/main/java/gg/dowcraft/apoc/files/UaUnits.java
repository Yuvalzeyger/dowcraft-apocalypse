package gg.dowcraft.apoc.files;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.Rgd;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts UA's own units, buildings and tiers into the mod's tables, read from the UA folder when the game starts. Only what a race can really
 * get is used: from its Headquarters we follow what each building trains, researches and unlocks, and skip what UA hides from the build menu.
 */
public final class UaUnits {
    static final Map<String, String> RACES = new LinkedHashMap<>();
    static {
        String[][] r = {{"space_marines", "space_marine_race"}, {"chaos", "chaos_marine_race"}, {"orks", "ork_race"}, {"eldar", "eldar_race"}, {"guard", "guard_race"}, {"necrons", "necron_race"}, {"tau", "tau_race"}, {"sisters", "sisters_race"}, {"dark_eldar", "dark_eldar_race"}};
        for (String[] x : r) RACES.put(x[0], x[1]);
    }
    /** Field names we only know by their number in the files. */
    private static final int HIDDEN = 0x4df3f42f, SLOT_VAR = 0x85e14301, WEAPON_VALUE = 0xdbe0851f, POP = 0xcbd84d16;
    private static final int REF = Rgd.hash("$REF"), DISPLAY = Rgd.hash("is_display_requirement"), NOT_DONE = Rgd.hash("research_must_not_be_complete");
    private static final Pattern LEFTOVER = Pattern.compile("(_sp|_nis|stronghold|_dxp3|campaign|single_player)(_|$)"), TIER = Pattern.compile("Tier (IV|V|III|II|I)\\b(?! Relic)");

    private static final Pattern AIR = Pattern.compile("thunderhawk|stormraven|valkyrie|vulture|marauder|orca|remora|manta|tigershark|barracuda|vampire|phoenix|voidraven|razorwing|nightwing|night_scythe|lightning|talon|heldrak");

    private record Need(String type, boolean shown, List<String> what, boolean not, float number) {}
    /** Animations of a unit with one choice of weapons. */
    public record Clips(String vis, String idle, String run, String fire, String melee, String die) {}

    private static final Map<String, Map<Integer, Object>> files = new HashMap<>();
    /** Models that come from UA, so its file wins over the game's own of the same name. */
    private static final Set<String> models = ConcurrentHashMap.newKeySet();
    /** Extra units for a building the mod already had. */
    private static final Map<String, List<String>> trains = new HashMap<>();
    private static final Map<String, Clips> clips = new ConcurrentHashMap<>();
    /** Unit file to the tier it needs, 1 to 6. */
    public static final Map<String, Integer> tierOf = new HashMap<>();
    public static int added, replaced, buildings;

    private UaUnits() {}

    static void own(String model) { if (model != null) models.add(model); }
    public static boolean ours(String path) { return models.contains(path); }
    private static final Map<String, Double> repairs = new ConcurrentHashMap<>();
    /** What he mends in a second, in UA's points; 0 for everyone who doesn't. */
    public static double repairs(String ebps) { return ebps == null ? 0 : repairs.computeIfAbsent(ebps, k -> { byte[] b = UaFiles.read(k); return b == null ? 0.0 : (double) num(Rgd.parse(b).root, 0, "repair_ext", "health_repaired_per_second"); }); }
    private static final Map<String, Boolean> builds = new ConcurrentHashMap<>();
    public static boolean builds(String ebps) { return ebps != null && builds.computeIfAbsent(ebps, k -> { byte[] b = UaFiles.read(k); return b != null && Rgd.parse(b).root.get(Rgd.hash("building_engineer_ext")) instanceof Map<?, ?>; }); }

    /** What a building trains: UA's list, plus the workers the mod puts there. */
    public static List<String> trains(String part, List<String> old) {
        List<String> l = trains.get(part);
        if (l == null) return old;
        List<String> all = new ArrayList<>(l);
        if (old.contains("worker")) all.add("worker");
        return all;
    }

    // ---- reading

    static String norm(String p) {
        p = p.replace('\\', '/').toLowerCase(Locale.ROOT).replaceAll("\\.(lua|rgd)$", "");
        return p.startsWith("data/attrib/") ? p.substring(12) : p.startsWith("attrib/") ? p.substring(7) : p;
    }

    private static Map<Integer, Object> file(String p) {
        return files.computeIfAbsent(p, k -> {
            byte[] b = UaFiles.own("attrib/" + k + ".rgd");
            if (b == null) return Map.of();
            try { return Rgd.parse(b).root; } catch (RuntimeException e) { return Map.of(); }
        });
    }

    @SuppressWarnings("unchecked")
    static Object get(Map<Integer, Object> m, String... path) {
        Object o = m;
        for (String s : path) {
            if (!(o instanceof Map<?, ?> x)) return null;
            o = ((Map<Integer, Object>) x).get(Rgd.hash(s));
        }
        return o;
    }

    static float num(Map<Integer, Object> m, float d, String... path) { return get(m, path) instanceof Number n ? n.floatValue() : d; }
    static String str(Map<Integer, Object> m, String... path) { return get(m, path) instanceof String s ? s : null; }

    @SuppressWarnings("unchecked")
    private static void refs(Object o, String start, Set<String> out) {
        if (o instanceof Map<?, ?> m) for (Object v : m.values()) refs(v, start, out);
        else if (o instanceof String s && s.toLowerCase(Locale.ROOT).startsWith(start)) out.add(norm(s));
    }

    private static Set<String> refs(Map<Integer, Object> m, String ext, String start) {
        Set<String> l = new LinkedHashSet<>();
        refs(get(m, ext), start, l);
        return l;
    }

    /** The tier of the Headquarters a unit needs, 1 to 6. */
    public static synchronized int tierOf(String ebps) {
        String own = Blueprints.base(ebps);
        List<String> l = Blueprints.squadsOf(own);
        int best = 9;
        for (Sheets.PartRow r : Sheets.PARTS) if (ebps.contains("/" + switch (r.faction()) { case "chaos" -> "chaos"; case "space_marines" -> "space_marines"; case "inquisition" -> "inquisition"; default -> r.faction().replaceAll("s$", ""); }) || r.faction().equals("necrons") && ebps.contains("necron") || r.faction().equals("daemons"))
            for (String s : crew(r.ebps())) if (l.contains(Blueprints.base(s)) || Blueprints.base(s).equals(own)) best = Math.min(best, tier(s, 0));
        return best == 9 ? 1 : Math.max(1, best);
    }

    /** The squads a building sends out. */
    public static Set<String> crew(String ebps) { byte[] b = UaFiles.read(ebps); return b == null ? Set.of() : refs(Rgd.parse(b).root, "spawner_ext", "sbps"); }

    static String name(Map<Integer, Object> m) {
        String s = str(m, "ui_info", "screen_name_id");
        if (s == null || s.equals("$0")) s = str(m, "ui_ext", "ui_info", "screen_name_id");
        String t = text(s);
        return t == null ? "" : t;
    }

    /** What UA calls this unit or building, "" if nothing. */
    public static String nameOf(String ebps) { byte[] b = UaFiles.read(ebps); return b == null ? "" : neat(name(Rgd.parse(b).root), Blueprints.base(ebps)); }

    // two units of one name, or a name that is another unit's
    private static final Map<String, String> OWN = Map.ofEntries(Map.entry("guard_vehicles_banesword", "Banesword"), Map.entry("eldar_wild_rider", "Wild Riders"), Map.entry("chaos_dreadnought_slaanesh_hellbrute", "Hellbrute of Slaanesh"), Map.entry("daemon_heldrakling", "Heldrakling"), Map.entry("daemon_lord_of_change", "Lord of Change"), Map.entry("ua_guard_demo_charge_detonate", "Detonate the Demolition Charges!"), Map.entry("ua_daemons_ability_warp_phase", "Warp Phase"), Map.entry("inquisition_ds_turret", "Deep Strike Turret"), Map.entry("ds_turret", "Deep Strike Turret"), Map.entry("chaos_ds_turret", "Deep Strike Turret"), Map.entry("dark_eldar_leader_archon_hg_dxp3", "Archon of the Hall of Blood"), Map.entry("tyranids_hierophant_alpha", "Alpha Hierophant Bio Titan"), Map.entry("tyranids_spore_cluster_spam", "Spore Cluster (free, slow)"), Map.entry("inquisition_grey_knights_astra", "Grey Knights from Terra"), Map.entry("daemon_lord_of_change_seed", "Lord of Change (from the shrine)"));

    /** UA's name without notes to its own makers, and never empty. */
    public static String neat(String n, String id) { return neats.computeIfAbsent(id + "|" + n, k -> tidy(n, id)); }
    private static final Map<String, String> neats = new java.util.concurrent.ConcurrentHashMap<>();

    private static String tidy(String n, String id) {
        String o = OWN.get(id);
        if (o != null) return o;
        String s = n == null ? "" : n.replaceAll("(?i)\\s*\\((tier [ivx0-9]+|wip[^)]*|toggleable ability)\\)", "").replaceAll("!{2,}", "!").trim();
        if (s.isEmpty() || s.startsWith("- ") || s.startsWith("$")) { s = java.util.Arrays.stream(id.replaceAll("^(ua|dc)_", "").split("_")).filter(w -> !w.isEmpty()).map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1)).collect(java.util.stream.Collectors.joining(" ")); }
        if (id.endsWith("_exalted") && !s.contains("Exalted")) s = "Exalted " + s;
        if (id.endsWith("_illusion") && !s.toLowerCase(Locale.ROOT).contains("illusion")) s += " (illusion)";
        if (id.endsWith("_seed")) s += " (from the shrine)";
        return s;
    }

    static String text(String id) { return id == null ? null : UaFiles.text(id.trim()); }

    private static List<Need> needs(Map<Integer, Object> m) {
        Object r = get(m, "requirements");
        if (r == null) r = get(m, "requirement_ext", "requirements");
        if (r == null) r = get(m, "squad_requirement_ext", "requirements");
        List<Need> l = new ArrayList<>();
        if (!(r instanceof Map<?, ?> all)) return l;
        for (Object v : all.values()) {
            if (!(v instanceof Map<?, ?> q) || !(q.get(REF) instanceof String ref)) continue;
            String type = Blueprints.base(ref);
            if (type.equals("required_none") || type.isEmpty()) continue;
            List<String> what = new ArrayList<>();
            for (var e : q.entrySet()) if (!e.getKey().equals(REF) && e.getValue() instanceof String s && (s.contains("\\") || s.contains("/") || type.equals("required_ownership"))) what.add(norm(s));
            // "required_squad" with none allowed means: not while that one lives
            l.add(new Need(type, Boolean.TRUE.equals(q.get(DISPLAY)), what, Boolean.TRUE.equals(q.get(NOT_DONE)) || type.equals("local_required_addon_exclusive") || type.equals("required_squad") && q.get(0x18d836d9) instanceof Number z && z.floatValue() == 0, q.get(POP) instanceof Number n ? n.floatValue() : 0));
        }
        return l;
    }

    /** At most this many squads (or buildings) of these entities together. For a building "with" is what gives room; 0 means: never while one of those lives. */
    public record Limit(int most, Set<String> with) {}
    private static final Map<String, List<Limit>> limits = new ConcurrentHashMap<>();
    private static final Map<String, List<String>> replacedBy = new ConcurrentHashMap<>(), jumpNeeds = new ConcurrentHashMap<>();
    private static final Set<String> teleports = ConcurrentHashMap.newKeySet();

    public static List<Limit> limits(String ebps) { return limits.getOrDefault(Blueprints.base(ebps), List.of()); }
    /** Researches that end this unit: from then on a stronger one takes its place. */
    public static List<String> replacedBy(String ebps) { return replacedBy.getOrDefault(Blueprints.base(ebps), List.of()); }
    /** It steps through space instead of leaping. */
    public static boolean teleports(String ebps) { return teleports.contains(Blueprints.base(ebps)); }
    /** What it takes before this unit may leap or teleport: research, add-ons, buildings. */
    public static List<String> jumpNeeds(String ebps) { return jumpNeeds.getOrDefault(Blueprints.base(ebps), List.of()); }

    /** The trooper behind the name of a squad. */
    private static String soldier(String squad, String race) {
        String b = Blueprints.base(squad), at = "sbps/races/" + Newcomers.folder(race) + "/" + b, t = trooper(squad.startsWith("sbps") ? squad : at);
        if (t == null) t = trooper(at);
        return t == null ? null : Blueprints.base(t);
    }

    private static void bounds(String race, String path, String me) {
        Object r = get(file(path), "requirements");
        if (r == null) r = get(file(path), "requirement_ext", "requirements");
        if (r == null) r = get(file(path), "squad_requirement_ext", "requirements");
        if (!(r instanceof Map<?, ?> all)) return;
        List<Limit> l = limits.computeIfAbsent(me, k -> new ArrayList<>());
        List<String> gone = replacedBy.computeIfAbsent(me, k -> new ArrayList<>());
        for (Object v : all.values()) {
            if (!(v instanceof Map<?, ?> z) || !(z.get(REF) instanceof String ref)) continue;
            Map<Integer, Object> q = (Map<Integer, Object>) z;
            switch (Blueprints.base(ref)) {
                case "required_squad_cap" -> l.add(new Limit(Math.max(1, (int) num(q, 1, "max_squad_cap")), Set.of(me)));
                case "required_cap" -> { int n = (int) num(q, 0, "max_cap"); if (n > 0 && n < 200) l.add(new Limit(n, Set.of(me))); }
                case "required_cumulative_squad_cap" -> {
                    Set<String> with = new LinkedHashSet<>(Set.of(me));
                    if (get(q, "squad_table") instanceof Map<?, ?> t) for (Object s : t.values()) if (s instanceof String x && !x.isBlank()) { String b = soldier(norm(x), race); if (b != null) with.add(b); }
                    l.add(new Limit(Math.max(1, (int) num(q, 1, "max_cumulative_squad_cap")), with));
                }
                case "required_squad" -> { if (!Boolean.TRUE.equals(q.get(DISPLAY)) && q.get(0x18d836d9) instanceof Number n && n.floatValue() == 0 && str(q, "squad_name") != null) { String b = soldier(norm(str(q, "squad_name")), race); if (b != null) l.add(new Limit(0, Set.of(b))); } }
                case "required_research" -> { if (Boolean.TRUE.equals(q.get(NOT_DONE)) && str(q, "research_name") != null) gone.add(norm(str(q, "research_name"))); }
                case "required_structure_ratio" -> { String b = str(q, "required_structure_name"); int n = (int) num(q, 0, "this_structure_count"); if (b != null && n > 0) l.add(new Limit(n, Set.of(Blueprints.base(b)))); }
                default -> {}
            }
        }
    }

    private static void jumps(String race, String squad, String me) {
        Map<Integer, Object> q = file(squad);
        if (get(q, "squad_jump_ext") == null) return;
        if (num(q, 0, "squad_jump_ext", "jump_distance_max") >= 200 || race.equals("necrons") || squad.contains("warp_spider") || squad.contains("teleport")) teleports.add(me);
        // wings carry far too, but it is still flying
        if (me.matches(".*(gargoyle|angel|angron|wing).*")) teleports.remove(me);
        if (!(get(q, "squad_jump_ext", "requirements") instanceof Map<?, ?> all)) return;
        List<String> l = jumpNeeds.computeIfAbsent(me, k -> new ArrayList<>());
        for (Object v : all.values()) if (v instanceof Map<?, ?> z && z.get(REF) instanceof String ref && !Boolean.TRUE.equals(z.get(DISPLAY))) {
            Map<Integer, Object> y = (Map<Integer, Object>) z;
            String s = switch (Blueprints.base(ref)) { case "required_research" -> Boolean.TRUE.equals(y.get(NOT_DONE)) ? null : str(y, "research_name"); case "local_required_addon" -> str(y, "addon_name"); case "global_required_addon" -> str(y, "global_addon_name"); case "required_structure" -> str(y, "structure_name"); default -> null; };
            if (s != null && !s.isBlank() && !l.contains(norm(s))) l.add(norm(s));
        }
    }

    private static boolean met(Map<Integer, Object> m, Set<String> have) {
        for (Need n : needs(m)) {
            if (n.shown || n.not) continue;
            switch (n.type) {
                case "required_research", "required_structure", "global_required_addon", "local_required_addon", "required_squad" -> { if (!n.what.isEmpty() && !have.contains(n.what.get(0))) return false; }
                case "required_structure_either", "required_research_either" -> { if (!n.what.isEmpty() && n.what.stream().noneMatch(have::contains)) return false; }
                default -> {}
            }
        }
        return true;
    }

    private static boolean hidden(Map<Integer, Object> m) { return get(m, "structure_buildable_ext") instanceof Map<?, ?> x && Boolean.TRUE.equals(x.get(HIDDEN)); }

    private static String trooper(String squad) {
        String t = str(file(squad), "squad_loadout_ext", "trooper_base", "type");
        return t == null || t.isBlank() ? null : norm(t);
    }

    /** Everything this race can reach. */
    private static Set<String> reach(String race, String raceFile) {
        Set<String> have = new LinkedHashSet<>(), names = new HashSet<>();
        strings(file("racebps/" + raceFile), names);
        String at = Newcomers.folder(race), dir = "attrib/ebps/races/" + at + "/structures/", squads = "attrib/sbps/races/" + at + "/";
        List<String> all = new ArrayList<>();
        for (String p : UaFiles.list(dir)) { String q = norm(p); if (p.endsWith(".rgd") && !LEFTOVER.matcher(q).find()) all.add(q); }
        for (String q : all) if (names.contains(Blueprints.base(q))) have.add(q);
        for (String p : UaFiles.list(squads)) if (names.contains(Blueprints.base(p))) have.add(norm(p));
        for (boolean more = true; more; ) {
            more = false;
            for (String q : all) if (!have.contains(q) && !hidden(file(q)) && met(file(q), have)) more |= have.add(q);
            for (String b : new ArrayList<>(have)) {
                if (!b.startsWith("ebps")) continue;
                for (String[] k : new String[][] {{"spawner_ext", "sbps"}, {"research_ext", "research"}, {"addon_ext", "addons"}}) for (String x : refs(file(b), k[0], k[1])) {
                    if (have.contains(x) || x.contains("_squad_trade_") || file(x).isEmpty() || !met(file(x), have)) continue;
                    if (k[1].equals("sbps")) { String t = trooper(x); if (t == null || file(t).isEmpty() || !met(file(t), have)) continue; }
                    more |= have.add(x);
                }
            }
            // greater daemons come through their champions only
            for (String b : new ArrayList<>(have)) {
                String t = b.startsWith("sbps") ? trooper(b) : null, to = t == null ? null : str(file(t), "possess_ext", "squad_replacement_name");
                if (to == null || to.isBlank() || num(file(t), 0, "possess_ext", "possession_motion_duration") < 7) continue;
                String x = "sbps/races/" + at + "/" + Blueprints.base(to);
                if (!have.contains(x) && !LEFTOVER.matcher(x).find() && !file(x).isEmpty() && trooper(x) != null) more |= have.add(x);
            }
        }
        return have;
    }

    private static void strings(Object o, Set<String> out) {
        if (o instanceof Map<?, ?> m) for (Object v : m.values()) strings(v, out);
        else if (o instanceof String s) out.add(s.toLowerCase(Locale.ROOT));
    }

    private static final Map<String, Integer> tiers = new HashMap<>();

    /** The tier an item needs, following what it requires. Tier I in UA is the mod's tier 2. */
    private static int tier(String p, int depth) {
        Integer known = tiers.get(p);
        if (known != null) return known;
        if (depth > 12) return 1;
        tiers.put(p, 1);
        int t = 1;
        for (Need n : needs(file(p))) {
            if (n.shown || n.not) continue;
            if (n.type.equals("required_total_pop")) { t = Math.max(t, n.number <= 30 ? 1 : n.number <= 60 ? 2 : n.number <= 90 ? 3 : n.number <= 140 ? 4 : 5); continue; }
            int low = 9;
            for (String w : n.what) {
                Matcher m = TIER.matcher(name(file(w)));
                int x = m.find() ? List.of("I", "II", "III", "IV", "V").indexOf(m.group(1)) + 2 : tier(w, depth + 1);
                low = Math.min(low, x);
            }
            if (low < 9) t = Math.max(t, low);
        }
        tiers.put(p, t);
        return t;
    }

    // ---- into the mod's tables

    private static int cents(float n) { return n <= 0 ? 0 : Math.max(1, Math.round(n)); }

    private static Map<String, Integer> price(float r, float p, boolean raw) {
        Map<String, Integer> m = new LinkedHashMap<>();
        if (p > 0) m.put("dowcraft:power", raw ? Math.round(p) : cents(p));
        if (r > 0 || p <= 0) m.put("dowcraft:requisition", raw ? Math.round(r) : Math.max(1, cents(r)));
        return m;
    }

    private static final Map<String, List<gg.dowcraft.apoc.tech.Tech.Effect>> standing = new ConcurrentHashMap<>();

    /** What a building does for its whole army while it stands, by UA's file: caps, income, faster training. What Stock counts by itself is left out. */
    public static List<gg.dowcraft.apoc.tech.Tech.Effect> standing(String race, String ebp) {
        return standing.computeIfAbsent(race + "|" + Blueprints.base(ebp), k -> {
            byte[] raw = null;
            for (Sheets.PartRow p : Sheets.PARTS) if (p.faction().equals(race) && Blueprints.base(p.ebps()).equals(Blueprints.base(ebp))) { raw = UaFiles.read(p.ebps()); break; }
            List<gg.dowcraft.apoc.tech.Tech.Effect> l = new ArrayList<>();
            if (raw != null && Rgd.parse(raw).root.get(0xc0ac117d) instanceof Map<?, ?> x && x.get(Rgd.hash("modifiers")) instanceof Map<?, ?> m) effects((Map<Integer, Object>) m, race, "", l);
            // what it does the moment it is there: the next one costs more. Here that holds while it lives
            now(raw, race, l);
            l.removeIf(e -> e.type().startsWith("population_") || e.type().startsWith("income_faith") || e.type().startsWith("enable_"));
            return l;
        });
    }

    private static void now(byte[] raw, String race, List<gg.dowcraft.apoc.tech.Tech.Effect> l) {
        if (raw == null || !(Rgd.parse(raw).root.get(0xc0ac117d) instanceof Map<?, ?> x) || !(x.get(Rgd.hash("modifiers_immediate")) instanceof Map<?, ?> m)) return;
        List<gg.dowcraft.apoc.tech.Tech.Effect> n = new ArrayList<>();
        effects((Map<Integer, Object>) m, race, "", n);
        for (var e : n) if (e.type().startsWith("cost_")) l.add(e);
    }

    /** Units that make others dearer or slower to come while they live. */
    private static final Set<String> raisers = ConcurrentHashMap.newKeySet();
    public static boolean raises(String base) { return raisers.contains(base); }
    private static void raising(String race, String e, String base) {
        if (!(get(file(e), "modifier_apply_ext", "modifiers_immediate") instanceof Map<?, ?> m)) return;
        List<gg.dowcraft.apoc.tech.Tech.Effect> l = new ArrayList<>();
        effects((Map<Integer, Object>) m, race, "", l);
        l.removeIf(x -> !x.type().startsWith("cost_"));
        if (!l.isEmpty()) { standing.put(race + "|" + base, l); raisers.add(base); }
    }

    private static final Map<String, String> strikes = new ConcurrentHashMap<>();

    /** The effect UA plays where this weapon hits: another one on armour and walls than on flesh. */
    public static String strikes(String weapon, boolean hard) {
        return weapon.isEmpty() ? "" : strikes.computeIfAbsent(weapon + hard, k -> {
            Object t = get(file("weapon/" + weapon), "area_effect", "weapon_damage") instanceof Map<?, ?> m ? m.get(0xe379fc61) : null;
            if (!(t instanceof Map<?, ?> all)) return "";
            for (int h : hard ? new int[] {0x1567fb61, 0x73b075c8} : new int[] {0x73b075c8, 0x1be9a6ff, 0x1567fb61}) if (all.get(h) instanceof Map<?, ?> x && x.get(Rgd.hash("event")) instanceof String s && !s.isBlank()) return s;
            return "";
        });
    }

    private static final Map<String, double[]> earn = new HashMap<>();

    /** What a building or point earns a second in UA: Requisition, Power, seconds until it runs dry, seconds it takes, what is left. Null: nothing. */
    public static double[] earns(String ebp) {
        String b = ebp.contains("/") ? ebp : Blueprints.base(ebp);
        return earn.computeIfAbsent(b, k -> {
            byte[] raw = k.contains("/") ? UaFiles.read("attrib/ebps/" + k + ".rgd") : null;
            if (raw == null) for (Sheets.PartRow p : Sheets.PARTS) if (Blueprints.base(p.ebps()).equals(k)) { raw = UaFiles.read(p.ebps()); break; }
            double[] d = new double[5];
            if (raw != null && Rgd.parse(raw).root.get(0xf96a6f31) instanceof Map<?, ?> x) { d[0] = n(x.get(0x70ec8a9c)); d[1] = n(x.get(0xda8f4cc3)); d[2] = n(x.get(0xc090dea3)); d[3] = n(x.get(0xa504fcf5)); d[4] = n(x.get(0x9d3053f9)); }
            return d;
        }) instanceof double[] d && d[0] + d[1] > 0 ? earn.get(b) : null;
    }

    private static float cost(Map<Integer, Object> m, String what) {
        float n = num(m, -1, "time_cost", "cost", what);
        return n >= 0 ? n : num(m, 0, "cost_ext", "time_cost", "cost", what);
    }

    private static float seconds(Map<Integer, Object> m) {
        float n = num(m, -1, "time_cost", "time_seconds");
        return n >= 0 ? n : num(m, 10, "cost_ext", "time_cost", "time_seconds");
    }

    private static final Map<String, String> iconFiles = new HashMap<>();

    /** Where the picture lies. A few of UA's files name it without its folder. */
    private static String iconFile(String ic) {
        return iconFiles.computeIfAbsent(ic, k -> {
            String at = "art/ui/ingame/" + k + ".tga";
            if (k.contains("/") || UaFiles.exists(at)) return at;
            for (String d : UaFiles.folders("art/ui/ingame")) if (UaFiles.exists("art/ui/ingame/" + d + "/" + k + ".tga")) return "art/ui/ingame/" + d + "/" + k + ".tga";
            return at;
        });
    }

    static String icon(Map<Integer, Object> m) {
        String s = str(m, "ui_ext", "ui_info", "icon_name");
        if (s == null) s = str(m, "ui_info", "icon_name");
        return s == null || s.isBlank() ? "-" : s.replace('\\', '/').toLowerCase(Locale.ROOT).replaceAll("\\.tga$", "");
    }

    public static String model(Map<Integer, Object> m) {
        String a = str(m, "entity_blueprint_ext", "animator");
        return a == null || a.isBlank() ? null : "art/ebps/" + a.replace('\\', '/').toLowerCase(Locale.ROOT) + ".whm";
    }

    private static final Map<String, String> modelOf = new ConcurrentHashMap<>();

    /** The model file of a unit, or null. */
    public static String modelOf(String ebps) {
        String s = modelOf.computeIfAbsent(ebps, k -> { byte[] b = UaFiles.own(k); String x = b == null ? null : model(Rgd.parse(b).root); return x == null ? "" : x; });
        return s.isEmpty() ? null : s;
    }

    /** UA has its own model for it (the animation file always sits beside it). */
    /** The base game has this model. A test machine has the game's archives without art: there the model's .whe stands for it. */
    private static final boolean SLIM = System.getProperty("apoc.test") != null;
    private static boolean base(String model) { return DowFiles.exists(model) || SLIM && DowFiles.exists(model.replace(".whm", ".whe")); }
    private static boolean drawn(String model) { return UaFiles.has(model) || UaFiles.has(model.replace(".whm", ".whe")); }

    private static String armour(Map<Integer, Object> m) {
        String a = str(m, "type_ext", "type_armour", "$REF");
        return a == null ? "" : Blueprints.base(a);
    }

    private static boolean vehicle(Map<Integer, Object> m) {
        String a = armour(m), move = moving(m);
        return a.startsWith("tp_vehicle") || a.startsWith("tp_air") || a.startsWith("tp_titan") || a.startsWith("tp_building") || Set.of("tank", "hovercraft", "hovertank", "squiggoth", "walker").contains(move) || move.equals("turnonspot") && a.equals("tp_living_metal");
    }

    private static String moving(Map<Integer, Object> m) {
        if (get(m, "moving_ext") instanceof Map<?, ?> x) for (Object v : x.values()) if (v instanceof String s && !s.contains("\\")) return s.toLowerCase(Locale.ROOT);
        return "";
    }

    private static List<Sheets.Upgrade> upgrades(Map<Integer, Object> e, List<Sheets.Upgrade> old) {
        List<Sheets.Upgrade> l = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int h = 1; h <= 2; h++) {
            String first = str(e, "combat_ext", "hardpoints", "hardpoint_0" + h, "weapon_table", "weapon_01", "weapon");
            if (first != null) seen.add(Blueprints.base(first));
            for (int w = 2; w <= 8 && l.size() < 12; w++) {
                String x = str(e, "combat_ext", "hardpoints", "hardpoint_0" + h, "weapon_table", "weapon_0" + w, "weapon");
                if (x == null || x.isBlank() || !seen.add(Blueprints.base(x)) || x.contains("dummy")) continue;
                Map<Integer, Object> g = file("weapon/" + Blueprints.base(x));
                if (g.isEmpty() || !(num(g, 0, "area_effect", "weapon_damage", "armour_damage", "max_damage") > 0)) continue;
                String n = name(g);
                Sheets.Upgrade was = old.stream().filter(o -> Blueprints.base(o.weapon()).equals(Blueprints.base(x))).findFirst().orElse(null);
                l.add(new Sheets.Upgrade(l.size(), "attrib/weapon/" + Blueprints.base(x) + ".rgd", n.isEmpty() ? was != null ? was.name() : title(Blueprints.base(x)) : n, Boolean.TRUE.equals(get(g, "melee_weapon")), was == null ? "-" : was.mesh(), was == null ? "-" : was.vis(), icon(g), Math.max(1, cents(cost(g, "requisition"))), cents(cost(g, "power")), was == null ? List.of() : was.needs()));
            }
        }
        return l;
    }

    private static String title(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.split("_")) if (!w.isEmpty()) b.append(b.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return b.toString();
    }

    public static void newcomers(List<Sheets.FactionRow> f, List<Sheets.WorkerRow> w, List<Sheets.PartRow> p, List<Sheets.MusicRow> m) {
        try { Newcomers.fill(f, w, p, m, RACES); } catch (RuntimeException e) { Apocalypse.LOG.error("The new races could not be added", e); }
    }

    /** Called once, when the mod's tables have just been filled. */
    public static void fill(List<Sheets.RoleRow> roles, List<Sheets.VehicleRow> vehicles, List<Sheets.PartRow> parts, List<Sheets.TierRow> tierRows) {
        long t0 = System.nanoTime();
        try {
            ApocConfig.load();
            if (!ApocConfig.uaUnits || !UaFiles.ready()) return;
            int a = roles.size(), b = vehicles.size(), c = parts.size();
            for (var r : RACES.entrySet()) race(r.getKey(), r.getValue(), roles, vehicles, parts, tierRows);
            settle(roles, a, "units", Sheets.RoleRow::id, UaUnits::at);
            // Gue'vesa: humans who took up the Greater Good, in the Guard's flak and with its lasguns. Only villages raise them
            for (Sheets.RoleRow r : List.copyOf(roles)) if (r.id().endsWith("guard_infantry_guardsmen_conscript") || r.id().endsWith("guardsmen_conscript")) {
                roles.add(new Sheets.RoleRow(roles.size(), "tau.guevesa", "tau", "guevesa", "support", r.ability(), r.ebps(), r.rangedMesh(), r.meleeMesh(), r.visAnim(), r.animFrom(), r.visLayers(), r.iconFile(), r.cost(), List.of(), List.of(), r.squadStart(), r.squadMax(), r.reinforce(), null, Map.of()));
                break;
            }
            settle(vehicles, b, "vehicles", Sheets.VehicleRow::id, UaUnits::at);
            settle(parts, c, "buildings", Sheets.PartRow::id, UaUnits::at);
            Apocalypse.LOG.info("UA units: {} new, {} brought to UA's version, {} new buildings, {} researches, {} ms", added, replaced, buildings, gg.dowcraft.apoc.tech.Tech.count(), (System.nanoTime() - t0) / 1_000_000);
        } catch (RuntimeException e) {
            Apocalypse.LOG.error("UA's units could not be added", e);
        } finally {
            files.clear();
        }
    }

    private static Sheets.RoleRow at(Sheets.RoleRow r, int i, String id) { return new Sheets.RoleRow(i, id, r.faction(), r.slot(), r.tier(), r.ability(), r.ebps(), r.rangedMesh(), r.meleeMesh(), r.visAnim(), r.animFrom(), r.visLayers(), r.iconFile(), r.cost(), r.upgrades(), r.needs(), r.squadStart(), r.squadMax(), r.reinforce(), r.leader(), r.leaderCost()); }
    private static Sheets.VehicleRow at(Sheets.VehicleRow r, int i, String id) { return new Sheets.VehicleRow(i, id, r.faction(), r.slot(), r.ebps(), r.kind(), r.vclass(), r.speed(), r.visLayers(), r.iconFile(), r.cost(), r.needs()); }
    private static Sheets.PartRow at(Sheets.PartRow r, int i, String id) { return new Sheets.PartRow(i, id, r.faction(), r.ebps(), r.kind(), r.trains(), r.buildSeconds(), r.cost(), r.model(), r.size(), r.needs()); }

    private interface At<T> { T at(T row, int index, String id); }

    /** A saved game remembers rows by number, so a row keeps its number when UA changes. The numbers are kept in config/dowcraft-apocalypse-rows.json. */
    private static <T> void settle(List<T> all, int from, String what, java.util.function.Function<T, String> id, At<T> at) {
        List<T> fresh = new ArrayList<>(all.subList(from, all.size()));
        if (fresh.isEmpty()) return;
        fresh.sort(java.util.Comparator.comparing(id));
        List<String> order = ApocConfig.rows(what);
        Map<String, T> by = new LinkedHashMap<>();
        for (T r : fresh) by.put(id.apply(r), r);
        for (String k : by.keySet()) if (!order.contains(k)) order.add(k);
        while (all.size() > from) all.remove(all.size() - 1);
        for (int i = 0; i < order.size(); i++) {
            T r = by.get(order.get(i));
            // gone from UA: keep the place with the race's nearest kin, which nothing trains
            if (r == null) r = kin(all, from, order.get(i), id);
            all.add(at.at(r, all.size(), order.get(i)));
        }
        ApocConfig.keepRows(what, order);
    }

    private static <T> T kin(List<T> all, int from, String id, java.util.function.Function<T, String> of) {
        String race = id.substring(0, id.indexOf('.') + 1);
        for (int i = 0; i < from; i++) if (of.apply(all.get(i)).startsWith(race)) return all.get(i);
        return all.get(0);
    }

    private static void race(String race, String raceFile, List<Sheets.RoleRow> roles, List<Sheets.VehicleRow> vehicles, List<Sheets.PartRow> parts, List<Sheets.TierRow> tierRows) {
        Set<String> have = reach(race, raceFile);
        reached = have;
        // Orks have no tiers in UA. The rows behind them move up, so every row gets its number again
        if (race.equals("orks") && tierRows.removeIf(r -> r.faction().equals("orks"))) for (int i = 0; i < tierRows.size(); i++) { Sheets.TierRow r = tierRows.get(i); tierRows.set(i, new Sheets.TierRow(i, r.id(), r.faction(), r.tier(), r.name(), r.nameRef(), r.cost(), r.icon(), r.needs())); }
        // buildings first: units name the ones they need
        Map<String, String> part = new HashMap<>();
        for (Sheets.PartRow p : parts) if (p.faction().equals(race)) part.put(Blueprints.base(p.ebps()), p.id());
        List<String> fresh = new ArrayList<>();
        for (String b : have) {
            if (!b.startsWith("ebps") || part.containsKey(Blueprints.base(b))) continue;
            if (kind(b, have) == null || model(file(b)) == null || !drawn(model(file(b))) && !base(model(file(b)))) continue;
            part.put(Blueprints.base(b), race + "." + Blueprints.base(b));
            fresh.add(b);
        }
        part.forEach((k, v) -> partFiles.put(v, k));
        Map<String, List<String>> by = new HashMap<>();
        for (String b : have) if (b.startsWith("ebps")) for (String s : refs(file(b), "spawner_ext", "sbps")) if (have.contains(s)) by.computeIfAbsent(s, k -> new ArrayList<>()).add(b);
        for (String s : have) if (s.startsWith("sbps")) unit(race, s, by.getOrDefault(s, List.of()), part, roles, vehicles);
        leaders(race, roles);
        for (String b : fresh) {
            Map<Integer, Object> m = file(b);
            float w = Math.max(num(m, 4, "entity_blueprint_ext", "scale_x"), num(m, 4, "entity_blueprint_ext", "scale_z")) * 2 * 0.85f;
            String model = model(m);
            models.add(model);
            parts.add(new Sheets.PartRow(parts.size(), part.get(Blueprints.base(b)), race, "attrib/" + b + ".rgd", kind(b, have), new ArrayList<>(trains.getOrDefault(part.get(Blueprints.base(b)), List.of())), Math.round(Math.max(5, Math.min(240, seconds(m)))), price(cost(m, "requisition"), cost(m, "power"), false),
                new Sheets.PartModel(model, "ua", "ua", List.of()), Math.max(6, Math.min(26, Math.round(w / 0.7f))), needsOf(b, part, true)));
            trains.remove(part.get(Blueprints.base(b)));
            buildings++;
        }
        // buildings the mod already had: UA's price, time and needs, with the mod's look
        for (String b : have) {
            if (!b.startsWith("ebps") || fresh.contains(b)) continue;
            Sheets.PartRow p = parts.stream().filter(x -> x.faction().equals(race) && Blueprints.base(x.ebps()).equals(Blueprints.base(b))).findFirst().orElse(null);
            if (p == null) continue;
            Map<String, Integer> cost = new LinkedHashMap<>(p.cost());
            cost.keySet().removeIf(k -> k.startsWith("dowcraft:"));
            cost.putAll(price(cost(file(b), "requisition"), cost(file(b), "power"), false));
            List<String> need = needsOf(b, part, true);
            need.remove(p.id());
            if (p.kind().equals("hq") || p.kind().equals("listening_post")) need = p.needs();
            parts.set(p.index(), new Sheets.PartRow(p.index(), p.id(), race, "attrib/" + b + ".rgd", p.kind(), p.trains(), Math.round(Math.max(5, Math.min(240, seconds(file(b))))), cost, p.model(), p.size(), need));
        }
        for (String b : have) if (b.startsWith("ebps") && part.containsKey(Blueprints.base(b))) { limits.remove(Blueprints.base(b)); bounds(race, b, Blueprints.base(b)); }
        tierRows(race, have, part, tierRows);
        techs(race, have, part);
        gear(race, part, roles);
    }

    /** The bank counts UA's own Requisition and Power. What the mod prices by itself (walls, workers) is in its old coin, twenty times as big; so is a coin you can hold. */
    public static final int COIN = 20;

    private static Map<String, Integer> coins(Map<String, Integer> c) {
        Map<String, Integer> m = new LinkedHashMap<>(c);
        for (String k : new String[] {"dowcraft:requisition", "dowcraft:power"}) m.computeIfPresent(k, (x, n) -> n * COIN);
        return m;
    }

    /** Parts and workers without a price of UA's. */
    public static void money(List<Sheets.PartRow> parts, List<Sheets.WorkerRow> workers) {
        workers.replaceAll(w -> new Sheets.WorkerRow(w.index(), w.id(), w.faction(), w.ebps(), w.model(), w.idle(), w.walk(), w.build(), w.visLayers(), w.cost() * COIN, w.max(), w.buildRate()));
        parts.replaceAll(p -> !p.id().contains(".dc_") ? p : new Sheets.PartRow(p.index(), p.id(), p.faction(), p.ebps(), p.kind(), p.trains(), p.buildSeconds(), coins(p.cost()), p.model(), p.size(), p.needs()));
        // a post early on: no redstone, a block of iron instead
        parts.replaceAll(p -> !p.kind().equals("listening_post") || !p.cost().containsKey("minecraft:redstone") ? p : new Sheets.PartRow(p.index(), p.id(), p.faction(), p.ebps(), p.kind(), p.trains(), p.buildSeconds(), iron(p.cost()), p.model(), p.size(), p.needs()));
    }

    /** Necrons know no Requisition: what the mod prices in it costs them Power, and what is free is free. */
    public static Map<String, Integer> power(Map<String, Integer> c) {
        Map<String, Integer> m = new LinkedHashMap<>(c);
        Integer r = m.remove("dowcraft:requisition");
        if (r != null) m.merge("dowcraft:power", r == 1 ? 0 : r, Integer::sum);
        return m;
    }

    public static void bones(List<Sheets.RoleRow> roles, List<Sheets.VehicleRow> vehicles, List<Sheets.PartRow> parts, List<Sheets.TierRow> tiers) {
        String n = "necrons";
        roles.replaceAll(r -> !r.faction().equals(n) ? r : new Sheets.RoleRow(r.index(), r.id(), n, r.slot(), r.tier(), r.ability(), r.ebps(), r.rangedMesh(), r.meleeMesh(), r.visAnim(), r.animFrom(), r.visLayers(), r.iconFile(), power(r.cost()), r.upgrades().stream().map(u -> new Sheets.Upgrade(u.index(), u.weapon(), u.name(), u.melee(), u.mesh(), u.vis(), u.icon(), 0, u.req() + u.power(), u.needs())).toList(), r.needs(), r.squadStart(), r.squadMax(), power(r.reinforce()), r.leader(), power(r.leaderCost())));
        vehicles.replaceAll(r -> !r.faction().equals(n) ? r : new Sheets.VehicleRow(r.index(), r.id(), n, r.slot(), r.ebps(), r.kind(), r.vclass(), r.speed(), r.visLayers(), r.iconFile(), power(r.cost()), r.needs()));
        parts.replaceAll(p -> !p.faction().equals(n) ? p : new Sheets.PartRow(p.index(), p.id(), n, p.ebps(), p.kind(), p.trains(), p.buildSeconds(), power(p.cost()), p.model(), p.size(), p.needs()));
        tiers.replaceAll(r -> !r.faction().equals(n) ? r : new Sheets.TierRow(r.index(), r.id(), n, r.tier(), r.name(), r.nameRef(), power(r.cost()), r.icon(), r.needs()));
    }

    private static Map<String, Integer> iron(Map<String, Integer> c) { Map<String, Integer> m = new LinkedHashMap<>(c); m.remove("minecraft:redstone"); m.merge("minecraft:iron_block", 1, Math::max); return m; }

    /** Commander levels and wargear: research UA lists with the unit itself, not with a building. */
    private static void gear(String race, Map<String, String> part, List<Sheets.RoleRow> roles) {
        Map<String, LinkedHashSet<String>> at = new LinkedHashMap<>();
        for (Sheets.RoleRow r : roles) if (r.faction().equals(race)) {
            String base = Blueprints.base(r.ebps());
            for (String x : refs(entity(race, base), "research_ext", "research")) if (x.toLowerCase(Locale.ROOT).startsWith("research") && !file(x).isEmpty() && gg.dowcraft.apoc.tech.Tech.get(x) == null) at.computeIfAbsent(x, k -> new LinkedHashSet<>()).add("unit:" + base);
            // a commander's paths ("Dedicated Mind: ..."): UA lists them as add-ons of the unit
            if (r.tier().equals("commander")) for (String x : refs(entity(race, base), "addon_ext", "addons")) if (!file(x).isEmpty() && gg.dowcraft.apoc.tech.Tech.get(x) == null) at.computeIfAbsent(x, k -> new LinkedHashSet<>()).add("unit:" + base);
        }
        Set<String> was = reached;
        reached = new HashSet<>(was);
        reached.addAll(at.keySet());
        for (var q : at.entrySet()) {
            Map<Integer, Object> m = file(q.getKey());
            String n = name(m);
            List<String> not = new ArrayList<>(), help = new ArrayList<>();
            for (Need x : needs(m)) if (x.not && !x.what.isEmpty() && at.containsKey(x.what.get(0))) not.add(x.what.get(0));
            for (int i = 1; i <= 8; i++) {
                String t = str(m, "ui_info", "help_text_list", String.format("text_%02d", i));
                t = t == null || t.equals("$0") ? null : text(t);
                if (t != null && !t.isBlank()) help.add(t.replace("\\n", " ").trim());
            }
            List<gg.dowcraft.apoc.tech.Tech.Effect> fx = new ArrayList<>();
            effects(m, race, q.getValue().iterator().next().substring(5), fx);
            List<String> need = needsOf(q.getKey(), part, false);
            need.remove("tech:" + q.getKey());
            need.removeIf(x -> x.startsWith("tech:") && file(x.substring(5)).isEmpty());
            int relics = (int) cost(m, "population");
            if (relics > 0) gg.dowcraft.apoc.tech.Gear.RELICS.put(q.getKey(), relics);
            gg.dowcraft.apoc.tech.Tech.add(new gg.dowcraft.apoc.tech.Tech.Item(q.getKey(), race, false, List.copyOf(q.getValue()), n.isEmpty() ? title(Blueprints.base(q.getKey()).replaceAll("^ua_|_research$", "")) : n, help, icon(m), cents(cost(m, "requisition")), cents(cost(m, "power")), seconds(m), need, not, fx, 1));
        }
    }

    public static int factionOf(String id) {
        String race = id.substring(0, Math.max(0, id.indexOf('.')));
        for (int i = 0; i < Sheets.FACTIONS.size(); i++) if (Sheets.FACTIONS.get(i).id().equals(race)) return i;
        return -1;
    }

    // ---- researches and add-ons

    private static void techs(String race, Set<String> have, Map<String, String> part) {
        Map<String, LinkedHashSet<String>> at = new LinkedHashMap<>();
        for (String b : have) if (b.startsWith("ebps") && part.containsKey(Blueprints.base(b))) for (String[] k : new String[][] {{"research_ext", "research"}, {"addon_ext", "addons"}}) for (String x : refs(file(b), k[0], k[1])) if (have.contains(x)) at.computeIfAbsent(x, q -> new LinkedHashSet<>()).add(part.get(Blueprints.base(b)));
        List<String> ids = new ArrayList<>(at.keySet());
        ids.sort(null);
        for (String id : ids) {
            Map<Integer, Object> m = file(id);
            String n = name(m);
            if (m.isEmpty() || TIER.matcher(n).find()) continue;
            List<String> not = new ArrayList<>(), help = new ArrayList<>();
            for (Need q : needs(m)) if (q.not && !q.what.isEmpty() && have.contains(q.what.get(0))) not.add(q.what.get(0));
            for (int i = 1; i <= 8; i++) {
                String t = str(m, "ui_info", "help_text_list", String.format("text_%02d", i));
                t = t == null || t.equals("$0") ? null : text(t);
                if (t != null && !t.isBlank()) help.add(t.replace("\\n", " ").trim());
            }
            List<gg.dowcraft.apoc.tech.Tech.Effect> fx = new ArrayList<>();
            String self = Blueprints.base(java.util.Objects.requireNonNullElse(partFile(at.get(id).iterator().next()), ""));
            effects(m, race, self, fx);
            List<String> need = needsOf(id, part, true);
            need.remove("tech:" + id);
            gg.dowcraft.apoc.tech.Tech.add(new gg.dowcraft.apoc.tech.Tech.Item(id, race, id.startsWith("addons"), List.copyOf(at.get(id)), n.isEmpty() ? title(Blueprints.base(id).replaceAll("^ua_|_research$", "")) : n, help, icon(m), cents(cost(m, "requisition")), cents(cost(m, "power")), seconds(m), need, not, fx, tier(id, 0)));
        }
    }

    private static final Map<String, String> partFiles = new HashMap<>();
    private static String partFile(String id) { return partFiles.get(id); }

    /** Every modifier in a file. Additions to a real UA number become the same share of it, because the mod's own numbers are on another scale. */
    @SuppressWarnings("unchecked")
    private static void effects(Map<Integer, Object> m, String race, String self, List<gg.dowcraft.apoc.tech.Tech.Effect> out) {
        for (Object v : m.values()) {
            if (!(v instanceof Map<?, ?> x)) continue;
            Map<Integer, Object> y = (Map<Integer, Object>) x;
            if (y.get(REF) instanceof String ref && ref.replace('\\', '/').startsWith("modifiers/")) {
                String type = Blueprints.base(ref), use = Blueprints.base(java.util.Objects.requireNonNullElse(str(y, "usage_type", "$REF"), "")), on = Blueprints.base(java.util.Objects.requireNonNullElse(str(y, "application_type", "$REF"), ""));
                if (type.equals("no_modifier")) continue;
                double n = num(y, 0, "value");
                String target = on.endsWith("player") ? "" : on.endsWith("apply_to_entity") || on.endsWith("apply_to_squad") ? self : Blueprints.base(java.util.Objects.requireNonNullElse(str(y, "target_type_name"), ""));
                if (target.isEmpty() && !on.endsWith("player")) continue;
                int usage = use.endsWith("addition") ? 0 : use.endsWith("enable") ? 2 : 1;
                if (use.endsWith("percentage")) n = 1 + n;
                if (usage == 0) {
                    float base = switch (type) {
                        case "health_maximum_modifier" -> num(entity(race, target), 0, "health_ext", "hitpoints");
                        case "speed_maximum_modifier" -> num(entity(race, target), 0, "moving_ext", "speed_max");
                        case "sight_radius_modifier" -> num(entity(race, target), 0, "sight_ext", "sight_radius");
                        case "max_damage_weapon_modifier" -> num(file("weapon/" + target), 0, "area_effect", "weapon_damage", "armour_damage", "max_damage");
                        case "min_damage_weapon_modifier" -> num(file("weapon/" + target), 0, "area_effect", "weapon_damage", "armour_damage", "min_damage");
                        case "max_range_weapon_modifier" -> num(file("weapon/" + target), 0, "max_range");
                        default -> -1;
                    };
                    if (base == 0) continue;
                    if (base > 0) { usage = 1; n = 1 + n / base; }
                }
                if (usage == 1 && Math.abs(n - 1) < 1e-6) continue;
                out.add(new gg.dowcraft.apoc.tech.Tech.Effect(type, usage, Boolean.TRUE.equals(y.get(Rgd.hash("exclusive"))), n, target));
            }
            effects(y, race, self, out);
        }
    }

    private static Map<Integer, Object> entity(String race, String base) {
        for (String d : new String[] {"troops/", "structures/"}) {
            Map<Integer, Object> m = file("ebps/races/" + folder(race) + d + base);
            if (!m.isEmpty()) return m;
        }
        return Map.of();
    }

    private static String folder(String race) { return Newcomers.folder(race) + "/"; }

    /** What the mod should treat a UA building as, or null to leave it out. */
    private static String kind(String b, Set<String> have) {
        String n = Blueprints.base(b);
        // the same turret again, under another limit
        if (n.endsWith("_cap")) return null;
        if (n.contains("mine") && !n.contains("mek") || n.contains("wall") || n.contains("trap") || n.contains("spike") || n.contains("listening") || hidden(file(b))) return null;
        Set<String> t = refs(file(b), "spawner_ext", "sbps");
        t.retainAll(have);
        if (n.startsWith("tyranids_turret")) return "turret";
        // Daemons buy their power at the icon in UA; here it flows by itself
        if (n.equals("daemon_icon") || n.contains("magma_vent")) return "generator";
        if (!t.isEmpty()) return "trainer";
        if (n.contains("generator") || n.contains("reactor")) return "generator";
        if (n.contains("turret") || n.contains("platform")) return "turret";
        return refs(file(b), "research_ext", "research").stream().anyMatch(have::contains) || refs(file(b), "addon_ext", "addons").stream().anyMatch(have::contains) ? "research" : null;
    }

    /** One requirement in the words Tech and the mod use, or null when it can't be asked for. */
    private static String token(String what, Map<String, String> part) {
        Matcher m = TIER.matcher(name(file(what)));
        if (m.find()) return "tier:" + (List.of("I", "II", "III", "IV", "V").indexOf(m.group(1)) + 2);
        if (what.startsWith("ebps")) return part.get(Blueprints.base(what));
        if (what.startsWith("research") || what.startsWith("addons")) return reached.contains(what) ? "tech:" + what : null;
        return null;
    }

    private static Set<String> reached = Set.of();

    private static List<String> needsOf(String p, Map<String, String> part, boolean withTier) {
        LinkedHashSet<String> l = new LinkedHashSet<>();
        for (Need n : needs(file(p))) {
            if (n.type.equals("required_total_pop") && !n.shown) { if (n.number > 0) l.add("pop:" + (int) n.number); continue; }
            if (n.shown || n.not || n.what.isEmpty()) continue;
            if (n.type.endsWith("_either")) {
                LinkedHashSet<String> o = new LinkedHashSet<>();
                for (String w : n.what) { String t = token(w, part); if (t != null) o.add(t); }
                if (o.size() == 1) l.addAll(o); else if (!o.isEmpty()) l.add("any:" + String.join("|", o));
                continue;
            }
            // land you have to hold: UA asks for relics and critical locations by name
            if (n.type.equals("required_ownership")) { if (n.what.contains("relic_struct")) l.add("own:relic"); if (n.what.contains("strategic_objective_struct")) l.add("own:critical"); continue; }
            if (!Set.of("required_structure", "required_research", "global_required_addon", "local_required_addon").contains(n.type)) continue;
            String t = token(n.what.get(0), part);
            if (t != null && !t.startsWith("tier:")) l.add(t);
        }
        int t = tier(p, 0);
        if (withTier && t > 1 && !p.contains("/orks/")  && !p.contains("ork_")) l.add("tier:" + t);
        return new ArrayList<>(l);
    }

    /** Somebody a squad can take in to lead it, or to carry its banner, heal it, man its radio: UA's price and time. The ebp is a path without its ending. */
    public record Lead(String ebp, int req, int power, float seconds) { public String base() { return Blueprints.base(ebp); } }
    public record Squad(int leaders, int upgrades, float seconds) {}
    private static final Map<String, List<Lead>> leads = new ConcurrentHashMap<>();
    private static final Map<String, Squad> squads = new ConcurrentHashMap<>();
    private static final Map<String, Sheets.RoleRow> wanted = new LinkedHashMap<>();

    /** The one who leads by rank, not the heavy weapon or the medic that UA lists first for some squads. */
    public static Lead chief(List<Lead> l) {
        for (Lead x : l) if (Blueprints.base(x.ebp()).matches(".*(sergeant|nob|exarch|champion|aspiring|superior|shas.?ui|warden|leader).*") && !Blueprints.base(x.ebp()).matches(".*(weapons_team|antitank|medic|banner|standard|apothecary|probe).*")) return x;
        return l.isEmpty() ? null : l.get(0);
    }

    public static List<Lead> leads(String ebps) { return leads.getOrDefault(Blueprints.base(ebps), List.of()); }
    /** How many leaders and special weapons its squad may have at first, and how long a new man takes. */
    public static Squad squad(String ebps) { return squads.getOrDefault(Blueprints.base(ebps), new Squad(0, 99, 5)); }

    private static List<Lead> leads(String race, Map<Integer, Object> q, String base) {
        List<Lead> l = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            String t = str(q, "squad_leader_ext", "leader_" + i, "leader", "type");
            if (t == null || t.isBlank()) continue;
            String e = norm(t);
            Map<Integer, Object> m = file(e);
            // gun platforms and the like are not somebody
            if (m.isEmpty() || LEFTOVER.matcher(e).find() || vehicle(m) || Blueprints.base(e).contains("platform") || model(m) == null || !drawn(model(m)) && !base(model(m)) || l.stream().anyMatch(x -> x.ebp().equals(e))) continue;
            l.add(new Lead(e, Math.round(num(q, 0, "squad_leader_ext", "leader_" + i, "cost_time", "cost", "requisition")), Math.round(num(q, 0, "squad_leader_ext", "leader_" + i, "cost_time", "cost", "power")), num(q, 10, "squad_leader_ext", "leader_" + i, "cost_time", "time_seconds")));
        }
        leads.put(base, l);
        squads.put(base, new Squad(l.isEmpty() ? 0 : Math.max(1, Math.round(num(q, 1, "squad_leader_ext", "max_leaders"))), Math.round(num(q, 0, "squad_reinforce_ext", "max_upgrades")), num(q, 5, "squad_reinforce_ext", "cost", "time_seconds")));
        return l;
    }

    /** Leaders are soldiers with a file of their own, so each gets a row. Nothing trains them; squads take them in. */
    private static void leaders(String race, List<Sheets.RoleRow> roles) {
        wanted.forEach((e, host) -> {
            String base = Blueprints.base(e);
            if (roles.stream().anyMatch(r -> r.faction().equals(race) && Blueprints.base(r.ebps()).equals(base))) return;
            Map<Integer, Object> m = file(e);
            String model = model(m), ic = icon(m);
            boolean mine = drawn(model);
            if (mine) models.add(model);
            roles.add(new Sheets.RoleRow(roles.size(), race + "." + base, race, base, "leader", host.ability(), "attrib/" + e + ".rgd", "-", "-", "-", model, mine ? "ua" : "-", ic.equals("-") ? "-" : iconFile(ic), price(cost(m, "requisition"), cost(m, "power"), false), upgrades(m, List.of()), new ArrayList<>(), 1, 1, Map.of(), "-", Map.of()));
            added++;
        });
        wanted.clear();
    }

    private static void unit(String race, String squad, List<String> from, Map<String, String> part, List<Sheets.RoleRow> roles, List<Sheets.VehicleRow> vehicles) {
        String e = trooper(squad);
        if (e == null || !e.startsWith("ebps")) return;
        Map<Integer, Object> m = file(e), q = file(squad);
        // builders are the mod's own workers
        boolean builds = get(m, "building_engineer_ext") != null || get(m, "engineer_ext") != null;
        if (builds && (get(m, "combat_ext") == null || Sheets.WORKERS.stream().anyMatch(x -> x.ebps().equalsIgnoreCase("attrib/" + e + ".rgd")))) return;
        String base = Blueprints.base(e), model = model(m), ebps = "attrib/" + e + ".rgd", id = race + "." + base;
        if (model == null || !drawn(model) && !base(model)) return;
        limits.remove(base); replacedBy.remove(base); jumpNeeds.remove(base);
        bounds(race, squad, base); bounds(race, e, base); jumps(race, squad, base); raising(race, e, base);
        LinkedHashSet<String> need = new LinkedHashSet<>(needsOf(squad, part, false));
        need.addAll(needsOf(e, part, false));
        int t = Math.max(tier(squad, 0), tier(e, 0));
        // Orks have no tiers, only numbers
        if (t > 1 && !race.equals("orks")) need.add("tier:" + t);
        tierOf.put(base, t);
        int start = Math.max(1, Math.round(num(q, 1, "squad_loadout_ext", "unit_min"))), most = Math.max(start, Math.round(num(q, 1, "squad_loadout_ext", "unit_max")));
        String ic = icon(m), iconFile = ic.equals("-") ? "-" : iconFile(ic);
        boolean mine = drawn(model);
        if (mine) models.add(model);
        Sheets.VehicleRow oldV = vehicles.stream().filter(v -> v.faction().equals(race) && Blueprints.base(v.ebps()).equals(base)).findFirst().orElse(null);
        Sheets.RoleRow oldR = roles.stream().filter(r -> r.faction().equals(race) && Blueprints.base(r.ebps()).equals(base)).findFirst().orElse(null);
        if (oldR == null && (oldV != null || vehicle(m))) {
            String move = moving(m), arm = armour(m);
            String kind = move.startsWith("hover") ? arm.startsWith("tp_air") ? "air" : "skimmer" : move.equals("walker") || move.equals("squiggoth") || move.equals("turnonspot") ? "walker" : "tank";
            // UA moves its aircraft like tanks or hovercraft, and its wraith walkers like hovercraft
            if (AIR.matcher(base).find()) kind = "air"; else if (base.matches("necron_.*(monolith|obelisk).*")) kind = "skimmer"; else if (base.contains("wraith")) kind = "walker";
            String cls = get(m, "squad_hold_ext") != null || get(q, "squad_hold_ext") != null ? "transport" : arm.contains("low") || arm.startsWith("tp_air") ? "light" : kind.equals("walker") ? "walker" : "heavy";
            Sheets.VehicleRow v = new Sheets.VehicleRow(oldV == null ? vehicles.size() : oldV.index(), oldV == null ? id : oldV.id(), race, base, ebps, oldV == null ? kind : oldV.kind(), oldV == null ? cls : oldV.vclass(),
                oldV == null ? AIR.matcher(base).find() ? 0.55f : Math.max(0.14f, Math.min(0.6f, num(m, 24, "moving_ext", "speed_max") / 84)) : oldV.speed(), mine ? "ua" : oldV == null ? "-" : oldV.visLayers(), iconFile, price(cost(m, "requisition") * start, cost(m, "power") * start, false), new ArrayList<>(need));
            if (oldV == null) { vehicles.add(v); added++; } else { vehicles.set(oldV.index(), v); replaced++; }
            id = v.id();
        } else {
            List<Lead> who = leads(race, q, base);
            String lead = who.isEmpty() ? "-" : "attrib/" + who.get(0).ebp() + ".rgd";
            boolean boss = armour(m).equals("tp_commander") && most == 1;
            Sheets.RoleRow r = new Sheets.RoleRow(oldR == null ? roles.size() : oldR.index(), oldR == null ? id : oldR.id(), race, base, oldR != null ? oldR.tier() : boss ? "commander" : t > 1 || most == 1 ? "elite" : "line",
                oldR != null ? oldR.ability() : get(q, "squad_jump_ext") != null && num(q, 0, "squad_jump_ext", "jump_distance_max") > 0 ? "jump_pack" : "none", ebps, oldR == null ? "-" : oldR.rangedMesh(), oldR == null ? "-" : oldR.meleeMesh(), mine || oldR == null ? "-" : oldR.visAnim(),
                mine || oldR == null ? model : oldR.animFrom(), mine ? "ua" : oldR == null ? "-" : oldR.visLayers(), iconFile, price(cost(m, "requisition") * start, cost(m, "power") * start, false), upgrades(m, oldR == null ? List.of() : oldR.upgrades()), new ArrayList<>(need), start, most,
                price(cost(m, "requisition"), cost(m, "power"), true), lead, who.isEmpty() ? Map.of() : price(who.get(0).req(), who.get(0).power(), true));
            if (oldR == null) { roles.add(r); added++; } else { roles.set(oldR.index(), r); replaced++; }
            id = r.id();
            for (Lead x : who) wanted.putIfAbsent(x.ebp(), r);
        }
        for (String b : from) {
            String p = part.get(Blueprints.base(b));
            if (p != null) { List<String> l = trains.computeIfAbsent(p, k -> new ArrayList<>()); if (!l.contains(id)) l.add(id); }
        }
    }

    private static void tierRows(String race, Set<String> have, Map<String, String> part, List<Sheets.TierRow> rows) {
        for (String p : have) {
            Matcher m = TIER.matcher(name(file(p)));
            if (!m.find() || p.startsWith("sbps")) continue;
            int t = List.of("I", "II", "III", "IV", "V").indexOf(m.group(1)) + 2;
            Sheets.TierRow old = rows.stream().filter(r -> r.faction().equals(race) && r.tier() == t).findFirst().orElse(null);
            if (!tierDone.add(race + t)) continue;
            Map<Integer, Object> f = file(p);
            LinkedHashSet<String> need = new LinkedHashSet<>(needsOf(p, part, false));
            // Tau's tiers are buildings in UA: having it is what counts
            if (p.startsWith("ebps") && part.containsKey(Blueprints.base(p))) need.add(part.get(Blueprints.base(p)));
            Map<String, Integer> cost = p.startsWith("ebps") ? price(20, 0, false) : price(cost(f, "requisition"), cost(f, "power"), false);
            String n = name(f).replaceAll("\\s*\\(.*?\\)", "").trim();
            Sheets.TierRow r = new Sheets.TierRow(old == null ? rows.size() : old.index(), race + ".tier" + t, race, t, "Tier " + roman(t) + (n.isEmpty() ? "" : ": " + n), nameRef(f), cost, icon(f), new ArrayList<>(need));
            if (old == null) rows.add(r); else rows.set(rows.indexOf(old), r);
            tierItem.put(race + t, Blueprints.base(p));
            tierSeconds.put(race + t, Math.max(10, seconds(f)));
        }
    }

    private static final Set<String> tierDone = new HashSet<>();

    /** UA counts its tiers from I to V and a fresh base has none; inside the mod a fresh base is 1. */
    public static String roman(int tier) { return tier <= 1 ? "0" : List.of("I", "II", "III", "IV", "V").get(Math.min(tier, 6) - 2); }

    private static String nameRef(Map<Integer, Object> m) {
        String s = str(m, "ui_info", "screen_name_id");
        if (s == null || s.equals("$0")) s = str(m, "ui_ext", "ui_info", "screen_name_id");
        return s == null ? "-" : s;
    }

    /** The research, add-on or building that is this tier in UA. */
    public static final Map<String, String> tierItem = new HashMap<>();

    /** UA's own research time for a tier. */
    public static final Map<String, Float> tierSeconds = new HashMap<>();

    // ---- special resources

    /** relics or Orks, souls and faith it costs; limit, growth, faith and faith times it gives. */
    public static double[] special(Map<Integer, Object> m) {
        double[] d = new double[7];
        d[0] = cost(m, "population");
        d[1] = cost(m, "souls");
        d[2] = cost(m, "faith");
        d[6] = 1;
        gifts(m, d);
        return d;
    }

    @SuppressWarnings("unchecked")
    private static void gifts(Map<Integer, Object> m, double[] d) {
        for (Object v : m.values()) {
            if (!(v instanceof Map<?, ?> x)) continue;
            Map<Integer, Object> y = (Map<Integer, Object>) x;
            if (y.get(REF) instanceof String ref && ref.replace('\\', '/').startsWith("modifiers/")) {
                String type = Blueprints.base(ref);
                float n = num(y, 0, "value");
                boolean add = String.valueOf(str(y, "usage_type", "$REF")).contains("addition");
                if (type.equals("population_cap_player_modifier") && add) d[3] += n;
                else if (type.equals("population_growth_rate_player_modifier") && add) d[4] += n;
                else if (type.equals("income_faith_player_modifier")) { if (add) d[5] += n; else if (n > 0) d[6] *= n; }
            }
            gifts(y, d);
        }
    }

    /** What a race begins with: numbers, limit and growth of the population counter, souls and their limit. */
    /** Requisition and Power a race begins with. Necrons know no Requisition. */
    public static int[] raceMoney(String race) {
        byte[] b = UaFiles.own("attrib/racebps/" + RACES.getOrDefault(race, race) + ".rgd");
        if (b == null || !(Rgd.parse(b).root.get(0xc5ee77cf) instanceof Map<?, ?> x)) return new int[] {1200, 100};
        int r = (int) n(x.get(Rgd.hash("requisition"))), p = (int) n(x.get(Rgd.hash("power")));
        return race.equals("necrons") ? new int[] {0, Math.max(900, p)} : new int[] {r <= 0 || r > 5000 ? 1200 : r, p};
    }

    public static double[] raceStart(String race) {
        byte[] b = UaFiles.own("attrib/racebps/" + RACES.getOrDefault(race, race) + ".rgd");
        if (b == null) return new double[5];
        Map<Integer, Object> r = Rgd.parse(b).root;
        double[] d = new double[5];
        if (r.get(0xc5ee77cf) instanceof Map<?, ?> x) { d[0] = n(x.get(Rgd.hash("population"))); d[3] = n(x.get(Rgd.hash("souls"))); }
        if (r.get(0xfd01714f) instanceof Map<?, ?> x) { d[2] = n(x.get(0x03ae4deb)); d[1] = n(x.get(0x14098299)); }
        // Daemons and Sisters may keep more than the usual 400
        if (r.get(0x8536a1ec) instanceof Map<?, ?> x) d[1] = Math.max(d[1], n(x.get(Rgd.hash("population"))));
        if (r.get(0x8536a1ec) instanceof Map<?, ?> x) d[4] = n(x.get(Rgd.hash("souls")));
        return d;
    }

    private static final Map<String, List<String>> helps = new ConcurrentHashMap<>();

    /** What UA writes under a unit's or building's name. */
    public static List<String> help(String ebps) {
        return helps.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.read(k);
            List<String> l = new ArrayList<>();
            if (b == null) return l;
            Map<Integer, Object> m = Rgd.parse(b).root;
            for (int i = 1; i <= 8; i++) {
                String t = str(m, "ui_ext", "ui_info", "help_text_list", String.format("text_%02d", i));
                t = t == null || t.equals("$0") ? null : text(t);
                if (t != null && !t.isBlank()) l.add(t.replace("\\n", " ").trim());
            }
            return l;
        });
    }

    private static double n(Object o) { return o instanceof Number x ? x.doubleValue() : 0; }

    private static final Map<String, double[]> powers = new ConcurrentHashMap<>();

    /** Souls and faith an ability takes. */
    public static double[] powerCost(String path) {
        return powers.computeIfAbsent(path, k -> {
            byte[] b = UaFiles.read(k);
            double[] d = new double[3];
            if (b != null && ApocConfig.uaUnits) seek(Rgd.parse(b).root, d);
            return d;
        });
    }

    private static void seek(Map<?, ?> m, double[] d) {
        if (m.containsKey(Rgd.hash("requisition")) || m.containsKey(Rgd.hash("souls"))) { d[1] = Math.max(d[1], n(m.get(Rgd.hash("souls")))); d[2] = Math.max(d[2], n(m.get(Rgd.hash("faith")))); }
        for (Object v : m.values()) if (v instanceof Map<?, ?> x) seek(x, d);
    }

    // ---- looks

    /** Which of the random heads and trims the soldier being drawn has, 0 to 4. */
    public static int face;

    /** What shows and moves on a unit with these weapons in hand (-1 = its normal ones). */
    public static Clips look(String ebps, int up, int blade, List<Sheets.Upgrade> ups) {
        return clips.computeIfAbsent(ebps + "|" + up + "|" + blade + "|" + face, k -> {
            byte[] b = UaFiles.own(ebps);
            Clips none = new Clips("-", null, null, null, null, null);
            if (b == null) return none;
            Map<Integer, Object> m = Rgd.parse(b).root;
            Whe w = model(m) == null ? null : Whe.of(model(m));
            if (w == null) return none;
            Map<String, Object> s = new HashMap<>();
            s.put("random_display", 0.1f + 0.2f * (k.charAt(k.length() - 1) - '0'));
            for (int h = 1; h <= 16; h++) {
                if (!(get(m, "combat_ext", "hardpoints", String.format("hardpoint_%02d", h)) instanceof Map<?, ?> hp) || !(hp.get(SLOT_VAR) instanceof String var) || var.isBlank()) continue;
                int c = h == 1 ? up : h == 2 ? blade : -1;
                String want = c >= 0 && c < ups.size() ? Blueprints.base(ups.get(c).weapon()) : null;
                // a melee choice can sit on the first hardpoint and the other way round, so look at both
                String value = null, first = null;
                for (int i = 1; i <= 12; i++) {
                    if (!(((Map<?, ?>) hp).get(Rgd.hash("weapon_table")) instanceof Map<?, ?> t) || !(t.get(Rgd.hash(String.format("weapon_%02d", i))) instanceof Map<?, ?> x)) continue;
                    if (!(x.get(WEAPON_VALUE) instanceof String v) || v.isBlank()) continue;
                    if (first == null) first = v;
                    String wp = x.get(Rgd.hash("weapon")) instanceof String z ? Blueprints.base(z) : "";
                    for (int u : new int[] {up, blade}) if (u >= 0 && u < ups.size() && Blueprints.base(ups.get(u).weapon()).equals(wp)) value = v;
                }
                if (value == null) value = first;
                if (value != null) s.put(var.toLowerCase(Locale.ROOT), value);
            }
            List<String> idle = w.play("default", s);
            Map<String, Object> run = new HashMap<>(s), fire = new HashMap<>(s);
            run.put("velocity", 5f);
            fire.put("weapon_range_firing_main", 1f);
            for (int i = 2; i <= 8; i++) fire.put("attack_range_" + i, 1f);
            Clips c = new Clips(String.join(",", idle), body(idle, "idle"), body(w.play("default", run), "run", "move", "walk"), body(w.play("default", fire), "fir", "attack", "shoot"),
                body(w.play(w.has("melee_attack") ? "melee_attack" : "default", s), "melee", "attack"), body(w.play("die", s), "die", "death"));
            byLook.put(model(m) + "|" + c.vis, c);
            return c;
        });
    }

    /** The weapon a unit starts with, near or far. */
    public static String firstWeapon(String ebps, boolean melee) {
        byte[] b = UaFiles.own(ebps);
        if (b == null) return "";
        Map<Integer, Object> m = Rgd.parse(b).root;
        for (int k = 0; k < 2; k++) for (int h = 1; h <= 8; h++) for (int w = k == 0 ? 1 : 3; w <= (k == 0 ? 2 : 16); w++) {
            String x = str(m, "combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", String.format("weapon_%02d", w), "weapon");
            if (x == null || x.isBlank() || x.contains("dummy")) continue;
            if (Boolean.TRUE.equals(get(file("weapon/" + Blueprints.base(x)), "melee_weapon")) == melee) return Blueprints.base(x);
        }
        return "";
    }

    /** The animation that moves the body: the last one that isn't about showing parts, aiming or treads. */
    private static String body(List<String> l, String... like) {
        String any = null;
        for (String s : l) {
            if (s.startsWith("vis") || s.contains("aim_") || s.contains("_aim") || s.contains("vis_") || s.contains("tread") || s.contains("horiz") || s.contains("vert") || s.contains("overlay")) continue;
            for (String x : like) if (s.contains(x)) return s;
            any = s;
        }
        return any;
    }

    private static final Map<String, Clips> byLook = new ConcurrentHashMap<>();

    /** The animations that go with this model showing these parts, or null for the mod's own units. */
    public static Clips lookByVis(String model, String vis) { return model == null || vis == null ? null : byLook.get(model + "|" + vis); }
}
