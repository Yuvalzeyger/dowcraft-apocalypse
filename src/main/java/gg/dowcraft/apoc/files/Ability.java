package gg.dowcraft.apoc.files;

import gg.dowcraft.dow.Rgd;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** One of UA's abilities, as its file describes it. Lengths are metres (a metre is a block), times are seconds. */
public record Ability(String id, String name, List<String> help, String icon, String act, float range, float radius, String filter, float least, float most, float morale, Map<String, Float> pierce, Set<String> only,
                      float force, float duration, float recharge, float refresh, float delay, double[] cost, String child, List<Change> changes, boolean self, boolean ground, String spawns, String shot, List<String> needs, float stray) {

    /** how: 0 adds, 1 multiplies, 2 switches (below nothing is off, above is on). */
    public record Change(String type, int how, double value, float lasts) {}

    public boolean passive() { return act.equals("always_on"); }
    public boolean aimed() { return act.equals("targeted"); }
    public boolean hurts() { return most > 0 && !filter.equals("own") && !filter.equals("allied"); }
    public boolean kind() { return filter.equals("own") || filter.equals("allied"); }

    /** What UA shows and plays for it: on the caster or the spot when it starts, a mark on the spot, on the ground each time it works, and on whoever it hits. */
    public record Look(String start, String mark, String ground, String hit) { public boolean any() { return !(start + mark + ground + hit).isEmpty(); } }
    private static final Map<String, Look> looks = new ConcurrentHashMap<>();
    private static final int START = 0xa10907c0, START2 = 0x6ee3d0a1, MARK = 0x650d1974, MARK2 = 0xcad74590, GROUND = 0x14bad254, HITS = 0xe379fc61;

    public Look look() {
        return looks.computeIfAbsent(id, k -> {
            byte[] b = bytes(k);
            if (b == null) return new Look("", "", "", "");
            Map<Integer, Object> m;
            try { m = Rgd.parse(b).root; } catch (RuntimeException e) { return new Look("", "", "", ""); }
            String hit = "", ground = "";
            if (UaUnits.get(m, "area_effect", "area_effect_information") instanceof Map<?, ?> x && x.get(GROUND) instanceof Map<?, ?> g && g.get(Rgd.hash("grass")) instanceof String t) ground = real(t);
            if (UaUnits.get(m, "area_effect", "weapon_damage") instanceof Map<?, ?> x && x.get(HITS) instanceof Map<?, ?> h) for (Object o : h.values()) if (hit.isEmpty() && o instanceof Map<?, ?> e && e.get(Rgd.hash("event")) instanceof String t) hit = real(t);
            String a = real(m.get(START)), c = real(m.get(MARK));
            return new Look(a.isEmpty() ? real(m.get(START2)) : a, c.isEmpty() ? real(m.get(MARK2)) : c, ground, hit);
        });
    }

    private static String real(Object o) { return o instanceof String s && UaEvents.real(s) ? s : ""; }

    private static final Ability NONE = new Ability("", "", List.of(), "-", "", 0, 0, "", 0, 0, 0, Map.of(), Set.of(), 0, 0, 0, 1, 0, new double[5], "", List.of(), false, false, "", "", List.of(), 0);
    private static final Map<String, Ability> all = new ConcurrentHashMap<>();
    private static final Map<String, List<Ability>> units = new ConcurrentHashMap<>();
    private static final Map<String, String> where = new ConcurrentHashMap<>();

    /** UA's ability with this path or name, or null. */
    public static Ability get(String path) {
        if (path == null || path.isBlank()) return null;
        String base = Blueprints.base(path).toLowerCase(Locale.ROOT);
        if (path.contains("/") || path.contains("\\")) where.putIfAbsent(base, UaUnits.norm(path));
        Ability a = all.computeIfAbsent(base, Ability::read);
        return a == NONE ? null : a;
    }

    private static byte[] bytes(String base) {
        String p = where.get(base);
        byte[] b = p == null ? null : UaFiles.read("attrib/" + p + ".rgd");
        if (b != null) return b;
        for (String f : UaFiles.list("attrib/abilities/")) if (f.endsWith("/" + base + ".rgd")) return UaFiles.read(f);
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Ability read(String base) {
        byte[] b = bytes(base);
        if (b == null) return NONE;
        Map<Integer, Object> m;
        try { m = Rgd.parse(b).root; } catch (RuntimeException e) { return NONE; }
        return make(base, m);
    }

    /** What a bomb or trap does when it goes off, or null. */
    @SuppressWarnings("unchecked")
    public static Ability blast(String ebps) {
        String id = Blueprints.base(ebps) + "_bomb_blast";
        Ability a = all.computeIfAbsent(id, k -> {
            byte[] b = UaFiles.read(ebps);
            if (b == null) return NONE;
            Map<Integer, Object> m = Rgd.parse(b).root;
            Ability best = NONE;
            for (int i = 1; i <= 12; i++) {
                if (!(UaUnits.get(m, "death_explosion_ext", "death_explosions", String.format("death_explosion_%02d", i), "area_effect") instanceof Map<?, ?> x)) continue;
                Ability c = make(id, new HashMap<>(Map.of(Rgd.hash("area_effect"), x)));
                if (c.most > best.most) best = c;
            }
            return best;
        });
        return a == NONE ? null : a;
    }

    @SuppressWarnings("unchecked")
    private static Ability make(String base, Map<Integer, Object> m) {
        String[] d = {"area_effect", "weapon_damage", "armour_damage"};
        Map<String, Float> pierce = new HashMap<>();
        Set<String> only = new HashSet<>();
        for (int i = 1; i <= 15; i++) {
            String e = String.format("entry_%02d", i), t = UaUnits.str(m, d[0], d[1], d[2], "armour_piercing_types", e, "armour_type", "$REF");
            if (t != null && !t.endsWith("tp_armour.lua")) pierce.put(Blueprints.base(t), UaUnits.num(m, 0, d[0], d[1], d[2], "armour_piercing_types", e, "armour_piercing_value"));
            t = UaUnits.str(m, d[0], "area_effect_information", "target_filter", e, "$REF");
            if (t != null && !t.endsWith("tp_armour.lua")) only.add(Blueprints.base(t));
        }
        List<Change> l = new ArrayList<>();
        if (UaUnits.get(m, d[0], d[1], "modifiers") instanceof Map<?, ?> x) for (Object o : x.values()) {
            if (!(o instanceof Map<?, ?> y)) continue;
            Map<Integer, Object> z = (Map<Integer, Object>) y;
            String t = UaUnits.str(z, "modifier", "$REF");
            if (t == null || t.contains("no_modifier")) continue;
            String how = String.valueOf(UaUnits.str(z, "modifier", "usage_type", "$REF"));
            l.add(new Change(Blueprints.base(t), how.contains("addition") ? 0 : how.contains("multiplication") ? 1 : 2, UaUnits.num(z, 0, "modifier", "value"), UaUnits.num(z, 0, "max_lifetime")));
        }
        List<String> help = new ArrayList<>(), needs = new ArrayList<>();
        for (int i = 1; i <= 8; i++) { String t = clean(UaUnits.text(UaUnits.str(m, "ui_info", "help_text_list", String.format("text_%02d", i)))); if (!t.isEmpty()) help.add(t); }
        for (int i = 1; i <= 12; i++) {
            String t = UaUnits.str(m, "requirements", "required_" + i, "$REF");
            if (t == null) continue;
            if (t.endsWith("required_research.lua")) { String r = UaUnits.str(m, "requirements", "required_" + i, "research_name"); if (r != null && !r.isBlank()) needs.add((Boolean.TRUE.equals(UaUnits.get(m, "requirements", "required_" + i, "research_must_not_be_complete")) ? "!" : "") + UaUnits.norm(r)); }
            else need(m, "required_" + i, t.substring(t.lastIndexOf('/') + 1), needs);
        }
        String act = String.valueOf(UaUnits.str(m, "activation", "$REF"));
        double[] cost = {UaUnits.num(m, 0, "fire_cost", "requisition"), UaUnits.num(m, 0, "fire_cost", "power"), UaUnits.num(m, 0, "fire_cost", "souls"), UaUnits.num(m, 0, "fire_cost", "faith"), UaUnits.num(m, 0, "fire_cost", "population")};
        return new Ability(base, UaUnits.neat(clean(UaUnits.text(UaUnits.str(m, "ui_info", "screen_name_id"))), base), help, UaUnits.icon(m), act.contains("always") ? "always_on" : act.contains("targeted") ? "targeted" : act.contains("toggled") ? "toggled" : "timed",
            UaUnits.num(m, 0, "range"), UaUnits.num(m, 0, d[0], "area_effect_information", "radius"), Blueprints.base(String.valueOf(UaUnits.str(m, d[0], "area_effect_information", "filter_type", "$REF"))).replace("tp_area_filter_", ""),
            UaUnits.num(m, 0, d[0], d[1], d[2], "min_damage"), UaUnits.num(m, 0, d[0], d[1], d[2], "max_damage"), UaUnits.num(m, 0, d[0], d[1], d[2], "morale_damage"), pierce, only,
            UaUnits.num(m, 0, d[0], "throw_data", "force_max"), UaUnits.num(m, 0, "duration_time"), UaUnits.num(m, 0, "recharge_time"), Math.max(0.25f, UaUnits.num(m, 1, "refresh_time")), UaUnits.num(m, 0, "initial_delay_time"), cost,
            opt(UaUnits.str(m, "child_ability_name")), l, Boolean.TRUE.equals(UaUnits.get(m, "target_self")), Boolean.TRUE.equals(UaUnits.get(m, "target_ground")), opt(UaUnits.str(m, "spawned_entity_name")), opt(UaUnits.str(m, "projectile_name")), needs, UaUnits.num(m, 0, "random_offset"));
    }

    /** Whatever else UA asks for: add-ons, buildings, squads, health, held places. Those beginning with @ are looked at in the field. */
    private static void need(Map<Integer, Object> m, String at, String kind, List<String> needs) {
        String k = kind.substring(kind.lastIndexOf('\\') + 1).replace(".lua", "");
        java.util.function.Function<String, String> n = x -> { String v = UaUnits.str(m, "requirements", at, x); return v == null || v.isBlank() ? "" : UaUnits.norm(v); };
        java.util.function.BiConsumer<String, String> add = (p, v) -> { if (!v.isEmpty()) needs.add(p + v); };
        switch (k) {
            case "global_required_addon" -> add.accept("", n.apply("global_addon_name"));
            case "local_required_addon" -> add.accept("", n.apply("addon_name"));
            case "local_required_addon_exclusive" -> add.accept("!", n.apply("mutually_exclusive_with"));
            case "required_structure" -> add.accept("@s:", Blueprints.base(n.apply("structure_name")));
            case "required_structure_exclusive" -> add.accept("@n:", Blueprints.base(n.apply("structure_name_exclusive")));
            case "required_structure_either" -> add.accept("@s:", Blueprints.base(n.apply("structure_name_either")) + "|" + Blueprints.base(n.apply("structure_name_or")));
            case "required_research_either" -> add.accept("@e:", n.apply("research_name_either") + "|" + n.apply("research_name_or"));
            case "required_squad" -> { String q = Blueprints.base(n.apply("squad_name")); if (!q.isEmpty()) needs.add("@q:" + (int) UaUnits.num(m, 1, "requirements", at, "min_count") + ":" + q); }
            case "required_health" -> needs.add("@h:" + UaUnits.num(m, 0, "requirements", at, "min_health_fraction"));
            case "required_ownership" -> { String o = n.apply("own_name"); if (!o.isEmpty()) needs.add("@o:" + (int) UaUnits.num(m, 1, "requirements", at, "owned_count") + ":" + o); }
            case "required_total_pop" -> needs.add("@p:" + (int) UaUnits.num(m, 0, "requirements", at, "population_required"));
            default -> {}
        }
    }

    private static String opt(String s) { return s == null ? "" : s; }
    private static String clean(String s) { return s == null || s.startsWith("$") ? "" : s.replace("\\n", " ").replaceAll("\\s+", " ").trim(); }

    /** Everything a unit can do. */
    public static List<Ability> of(String ebps) {
        return ebps == null || !gg.dowcraft.apoc.world.Match.abilities() ? List.of() : units.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.own(k);
            if (b == null) b = UaFiles.read(k);
            if (b == null || !ApocConfig.uaUnits) return List.of();
            Map<Integer, Object> m = Rgd.parse(b).root;
            List<Ability> l = new ArrayList<>();
            for (int i = 1; i <= 40; i++) {
                String s = UaUnits.str(m, "ability_ext", "abilities", String.format("ability_%02d", i));
                Ability a = s == null || s.isBlank() ? null : get(s);
                if (a != null && !l.contains(a)) l.add(a);
            }
            return List.copyOf(l);
        });
    }

    /** What he can do on command: no upgrades of upgrades, no sprint that every UA soldier has. */
    public static List<Ability> active(String ebps) {
        List<Ability> l = new ArrayList<>();
        for (Ability a : of(ebps)) if (!a.passive() && !a.name.isEmpty()) l.add(a);
        // running comes last: everyone has it
        l.sort(java.util.Comparator.comparingInt((Ability a) -> a.id.contains("run!") ? 1 : 0));
        return l;
    }
}
