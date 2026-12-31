package gg.dowcraft.apoc.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.server.world.ServerWorld;

/**
 * What makes each race's computer army its own (work order group 4): which tricks it reaches for, which plan in several steps,
 * what it takes home from what it destroys, and when it fights best. One line per race; the rest of the AI asks here.
 */
public final class Ways {
    /** likes: tricks it picks half the time when it can; always: tricks it can do whatever its wits; scheme: the plan a Warlord of this race thinks of first;
     *  loot: share of the worth it destroyed that comes home as Requisition and Power; night: how much stronger its attacks count in the dark; shy: never straight at them when another way is open. */
    record Way(List<String> likes, List<String> always, String scheme, double loot, double night, boolean shy, String why) {}

    static final Map<String, Way> ALL = Map.ofEntries(
        Map.entry("space_marines", new Way(List.of("strike", "leap", "wreckers"), List.of(), "scheme sky", 0, 1, false, "drop pods first, then armour to open the walls")),
        Map.entry("chaos", new Way(List.of("night", "pincer"), List.of(), "scheme night", 0.05, 1.1, false, "comes in the dark, from two sides")),
        Map.entry("orks", new Way(List.of("wave", "torch", "front"), List.of(), "scheme storm", 0.25, 1, false, "loots what it wrecks, so it attacks often and in waves")),
        Map.entry("eldar", new Way(List.of("hitrun", "flank", "feint"), List.of(), "scheme hunt", 0, 1, true, "never where you expect them, and gone again")),
        Map.entry("guard", new Way(List.of("ridge", "siege", "wave"), List.of(), "scheme siege", 0, 1, false, "a camp, tanks first, then the infantry in waves")),
        Map.entry("necrons", new Way(List.of("wave", "front"), List.of(), "scheme storm", 0, 1, false, "slow, straight, and again")),
        Map.entry("tau", new Way(List.of("ridge", "hitrun", "strike"), List.of("ridge"), "scheme sky", 0, 1, true, "keeps its distance: quick raids and strikes from the air, never a brawl")),
        Map.entry("sisters", new Way(List.of("front", "wave"), List.of(), "scheme siege", 0, 1, false, "straight at the heretic, wave after wave")),
        Map.entry("dark_eldar", new Way(List.of("dusk", "hitrun"), List.of("dusk"), "scheme hunt", 0.15, 1.2, true, "raids at night for souls, lays ambushes, leaves before help comes")),
        Map.entry("tyranids", new Way(List.of("burrow", "tunnel", "wave"), List.of("tunnel"), "scheme mole", 0.35, 1, false, "comes up from below and feeds on what it kills")),
        Map.entry("daemons", new Way(List.of("sting", "strike"), List.of(), "scheme hunt", 0.2, 1.1, false, "raids for what it can carry off; it gathers nothing itself")),
        Map.entry("inquisition", new Way(List.of("strike", "sting"), List.of(), "scheme sky", 0, 1, false, "strikes at the heart and withdraws")));

    private static final Way PLAIN = new Way(List.of(), List.of(), "", 0, 1, false, "");

    private Ways() {}

    public static boolean on() { return gg.dowcraft.apoc.world.Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.RACE_WAYS); }
    static Way of(String race) { return on() ? ALL.getOrDefault(race, PLAIN) : PLAIN; }

    /** Tricks this race can always do, added to what its wits allow. */
    static void more(String race, List<String> can, long foot, boolean onBase) {
        for (String t : of(race).always) if (!can.contains(t) && (!t.equals("tunnel") || foot >= 2)) can.add(t);
    }

    /** The trick for an attack: half the time one the race likes, when it can. Null: choose as always. */
    static String trick(String race, List<String> can, java.util.Random rnd) {
        Way y = of(race);
        List<String> l = new ArrayList<>();
        for (String t : y.likes) if (can.contains(t)) l.add(t);
        if (!l.isEmpty() && rnd.nextBoolean()) return l.get(rnd.nextInt(l.size()));
        return null;
    }

    /** Races that keep their distance drop "straight at them" when they know another way. */
    static List<String> shy(String race, List<String> can) {
        if (!of(race).shy || can.size() < 2) return can;
        List<String> l = new ArrayList<>(can);
        l.remove("front");
        return l;
    }

    /** What comes home from what was destroyed. */
    static void spoils(Commander.Army a, double did) {
        double n = of(Commander.race(a)).loot * did;
        if (n <= 0) return;
        a.req += n / 2;
        a.pow += n / 2;
    }

    /** How much more an attack of this race counts now. */
    static double might(ServerWorld w, Commander.Army a) { return w.isNight() ? of(Commander.race(a)).night : 1; }

    static String scheme(String race) { return of(race).scheme; }

    /** How the army's workers count while it is only numbers: {how much faster it builds, how much more it earns}.
     *  From the same table the player's workers use: the race's tree at the army's tier, and how many jobs its workers know. */
    static double[] labour(Commander.Army a) {
        if (!on()) return new double[] {1, 1};
        String race = Commander.race(a);
        int step = Math.max(0, Math.min(5, a.tier - 1));
        double build = gg.dowcraft.apoc.world.Trees.get(race, "worker", gg.dowcraft.apoc.world.Trees.Effect.BUILD, step) * gg.dowcraft.apoc.world.Trees.get(race, "worker", gg.dowcraft.apoc.world.Trees.Effect.WORK, step);
        if (gg.dowcraft.apoc.world.Trees.get(race, "worker", gg.dowcraft.apoc.world.Trees.Effect.TWO_JOBS, step) > 0) build *= 1.25;
        int jobs = 0;
        for (gg.dowcraft.apoc.world.Jobs.Job j : gg.dowcraft.apoc.world.Jobs.all()) if (j.needs(race) <= step) jobs++;
        double earn = 1 + 0.015 * jobs * gg.dowcraft.apoc.world.Trees.get(race, "worker", gg.dowcraft.apoc.world.Trees.Effect.GATHER, step);
        // the swarm lives on what it kills: less from the land, more from the dead (its loot share is the highest)
        if (race.equals("tyranids")) earn *= 0.85;
        return new double[] {Math.min(2, build), Math.min(1.5, earn)};
    }

    /** The table in words, for the notes and the test. */
    public static List<String> lines() {
        List<String> l = new ArrayList<>();
        new java.util.TreeMap<>(ALL).forEach((r, y) -> l.add(r + ": likes " + y.likes + (y.always.isEmpty() ? "" : ", always can " + y.always) + ", plan \"" + y.scheme.replace("scheme ", "") + "\"" + (y.loot > 0 ? ", takes home " + Math.round(y.loot * 100) + "% of what it destroys" : "") + (y.night > 1 ? ", +" + Math.round((y.night - 1) * 100) + "% at night" : "") + (y.shy ? ", never straight at them" : "") + ". " + y.why));
        return l;
    }
}
