package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowWorld;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * The worker trees as a table: what each worker upgrade changes for a race's worker or builder leader.
 * The rows lie in resources/apoc_trees/trees.txt (its head explains them); this class only reads them and answers "how much?".
 * A new plain effect for a race is a new row there, not new code. Ours, not UA's: the rule WORKER_STEPS switches it.
 */
public final class Trees {
    public enum Effect {
        HEALTH("health"), ARMOUR("armour"), DAMAGE("damage"), WALK("walking speed"), WORK("work speed"), GATHER("gathering speed"), BUILD("building speed"), REPAIR("repair speed"),
        CARRY("carried"), CAPTURE("capture speed"), DISMANTLE("dismantling speed"), SOULS("soul energy"), PRICE("price"), TRADE("village prices"),
        REGEN("% of health a second", false), LOOT("blocks pick-up range", false), FLY("blocks of flight", false), TWO_JOBS("two jobs at once", false);
        public final String words;
        /** Multiplies (1 = nothing) or is an amount (0 = nothing). */
        public final boolean times;
        Effect(String w) { this(w, true); }
        Effect(String w, boolean t) { words = w; times = t; }
        double none() { return times ? 1 : 0; }
    }

    public record Row(String race, String unit, Effect effect, double[] v, double[] aura, String on, List<String> only) {
        boolean self() { return aura == null; }
        double at(int step) { return step <= 0 ? effect.none() : v[Math.min(5, step) - 1]; }
    }

    public static final String WORKER = "worker";
    private static volatile List<Row> rows;
    private static final Set<String> unfinished = new HashSet<>();
    /** Job rows, left for Jobs to read. */
    static final List<String> jobs = new ArrayList<>();
    private static final Map<String, String> units = new HashMap<>();
    /** What the land gives besides: a piece of a biome's name, the thing, the chance in percent for each load, how many. */
    public record Biome(String piece, net.minecraft.item.Item item, int chance, int n) {}
    private static final List<Biome> biomes = new ArrayList<>();
    public static List<Biome> land(String biome) { rows(); List<Biome> l = new ArrayList<>(); for (Biome b : biomes) if (biome.contains(b.piece) && b.item != net.minecraft.item.Items.AIR) l.add(b); return l; }
    /** What the auras give right now; made anew once a second. */
    private static volatile Map<UUID, EnumMap<Effect, Double>> auras = Map.of();

    private Trees() {}

    public static void clear() { auras = Map.of(); units.clear(); rows = null; }

    // ---- reading the table

    private static synchronized List<Row> rows() {
        if (rows != null) return rows;
        List<Row> l = new ArrayList<>();
        unfinished.clear(); jobs.clear(); biomes.clear();
        try (InputStream in = Trees.class.getResourceAsStream("/apoc_trees/trees.txt")) { if (in != null) read(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList(), l, "trees.txt"); } catch (Exception e) { Apocalypse.LOG.warn("Worker trees: {}", e.toString()); }
        try {
            Path own = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("dowcraft-apocalypse-trees.txt");
            if (Files.isRegularFile(own)) read(Files.readAllLines(own, StandardCharsets.UTF_8), l, own.getFileName().toString());
        } catch (Exception e) { Apocalypse.LOG.warn("Worker trees of your own: {}", e.toString()); }
        return rows = List.copyOf(l);
    }

    private static void read(List<String> lines, List<Row> l, String from) {
        int n = 0;
        for (String raw : lines) {
            n++;
            String s = raw.contains("#") ? raw.substring(0, raw.indexOf('#')) : raw;
            s = s.trim();
            if (s.isEmpty()) continue;
            try {
                String[] t = s.split("\\s+");
                if (t[0].equals("job")) { jobs.add(s); continue; }
                if (t[0].equals("biome")) { biomes.add(new Biome(t[1], net.minecraft.registry.Registries.ITEM.get(net.minecraft.util.Identifier.ofVanilla(t[2])), Integer.parseInt(t[3]), t.length > 4 ? Integer.parseInt(t[4]) : 1)); continue; }
                if (t[0].equals("unfinished")) { unfinished.add(t[1] + " " + t[2]); continue; }
                Effect e = Effect.valueOf(t[2].toUpperCase(Locale.ROOT));
                double[] v = new double[5], aura = null;
                String on = "all";
                List<String> only = List.of();
                int i = 3;
                if (t[i].endsWith("%")) { double p = Double.parseDouble(t[i].substring(0, t[i].length() - 1)) / 100; for (int k = 0; k < 5; k++) v[k] = 1 + p * (k + 1); i++; }
                else for (int k = 0; k < 5; k++) v[k] = Double.parseDouble(t[i++]);
                for (; i < t.length; i++) {
                    String[] o = t[i].split("=", 2);
                    switch (o[0]) {
                        case "aura" -> { String[] a = o[1].split(","); aura = new double[5]; for (int k = 0; k < 5; k++) aura[k] = Double.parseDouble(a[Math.min(k, a.length - 1)]); }
                        case "on" -> on = o[1];
                        case "only" -> only = List.of(o[1].split(","));
                        default -> throw new IllegalArgumentException("unknown word " + t[i]);
                    }
                }
                if (aura == null && !on.equals("all")) aura = new double[5];
                Row r = new Row(t[0], t[1], e, v, aura, on, only);
                // the same row again (from the file of your own) replaces the first
                l.removeIf(x -> x.race.equals(r.race) && x.unit.equals(r.unit) && x.effect == r.effect && Objects.equals(x.on, r.on) && x.self() == r.self() && x.only.equals(r.only));
                l.add(r);
            } catch (Exception e) { Apocalypse.LOG.warn("Worker trees: line {} of {} is not understood ({}): {}", n, from, e.toString(), raw); }
        }
    }

    public static int size() { return rows().size(); }

    // ---- who is what

    private static String race(int side) { return side < 0 || side >= Sheets.FACTIONS.size() ? "" : Sheets.FACTIONS.get(side).id(); }

    /** The unit name of the table that fits this unit id ("worker", "techmarine"), or "". */
    public static String unit(String race, String id) {
        if (id == null || id.isEmpty()) return "";
        return units.computeIfAbsent(race + " " + id, k -> {
            String low = id.toLowerCase(Locale.ROOT);
            for (Row r : rows()) if (!r.unit.equals(WORKER) && (r.race.equals("*") || r.race.equals(race)) && low.contains(r.unit)) return r.unit;
            for (String u : unfinished) { String[] t = u.split(" "); if (!t[1].equals(WORKER) && t[0].equals(race) && low.contains(t[1])) return t[1]; }
            return "";
        });
    }

    private static String unit(LivingEntity e, String race) {
        if (e instanceof WorkerEntity) return WORKER;
        DowData.Role r = e instanceof WarriorEntity w ? w.role() : e instanceof ServerPlayerEntity p && DowWorld.playerFaction(p) >= 0 ? DowWorld.playerRole(p) : null;
        return r == null ? "" : unit(race, r.row().id() + " " + r.row().ebps());
    }

    public static boolean unfinished(String race, String unit) { rows(); return unfinished.contains(race + " " + unit); }

    // ---- how much

    /** What the table gives this unit itself at this worker upgrade. */
    public static double get(String race, String unit, Effect e, int step) {
        double n = e.none();
        if (step <= 0 || unit.isEmpty()) return n;
        for (Row r : rows()) if (r.self() && r.effect == e && r.unit.equals(unit) && (r.race.equals("*") || r.race.equals(race))) n = e.times ? n * r.at(step) : Math.max(n, r.at(step));
        return n;
    }

    /** The race's worker, for whoever owns him. */
    public static double worker(UUID owner, int side, Effect e) { return !Workers.on() ? e.none() : get(race(side), WORKER, e, Workers.level(owner, side)); }

    /** This unit: its own rows and the auras it stands in. */
    public static double of(LivingEntity who, UUID owner, int side, Effect e) {
        if (who == null || !Workers.on() || rows().isEmpty()) return e.none();
        String race = race(side);
        double n = get(race, unit(who, race), e, Workers.level(owner, side)), a = aura(who.getUuid(), e);
        return e.times ? n * a : Math.max(n, a);
    }

    public static double of(Census.Rec r, Effect e) { return r == null || r.live == null ? e.none() : of(r.live, r.owner, r.faction, e); }

    public static double of(LivingEntity who, Effect e) {
        if (who instanceof ServerPlayerEntity p) return of(p, p.getUuid(), DowWorld.playerFaction(p), e);
        return who == null ? e.none() : of(Census.get(who.getUuid()), e);
    }

    /** Only what others near it give. */
    public static double aura(UUID id, Effect e) {
        EnumMap<Effect, Double> m = auras.get(id);
        Double n = m == null ? null : m.get(e);
        return n == null ? e.none() : n;
    }

    // ---- auras, once a second

    private static boolean fits(Row r, Census.Rec t) {
        boolean kind = switch (r.on) {
            case "worker" -> t.kind == Census.Kind.WORKER;
            case "infantry", "squad" -> t.kind == Census.Kind.WARRIOR;
            case "vehicle" -> t.kind == Census.Kind.VEHICLE;
            case "turret" -> t.live instanceof StructureEntity s && s.part().equals("turret");
            case "building" -> t.kind == Census.Kind.BUILDING;
            default -> true;
        };
        if (!kind || r.only.isEmpty()) return kind;
        String id = (t.ebp + " " + (t.live instanceof VehicleEntity v && v.row() != null ? v.row().id() : "")).toLowerCase(Locale.ROOT);
        for (String o : r.only) if (id.contains(o)) return true;
        return false;
    }

    public static void tick() {
        if (Match.server() == null || !Workers.on()) { auras = Map.of(); return; }
        List<Row> far = rows().stream().filter(r -> !r.self()).toList();
        if (far.isEmpty()) { auras = Map.of(); return; }
        Map<UUID, EnumMap<Effect, Double>> m = new HashMap<>();
        List<Census.Rec> all = new ArrayList<>(Census.all());
        for (Census.Rec src : all) {
            if (src.live == null || !src.live.isAlive() || src.kind == Census.Kind.BUILDING) continue;
            String race = race(src.faction), unit = unit(src.live, race);
            if (unit.isEmpty()) continue;
            int step = -1;
            for (Row r : far) {
                if (!r.unit.equals(unit) || !(r.race.equals("*") || r.race.equals(race))) continue;
                if (step < 0) step = Workers.level(src.owner, src.faction);
                if (step <= 0) break;
                double v = r.at(step), reach = r.aura[step - 1];
                if (v == r.effect.none()) continue;
                String host = r.on.equals("squad") ? gg.dowcraft.apoc.kit.Leaders.host(src) : null;
                if (r.on.equals("squad") && host == null) continue;
                for (Census.Rec t : all) {
                    if (t == src || t.live == null || t.faction != src.faction || !Objects.equals(t.owner, src.owner) || !fits(r, t)) continue;
                    if (host != null ? !host.equals(gg.dowcraft.apoc.kit.Leaders.key(t)) : t.live.getWorld() != src.live.getWorld() || t.live.squaredDistanceTo(src.live) > reach * reach) continue;
                    // two of the same kind do not add up: the stronger counts
                    m.computeIfAbsent(t.id, k -> new EnumMap<>(Effect.class)).merge(r.effect, v, (a, b) -> r.effect.times ? (Math.abs(a - 1) >= Math.abs(b - 1) ? a : b) : Math.max(a, b));
                }
            }
        }
        auras = m;
    }

    // ---- in words

    private static String say(Row r, int step) {
        double v = r.at(step);
        if (v == r.effect.none()) return null;
        String s;
        if (r.effect == Effect.TWO_JOBS) s = "does two jobs at once: while he gathers, he also builds what stands within 16 blocks";
        else if (!r.effect.times) s = (v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v)) + " " + r.effect.words;
        else { long p = Math.round((v - 1) * 100); s = (p > 0 ? "+" : "") + p + "% " + r.effect.words; }
        if (r.self()) return s;
        String whom = (r.only.isEmpty() ? "" : "some ") + switch (r.on) { case "worker" -> "workers"; case "infantry" -> "soldiers"; case "vehicle" -> "vehicles"; case "turret" -> "turrets"; case "building" -> "buildings"; case "squad" -> "the squad he joins"; default -> "everything of yours"; };
        return s + " for " + whom + (r.on.equals("squad") ? "" : " within " + (int) r.aura[step - 1] + " blocks");
    }

    /** What worker upgrade N gives this unit by the table, as one line; empty when nothing. */
    public static String words(String race, String unit, int step) {
        List<String> l = new ArrayList<>();
        for (Row r : rows()) if (r.unit.equals(unit) && (r.race.equals("*") || r.race.equals(race))) {
            String s = say(r, step);
            // the special case of a row (only=...) is not said twice
            if (s != null && !l.contains(s) && (r.only.isEmpty() || l.stream().noneMatch(x -> x.startsWith(s.substring(0, s.indexOf(' ')))))) l.add(s);
        }
        return String.join(", ", l);
    }

    /** For the codex: all five upgrades of a unit that is not the worker. Empty for everybody else. */
    public static List<String> page(String race, String id) {
        String unit = unit(race, id);
        List<String> l = new ArrayList<>();
        if (unit.isEmpty()) return l;
        for (int i = 1; i <= 5; i++) { String s = words(race, unit, i); if (!s.isEmpty()) l.add("Worker upgrade " + i + ": " + s + "."); }
        if (unfinished(race, unit)) l.add("(unfinished: more is planned for this unit)");
        return l;
    }
}
