package gg.dowcraft.apoc.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Plans in several steps: a camp first, then a feint; an ambush, and the blow while he runs for help. Warlords make their own, a language model can write any. */
final class Schemes {
    static final class Scheme {
        String name = "";
        final List<String> steps = new ArrayList<>();
        int at, since = -1, tried;
        double score;
        int fights;
        /** The missions of the step that runs. */
        final List<Integer> ids = new ArrayList<>();
    }

    /** What a Warlord thinks of by himself. */
    private static final Map<String, List<String>> OWN = new LinkedHashMap<>();
    static {
        OWN.put("scheme siege", List.of("camp", "wait 3", "attack feint"));
        OWN.put("scheme hunt", List.of("ambush", "wait 2", "attack flank"));
        OWN.put("scheme sky", List.of("wait 2", "attack strike", "attack front"));
        OWN.put("scheme mole", List.of("ambush", "attack tunnel"));
        OWN.put("scheme storm", List.of("grow", "wait 4", "attack pincer"));
        OWN.put("scheme night", List.of("camp", "attack night"));
    }

    private static final Random rnd = new Random();

    private Schemes() {}

    /** Orders from the language model. Steps that make no sense are left out. */
    static void plan(Commander.Army a, JsonObject o, List<String> can, List<Integer> foes) {
        if (a.scheme != null && a.scheme.at > 0 && a.scheme.at < a.scheme.steps.size()) return; // first finish what was begun
        if (!o.has("steps") || !o.get("steps").isJsonArray()) return;
        Scheme s = new Scheme();
        for (JsonElement e : o.getAsJsonArray("steps")) {
            String t = clean(e.isJsonPrimitive() ? e.getAsString() : "", can, foes, a.plan == null ? -1 : a.plan.target);
            if (t != null && s.steps.size() < 4) s.steps.add(t);
        }
        if (!s.steps.isEmpty()) { a.scheme = s; a.told.clear(); }
    }

    private static String clean(String s, List<String> can, List<Integer> foes, int target) {
        String[] w = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").strip().split("\\s+");
        int n = -1;
        String trick = "";
        for (String x : w) if (x.matches("\\d+") && n < 0) n = Math.min(99, Integer.parseInt(x.length() > 3 ? "99" : x)); else if (can.contains(x)) trick = x;
        String what = w.length == 0 ? "" : w[0];
        if (what.equals("wait")) return "wait " + Math.max(1, Math.min(8, n < 0 ? 3 : n));
        if (what.equals("grow")) return "grow";
        int f = foes.contains(n) ? n : target;
        if (f < 0) return null;
        if (what.equals("ambush") || what.equals("camp")) return what + " " + f;
        return what.equals("attack") || !trick.isEmpty() ? "attack " + f + (trick.isEmpty() ? "" : " " + trick) : null;
    }

    /** Every five seconds, for an army that isn't resting. */
    static void tick(ServerWorld w, DowState st, Commander.Army a) {
        Scheme s = a.scheme;
        if (s == null) { idea(st, a); return; }
        if (s.at >= s.steps.size()) { over(a); return; }
        String[] t = s.steps.get(s.at).split(" ");
        int now = Commander.clock(), f = t.length > 1 && t[1].matches("\\d+") && !t[0].equals("wait") ? Integer.parseInt(t[1]) : a.focus;
        boolean first = s.since < 0;
        if (first) s.since = now;
        int age = now - s.since;
        if (!t[0].equals("wait") && !t[0].equals("grow") && (f < 0 || Commander.friends(st, a.f, f) || Commander.heart(st, f) == null)) { next(a, t[0] + " called off"); return; }
        switch (t[0]) {
            case "wait" -> { if (age >= Integer.parseInt(t[1]) * 60) next(a, null); }
            case "grow" -> { a.settled = -99999; next(a, null); }
            case "ambush" -> { if (first) Tricks.ambush(w, st, a, f); if (age > 45) next(a, a.missions.stream().anyMatch(m -> m.kind == Commander.Kind.AMBUSH) ? "ambush laid" : "no place for an ambush"); }
            case "camp" -> { if (a.camps.isEmpty() && age % 30 < 5) Tricks.camp(w, st, a, f); if (!a.camps.isEmpty()) next(a, "camp built"); else if (age > 420) next(a, "no camp"); }
            default -> attack(w, st, a, s, f, t.length > 2 ? t[2] : t.length > 1 && !t[1].matches("\\d+") ? t[1] : "", age);
        }
    }

    private static void attack(ServerWorld w, DowState st, Commander.Army a, Scheme s, int f, String trick, int age) {
        if (!s.ids.isEmpty()) {
            if (a.missions.stream().noneMatch(m -> s.ids.contains(m.id) && !m.back) || age > 1500) { s.ids.clear(); next(a, null); }
            return;
        }
        double enemy = Commander.army(st, f) + Apex.num("APEX_DEF_WEIGHT", 0.5) * Commander.defence(f), mine = Commander.free(a), bold = a.genes.bold() * (a.plan == null ? 1 : a.plan.bold);
        boolean out = Habits.away(w, st, f);
        // he is out: now, even at worse odds
        double need = Apex.ratios(Apex.Phase.STRIKE)[0] / bold * enemy * (out ? 0.75 : 1) * (age > 300 ? 0.8 : 1);
        if (mine < 150 || mine < need) { if (age > 720) next(a, "never strong enough to attack"); return; }
        BlockPos goal = Commander.target(w, st, f);
        int p = goal == null ? Commander.pointOf(st, a, f) : -1;
        if (p >= 0) goal = st.points.get(p).pos;
        if (goal == null) { if (age > 120) next(a, "nothing to attack"); return; }
        List<Integer> was = a.missions.stream().map(m -> m.id).toList();
        int n = 0;
        double sum = 0, most = Commander.people(f) ? Math.max(350, 2.2 * enemy) : 1e9;
        for (Commander.Team t : a.teams.stream().filter(t -> t.mission < 0).sorted((x, y) -> Double.compare(y.value, x.value)).toList()) { if (sum >= most) break; sum += t.now(); n++; }
        if (a.plan == null) a.plan = new Oracle.Plan();
        a.plan.until = Math.max(a.plan.until, Commander.clock() + 600);
        a.plan.trick = trick;
        a.focus = f;
        Tricks.attack(w, st, a, f, p, goal, Math.max(1, n));
        for (Commander.Mission m : a.missions) if (!was.contains(m.id)) s.ids.add(m.id);
        if (s.ids.isEmpty()) next(a, "attack failed to start");
    }

    private static void next(Commander.Army a, String how) {
        Scheme s = a.scheme;
        if (how != null) a.told.add(how);
        s.at++;
        s.since = -1;
        if (s.at >= s.steps.size()) over(a);
    }

    private static void over(Commander.Army a) {
        Scheme s = a.scheme;
        a.scheme = null;
        a.schemed = Commander.clock();
        if (s.fights > 0 && !s.name.isEmpty()) Genes.learn(Commander.race(a), s.name, s.score / s.fights);
        Apocalypse.LOG.info("{} finished a scheme {}: {}", Commander.race(a), s.steps, a.told);
    }

    /** How a fight of this scheme went, from -1 to more than 1. */
    static void result(Commander.Army a, Commander.Mission m, double score, double sent, double lost, double did) {
        String r = "attack on army " + m.enemy + " (" + m.trick + "): sent " + Math.round(sent) + ", lost " + Math.round(lost) + ", destroyed " + Math.round(did);
        a.told.add(r);
        while (a.told.size() > 6) a.told.remove(0);
        if (a.scheme != null && a.scheme.ids.contains(m.id)) { a.scheme.score += score; a.scheme.fights++; }
    }

    /** Warlords come up with something every quarter of an hour, and remember what worked for their race. */
    private static void idea(DowState st, Commander.Army a) {
        if (Tricks.wits() < 4 || !Commander.people(a.focus) || Commander.clock() - a.schemed < 600 || a.phase == Apex.Phase.BUILD || a.phase == Apex.Phase.RECOVER || rnd.nextInt(12) > 0) return;
        List<String> can = Tricks.can(a, a.teams, true), l = new ArrayList<>();
        OWN.forEach((n, s) -> { if (s.stream().allMatch(x -> !x.startsWith("attack ") || can.contains(x.substring(7)))) l.add(n); });
        if (l.isEmpty()) return;
        Scheme s = new Scheme();
        s.name = Genes.pick(Commander.race(a), l, a.genes.sly(), true);
        if (l.contains(Ways.scheme(Commander.race(a))) && rnd.nextBoolean()) s.name = Ways.scheme(Commander.race(a));
        if (!OWN.containsKey(s.name)) s.name = l.get(0);
        for (String x : OWN.get(s.name)) s.steps.add(x.startsWith("attack") ? "attack " + a.focus + " " + x.substring(7) : x.matches("ambush|camp") ? x + " " + a.focus : x);
        a.scheme = s;
        a.told.clear();
    }

    static String words(Commander.Army a) {
        if (a.scheme == null || a.scheme.at >= a.scheme.steps.size()) return "";
        List<String> l = new ArrayList<>();
        for (int i = a.scheme.at; i < a.scheme.steps.size(); i++) { String[] t = a.scheme.steps.get(i).split(" "); l.add(t.length > 1 && t[1].matches("\\d+") && !t[0].equals("wait") ? t[0] + " " + DowWorld.armyLabel(Integer.parseInt(t[1]), 0) + (t.length > 2 ? " (" + t[2] + ")" : "") : String.join(" ", t) + (t[0].equals("wait") ? " min" : "")); }
        return String.join(", then ", l);
    }
}
