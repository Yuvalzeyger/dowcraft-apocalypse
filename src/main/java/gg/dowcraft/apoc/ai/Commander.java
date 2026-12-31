package gg.dowcraft.apoc.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Hud;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Outer;
import gg.dowcraft.apoc.world.WorldMaker;
import gg.dowcraft.entity.Placement;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/**
 * The enemy commander. Every computer army earns from its points, follows its own UA build programme, and sends squads to take points,
 * raid, attack, defend and help its allies, on the clock and with the numbers of UA's Apex Director.
 * Squads far from players are only counted; they appear when a player is near enough to see them.
 */
public final class Commander {
    /** One dowcraft requisition is this much in UA. */
    static final double UNIT = 1;
    private static final double[][] TIER_PRICE = {{0, 0}, {240, 140}, {450, 350}, {900, 900}, {2000, 2200}, {4000, 4500}};

    static final class Team {
        int row, size, alive, mission = -1;
        boolean vehicle;
        String name = "", rite = "";
        double value;
        double now() { return size == 0 ? 0 : value * alive / size; }
    }

    enum Kind { CAPTURE, RAID, ATTACK, DEFEND, PATROL, SETTLE, AMBUSH, CAMP }

    static final class Mission {
        int id, enemy = -1, point = -1, tick, stay;
        Kind kind = Kind.CAPTURE;
        double x, z;
        BlockPos goal = BlockPos.ORIGIN;
        boolean back, real, told;
        final List<UUID> bodies = new ArrayList<>();
        BlockPos planned;
        int way, car = -1;
        /** The vehicle that carries this attack's food (rule FOOD); null when it has none or lost it. */
        UUID supply;
        /** Blocks of bridge this attack has laid. */
        int span;
        /** The builder who goes along to found a base. */
        UUID builder;
        /** The General's trick, where they go first, how many seconds they wait there, and for whom. */
        String trick = "";
        gg.dowcraft.apoc.kit.Strike.Gate gate;
        BlockPos via;
        int hold, twin = -1, under;
        boolean dark, here, lurk, rise, out, judged, met;
        double depth = -999, sent, did;
        final List<BlockPos> path = new ArrayList<>();
    }

    static final class Army {
        int f, look, tier = 1, seed, cycle = -1, focus = -1, start, made;
        double req = 200, pow = 60, raise, train, study, pool = -1;
        boolean saving;
        String raising = "", training = "", studying = "";
        /** When its superweapon is loaded again (seconds of the commander's clock). */
        long doomAt;
        final Set<String> tech = new java.util.LinkedHashSet<>();
        int[] d = {100, 30, 100, 60};
        Apex.Phase phase = Apex.Phase.BUILD;
        final Map<String, Integer> built = new TreeMap<>();
        final List<Team> teams = new ArrayList<>();
        final List<Mission> missions = new ArrayList<>();
        int hurt, settled = -99999, spoke = -99999, judged = -1;
        double share;
        int shares;
        /** Rations for the troops, if soldiers eat in this match. */
        double food = 300;
        Genes.One genes = new Genes.One();
        Oracle.Plan plan;
        Schemes.Scheme scheme;
        int schemed = -99999;
        /** What the last thing in the build order was short of: 1 Requisition, 2 Power. */
        int lack, lacked = -999;
        final List<String> told = new ArrayList<>();
        final List<Tricks.Camp> camps = new ArrayList<>();
        final List<Architect.Mines> mines = new ArrayList<>();
        final Set<Integer> forts = new HashSet<>(), ringed = new HashSet<>();
        /** Researches that a walking greater daemon stands for: they are lost when he falls. */
        final Set<String> risen = new HashSet<>();
    }

    private static final Random rnd = new Random();
    private static final Map<Integer, Army> armies = new LinkedHashMap<>();
    private static final Set<Integer> league = new HashSet<>();
    private static int leagueAgainst = -1, clock, next = 1;

    private Commander() {}

    static java.util.Collection<Army> armies() { return new ArrayList<>(armies.values()); }
    static int clock() { return clock; }
    static String race(Army a) { return Sheets.FACTIONS.get(a.f).id(); }
    static boolean people(int f) { return f >= 0 && !armies.containsKey(f) && players(DowWorld.state(Match.server())).contains(f); }
    /** Everybody in this war. */
    static Set<Integer> sidesOf(DowState st) { Set<Integer> l = new java.util.TreeSet<>(players(st)); l.addAll(armies.keySet()); return l; }
    static String brief(DowState st, Army a) {
        return "tier " + (a.tier - 1) + " of 5, " + a.teams.size() + " squads (strength " + Math.round(strength(a)) + "), " + st.points.stream().filter(p -> p.owner == a.f).count() + " points, " + st.bases.stream().filter(b -> b.faction == a.f && !b.defeated).count() + " bases, " + Math.round(a.req) + " requisition, " + Math.round(a.pow) + " power, phase " + a.phase.name().toLowerCase() + ", " + a.missions.size() + " groups on the move" + (a.camps.isEmpty() ? "" : ", a forward camp") + (Match.server().getOverworld().isNight() ? ", it is night" : ", it is day");
    }

    /** How clever each army is and what it is up to, for /ai. */
    public static List<String> minds(DowState st) {
        List<String> l = new ArrayList<>();
        for (Army a : armies.values()) l.add(DowWorld.armyLabel(a.f, a.look) + ": " + (Tricks.character() || Persona.of(race(a)) != null ? a.genes.words() : "plays by Apex") + (a.plan == null ? "" : ", ordered to " + (a.plan.target >= 0 ? "go for " + DowWorld.armyLabel(a.plan.target, 0) : "hold") + (a.plan.trick.isEmpty() ? "" : " (" + a.plan.trick + ")")) + ". Tricks: " + Genes.memory(race(a)));
        for (Army a : armies.values()) { String s = Schemes.words(a); if (!s.isEmpty()) l.add(DowWorld.armyLabel(a.f, a.look) + " schemes: " + s); }
        for (int f : players(st)) { String s = Habits.words(f); if (!s.isEmpty()) l.add("What they noticed about " + DowWorld.armyLabel(f, 0) + ": " + s); }
        return l;
    }

    public static void clear() {
        Oracle.clear();
        leads.clear();
        Talks.clear();
        Habits.clear();
        armies.clear();
        league.clear();
        teams.clear();
        leagueAgainst = -1;
        clock = 0;
        next = 1;
    }

    public static boolean on(DowState st) { return !st.survival && Match.settings().on(WorldOption.ENEMY_AI); }

    // ---- friends

    /** Two armies in the same league leave each other alone. */
    public static boolean allies(int a, int b) { return Talks.truce(a, b) || leagued(a, b); }
    static boolean leagued(int a, int b) { return a != b && a >= 0 && b >= 0 && teams.getOrDefault(a, 0) > 0 && teams.getOrDefault(a, 0).equals(teams.getOrDefault(b, 0)) || a != b && a >= 0 && league.contains(a) && league.contains(b) && Match.settings().get(WorldOption.UNITED) == 2 && (Match.settings().on(WorldOption.ALLIES) || armies.containsKey(a) && armies.containsKey(b)); }

    /** Alliances fixed by the player: army, number of its team. 0 is on its own. */
    private static final Map<Integer, Integer> teams = new TreeMap<>();
    public static int team(int f) { return teams.getOrDefault(f, 0); }
    public static void team(int f, int n) { if (n <= 0) teams.remove(f); else teams.put(f, n); }

    private static final Map<Integer, int[]> leads = new java.util.HashMap<>();

    /** A player is attacking this army: friends come along. */
    public static void lead(int by, int whom) { if (by >= 0 && whom >= 0 && by != whom) leads.put(by, new int[] {whom, clock}); }

    private static int called(DowState st, Army a) {
        if (!Match.settings().on(WorldOption.ALLIES)) return -1;
        for (int f : players(st)) { int[] l = leads.get(f); if (l != null && clock - l[1] < 90 && leagued(a.f, f) && !friends(st, a.f, l[0]) && heart(st, l[0]) != null) return l[0]; }
        return -1;
    }

    /** Rich friends send a little every minute. */
    private static void share(DowState st) {
        // Daemons buy power with requisition in UA, and Tyranids make it from what they eat
        for (Army a : armies.values()) if (gg.dowcraft.apoc.files.Newcomers.is(DowData.faction(a.f).row().id())) for (int i = 0; i < 4 && a.req > 1500 && a.pow < 1200; i++) { a.req -= 600; a.pow += 400; }
        if (!Match.settings().on(WorldOption.ALLIES)) return;
        for (Army a : armies.values()) for (var e : st.choices.entrySet()) {
            if (!leagued(a.f, e.getValue().faction) || a.req < 3000 && a.pow < 3000 || e.getValue().hq == null || seat(st, a.f) == null || gg.dowcraft.apoc.kit.Delivery.busy(a.f)) continue;
            int r = a.req >= 3000 ? 800 : 0, p = a.pow >= 3000 ? 400 : 0;
            var q = Match.server().getPlayerManager().getPlayer(e.getKey());
            if (q == null) continue;
            a.req -= r * UNIT;
            a.pow -= p * UNIT;
            String what = (r > 0 ? r + " Requisition" : "") + (r > 0 && p > 0 ? " and " : "") + (p > 0 ? p + " Power" : "");
            var c = e.getValue();
            int sec = gg.dowcraft.apoc.kit.Delivery.send(a.f, seat(st, a.f), c.hq, () -> { c.bankReq += r; c.bankPow += p; Match.server().getPlayerManager().broadcast(net.minecraft.text.Text.literal("The supplies have landed: " + what + ".").formatted(net.minecraft.util.Formatting.GREEN), false); }, "you", false);
            q.sendMessage(net.minecraft.text.Text.literal(DowData.faction(a.f).name() + " sends " + what + " by air. It lands at your Headquarters in " + sec + " seconds, if nobody shoots it down.").formatted(net.minecraft.util.Formatting.GREEN), false);
        }
    }

    /** For the self tests: this army sets out from here right now. */
    public static String march(ServerWorld w, int f, int tier, double x, double z, BlockPos goal, int squads) {
        Army a = armies.get(f);
        if (a == null) return "no army " + f;
        a.tier = tier; a.req = a.pow = 90000;
        for (int i = 0; i < squads; i++) for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(Sheets.FACTIONS.get(f).id()) && r.tier().equals("line")) {
            Team t = new Team(); t.row = r.index(); t.size = t.alive = 5; t.value = 100; t.name = r.id(); t.mission = 9000 + f; a.teams.add(t); break;
        }
        Mission m = new Mission();
        m.id = 9000 + f; m.kind = Kind.PATROL; m.goal = goal; m.x = x; m.z = z;
        a.missions.add(m);
        Convoy.plan(w, a, m);
        return DowData.faction(f).name() + " way " + m.way + (m.car >= 0 ? " " + Sheets.VEHICLES.get(m.car).id() : "") + " teams " + with(a, m).size();
    }
    /** Tests: a supply vehicle of this army here. */
    public static String wagonTest(ServerWorld w, int f, BlockPos at) { Army a = armies.get(f); Entity e = a == null ? null : Larder.wagon(w, a, DowWorld.surface(w, at.getX(), at.getZ())); if (e == null) return "none"; w.spawnEntity(e); return e.getName().getString() + " cargo " + (e instanceof gg.dowcraft.apoc.kit.Hold.Bay b && b.apoc$cargo() != null ? b.apoc$cargo().size() : 0); }
    private static int testAlly = -1;
    /** Tests: make this army my ally for an hour and ask it to guard my base. */
    public static String allyTest(net.minecraft.server.network.ServerPlayerEntity p, int f) { testAlly = f; Talks.truceTest(DowWorld.playerFaction(p), f); return "allies " + allies(DowWorld.playerFaction(p), f) + " | " + favour(p, f, false); }
    public static String allyLater(net.minecraft.server.network.ServerPlayerEntity p) { Army a = armies.get(testAlly); if (a == null) return "none"; StringBuilder b = new StringBuilder(); for (Mission m : a.missions) if (m.kind == Kind.DEFEND) b.append("DEFEND real ").append(m.real).append(" bodies ").append(m.bodies.size()).append(" back ").append(m.back).append(" at ").append((int) m.x).append(',').append((int) m.z).append(' '); var c = DowWorld.state(p.getServer()).choices.get(p.getUuid()); int free = 0; for (Team t : a.teams) if (t.mission < 0 && t.alive > 0) free++; return b + "| teams " + a.teams.size() + " free " + free + " missions " + a.missions.size() + " | my hq " + c.hq.toShortString(); }

    public static List<Integer> all() { return new ArrayList<>(armies.keySet()); }
    public static String marching(int f) { Army a = armies.get(f); if (a != null) for (Mission m : a.missions) if (m.id == 9000 + f) return "real " + m.real + " back " + m.back + " at " + (int) m.x + "," + (int) m.z + " bodies " + m.bodies.size() + " men " + with(a, m).stream().mapToInt(t -> t.alive).sum(); return "over"; }

    /** What the alliance screen shows: every army with its team, and how strong it is. */
    public static net.minecraft.nbt.NbtCompound sides(DowState st, int mine) {
        var n = new net.minecraft.nbt.NbtCompound();
        n.putString("t", "sides");
        n.putInt("mine", mine);
        var l = new net.minecraft.nbt.NbtList();
        Set<Integer> who = new java.util.TreeSet<>(armies.keySet());
        who.addAll(players(st));
        for (int f : who) {
            var c = new net.minecraft.nbt.NbtCompound();
            c.putInt("f", f);
            Army a = armies.get(f);
            c.putString("name", a == null ? DowData.faction(f).name() : DowWorld.armyLabel(f, a.look));
            c.putInt("team", team(f));
            c.putBoolean("player", players(st).contains(f));
            c.putInt("power", (int) army(st, f));
            c.putBoolean("friend", f != mine && a != null && allies(f, mine));
            c.putBoolean("truce", f != mine && team(f) == 0 && allies(f, mine));
            l.add(c);
        }
        n.put("l", l);
        return n;
    }

    // ---- trading (world/Trade): purses in our own Requisition and Power

    public static double[] purse(int f) { Army a = armies.get(f); return a == null ? null : new double[] {a.req / UNIT, a.pow / UNIT, a.tier}; }
    public static void purse(int f, double r, double p) { Army a = armies.get(f); if (a != null) { a.req = Math.max(0, a.req + r * UNIT); a.pow = Math.max(0, a.pow + p * UNIT); } }

    /** /aid: your resources to the poorest friend. */
    public static String aid(DowState st, DowState.Choice c, int r, int p) {
        Army low = null;
        for (Army a : armies.values()) if (allies(a.f, c.faction) && (low == null || a.req + a.pow < low.req + low.pow)) low = a;
        if (low == null) return "You have no allies right now.";
        if (c.bankReq < r || c.bankPow < p) return "You don't have that much.";
        net.minecraft.util.math.BlockPos from = c.hq, to = seat(st, low.f);
        if (from == null || to == null) return "There is no way to get it there.";
        c.bankReq -= r;
        c.bankPow -= p;
        st.markDirty();
        int f = low.f, sec = gg.dowcraft.apoc.kit.Delivery.send(c.faction, from, to, () -> { Army a = armies.get(f); if (a != null) { a.req += r * UNIT; a.pow += p * UNIT; } }, DowData.faction(low.f).name(), true);
        return r + " Requisition and " + p + " Power are on their way to " + DowData.faction(low.f).name() + ", " + sec + " seconds by air. It can be shot down.";
    }

    /** Where an army's main base stands. */
    public static net.minecraft.util.math.BlockPos seat(DowState st, int f) { for (DowState.Base b : st.bases) if (b.faction == f) return b.pos; return null; }

    /** Shooting at a friend ends the friendship. */
    public static void betrayed(int by, int whom) {
        Talks.broken(by, whom);
        if (!leagued(by, whom)) return;
        league.remove(by);
        Hud.cue(Match.server(), "You broke the truce", "The armies allied against the strongest one count you as an enemy again.", "warning");
    }

    static boolean friends(DowState st, int a, int b) {
        if (a == b || allies(a, b)) return true;
        return Match.settings().get(WorldOption.UNITED) == 1 && !players(st).contains(a) && !players(st).contains(b);
    }

    private static Set<Integer> players(DowState st) {
        Set<Integer> s = new HashSet<>();
        st.choices.values().forEach(c -> s.add(c.faction));
        return s;
    }

    // ---- every second

    public static void tick(ServerWorld w, DowState st, MatchSettings set) {
        if (!on(st) || !st.setup) return;
        clock++;
        Set<Integer> mine = players(st);
        for (int i = 0; i < st.bases.size(); i++) {
            DowState.Base b = st.bases.get(i);
            if (b.defeated || mine.contains(b.faction)) continue;
            armies.computeIfAbsent(b.faction, f -> {
                Army a = new Army();
                a.f = f;
                a.look = b.army;
                a.seed = Math.floorMod((int) (w.getSeed() * 31 + f * 7919L), Integer.MAX_VALUE - 1) + 1;
                a.start = clock;
                if (Tricks.character()) a.genes = Genes.born(Sheets.FACTIONS.get(f).id());
                { Genes.One made = Persona.genes(Sheets.FACTIONS.get(f).id()); if (made != null) a.genes = made; }
                return a;
            });
        }
        armies.values().removeIf(a -> {
            boolean alive = st.bases.stream().anyMatch(b -> b.faction == a.f && !b.defeated);
            if (!alive) { for (Mission m : a.missions) vanish(w, m); if (Tricks.character() && Persona.of(race(a)) == null) Genes.judge(race(a), a.genes, 0.3); }
            return !alive;
        });
        for (Army a : new ArrayList<>(armies.values())) {
            if (!Match.active(a.f)) continue;
            earn(st, a, set);
            grow(w, st, a, set);
            phase(a);
            if ((clock + a.f) % 5 == 0) { think(w, st, a, set); Tricks.camps(w, st, a); Architect.tick(w, st, a, set); }
            if (a.plan != null && clock > a.plan.until) a.plan = null;
            for (Mission m : new ArrayList<>(a.missions)) march(w, st, a, m);
        }
        Oracle.tick(w, st);
        Talks.tick(w, st);
        if (clock % 10 == 3) Habits.watch(w, st);
        if (clock % 60 == 20) weigh(st);
        if (clock % 60 == 40) rations(st);
        if (clock % 30 == 17) for (Army a : armies.values()) doom(w, st, a);
        if (clock % 5 == 2) Larder.tick(w, st);
        if (clock % 60 == 30) league(st);
        if (clock % 60 == 45) share(st);
        if (clock % 30 == 0) st.markDirty();
    }

    /** Who does better than the others: that is what the characters are judged by, once an hour of war. */
    private static void weigh(DowState st) {
        if (clock % 600 == 20) Genes.save();
        if (armies.size() < 2 || !Tricks.character()) return;
        Map<Army, Double> might = new java.util.HashMap<>();
        double sum = 0;
        for (Army a : armies.values()) {
            double v = strength(a) + 0.15 * (a.req + a.pow) + 1500 * a.tier + a.tech.size() * 60;
            for (DowState.Point p : st.points) if (p.owner == a.f) v += 400;
            for (DowState.Base b : st.bases) if (b.faction == a.f && !b.defeated) v += 1200;
            might.put(a, v);
            sum += v;
        }
        double mean = sum / armies.size();
        for (Army a : armies.values()) {
            a.share = (a.share * a.shares + Math.max(0.2, Math.min(3, might.get(a) / mean))) / (a.shares + 1);
            if (++a.shares >= 60) { if (Persona.of(race(a)) == null) Genes.judge(race(a), a.genes, a.share); a.share = 0; a.shares = 0; }
        }
    }

    private static void earn(DowState st, Army a, MatchSettings set) {
        int bases = 0;
        for (DowState.Base b : st.bases) if (b.faction == a.f && !b.defeated && !b.settlement) bases++;
        double[] d = gg.dowcraft.apoc.world.Income.army(st, a.f, a.built, Math.min(3, bases));
        // its workers earn their keep the way their race does
        double k = set.get(WorldOption.AI_INCOME) * Ways.labour(a)[1];
        a.req = Math.min(20000, a.req + d[0] * k);
        a.pow = Math.min(20000, a.pow + d[1] * k);
    }

    /** What stands in every enemy army's bases. */
    public static Map<Integer, Map<String, Integer>> built() { Map<Integer, Map<String, Integer>> m = new java.util.HashMap<>(); for (Army a : armies.values()) m.put(a.f, new java.util.HashMap<>(a.built)); return m; }

    /** Scripts that hand out resources reach the commander too. */
    public static boolean gift(int f, double amount) {
        Army a = armies.get(f);
        if (a == null) return false;
        a.req += amount / 2;
        a.pow += amount / 2;
        return true;
    }

    private static void phase(Army a) {
        int t = clock - a.start;
        if (a.cycle < 0) { a.cycle = 0; a.d = Apex.cycle(a.seed, 0); a.d[0] = (int) (a.d[0] * a.genes.patient()); }
        int len = a.d[0] + a.d[1] + a.d[2] + a.d[3];
        if (t >= len) { a.start += len; a.cycle++; a.d = Apex.cycle(a.seed, a.cycle); a.d[0] = (int) (a.d[0] * a.genes.patient()); a.focus = -1; t -= len; }
        a.phase = t < a.d[0] ? Apex.Phase.BUILD : t < a.d[0] + a.d[1] ? Apex.Phase.PROBE : t < a.d[0] + a.d[1] + a.d[2] ? Apex.Phase.STRIKE : Apex.Phase.RECOVER;
    }

    // ---- economy: UA's build programme

    private static int most(Army a, boolean vehicles, MatchSettings set) {
        double k = Math.max(0.5, set.get(WorldOption.AI_INCOME));
        // Orks have no squad limit in UA
        double mob = gg.dowcraft.apoc.tech.Stock.orks(Sheets.FACTIONS.get(a.f).id()) ? 1.6 : 1;
        return (int) Math.round(mob * (vehicles ? 1 + (a.tier - 1) * 3 : 7 + a.tier * 3) * Math.min(3, k) * set.get(WorldOption.FOE_CAP));
    }

    private static void grow(ServerWorld w, DowState st, Army a, MatchSettings set) {
        Apex.Programme p = Apex.programme(Blueprints.race(a.f));
        double speed = set.get(WorldOption.ENEMY_GROWTH), slow = Math.max(0.25, set.eff(WorldOption.SLOW_RESEARCH));
        if (a.raise > 0 && (a.raise -= speed * (a.raising.startsWith("tier ") ? 1 : Ways.labour(a)[0]) / (a.raising.startsWith("tier ") ? slow : set.eff(WorldOption.SLOW_BUILD))) <= 0) {
            if (a.raising.startsWith("tier ")) { a.tier = Math.min(6, a.tier + 1); gg.dowcraft.apoc.tech.Gear.army(a.f, a.tier, a.tech); }
            else a.built.merge(a.raising, 1, Integer::sum);
            a.raising = "";
        }
        if (a.train > 0 && (a.train -= speed / slow) <= 0) {
            Blueprints.Unit u = Blueprints.unit(a.training, a.f);
            if (u != null) a.teams.add(team(a.training, u));
            a.training = "";
            a.made++;
        }
        if ((clock + a.f) % 3 != 0) return;
        learn(a, set, speed / slow);
        if (gg.dowcraft.apoc.tech.Tech.on()) {
            // relics, or for Orks their numbers
            if (a.pool < 0) a.pool = gg.dowcraft.apoc.tech.Stock.armyStart(a.f)[0];
            double[] l = gg.dowcraft.apoc.tech.Stock.army(a.f, a.built);
            double used = 0;
            for (Team t : a.teams) used += popOf(a.f, t.vehicle, t.row) * t.alive;
            a.pool = Math.min(Math.max(0, l[0] - used), a.pool + 3 * speed * l[1] * set.eff(WorldOption.SPECIAL));
            if (gg.dowcraft.apoc.tech.Stock.orks(Sheets.FACTIONS.get(a.f).id())) a.tier = Math.max(a.tier, gg.dowcraft.apoc.tech.Stock.orkTier(a.pool + used));
        }
        if (a.raising.isEmpty()) build(st, a, p, set);
        if (a.training.isEmpty()) recruit(st, a, p, set);
        if ((clock + a.f) % 6 == 0) stand(w, st, a, set);
    }

    private static double popOf(int f, boolean vehicle, int row) { return gg.dowcraft.apoc.tech.Stock.cost(vehicle ? Sheets.VEHICLES.get(row).ebps() : Sheets.ROLES.get(row).ebps(), 1, f)[0]; }

    /** Every army's researches, by race number. */
    public static Map<Integer, Set<String>> techs() { Map<Integer, Set<String>> m = new TreeMap<>(); armies.forEach((k, a) -> m.computeIfAbsent(a.f, f -> new java.util.LinkedHashSet<>()).addAll(a.tech)); return m; }

    /** Something a match rule gives them for free. */
    public static void learn(int f, String id) { Army a = armies.get(f); if (a != null && a.tech.add(id)) gg.dowcraft.apoc.tech.Tech.changed(); }

    /** One of UA's researches at a time, when there is money left over. It keeps to the same rules as a player. Runs every third second. */
    private static void learn(Army a, MatchSettings set, double speed) {
        boolean wait = a.saving && rnd.nextInt(5) > 0;
        if (!a.studying.isEmpty()) {
            if ((a.study -= 3 * speed) > 0) return;
            a.tech.add(a.studying);
            a.studying = "";
            gg.dowcraft.apoc.tech.Tech.changed();
        }
        if (wait) return;
        String race = Sheets.FACTIONS.get(a.f).id();
        Set<String> built = new HashSet<>();
        for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(race) && (r.kind().equals("hq") || r.kind().equals("listening_post") || a.built.getOrDefault(Blueprints.base(r.ebps()), 0) > 0)) built.add(r.id());
        double people = Math.max(0, a.pool);
        for (Team t : a.teams) people += popOf(a.f, t.vehicle, t.row) * t.alive;
        gg.dowcraft.apoc.tech.Tech.ask(a.f, (int) people);
        gg.dowcraft.apoc.tech.Tech.Item best = null;
        int ready = 0;
        for (var i : gg.dowcraft.apoc.tech.Tech.every(race)) {
            if (gg.dowcraft.apoc.tech.Extra.is(i.id())) continue;
            if (a.tech.contains(i.id()) || i.at().stream().noneMatch(built::contains) || i.req() > 0 && a.req < i.req() + 150 || a.pow < i.power() + 60) continue;
            if (!Match.allowed(a.f, i.addon() ? "addon" : "research", i.id()) || gg.dowcraft.apoc.tech.Tech.blocked(i, a.tech) != null || !gg.dowcraft.apoc.tech.Tech.stops(i, a.tech, built, a.tier).isEmpty()) continue;
            if (rnd.nextInt(++ready) == 0) best = i;
        }
        if (best == null || !pay(a, best.req(), best.power())) return;
        a.studying = best.id();
        a.study = best.seconds();
    }

    private static boolean pay(Army a, double r, double p) {
        if (a.req < r || a.pow < p) { a.lack = p - a.pow > r - a.req ? 2 : 1; a.lacked = clock; return false; }
        a.req -= r;
        a.pow -= p;
        return true;
    }

    private static void build(DowState st, Army a, Apex.Programme p, MatchSettings set) {
        a.saving = false;
        int lack = 0, all = 0;
        String first = null;
        for (Apex.Row r : p.buildings()) {
            if (r.tier() > a.tier || !inMod(r.name(), a.f) || !Match.allowed(a.f, "building", r.name())) continue;
            boolean hq = Blueprints.building(r.name(), a.f).kind().equals("hq");
            int want = Math.min(hq ? 1 : r.name().contains("generator") ? 6 : r.name().contains("waagh_banner") ? 14 : 4, r.name().contains("waagh_banner") ? Math.max(3 * a.tier, r.at(a.tier)) : r.at(a.tier)), have = a.built.getOrDefault(r.name(), 0) + (hq ? 1 : 0);
            if (r.name().matches(".*(generator|thermo).*") && !Sheets.FACTIONS.get(a.f).id().equals("necrons") && (a.pow > 2500 && a.pow > a.req * 2 || gg.dowcraft.apoc.world.Income.onSlag(r.name()) && st.points.stream().noneMatch(q -> q.owner == a.f && q.type == 3))) continue; // power enough, or no slag to stand on
            if (r.name().contains("generator") && !Sheets.FACTIONS.get(a.f).id().equals("necrons")) {
                // as much Power as there is Requisition to spend it with
                int points = 0, bases = 0;
                for (DowState.Point q : st.points) if (q.owner == a.f) points++;
                for (DowState.Base b : st.bases) if (b.faction == a.f && !b.defeated && !b.settlement) bases++;
                want = Math.min(want, 1 + (120 * Math.min(3, bases) + 48 * points) / 60);
            }
            all += want;
            if (have >= want) continue;
            lack += want - have;
            if (first == null) first = r.name();
        }
        if (Boolean.getBoolean("apoc.debug") && clock % 60 < 3) gg.dowcraft.apoc.Apocalypse.LOG.info("[test] BUILD {} tier {} lack {} of {} first {} strength {} allowed {} price {}", race(a), a.tier, lack, all, first, strength(a), Match.allowedTier(a.f, a.tier + 1), java.util.Arrays.toString(tierPrice(a)));
        // enough of this tier stands: save for the next, as the Apex tier push does
        int limit = DowData.tierRow(Sheets.FACTIONS.get(a.f).id(), 6) != null ? 6 : gg.dowcraft.apoc.tech.Tech.on() ? 1 : 3;
        // the last tier takes a critical point, for them as for you
        if (a.tier < limit && !(a.tier == 5 && Outer.crowned(set) && !Outer.holds(a.f, 1)) && all > 0 && lack <= all * 0.45 && strength(a) >= Apex.num("APEX_RESERVE_EARLY_ARMY", 400) && Match.allowedTier(a.f, a.tier + 1)) {
            double[] c = tierPrice(a);
            if (pay(a, c[0], c[1])) { a.raising = "tier " + (a.tier + 1); a.raise = 60; return; }
            a.saving = a.teams.size() >= 6 || c[0] > 0 && a.req > c[0] * 0.5;
            if (c[0] > 0 ? a.req > c[0] * 0.5 : a.pow > c[1] * 0.5) return;
        }
        if (first == null) return;
        Apex.Price c = Apex.price(first, 1);
        if (!pay(a, c.req(), c.power())) return;
        a.raising = first;
        a.raise = c.seconds();
    }

    /** UA's own price for the next tier. Tiers that are a building in UA cost what the building costs. */
    private static double[] tierPrice(Army a) {
        Sheets.TierRow r = DowData.tierRow(Sheets.FACTIONS.get(a.f).id(), a.tier + 1);
        if (r == null) return TIER_PRICE[a.tier];
        double q = r.cost().getOrDefault("dowcraft:requisition", 0), w = r.cost().getOrDefault("dowcraft:power", 0);
        boolean bones = Sheets.FACTIONS.get(a.f).id().equals("necrons");
        return q + w < 100 ? bones ? new double[] {0, TIER_PRICE[a.tier][0] + TIER_PRICE[a.tier][1]} : TIER_PRICE[a.tier] : new double[] {q, w};
    }

    private static boolean inMod(String name, int f) {
        Sheets.PartRow r = Blueprints.building(name, f);
        return r != null && Blueprints.base(r.ebps()).equals(Blueprints.base(name));
    }

    private static Team team(String name, Blueprints.Unit u) {
        Team t = new Team();
        t.name = name;
        t.vehicle = u.vehicle() != null;
        t.row = t.vehicle ? u.vehicle().index() : u.role().index();
        t.size = t.alive = t.vehicle ? 1 : Math.max(1, Math.min(8, u.role().squadStart() + 1));
        Apex.Price c = Apex.price(t.vehicle ? u.vehicle().ebps() : u.role().ebps(), t.size);
        t.value = Math.max(60, c.req() + c.power());
        return t;
    }

    /** What the enemy in our sights fields: armour type to share of its strength. */
    private static Map<String, Double> foes(DowState st, Army a) {
        Map<String, Double> m = new TreeMap<>();
        double all = 0;
        Army o = armies.get(a.focus);
        if (o != null) for (Team t : o.teams) { m.merge(Apex.armour(t.vehicle ? Sheets.VEHICLES.get(t.row).ebps() : Sheets.ROLES.get(t.row).ebps()), t.now(), Double::sum); all += t.now(); }
        else if (a.focus >= 0) for (Census.Rec r : Census.all()) if (r.faction == a.focus && r.owner != null && (r.kind == Census.Kind.WARRIOR || r.kind == Census.Kind.VEHICLE)) { double v = worth(r); m.merge(Apex.armour(r.ebp), v, Double::sum); all += v; }
        if (all <= 0) return Map.of();
        double k = all;
        m.replaceAll((t, v) -> v / k);
        return m;
    }

    /** Damage for its price against that mix: how well a unit counters it. */
    private static double counter(String ebps, Map<String, Double> foes) {
        Map<String, Double> g = Apex.guns(ebps);
        double n = 0;
        for (var e : foes.entrySet()) n += e.getValue() * g.getOrDefault(e.getKey(), 0.0);
        Apex.Price c = Apex.price(ebps, 1);
        return n / Math.max(30, c.req() + c.power());
    }

    /** What this race has against the enemy in its sights, for the language model. */
    static String counters(DowState st, Army a) {
        Map<String, Double> foes = foes(st, a);
        if (a.focus < 0 || foes.isEmpty()) return "";
        List<Map.Entry<String, Double>> l = new ArrayList<>();
        for (Apex.Row r : Apex.programme(Blueprints.race(a.f)).units()) {
            Blueprints.Unit u = r.tier() > a.tier ? null : Blueprints.unit(r.name(), a.f);
            if (u != null && u.exact()) l.add(Map.entry(u.vehicle() != null ? "vehicle " + gg.dowcraft.apoc.files.UaUnits.nameOf(u.vehicle().ebps()) : gg.dowcraft.apoc.files.UaUnits.nameOf(u.role().ebps()), counter(u.vehicle() != null ? u.vehicle().ebps() : u.role().ebps(), foes)));
        }
        l.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
        String top = foes.entrySet().stream().sorted((x, y) -> Double.compare(y.getValue(), x.getValue())).limit(2).map(e -> Math.round(e.getValue() * 100) + "% " + e.getKey().replaceAll("^(tp_)?(armour_)?", "").replace('_', ' ')).collect(java.util.stream.Collectors.joining(", "));
        return "Army " + a.focus + " fields " + top + ". Your best units against that: " + l.stream().limit(4).map(Map.Entry::getKey).distinct().collect(java.util.stream.Collectors.joining(", ")) + ".";
    }

    private static void recruit(DowState st, Army a, Apex.Programme p, MatchSettings set) {
        // the next tier first, as the Apex tier push does; now and then a squad all the same
        if (a.saving && rnd.nextInt(5) > 0) return;
        Map<String, Double> foes = foes(st, a);
        double most = 0;
        Map<String, Double> good = new TreeMap<>();
        if (!foes.isEmpty()) for (Apex.Row r : p.units()) {
            Blueprints.Unit u = r.tier() > a.tier ? null : Blueprints.unit(r.name(), a.f);
            if (u == null || !u.exact()) continue;
            double v = counter(u.vehicle() != null ? u.vehicle().ebps() : u.role().ebps(), foes);
            good.put(r.name(), v);
            most = Math.max(most, v);
        }
        int foot = 0, cars = 0;
        Map<String, Integer> have = new TreeMap<>();
        for (Team t : a.teams) { if (t.vehicle) cars++; else foot++; have.merge(t.name, 1, Integer::sum); }
        String best = null;
        double low = 99;
        for (Apex.Row r : p.units()) {
            if (r.tier() > a.tier || r.at(a.tier) <= 0) continue;
            Blueprints.Unit u = Blueprints.unit(r.name(), a.f);
            if (u == null || !u.exact()) continue;
            boolean car = u.vehicle() != null;
            // a Restored Monolith is a Headquarters that woke up: no more of them than bases
            if (car && gg.dowcraft.apoc.kit.Fortress.is(u.vehicle().ebps()) && have.getOrDefault(r.name(), 0) >= st.bases.stream().filter(b -> b.faction == a.f && !b.defeated && !b.settlement).count()) continue;
            if (a.pool >= 0 && popOf(a.f, car, car ? u.vehicle().index() : u.role().index()) * (car ? 1 : u.role().squadStart()) > a.pool) continue;
            if (car ? cars >= most(a, true, set) : foot >= most(a, false, set)) continue;
            if (!Match.allowedUnit(a.f, car ? u.vehicle().ebps() : u.role().ebps()) || u.role() != null && u.role().tier().equals("boss")) continue;
            if (gg.dowcraft.apoc.world.Limits.refuse(null, a.f, car ? u.vehicle().ebps() : u.role().ebps(), a.tech) != null) continue;
            double share = (have.getOrDefault(r.name(), 0) + rnd.nextDouble() * 0.4) / r.at(a.tier);
            // the best counters come first, as with Apex, but the programme still mixes the army
            if (most > 0) share -= 0.6 * good.getOrDefault(r.name(), 0.0) / most;
            share -= (car ? 1 : -1) * 0.35 * Math.log(a.genes.tanks() * (a.plan == null ? 1 : a.plan.tanks));
            if (share < low) { low = share; best = r.name(); }
        }
        // the programme is full but there is room: more of the plain infantry
        if (best == null || low >= 1.4 && foot >= most(a, false, set)) return;
        Blueprints.Unit u = Blueprints.unit(best, a.f);
        Team t = team(best, u);
        Apex.Price c = Apex.price(t.vehicle ? u.vehicle().ebps() : u.role().ebps(), t.size);
        if (!pay(a, c.req(), c.power())) return;
        if (a.pool >= 0) a.pool = Math.max(0, a.pool - popOf(a.f, t.vehicle, t.row) * t.size);
        a.training = best;
        a.train = Math.min(90, c.seconds());
    }

    /** Puts what the army owns on the ground, once somebody is near enough to see it. */
    private static void stand(ServerWorld w, DowState st, Army a, MatchSettings set) {
        for (int i = 0; i < st.bases.size(); i++) {
            DowState.Base b = st.bases.get(i);
            if (b.faction != a.f || b.defeated) continue;
            ServerWorld at = Outer.worldOf(w.getServer(), i);
            BlockPos pos = Outer.posOf(st, i);
            if (WorldMaker.planned(pos) || !at.isChunkLoaded(pos) || at.getClosestPlayer(pos.getX(), pos.getY(), pos.getZ(), 150, false) == null && !gg.dowcraft.apoc.world.Territory.awake(pos)) continue;
            if (Avatar.at(a.f, pos)) continue; // he sees to it himself
            if (raise(at, a, i, b, pos, set) != null) return;
        }
    }

    /** The next building this base should have by now, begun. Null if nothing is missing or there is no room. */
    static StructureEntity raise(ServerWorld at, Army a, int i, DowState.Base b, BlockPos pos, MatchSettings set) {
            Map<String, Integer> here = new TreeMap<>();
            int n = 0;
            for (StructureEntity s : at.getEntitiesByClass(StructureEntity.class, new Box(pos).expand(60, 40, 60), s -> !s.isWall() && s.faction() == a.f && s.owner() == null)) { here.merge(Blueprints.base(s.row().ebps()), 1, Integer::sum); n++; }
            if (n >= set.get(WorldOption.ENEMY_BUILDINGS) || n == 0) return null;
            for (var e : a.built.entrySet()) {
                if (here.getOrDefault(e.getKey(), 0) >= e.getValue()) continue;
                Sheets.PartRow r = Blueprints.building(e.getKey(), a.f);
                StructureEntity s = r == null || r.kind().equals("listening_post") ? null : place(at, a, pos, i, r);
                if (s != null) { b.built = n; return s; }
            }
            return null;
    }

    private static StructureEntity place(ServerWorld w, Army a, BlockPos home, int base, Sheets.PartRow r) {
        float wide = Placement.width(r.size());
        for (int i = 0; i < 24; i++) {
            double t = rnd.nextDouble() * Math.PI * 2;
            int d = 18 + rnd.nextInt(20);
            BlockPos p = DowWorld.surface(w, home.getX() + (int) (Math.cos(t) * d), home.getZ() + (int) (Math.sin(t) * d));
            if (!w.isChunkLoaded(p) || Math.abs(p.getY() - home.getY()) > 8 || !w.getEntitiesByClass(StructureEntity.class, new Box(p).expand(wide / 2 + 2, 4, wide / 2 + 2), s -> true).isEmpty()) continue;
            DowWorldCalls.foundation(w, a.f, p, wide);
            return DowWorld.spawnStructure(w, a.f, a.look, r.id(), p, (float) Math.toDegrees(Math.atan2(home.getZ() - p.getZ(), home.getX() - p.getX())) - 90, 0.02f, null, base);
        }
        return null;
    }

    // ---- strength

    private static double strength(Army a) {
        double n = 0;
        for (Team t : a.teams) n += t.now();
        return n * Apex.programme(Blueprints.race(a.f)).strength();
    }

    static double free(Army a) {
        double n = 0;
        for (Team t : a.teams) if (t.mission < 0) n += t.now();
        return n;
    }

    private static final Map<String, Double> worth = new java.util.HashMap<>();
    static double worth(Census.Rec r) {
        return worth.computeIfAbsent(r.ebp, k -> { Apex.Price c = Apex.price(k, 1); return Math.max(20, c.req() + c.power()); }) * (r.maxHp > 0 ? Math.max(0.1, r.hp / r.maxHp) : 1);
    }

    static double army(DowState st, int f) {
        Army a = armies.get(f);
        if (a != null) return strength(a);
        double n = 0;
        for (Census.Rec r : Census.all()) if (r.faction == f && r.owner != null && (r.kind == Census.Kind.WARRIOR || r.kind == Census.Kind.VEHICLE)) n += worth(r);
        return n;
    }

    static double defence(int f) {
        Army a = armies.get(f);
        double n = 0;
        if (a != null) { for (var e : a.built.entrySet()) if (e.getKey().contains("turret")) n += e.getValue() * 250; return n + 200; }
        for (Census.Rec r : Census.all()) if (r.faction == f && r.owner != null && r.kind == Census.Kind.BUILDING && r.built && (r.ebp.contains("turret") || r.ebp.contains("listening"))) n += r.ebp.contains("turret") ? 250 : 80;
        return n + 200;
    }

    // ---- decisions

    /** Where this army's squads set out from, or null if it can't reach the Overworld now. */
    static BlockPos home(DowState st, Army a, BlockPos to) {
        BlockPos best = null;
        for (int i = 0; i < st.bases.size(); i++) {
            DowState.Base b = st.bases.get(i);
            if (b.faction == a.f && !b.defeated && !Outer.nether(i) && (best == null || flat(b.pos, to) < flat(best, to))) best = b.pos;
        }
        for (BlockPos g : Outer.gates(a.f)) if (best == null || flat(g, to) < flat(best, to)) best = g;
        if (best != null && !to.equals(BlockPos.ORIGIN)) for (Tricks.Camp c : a.camps) if (flat(c.pos, to) < flat(best, to)) best = c.pos;
        return best;
    }

    static double flat(BlockPos a, BlockPos b) { return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }

    static BlockPos heart(DowState st, int f) {
        for (DowState.Choice c : st.choices.values()) if (c.faction == f && !c.bases.isEmpty()) return c.bases.get(0);
        for (int i = 0; i < st.bases.size(); i++) if (st.bases.get(i).faction == f && !st.bases.get(i).defeated && !Outer.nether(i)) return st.bases.get(i).pos;
        return null;
    }

    private static boolean peace(ServerWorld w, DowState st, int f, MatchSettings set) {
        return players(st).contains(f) && clock < set.get(WorldOption.PEACE) * 60;
    }

    private static void think(ServerWorld w, DowState st, Army a, MatchSettings set) {
        BlockPos any = home(st, a, BlockPos.ORIGIN);
        if (any == null) return;
        defend(w, st, a);
        ascend(a);
        double[] go = Apex.ratios(a.phase);
        long capturing = a.missions.stream().filter(m -> m.kind == Kind.CAPTURE && !m.back).count();
        long idle = a.teams.stream().filter(t -> t.mission < 0 && !t.vehicle).count();
        if (idle > 0 && capturing < 1 + a.teams.size() / 4 * Math.min(1.6, land(a))) capture(w, st, a, set);
        patrol(w, st, a);
        settle(w, st, a, set);
        if (a.focus < 0 || clock % (int) Math.max(15, Apex.num("APEX_FOCUS_REEVAL_S", 45)) < 5) a.focus = focus(st, a, set);
        int call = called(st, a);
        if (call >= 0) a.focus = call;
        if (call < 0 && a.plan != null && a.plan.target >= 0 && !friends(st, a.f, a.plan.target) && heart(st, a.plan.target) != null) a.focus = a.plan.target;
        if (a.focus < 0 || peace(w, st, a.focus, set) || !Match.mayRaid(a.f)) return;
        boolean person = players(st).contains(a.focus);
        if (person && a.phase != Apex.Phase.RECOVER) {
            if (a.plan != null ? a.plan.ambush : rnd.nextInt(60) < 2 * a.genes.sly()) Tricks.ambush(w, st, a, a.focus);
            if (a.plan != null ? a.plan.camp : rnd.nextInt(60) < 2 * a.genes.bold()) Tricks.camp(w, st, a, a.focus);
        }
        Schemes.tick(w, st, a);
        if (a.phase == Apex.Phase.PROBE && a.missions.stream().noneMatch(m -> m.kind == Kind.RAID)) {
            if (person && Tricks.wits() >= 2 && rnd.nextBoolean() && a.missions.stream().noneMatch(m -> m.trick.equals("sabotage"))) {
                // the generator or listening post that stands furthest from his Headquarters
                BlockPos h = heart(st, a.focus), far = null;
                for (Census.Rec r : Census.all()) if (h != null && r.faction == a.focus && r.owner != null && r.kind == Census.Kind.BUILDING && !r.hell && r.ebp.matches(".*(generator|thermo|listening).*") && flat(r.pos(), h) > 25 && (far == null || flat(r.pos(), h) > flat(far, h))) far = r.pos();
                if (far != null && idle >= 2) { Mission m = send(w, st, a, Kind.ATTACK, a.focus, -1, far, 2); if (m != null) m.trick = "sabotage"; return; }
            }
            int p = pointOf(st, a, a.focus);
            if (p >= 0 && idle >= 2) send(w, st, a, Kind.RAID, a.focus, p, st.points.get(p).pos, 2);
        }
        if ((call >= 0 || a.phase == Apex.Phase.STRIKE && a.scheme == null) && a.missions.stream().noneMatch(m -> m.kind == Kind.ATTACK && !m.trick.equals("sabotage"))) {
            double bold = a.genes.bold() * (a.plan == null ? 1 : a.plan.bold);
            double enemy = army(st, a.focus) + Apex.num("APEX_DEF_WEIGHT", 0.5) * defence(a.focus), all = free(a);
            for (Army o : armies.values()) if (o != a && friends(st, o.f, a.f) && o.focus == a.focus) all += free(o);
            // allies strike together: each needs only its share of the odds (Apex "Plan A")
            boolean rival = !players(st).contains(a.focus);
            // when a friend is already fighting there, half the odds will do
            if (free(a) < 150 || all < go[0] / bold * enemy * (call >= 0 ? 0.5 : 1)) return;
            BlockPos goal = target(w, st, a.focus);
            // "Protect the village": one attack in three goes for the enemy's village on purpose
            BlockPos village = gg.dowcraft.apoc.world.Wards.place(w.getServer(), a.focus);
            if (village != null && w.random.nextInt(3) == 0 && home(st, a, village) != null && Math.hypot(village.getX() - home(st, a, village).getX(), village.getZ() - home(st, a, village).getZ()) < 900) goal = village;
            int p = goal == null ? pointOf(st, a, a.focus) : -1;
            if (p >= 0) goal = st.points.get(p).pos;
            if (goal == null) return;
            int n = (int) Math.max(1, Math.ceil(a.teams.stream().filter(t -> t.mission < 0).count() * 0.8));
            if (!rival) {
                // a fair fight: enough to win, not the whole army against three scouts
                double most = Math.max(350, 2.2 * enemy), sum = 0;
                int k = 0;
                List<Team> l = new ArrayList<>(a.teams.stream().filter(t -> t.mission < 0).toList());
                l.sort((x, y) -> Double.compare(y.value, x.value));
                for (Team t : l) { if (sum >= most) break; sum += t.now(); k++; }
                n = Math.max(1, Math.min(n, k));
            }
            if (rival) send(w, st, a, Kind.ATTACK, a.focus, p, goal, n); else Tricks.attack(w, st, a, a.focus, p, goal, n);
        }
    }

    /** An army with land and money to spare sends a builder and an escort out to found another base, near a point it holds. */
    private static void settle(ServerWorld w, DowState st, Army a, MatchSettings set) {
        int most = (int) set.get(WorldOption.ENEMY_BASES);
        if (a.tier < 2 || a.phase == Apex.Phase.STRIKE || clock - a.settled < 60 / land(a) || a.missions.stream().anyMatch(m -> m.kind == Kind.SETTLE)) return;
        long have = 0;
        for (int i = 0; i < st.bases.size(); i++) if (st.bases.get(i).faction == a.f && !st.bases.get(i).defeated) have++;
        if (have >= most || strength(a) < (400 + 250 * have) / land(a) || a.teams.stream().filter(t -> t.mission < 0 && !t.vehicle && t.alive > 0).count() < 2) return;
        double[] c = basePrice(a, have);
        if (a.req < c[0] + 200 || a.pow < c[1]) return;
        a.settled = clock;
        BlockPos spot = site(w, st, a);
        if (spot == null) { a.settled = clock + 240; return; }
        pay(a, c[0], c[1]);
        send(w, st, a, Kind.SETTLE, -1, -1, spot, a.tier >= 4 ? 2 : 1);
    }

    /** For the tests: how the founding goes. */
    public static BlockPos settling(int f, boolean poor) {
        Army a = armies.get(f);
        if (a == null) return null;
        if (!poor) { a.settled = Math.min(a.settled, clock - 100); a.tier = Math.max(2, a.tier); a.req = 9000; a.pow = 9000; }
        for (Mission m : a.missions) if (m.kind == Kind.SETTLE) { gg.dowcraft.apoc.Apocalypse.LOG.info("settling: at {} {} real {} back {} builder {} way {}", (int) m.x, (int) m.z, m.real, m.back, m.builder, m.way); return m.goal; }
        return null;
    }

    private static double land(Army a) { return a.genes.greedy() * (a.plan == null ? 1 : a.plan.land); }

    /** A Headquarters at UA's price, dearer with every base they already have. */
    private static double[] basePrice(Army a, long have) {
        String race = Sheets.FACTIONS.get(a.f).id();
        Sheets.PartRow r = Sheets.PARTS.stream().filter(x -> x.faction().equals(race) && x.kind().equals("hq")).findFirst().orElse(null);
        Apex.Price p = r == null ? null : Apex.price(Blueprints.base(r.ebps()), 1);
        return new double[] {Math.max(600, p == null ? 0 : p.req()) * have, (p == null ? 0 : p.power()) * have};
    }

    /** Dry, level ground beside a point they hold, well away from everybody's bases. */
    private static BlockPos site(ServerWorld w, DowState st, Army a) {
        BlockPos best = null;
        double least = Double.MAX_VALUE;
        for (DowState.Point p : st.points) {
            if (p.owner != a.f) continue;
            BlockPos h = home(st, a, p.pos);
            if (h == null || crowded(st, a, p.pos, 190)) continue;
            // near home, but where there is something to hold: every point around it counts, rich ones more
            double d = flat(h, p.pos) * (0.8 + rnd.nextDouble() * 0.4) - 60 * riches(st, p.pos, 200);
            if (d < least) { least = d; best = p.pos; }
        }
        if (best == null) return null;
        BlockPos pick = null;
        double most = -1e9;
        for (int i = 0; i < 18; i++) {
            BlockPos at = gg.dowcraft.apoc.world.WorldMaker.land(w, best.withY(64), rnd.nextDouble() * Math.PI * 2, 45 + rnd.nextInt(45), rnd);
            if (at.getY() <= w.getSeaLevel() || !gg.dowcraft.apoc.world.WorldMaker.flat(w, at.getX(), at.getZ(), 14) || crowded(st, a, at, 170)) continue;
            double v = ground(w, st, a, at);
            if (v > most) { most = v; pick = at; }
        }
        return pick;
    }

    private static double riches(DowState st, BlockPos at, double r) {
        double n = 0;
        for (DowState.Point p : st.points) if (flat(p.pos, at) < r) n += p.type == 2 ? 2 : p.type == 3 ? 1.6 : p.type == 1 ? 1.5 : 1;
        return n;
    }

    /** How good a base this spot makes: points and slag around it, height over the land, water or cliffs at its back, and enemies not on the doorstep. */
    private static double ground(ServerWorld w, DowState st, Army a, BlockPos at) {
        double v = 3 * riches(st, at, 160) + 1.5 * riches(st, at, 90);
        int hard = 0, over = 0;
        for (int k = 0; k < 8; k++) {
            int x = at.getX() + (int) (Math.cos(k * Math.PI / 4) * 48), z = at.getZ() + (int) (Math.sin(k * Math.PI / 4) * 48), y = gg.dowcraft.apoc.world.WorldMaker.height(w, x, z);
            if (y <= w.getSeaLevel() || Math.abs(y - at.getY()) > 18) hard++;
            over += Math.max(-12, Math.min(12, at.getY() - y));
        }
        // an island would shut in their own army, so two open sides are a must
        v += (hard > 6 ? -6 : hard * 0.7 * a.genes.builder()) + over / 16.0;
        for (int i = 0; i < st.bases.size(); i++) { var b = st.bases.get(i); if (!b.defeated && b.faction != a.f && !allies(a.f, b.faction) && !Outer.nether(i)) v -= Math.max(0, 350 - flat(b.pos, at)) / 60 / a.genes.bold(); }
        for (var c : st.choices.values()) if (c.hq != null && !allies(a.f, c.faction)) v -= Math.max(0, 350 - flat(c.hq, at)) / 60 / a.genes.bold();
        return v;
    }

    private static final Set<Integer> starving = new java.util.HashSet<>();

    /** Whether this army has run out of food. */
    public static boolean starves(int f) { return starving.contains(f); }

    /** What an army is busy with, for those who trade with it: "hungry", "saving" (for its next tier), "attack", "vehicles". */
    public static Set<String> mood(int f) {
        Set<String> s = new java.util.LinkedHashSet<>();
        Army a = armies.get(f);
        if (a == null) return s;
        if (starves(f)) s.add("hungry");
        if (a.saving) s.add("saving");
        if (a.missions.stream().anyMatch(m -> m.kind == Kind.ATTACK && !m.back)) s.add("attack");
        if (a.teams.stream().anyMatch(t -> t.vehicle)) s.add("vehicles");
        return s;
    }

    /** Once a minute: bases and held points feed the troops, long marches eat more, and money buys the rest. */
    private static void rations(DowState st) {
        int hard = (int) Match.settings().get(WorldOption.FOOD);
        if (hard <= 0) { starving.clear(); return; }
        for (Army a : armies.values()) {
            if (Sheets.FACTIONS.get(a.f).id().matches("necrons|daemons")) { starving.remove(a.f); continue; }
            double in = 0, out = 0;
            for (var b : st.bases) if (b.faction == a.f && !b.defeated) in += Larder.yield(b);
            for (DowState.Point p : st.points) if (p.owner == a.f) in += 4;
            for (Team t : a.teams) if (!t.vehicle && t.alive > 0) {
                Mission m = t.mission < 0 ? null : a.missions.stream().filter(x -> x.id == t.mission).findFirst().orElse(null);
                BlockPos h = m == null ? null : home(st, a, m.goal);
                out += t.alive * 0.12 * hard * (h != null && Math.hypot(m.x - h.getX(), m.z - h.getZ()) > 450 ? 2 : 1);
            }
            a.food = Math.min(600, a.food + in - out);
            if (a.food < 80 && a.req > 500) { a.req -= 200; a.food += 150; }
            if (a.food < 0) { a.food = 0; starving.add(a.f); } else if (a.food > 40) starving.remove(a.f);
        }
    }

    /** What an ally answers when you ask him to join your attack or to guard your base. */
    public static String favour(net.minecraft.server.network.ServerPlayerEntity p, int f, boolean attack) {
        DowState st = DowWorld.state(p.getServer());
        int me = DowWorld.playerFaction(p);
        Army a = armies.get(f);
        var c = st.choices.get(p.getUuid());
        if (a == null || c == null || c.hq == null || !allies(me, f)) return "They are not your ally.";
        ServerWorld w = p.getServer().getOverworld();
        String name = DowWorld.armyLabel(a.f, a.look);
        int free = 0;
        for (Team t : a.teams) if (t.mission < 0 && t.alive > 0) free++;
        if (a.missions.stream().anyMatch(m -> m.kind == Kind.DEFEND && !m.back)) return name + ": we are under attack ourselves.";
        if (free < 2) return name + ": nobody is free right now.";
        if (!attack) {
            if (a.missions.stream().anyMatch(m -> !m.back && m.goal.isWithinDistance(c.hq, 60))) return name + ": we are on our way already.";
            return send(w, st, a, Kind.DEFEND, -1, -1, c.hq.add(14, 0, 14), Math.min(4, 1 + free / 2)) == null ? name + ": we can't get to you." : name + ": hold on, we are coming.";
        }
        DowState.Base best = null;
        for (int i = 0; i < st.bases.size(); i++) { var b = st.bases.get(i); if (!b.defeated && !Outer.nether(i) && b.faction != f && b.faction != me && !allies(f, b.faction) && !allies(me, b.faction) && (best == null || flat(b.pos, p.getBlockPos()) < flat(best.pos, p.getBlockPos()))) best = b; }
        if (best == null) return name + ": there is nobody left to fight.";
        double mine = army(st, f) + army(st, me), foe = army(st, best.faction) + Apex.num("APEX_DEF_WEIGHT", 0.5) * defence(best.faction);
        if (mine * a.genes.bold() < foe * 0.8) return name + ": the " + DowWorld.armyLabel(best.faction, best.army) + " are too strong, even for both of us.";
        a.focus = best.faction;
        Mission m = send(w, st, a, Kind.ATTACK, best.faction, -1, best.pos, Math.max(2, free * 2 / 3));
        return m == null ? name + ": we can't get there." : name + ": we march on the " + DowWorld.armyLabel(best.faction, best.army) + " at x " + best.pos.getX() + ", z " + best.pos.getZ() + ". Strike with us!";
    }

    private static boolean crowded(DowState st, Army a, BlockPos at, double room) {
        for (int i = 0; i < st.bases.size(); i++) if (!st.bases.get(i).defeated && !Outer.nether(i) && flat(st.bases.get(i).pos, at) < room) return true;
        for (BlockPos h : gg.dowcraft.apoc.world.WorldMaker.homes(st)) if (flat(h, at) < room) return true;
        for (Army o : armies.values()) for (Mission m : o.missions) if (m.kind == Kind.SETTLE && flat(m.goal, at) < room) return true;
        return false;
    }

    /** They are there. Out of sight the base simply stands from now on; in sight the builder raises the Headquarters by hand. */
    private static void settled(ServerWorld w, DowState st, Army a, Mission m) {
        boolean lost = crowdedBy(st, m.goal);
        Entity b = m.builder == null ? null : w.getEntity(m.builder);
        if (!lost) gg.dowcraft.apoc.world.WorldMaker.settle(w, st, a.f, a.look, m.goal, m.real);
        if (b != null) b.discard();
        m.builder = null;
        home(a, m);
    }

    private static boolean crowdedBy(DowState st, BlockPos at) {
        for (int i = 0; i < st.bases.size(); i++) if (!st.bases.get(i).defeated && !Outer.nether(i) && flat(st.bases.get(i).pos, at) < 100) return true;
        for (BlockPos h : gg.dowcraft.apoc.world.WorldMaker.homes(st)) if (flat(h, at) < 100) return true;
        return false;
    }

    /** The builder walks in the middle of the escort. Without him there is no base. */
    private static boolean escort(ServerWorld w, Army a, Mission m) {
        Entity b = m.builder == null ? null : w.getEntity(m.builder);
        if (m.builder == null) {
            if (m.bodies.stream().anyMatch(gg.dowcraft.apoc.kit.Hold::holds)) return true;
            BlockPos at = DowWorld.surface(w, (int) m.x, (int) m.z);
            var k = DowWorld.spawnWorker(w, a.f, a.look, null, -2, at, m.goal);
            if (k == null) return true;
            k.addCommandTag("apoc_settler");
            m.builder = k.getUuid();
            b = k;
        }
        if (b == null || !b.isAlive()) return false;
        if (b instanceof gg.dowcraft.entity.WorkerEntity k) {
            double dx = m.goal.getX() - k.getX(), dz = m.goal.getZ() - k.getZ(), d = Math.hypot(dx, dz), far = Math.hypot(k.getX() - m.x, k.getZ() - m.z), s = Math.min(1, 20 / Math.max(1, d));
            boolean ahead = far > 16 && d < flat(BlockPos.ofFloored(m.x, 64, m.z), m.goal);
            if (!ahead) { BlockPos at = DowWorld.surface(w, (int) (k.getX() + dx * s), (int) (k.getZ() + dz * s)); k.setHome(at); k.getNavigation().startMovingTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, far > 12 ? 1.4 : 1.1); }
        }
        return true;
    }

    /** One squad walks the land between the base and a point they hold, the one nearest to a player first. */
    private static void patrol(ServerWorld w, DowState st, Army a) {
        if (!Match.settings().on(WorldOption.OUTPOSTS) || a.phase == Apex.Phase.STRIKE || rnd.nextInt(3) > 0 || a.missions.stream().anyMatch(m -> m.kind == Kind.PATROL) || a.teams.stream().filter(t -> t.mission < 0 && !t.vehicle).count() < 3) return;
        int best = -1;
        double near = 700;
        for (int i = 0; i < st.points.size(); i++) {
            DowState.Point p = st.points.get(i);
            if (p.owner != a.f) continue;
            for (PlayerEntity q : w.getPlayers()) { double d = Math.hypot(q.getX() - p.pos.getX(), q.getZ() - p.pos.getZ()) * (0.6 + rnd.nextDouble() * 0.8); if (d < near) { near = d; best = i; } }
        }
        if (best >= 0) send(w, st, a, Kind.PATROL, -1, -1, st.points.get(best).pos, 1);
    }

    // ---- for the land they hold

    /** The closest base of this army that still stands, as its number. */
    public static int baseNear(DowState st, int f, BlockPos p) {
        int best = -1;
        for (int i = 0; i < st.bases.size(); i++) { DowState.Base b = st.bases.get(i); if (b.faction == f && !b.defeated && !Outer.nether(i) && (best < 0 || flat(b.pos, p) < flat(st.bases.get(best).pos, p))) best = i; }
        return best;
    }

    public static boolean leads(int f) { return armies.containsKey(f); }
    static Army army(int f) { return armies.get(f); }
    public static int tier(int f) { Army a = armies.get(f); return a == null ? 1 : a.tier; }
    public static boolean spend(int f, double r, double p) { Army a = armies.get(f); return a != null && a.req > r + 150 && pay(a, r, p); }

    /** An ordinary soldier of this army: one of those it already fields. */
    public static Sheets.RoleRow footman(int f) {
        Army a = armies.get(f);
        if (a == null) return null;
        List<Sheets.RoleRow> l = new ArrayList<>();
        for (Team t : a.teams) if (!t.vehicle && t.size > 1) l.add(Sheets.ROLES.get(t.row));
        if (!l.isEmpty()) return l.get(rnd.nextInt(l.size()));
        String race = Sheets.FACTIONS.get(f).id();
        return Sheets.ROLES.stream().filter(r -> r.faction().equals(race) && r.tier().equals("line")).findFirst().orElse(null);
    }

    /** The enemy to go for: the weakest front, near ones first (Apex's focus score). */
    private static int focus(DowState st, Army a, MatchSettings set) {
        Set<Integer> who = new HashSet<>(armies.keySet());
        who.addAll(players(st));
        double far = 1, best = Double.MAX_VALUE;
        Map<Integer, BlockPos> at = new LinkedHashMap<>();
        for (int f : who) {
            if (f == a.f || friends(st, a.f, f)) continue;
            BlockPos h = heart(st, f), from = h == null ? null : home(st, a, h);
            if (from == null) continue;
            at.put(f, h);
            far = Math.max(far, flat(from, h));
        }
        int pick = -1;
        for (var e : at.entrySet()) {
            double s = 100 + army(st, e.getKey()) + Apex.num("APEX_DEF_WEIGHT", 0.5) * defence(e.getKey()), d = flat(home(st, a, e.getValue()), e.getValue()) / far;
            s *= 1 + Apex.num("APEX_FOCUS_DIST_WEIGHT", 0.35) * Math.sqrt(d);
            if (e.getKey() == leagueAgainst && league.contains(a.f)) s *= 0.4;
            if (s < best) { best = s; pick = e.getKey(); }
        }
        return pick;
    }

    /** An enemy headquarters that can be attacked now. A player's base is left alone while nobody is home. */
    /** Champions out in the field become greater daemons once the research is done. Near a player it happens before his eyes, see Ascend. */
    private static void ascend(Army a) {
        for (String id : new ArrayList<>(a.risen)) {
            gg.dowcraft.apoc.tech.Tech.Item i = gg.dowcraft.apoc.tech.Tech.get(id);
            if (a.teams.stream().noneMatch(t -> id.equals(t.rite))) { a.risen.remove(id); if (i != null) unlearn(a.f, id); }
        }
        for (Team t : a.teams) {
            if (t.vehicle || t.alive <= 0 || t.mission < 0 || a.missions.stream().anyMatch(m -> m.id == t.mission && (m.real || m.back))) continue;
            var r = gg.dowcraft.apoc.kit.Ascend.of(Sheets.ROLES.get(t.row).ebps());
            var i = gg.dowcraft.apoc.kit.Ascend.research(r);
            Sheets.RoleRow to = gg.dowcraft.apoc.kit.Ascend.target(r, a.f);
            if (i != null && to != null && a.tech.contains(i.id()) && a.teams.stream().noneMatch(x -> !x.vehicle && x.row == to.index())) rise(a, t, r, to, i.id());
        }
    }

    private static void rise(Army a, Team t, gg.dowcraft.apoc.kit.Ascend.Rite r, Sheets.RoleRow to, String id) {
        t.row = to.index();
        t.name = r.to();
        t.rite = id;
        t.size = t.alive = 1;
        Apex.Price c = Apex.price(to.ebps(), 1);
        t.value = Math.max(t.value * 4, c.req() + c.power());
        if (r.lost()) a.risen.add(id);
    }

    /** One of their champions just did it in front of a player. */
    public static void risen(int f, int was, gg.dowcraft.apoc.kit.Ascend.Rite r, Sheets.RoleRow to) {
        Army a = armies.get(f);
        var i = gg.dowcraft.apoc.kit.Ascend.research(r);
        if (a == null || i == null) return;
        for (Team t : a.teams) if (!t.vehicle && t.row == was && t.alive > 0) { rise(a, t, r, to, i.id()); return; }
    }

    public static void unlearn(int f, String id) { Army a = armies.get(f); if (a != null && a.tech.remove(id)) { a.risen.remove(id); gg.dowcraft.apoc.tech.Tech.changed(); } }

    /** Where a blast of this size catches the most of that enemy within 300 blocks of his base: buildings count three, vehicles two, soldiers one. */
    static BlockPos thickest(BlockPos base, int f, double radius) {
        List<gg.dowcraft.apoc.world.Census.Rec> l = new ArrayList<>();
        for (gg.dowcraft.apoc.world.Census.Rec r : gg.dowcraft.apoc.world.Census.all()) if (r.faction == f && base.getSquaredDistance(r.x, base.getY(), r.z) < 300 * 300) l.add(r);
        BlockPos best = base;
        double most = 0;
        for (gg.dowcraft.apoc.world.Census.Rec c : l) {
            double sum = 0;
            for (gg.dowcraft.apoc.world.Census.Rec r : l) if ((r.x - c.x) * (r.x - c.x) + (r.z - c.z) * (r.z - c.z) < radius * radius) sum += r.kind == gg.dowcraft.apoc.world.Census.Kind.BUILDING ? 3 : r.kind == gg.dowcraft.apoc.world.Census.Kind.VEHICLE ? 2 : 1;
            if (sum > most) { most = sum; best = BlockPos.ofFloored(c.x, c.y, c.z); }
        }
        return best;
    }

    static BlockPos target(ServerWorld w, DowState st, int f) {
        if (!players(st).contains(f)) return heart(st, f);
        for (DowState.Choice c : st.choices.values()) if (c.faction == f) for (BlockPos b : c.bases) if (w.isChunkLoaded(b) && w.getClosestPlayer(b.getX(), b.getY(), b.getZ(), 220, false) != null) return gg.dowcraft.apoc.kit.Fortress.instead(b);
        return null;
    }

    static int pointOf(DowState st, Army a, int f) {
        int best = -1;
        double near = Double.MAX_VALUE;
        for (int i = 0; i < st.points.size(); i++) {
            DowState.Point p = st.points.get(i);
            if (p.owner != f) continue;
            BlockPos h = home(st, a, p.pos);
            double d = h == null ? Double.MAX_VALUE : flat(h, p.pos);
            if (d < near) { near = d; best = i; }
        }
        return best;
    }

    private static void capture(ServerWorld w, DowState st, Army a, MatchSettings set) {
        Set<Integer> taken = new HashSet<>();
        for (Mission m : a.missions) taken.add(m.point);
        int best = -1;
        double low = Double.MAX_VALUE;
        for (int i = 0; i < st.points.size(); i++) {
            DowState.Point p = st.points.get(i);
            if (taken.contains(i) || p.owner >= 0 && friends(st, a.f, p.owner) || p.owner >= 0 && (a.phase == Apex.Phase.BUILD && rnd.nextInt(4) > 0 || peace(w, st, p.owner, set) || !Match.mayRaid(a.f))) continue;
            BlockPos h = home(st, a, p.pos);
            if (h == null) return;
            double d = flat(h, p.pos) * (p.type != 0 ? Apex.num("APEX_RETAKE_PRIORITY", 0.6) : 1) * (p.owner >= 0 ? 1.6 : 1);
            if (d < low) { low = d; best = i; }
        }
        if (best >= 0) send(w, st, a, Kind.CAPTURE, st.points.get(best).owner, best, st.points.get(best).pos, st.points.get(best).owner >= 0 ? (int) Apex.num("APEX_RETAKE_SQUADS", 2) : 1);
    }

    /** Own base, own points, then a friend's base. */
    private static void defend(ServerWorld w, DowState st, Army a) {
        if (a.missions.stream().filter(m -> m.kind == Kind.DEFEND && !m.back).count() >= 2) return;
        for (int i = 0; i < st.bases.size(); i++) {
            DowState.Base b = st.bases.get(i);
            if (b.defeated || Outer.nether(i) || b.faction != a.f && !friends(st, a.f, b.faction) || !w.isChunkLoaded(b.pos) || WorldMaker.planned(b.pos)) continue;
            double threat = 0;
            for (Census.Rec r : Census.all()) if (r.live != null && r.kind != Census.Kind.BUILDING && r.faction != a.f && !friends(st, a.f, r.faction) && Math.hypot(r.x - b.pos.getX(), r.z - b.pos.getZ()) < 60) threat += worth(r);
            for (var q : w.getPlayers()) if (!q.isSpectator() && !q.isCreative() && DowWorld.playerFaction(q) >= 0 && !friends(st, a.f, DowWorld.playerFaction(q)) && q.getBlockPos().isWithinDistance(b.pos, 45)) threat += 250;
            if (threat <= 0 || a.missions.stream().anyMatch(m -> m.kind == Kind.DEFEND && !m.back && m.goal.isWithinDistance(b.pos, 20))) continue;
            int n = b.faction == a.f ? 1 + (int) (threat / Apex.num("APEX_TDEF_THREAT_PER", 600) * 2) : (int) Math.min(Apex.num("APEX_TDEF_MAX_SQUADS", 4), 1 + threat / 600);
            send(w, st, a, Kind.DEFEND, -1, -1, b.pos, n);
            return;
        }
        if (Match.settings().on(WorldOption.ALLIES)) for (DowState.Choice c : st.choices.values()) if (allies(a.f, c.faction)) for (BlockPos b : c.bases) {
            if (!w.isChunkLoaded(b)) continue;
            double threat = 0;
            for (Census.Rec r : Census.all()) if (r.live != null && r.kind != Census.Kind.BUILDING && r.owner == null && r.faction != a.f && !friends(st, a.f, r.faction) && Math.hypot(r.x - b.getX(), r.z - b.getZ()) < 70) threat += worth(r);
            if (threat < 150 || a.missions.stream().anyMatch(m -> m.kind == Kind.DEFEND && !m.back && m.goal.isWithinDistance(b, 20))) continue;
            send(w, st, a, Kind.DEFEND, -1, -1, b, (int) Math.min(4, 1 + threat / 400));
            return;
        }
        for (int i = 0; i < st.points.size(); i++) {
            DowState.Point p = st.points.get(i);
            if (p.owner != a.f) continue;
            // someone is taking it, or an enemy player walks around on it
            boolean taking = p.attacker >= 0 && p.progress > 0 && !friends(st, a.f, p.attacker), prowling = !taking && w.getPlayers().stream().anyMatch(q -> !q.isSpectator() && !q.isCreative() && DowWorld.playerFaction(q) >= 0 && !friends(st, a.f, DowWorld.playerFaction(q)) && Math.hypot(q.getX() - p.pos.getX(), q.getZ() - p.pos.getZ()) < 34);
            if (!taking && !prowling) continue;
            int k = i;
            if (a.missions.stream().noneMatch(m -> m.point == k)) { send(w, st, a, Kind.DEFEND, p.attacker, i, p.pos, 2); return; }
        }
    }

    private static boolean captures(Team t) { return !t.vehicle && gg.dowcraft.apoc.world.Points.captures(Blueprints.squadOf(Sheets.ROLES.get(t.row).ebps())); }
    /** Does this army have a living squad that may capture in UA? */
    public static boolean capturers(int f) { Army a = armies.get(f); return a != null && a.teams.stream().anyMatch(t -> t.alive > 0 && captures(t)); }

    /** Somebody is at this army's field (or anything else worth guarding): two squads go there, once. */
    public static void guard(ServerWorld w, DowState st, int f, int enemy, BlockPos at) {
        Army a = armies.get(f);
        if (a == null) return;
        for (Mission m : a.missions) if (m.kind == Kind.DEFEND && m.goal != null && m.goal.isWithinDistance(at, 48)) return;
        send(w, st, a, Kind.DEFEND, enemy, -1, at, 2);
    }

    /** Rule AI_SUPERWEAPONS: on its last tier an army buys its race's superweapon building (once), and from then on fires whenever it is loaded and paid for. */
    private static void doom(ServerWorld w, DowState st, Army a) {
        if (!Match.settings().on(WorldOption.AI_SUPERWEAPONS) || a.tier < 6 || a.focus < 0) return;
        gg.dowcraft.apoc.files.Ability sw = gg.dowcraft.apoc.world.Launch.first(race(a));
        Sheets.PartRow at = gg.dowcraft.apoc.world.Launch.home(race(a));
        if (sw == null || at == null) return;
        if (a.built.getOrDefault(at.id(), 0) < 1) {
            double[] c = gg.dowcraft.apoc.tech.Stock.cost(at.ebps(), 1, a.f);
            if (pay(a, c[0], c[1])) { a.built.merge(at.id(), 1, Integer::sum); a.doomAt = clock + (long) gg.dowcraft.apoc.world.Launch.recharge(sw); gg.dowcraft.apoc.world.Launch.built(w.getServer(), DowWorld.armyLabel(a.f, a.look), gg.dowcraft.apoc.files.UaUnits.nameOf(at.ebps()), sw.name()); }
            return;
        }
        if (clock < a.doomAt) return;
        BlockPos goal = target(w, st, a.focus);
        if (goal == null) return;
        goal = thickest(goal, a.focus, Math.max(12, sw.radius()));
        double[] k = sw.cost();
        if (!pay(a, k[0], k[1])) return;
        a.doomAt = clock + (long) gg.dowcraft.apoc.world.Launch.recharge(sw);
        BlockPos spot = DowWorld.surface(w, goal.getX(), goal.getZ());
        String what = sw.name().replaceFirst("^Superweapon: ", "");
        for (PlayerEntity q : w.getPlayers()) if (q.getBlockPos().isWithinDistance(spot, 200)) q.sendMessage(net.minecraft.text.Text.literal(DowWorld.armyLabel(a.f, a.look) + " has launched: " + what + ". It lands at " + spot.getX() + ", " + spot.getZ() + " in 30 seconds. Get away from there!").formatted(net.minecraft.util.Formatting.RED), false);
        gg.dowcraft.apoc.world.Hud.cue(w.getServer(), "Superweapon launched", DowWorld.armyLabel(a.f, a.look) + ": " + what, "warning");
        gg.dowcraft.apoc.world.Launch.strike(w, spot.toCenterPos(), sw, a.f, 600);
    }

    static Mission send(ServerWorld w, DowState st, Army a, Kind k, int enemy, int point, BlockPos goal, int squads) { return send(w, st, a, k, enemy, point, goal, squads, k == Kind.CAPTURE); }

    static Mission send(ServerWorld w, DowState st, Army a, Kind k, int enemy, int point, BlockPos goal, int squads, boolean cheap) {
        BlockPos h = home(st, a, goal);
        if (h == null) return null;
        List<Team> ready = new ArrayList<>();
        for (Team t : a.teams) if (t.mission < 0 && t.alive > 0 && (k != Kind.CAPTURE || !t.vehicle)) ready.add(t);
        // the capture rule binds computer armies too: when they have a squad that may capture, only such squads are sent for points
        if (k == Kind.CAPTURE && point >= 0 && ready.stream().anyMatch(Commander::captures)) ready.removeIf(t -> !captures(t));
        ready.sort((x, y) -> cheap ? Double.compare(x.value, y.value) : Double.compare(y.value, x.value));
        if (ready.isEmpty()) return null;
        Mission m = new Mission();
        m.id = next++;
        m.kind = k;
        m.enemy = enemy;
        m.point = point;
        m.goal = goal;
        m.x = h.getX() + rnd.nextInt(9) - 4;
        m.z = h.getZ() + rnd.nextInt(9) - 4;
        for (int i = 0; i < Math.min(squads, ready.size()); i++) ready.get(i).mission = m.id;
        a.missions.add(m);
        m.sent = value(a, m);
        return m;
    }

    // ---- on the march

    static List<Team> with(Army a, Mission m) {
        List<Team> l = new ArrayList<>();
        for (Team t : a.teams) if (t.mission == m.id) l.add(t);
        return l;
    }

    static double value(Army a, Mission m) {
        double n = 0;
        for (Team t : with(a, m)) n += t.now();
        return n;
    }

    private static boolean seen(ServerWorld w, double x, double z, double r) {
        for (PlayerEntity p : w.getPlayers()) if (!p.isSpectator() && Math.hypot(p.getX() - x, p.getZ() - z) < r) return true;
        return false;
    }

    private static void march(ServerWorld w, DowState st, Army a, Mission m) {
        m.tick++;
        if (m.real) count(a, m);
        a.teams.removeIf(t -> t.alive <= 0);
        if (with(a, m).isEmpty()) { Tricks.judge(a, m); vanish(w, m); a.missions.remove(m); return; }
        if (m.back) { BlockPos h = home(st, a, BlockPos.ofFloored(m.x, 64, m.z)); if (h != null) m.goal = h; }
        if (m.real) { m.met |= m.tick > 5; fight(w, st, a, m); return; }
        if (m.kind == Kind.AMBUSH && !m.back && flat(BlockPos.ofFloored(m.x, 64, m.z), m.goal) < 9) { Tricks.lurk(w, st, a, m); return; }
        if (m.trick.equals("tunnel") && m.via == null && !m.back && Tricks.dig(w, st, a, m)) return;
        if (m.here) { if (Tricks.waits(w, a, m)) { if (m.trick.equals("tunnel") || m.gate != null || !seen(w, m.x, m.z, 70)) return; } m.here = false; m.via = null; m.tick = 0; if (m.gate != null) { for (net.minecraft.server.network.ServerPlayerEntity p : w.getPlayers(q -> Math.hypot(q.getX() - m.x, q.getZ() - m.z) < 130)) Hud.title(p, "Deep strike!", DowWorld.armyLabel(a.f, a.look) + " land beside you", net.minecraft.util.Formatting.RED); m.gate = null; } }
        BlockPos to = m.via != null && !m.back ? m.via : m.goal;
        double dx = to.getX() - m.x, dz = to.getZ() - m.z, d = Math.hypot(dx, dz), step;
        Convoy.plan(w, a, m);
        step = Math.max(Convoy.pace(w, m), d > 1200 ? d / 240 : 0);
        if (d > step) { m.x += dx / d * step; m.z += dz / d * step; }
        if (m.via != null && !m.back && d <= Math.max(8, step)) { m.here = true; return; }
        BlockPos at = BlockPos.ofFloored(m.x, 64, m.z);
        if (seen(w, m.x, m.z, 96) && w.isChunkLoaded(at) && w.shouldTickEntity(at) && !(m.back && d < 40) && !((m.trick.equals("tunnel") || m.kind == Kind.AMBUSH) && !m.back)) { if (Convoy.appear(w, a, m)) { if (m.real) shout(w, st, a, m); else if (d <= Math.max(8, step)) arrive(w, st, a, m); } else appear(w, st, a, m); return; }
        if (!m.told && m.kind == Kind.ATTACK && players(st).contains(m.enemy) && d < 700 && !m.back) {
            m.told = true;
            if (Match.settings().on(WorldOption.NEWS)) Hud.cue(w.getServer(), DowWorld.armyLabel(a.f, a.look) + " is marching on you", with(a, m).size() + " squads, coming from the " + side(-dx, -dz) + ".", "warning");
        }
        if (d <= Math.max(8, step)) arrive(w, st, a, m);
    }

    private static String side(double x, double z) {
        String ns = z < 0 ? "north" : "south", ew = x < 0 ? "west" : "east";
        return Math.abs(x) > Math.abs(z) * 2.4 ? ew : Math.abs(z) > Math.abs(x) * 2.4 ? ns : ns + ew;
    }

    static void home(Army a, Mission m) { Tricks.judge(a, m); m.back = true; m.via = null; m.here = false; m.lurk = false; m.point = -1; m.enemy = -1; m.tick = 0; }

    private static void done(Army a, Mission m) {
        for (Team t : with(a, m)) { t.mission = -1; t.alive = t.size; }
        a.missions.remove(m);
    }

    /** Nobody is watching, so numbers decide. */
    private static void arrive(ServerWorld w, DowState st, Army a, Mission m) {
        if (m.back) { done(a, m); return; }
        if (m.kind == Kind.DEFEND) { if (m.tick > 90) home(a, m); return; }
        if (m.kind == Kind.PATROL) { home(a, m); return; }
        if (m.kind == Kind.SETTLE) { settled(w, st, a, m); return; }
        if (m.kind == Kind.CAMP) { Tricks.pitch(a, m); home(a, m); return; }
        if (m.kind == Kind.AMBUSH) return;
        if (m.point >= 0 && m.point < st.points.size()) {
            DowState.Point p = st.points.get(m.point);
            if (p.owner == a.f || p.owner >= 0 && friends(st, a.f, p.owner)) { home(a, m); return; }
            double guard = 0;
            for (Census.Rec r : Census.all()) if (r.owner != null && r.faction == p.owner && r.kind != Census.Kind.BUILDING && Math.hypot(r.x - p.pos.getX(), r.z - p.pos.getZ()) < 30) guard += worth(r);
            guard += gg.dowcraft.apoc.world.Villages.hidden(p.number);
            if (!clash(a, m, guard)) { a.hurt = clock; return; }
            int was = p.owner;
            p.owner = a.f;
            p.ownerArmy = a.look;
            p.attacker = -1;
            p.progress = 0;
            p.alerted = false;
            if (!WorldMaker.planned(p.pos) && w.isChunkLoaded(p.pos)) DowWorldCalls.updateFlag(w, p);
            st.markDirty();
            if (players(st).contains(was)) Hud.cue(w.getServer(), DowWorld.armyLabel(a.f, a.look) + " took " + DowWorld.pointLabel(p), "x " + p.pos.getX() + ", z " + p.pos.getZ(), "warning");
            home(a, m);
            return;
        }
        Army o = armies.get(m.enemy);
        if (o == null) { if (m.tick > 400) home(a, m); return; }
        double theirs = Apex.num("APEX_DEF_WEIGHT", 0.5) * defence(o.f);
        List<Team> in = new ArrayList<>();
        for (Team t : o.teams) if (t.mission < 0) { theirs += t.now(); in.add(t); }
        double ours = value(a, m);
        if (!clash(a, m, theirs)) {
            double left = Math.sqrt(Math.max(0, 1 - ours * ours / (theirs * theirs)));
            for (Team t : in) t.alive = (int) Math.round(t.alive * left);
            a.hurt = clock;
            return;
        }
        o.teams.removeAll(in);
        for (int i = 0; i < st.bases.size(); i++) {
            DowState.Base b = st.bases.get(i);
            if (b.faction != o.f || b.defeated || Outer.nether(i) || flat(b.pos, m.goal) > 60) continue;
            fall(w, st, b, i, a);
            break;
        }
        home(a, m);
    }

    /** Lanchester's law: the bigger side wins and keeps more than you'd think. True if we win. */
    private static boolean clash(Army a, Mission m, double theirs) {
        double ours = value(a, m);
        if (ours <= theirs) { a.teams.removeAll(with(a, m)); a.missions.remove(m); return false; }
        double left = Math.sqrt(1 - theirs * theirs / (ours * ours));
        for (Team t : with(a, m)) t.alive = Math.max(1, (int) Math.round(t.alive * left));
        return true;
    }

    private static void fall(ServerWorld w, DowState st, DowState.Base b, int index, Army by) {
        b.defeated = true;
        for (DowState.Point p : st.points) if (p.owner == b.faction && st.bases.stream().noneMatch(x -> x.faction == b.faction && !x.defeated)) { p.owner = -1; p.progress = 0; p.attacker = -1; }
        if (w.isChunkLoaded(b.pos)) for (StructureEntity s : w.getEntitiesByClass(StructureEntity.class, new Box(b.pos).expand(70, 60, 70), s -> s.owner() == null && s.faction() == b.faction)) s.discard();
        st.markDirty();
        Hud.cue(w.getServer(), DowWorld.armyLabel(by.f, by.look) + " destroyed a base of " + DowWorld.armyLabel(b.faction, b.army), "x " + b.pos.getX() + ", z " + b.pos.getZ(), "gold");
    }

    // ---- in sight of a player

    private static void appear(ServerWorld w, DowState st, Army a, Mission m) {
        int i = 0;
        DowData.Faction f = DowData.faction(a.f);
        if (f == null) return;
        for (Team t : with(a, m)) for (int k = 0; k < t.alive && m.bodies.size() < 48; k++, i++) {
            Entity e = body(w, a, m, t, DowWorld.surface(w, (int) m.x + (i % 7) * 2 - 6, (int) m.z + (i / 7) * 2 - 4));
            if (e == null) continue;
            // a squad that is still a squad has its sergeant with it
            if (k == 0 && a.tier > 2 && t.alive > 2 && e instanceof WarriorEntity s) gg.dowcraft.apoc.kit.Squads.rank(s);
            w.spawnEntity(e);
            m.bodies.add(e.getUuid());
        }
        // far from home an attack brings its food along, in a vehicle that can be killed
        BlockPos base = home(st, a, m.goal);
        if (Larder.on() && m.kind == Kind.ATTACK && (m.supply == null || w.getEntity(m.supply) == null) && !m.back && base != null && Math.hypot(m.x - base.getX(), m.z - base.getZ()) > 120 && !race(a).matches("necrons|daemons")) {
            Entity wagon = Larder.wagon(w, a, DowWorld.surface(w, (int) m.x - 8, (int) m.z - 6));
            if (wagon != null) { w.spawnEntity(wagon); m.bodies.add(wagon.getUuid()); m.supply = wagon.getUuid(); if (wagon instanceof VehicleEntity v) v.order(m.goal, null); }
        }
        m.real = true;
        shout(w, st, a, m);
    }

    static Entity body(ServerWorld w, Army a, Mission m, Team t, BlockPos p) {
        Entity e;
        if (t.vehicle) {
            VehicleEntity v = DowCraft.VEHICLE.create(w);
            if (v == null) return null;
            v.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0);
            v.setup(t.row, gg.dowcraft.apoc.files.Twins.paint(a.f, a.look), VehicleEntity.AUTO, null);
            v.order(m.goal, null);
            e = v;
        } else {
            WarriorEntity s = DowCraft.WARRIOR.create(w);
            if (s == null) return null;
            s.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0);
            s.setup(a.f, a.look, DowData.localSlot(Sheets.ROLES.get(t.row)), null);
            s.setHome(m.goal);
            s.setObjective(m.goal);
            e = s;
        }
        e.addCommandTag("apoc_team_" + a.teams.indexOf(t));
        return e;
    }

    public static boolean allied(int x, int y) { return friendly(x, y); }
    static boolean friendly(int x, int y) { return friends(DowWorld.state(Match.server()), x, y); }

    private static void shout(ServerWorld w, DowState st, Army a, Mission m) {
        if (Match.settings().on(WorldOption.NEWS) && m.kind == Kind.ATTACK && players(st).contains(m.enemy) && !m.back) Hud.cue(w.getServer(), DowWorld.armyLabel(a.f, a.look) + " is attacking!", m.way == Convoy.AIR ? "They come by air. Shoot the transports down before they land." : m.way == Convoy.WHEELS ? "They come in transports." : Convoy.ocean(w, m.x, m.z) ? "They come across the sea." : "", "warning");
    }

    /** Losses are shared out over the squads by how many bodies are left. */
    private static void count(Army a, Mission m) {
        m.bodies.removeIf(u -> Census.get(u) == null && !gg.dowcraft.apoc.kit.Hold.holds(u) && !gg.dowcraft.apoc.kit.Garrison.holds(u) && Match.server().getOverworld().getEntity(u) == null);
        List<Team> l = with(a, m);
        int all = 0;
        for (Team t : l) all += t.alive;
        int lost = all - m.bodies.size();
        for (int i = l.size() - 1; i >= 0 && lost > 0; i--) { int k = Math.min(lost, l.get(i).alive); l.get(i).alive -= k; lost -= k; }
    }

    private static final Map<UUID, double[]> stood = new java.util.HashMap<>();

    /** Soldiers who haven't got anywhere for ten seconds climb the slope or step past the tree in their way. Walls people built still have to be shot down. */
    private static void nudge(ServerWorld w, Mission m) {
        if (stood.size() > 4000) stood.clear();
        for (UUID u : m.bodies) {
            if (!(w.getEntity(u) instanceof WarriorEntity e) || e.getTarget() != null || e.hasVehicle()) { stood.remove(u); continue; }
            double[] p = stood.get(u);
            if (p == null || Math.hypot(p[0] - e.getX(), p[1] - e.getZ()) > 1.5) { stood.put(u, new double[] {e.getX(), e.getZ(), 0}); continue; }
            if (++p[2] < 2) continue;
            p[2] = 0;
            double dx = m.goal.getX() - e.getX(), dz = m.goal.getZ() - e.getZ(), l = Math.max(1, Math.hypot(dx, dz));
            for (int turn = 0; turn < 5; turn++) {
                double a = Math.atan2(dz, dx) + (turn % 2 == 0 ? 1 : -1) * ((turn + 1) / 2) * 0.6;
                BlockPos t = DowWorld.surface(w, (int) Math.floor(e.getX() + Math.cos(a) * Math.min(5, l)), (int) Math.floor(e.getZ() + Math.sin(a) * Math.min(5, l)));
                var s = w.getBlockState(t.down());
                boolean wild = s.isIn(net.minecraft.registry.tag.BlockTags.DIRT) || s.isIn(net.minecraft.registry.tag.BlockTags.BASE_STONE_OVERWORLD) || s.isIn(net.minecraft.registry.tag.BlockTags.SAND) || s.isIn(net.minecraft.registry.tag.BlockTags.LEAVES) || s.isIn(net.minecraft.registry.tag.BlockTags.SNOW) || s.isIn(net.minecraft.registry.tag.BlockTags.TERRACOTTA) || s.isOf(net.minecraft.block.Blocks.GRAVEL);
                if (!wild || Math.abs(t.getY() - e.getY()) > 9 || !w.getFluidState(t).isEmpty() || !w.isSpaceEmpty(e, e.getDimensions(e.getPose()).getBoxAt(t.getX() + 0.5, t.getY(), t.getZ() + 0.5))) continue;
                e.requestTeleport(t.getX() + 0.5, t.getY(), t.getZ() + 0.5);
                e.setObjective(m.goal);
                break;
            }
        }
    }

    private static void fight(ServerWorld w, DowState st, Army a, Mission m) {
        double x = 0, z = 0;
        int n = 0;
        for (UUID u : m.bodies) { Census.Rec r = Census.get(u); if (r != null) { x += r.x; z += r.z; n++; } }
        if (n > 0) { m.x = x / n; m.z = z / n; }
        net.minecraft.util.math.Vec3d aboard = Convoy.where(w, m);
        if (aboard != null && (n == 0 || m.bodies.stream().anyMatch(gg.dowcraft.apoc.kit.Hold::holds))) { m.x = aboard.x; m.z = aboard.z; }
        // too far to be simulated is as good as out of sight: they go on in numbers instead of standing frozen
        if (!seen(w, m.x, m.z, 130) || !w.shouldTickEntity(BlockPos.ofFloored(m.x, 64, m.z))) { vanish(w, m); return; }
        double d = Math.hypot(m.goal.getX() - m.x, m.goal.getZ() - m.z);
        if (m.real && clock % 2 == 0) Tricks.bridge(w, m);
        // two of them walk with the food
        if (m.supply != null && !m.back && w.getEntity(m.supply) instanceof VehicleEntity wagon && wagon.isAlive()) {
            int guards = 0;
            for (UUID u : m.bodies) { if (guards >= 2) break; if (w.getEntity(u) instanceof WarriorEntity s && s.isAlive()) { guards++; if (s.getTarget() == null && s.squaredDistanceTo(wagon) > 36) { s.setObjective(wagon.getBlockPos()); s.setHome(wagon.getBlockPos()); } } }
        }
        // their food is gone: they turn back, and the army is the poorer for it
        if (m.supply != null && !m.back) {
            Entity wagon = w.getEntity(m.supply);
            if (wagon != null && !wagon.isAlive()) {
                m.supply = null;
                a.food = Math.max(0, a.food - 120);
                a.hurt = clock;
                for (PlayerEntity q : w.getPlayers()) if (Math.hypot(q.getX() - m.x, q.getZ() - m.z) < 120) q.sendMessage(net.minecraft.text.Text.literal("Their supplies are destroyed: " + DowWorld.armyLabel(a.f, a.look) + " turns back hungry.").formatted(net.minecraft.util.Formatting.GOLD), false);
                home(a, m);
                BlockPos back = home(st, a, BlockPos.ofFloored(m.x, 64, m.z));
                if (back != null) { m.goal = back; for (UUID u : m.bodies) { Entity e = w.getEntity(u); if (e instanceof WarriorEntity s) { s.setObjective(back); s.setHome(back); s.setTarget(null); } else if (e instanceof VehicleEntity v) v.order(back, null); } }
                return;
            }
        }
        if (m.lurk && Tricks.still(w, st, a, m)) return;
        if (m.kind == Kind.CAMP && d < 14 && !m.back) { Tricks.pitch(a, m); home(a, m); }
        if (m.tick % 5 == 0 && d > 18) nudge(w, m);
        if (m.back) { if (d < 45 || m.tick > 150) { vanish(w, m); m.x = m.goal.getX(); m.z = m.goal.getZ(); } return; }
        if (m.kind == Kind.SETTLE) {
            if (!escort(w, a, m)) {
                m.builder = null;
                for (PlayerEntity q : w.getPlayers()) if (Math.hypot(q.getX() - m.x, q.getZ() - m.z) < 100) q.sendMessage(net.minecraft.text.Text.literal("Their builder is dead: " + DowWorld.armyLabel(a.f, a.look) + " won't found a base here.").formatted(net.minecraft.util.Formatting.GOLD), false);
                a.settled = clock + 300;
                home(a, m);
                BlockPos h = home(st, a, BlockPos.ofFloored(m.x, 64, m.z));
                if (h != null) m.goal = h;
                return;
            }
            Entity b = m.builder == null ? null : w.getEntity(m.builder);
            if (b != null && flat(b.getBlockPos(), m.goal) < 8) { settled(w, st, a, m); return; }
        }
        boolean over = switch (m.kind) {
            case SETTLE, CAMP -> m.tick > 900;
            case AMBUSH -> m.tick > 90;
            case CAPTURE, RAID -> m.point < 0 || m.point >= st.points.size() || st.points.get(m.point).owner == a.f && m.tick % 10 == 0;
            case DEFEND -> m.tick > Apex.num("APEX_TDEF_HOLD_BASE", 120) && d < 30;
            case PATROL -> m.tick > 200 || d < 14;
            case ATTACK -> m.tick > 420 || !players(st).contains(m.enemy) && !armies.containsKey(m.enemy);
        };
        // a quick raid doesn't wait for help to arrive
        if (m.trick.equals("sting") && d < 40 && ++m.stay > 28) over = true;
        if (!over && m.kind != Kind.DEFEND && m.tick % 10 == 0) {
            double foe = 0;
            for (Census.Rec r : Census.all()) if (r.faction != a.f && !friends(st, a.f, r.faction) && Math.hypot(r.x - m.x, r.z - m.z) < 45 && (r.kind != Census.Kind.BUILDING || r.ebp.contains("turret"))) foe += r.kind == Census.Kind.BUILDING ? 250 * Apex.num("APEX_DEF_WEIGHT", 0.5) : worth(r);
            // too few left to win: pull back and come again stronger
            if (foe > 0 && value(a, m) * Ways.might(w, a) < Apex.ratios(a.phase)[1] / a.genes.bold() * foe && !m.trick.equals("bait")) { over = true; a.hurt = clock; }
        }
        if (!over) return;
        home(a, m);
        BlockPos h = home(st, a, BlockPos.ofFloored(m.x, 64, m.z));
        if (h == null) return;
        m.goal = h;
        for (UUID u : m.bodies) {
            Entity e = w.getEntity(u);
            if (e instanceof WarriorEntity s) { s.setObjective(h); s.setHome(h); s.setTarget(null); } else if (e instanceof VehicleEntity v) v.order(h, null);
        }
    }

    private static void vanish(ServerWorld w, Mission m) {
        for (UUID u : m.bodies) { Entity e = w.getEntity(u); if (e != null) e.discard(); else gg.dowcraft.apoc.kit.Garrison.drop(u); }
        if (m.builder != null) { Entity e = w.getEntity(m.builder); if (e != null) e.discard(); m.builder = null; }
        Convoy.vanish(w, m);
        m.bodies.clear();
        m.real = false;
    }

    // ---- alliances

    private static int switched;

    /** Teams for the whole war. Yours is the first. In changing teams, now and then the weakest army of a losing team goes over to the strongest. */
    private static void sides(DowState st, boolean change) {
        int n = (int) Match.settings().get(WorldOption.SIDES);
        Set<Integer> mine = players(st);
        for (int f : mine) if (team(f) == 0) team(f, 1);
        List<Integer> free = new ArrayList<>();
        for (int f : armies.keySet()) if (team(f) == 0) free.add(f);
        // the smallest team gets the next army; yours only takes what the rules give you
        for (int f : free) {
            int best = 2, low = 99;
            for (int t = 2; t <= n; t++) { int k = 0; for (int x : armies.keySet()) if (team(x) == t) k++; if (k < low) { low = k; best = t; } }
            team(f, best);
        }
        if (!free.isEmpty()) { friendsChanged(); return; }
        if (!change || clock - switched < 900 || clock < 1200) return;
        switched = clock;
        Map<Integer, Double> power = new java.util.HashMap<>();
        for (int f : armies.keySet()) power.merge(team(f), army(st, f) + defence(f), Double::sum);
        for (int f : mine) power.merge(team(f), army(st, f) + defence(f), Double::sum);
        int top = -1, low = -1;
        for (var e : power.entrySet()) { if (top < 0 || e.getValue() > power.get(top)) top = e.getKey(); if (low < 0 || e.getValue() < power.get(low)) low = e.getKey(); }
        if (top == low || power.get(top) < 1.8 * power.get(low) || rnd.nextInt(3) == 0) return;
        Army weak = null;
        for (Army a : armies.values()) if (team(a.f) == low && (weak == null || strength(a) < strength(weak))) weak = a;
        if (weak == null) return;
        int side = top;
        team(weak.f, side);
        friendsChanged();
        Hud.cue(Match.server(), DowWorld.armyLabel(weak.f, weak.look) + (mine.stream().anyMatch(f -> team(f) == side) ? " has come over to your side" : " has changed sides"), "They would rather live with the winners.", "gold");
    }

    /** Nobody marches on a friend. */
    private static void friendsChanged() {
        DowState st = DowWorld.state(Match.server());
        for (Army a : armies.values()) { if (a.focus >= 0 && friends(st, a.f, a.focus)) a.focus = -1; for (Mission m : a.missions) if (m.enemy >= 0 && friends(st, a.f, m.enemy)) home(a, m); }
    }

    /** When one army grows far stronger than the rest, the others make common cause until it is cut down to size. */
    private static void league(DowState st) {
        int how = (int) Match.settings().get(WorldOption.UNITED);
        if (how >= 3) sides(st, how == 4);
        if (how != 2) { league.clear(); leagueAgainst = -1; return; }
        Map<Integer, Double> power = new LinkedHashMap<>();
        Set<Integer> who = new HashSet<>(armies.keySet());
        who.addAll(players(st));
        for (int f : who) {
            double p = army(st, f) + defence(f) + 200;
            for (DowState.Point q : st.points) if (q.owner == f) p += 150;
            power.put(f, p);
        }
        if (power.size() < 3) { league.clear(); leagueAgainst = -1; return; }
        int top = -1;
        double sum = 0;
        for (var e : power.entrySet()) { sum += e.getValue(); if (top < 0 || e.getValue() > power.get(top)) top = e.getKey(); }
        double rest = (sum - power.get(top)) / (power.size() - 1);
        boolean keep = leagueAgainst >= 0 && power.containsKey(leagueAgainst) && power.get(leagueAgainst) > 1.15 * (sum - power.get(leagueAgainst)) / (power.size() - 1);
        if (keep) return;
        if (leagueAgainst >= 0) {
            league.clear();
            leagueAgainst = -1;
            Hud.cue(Match.server(), "The alliance has broken up", "Every army fights for itself again.", "gold");
        }
        // no use allying against somebody nobody can reach
        if (power.get(top) < 1.6 * rest || clock < 600 || heart(st, top) == null) return;
        leagueAgainst = top;
        league.addAll(power.keySet());
        league.remove(top);
        Set<Integer> mine = players(st);
        String t = Sheets.FACTIONS.get(top).id();
        DowData.Faction f = DowData.faction(top);
        if (f != null) t = f.name();
        Hud.cue(Match.server(), mine.contains(top) ? "The other armies have allied against you" : "Alliance against " + t, mine.contains(top) ? "You are the strongest army now." : "The other armies offer you a truce until " + t + " is weaker. Attacking them ends it.", "warning");
    }

    // ---- for the tests

    private static Mission trial;
    private static Architect.Mines trialMines;
    public static BlockPos trialFort;
    public static int trialPoint = -1;
    public static Set<BlockPos> plates() { return trialMines == null ? Set.of() : trialMines.left; }
    public static BlockPos spot() { return trial == null ? null : trial.goal; }

    public static BlockPos camp(int enemy) { for (Army a : armies.values()) for (Tricks.Camp c : a.camps) if (c.enemy == enemy) return c.pos; return null; }

    /** Starts a trick now, or tells how the last one goes. */
    public static String trial(ServerWorld w, DowState st, int enemy, String trick) {
        if (trick == null) {
            for (Army a : armies.values()) if (trial != null && a.missions.contains(trial)) return race(a) + " " + trial.kind + " at " + (int) trial.x + " " + (int) trial.z + " goal " + trial.goal.toShortString() + " via " + (trial.via == null ? "-" : trial.via.toShortString()) + " here " + trial.here + " hold " + trial.hold + " real " + trial.real + " back " + trial.back + " lurk " + trial.lurk + " depth " + (int) trial.depth + " men " + with(a, trial).stream().mapToInt(t -> t.alive).sum() + " bodies " + trial.bodies.size() + " did " + (int) trial.did + " camps " + a.camps.size();
            return "none";
        }
        for (Army x : armies.values()) { x.missions.stream().filter(m -> !m.real).toList().forEach(m -> done(x, m)); for (Team t : x.teams) t.alive = t.size; if (x.tier < 2) x.tier = 2; }
        Army a = armies.values().stream().filter(x -> x.teams.stream().filter(t -> t.mission < 0 && !t.vehicle).count() >= 4).min(java.util.Comparator.comparingDouble(x -> flat(home(st, x, heart(st, enemy)), heart(st, enemy)))).orElse(null);
        if (a == null) return "nobody can";
        a.missions.stream().filter(m -> !m.real).toList().forEach(m -> done(a, m));
        a.req = a.pow = 5000;
        a.camps.clear();
        a.missions.stream().filter(m -> m.kind == Kind.CAMP || m.kind == Kind.AMBUSH).toList().forEach(m -> { vanish(w, m); done(a, m); });
        a.tier = Math.max(2, a.tier);
        a.plan = new Oracle.Plan();
        a.plan.until = clock + 600;
        a.plan.trick = trick;
        if (trick.equals("strike")) {
            int k = 0;
            for (int i = 0; i < Sheets.ROLES.size() && k < 3; i++) { var r = Sheets.ROLES.get(i); if (!r.faction().equals(race(a))) continue; for (var b : Sheets.PARTS) if (b.faction().equals(race(a)) && gg.dowcraft.apoc.kit.Strike.can(gg.dowcraft.apoc.kit.Strike.gate(b.ebps()), r.ebps())) { a.built.merge(b.id(), 1, Integer::sum); Team t = new Team(); t.row = i; t.size = t.alive = 5; t.value = 500; t.name = r.id(); a.teams.add(t); k++; break; } }
        }
        int n = a.missions.size();
        if (trick.equals("mines") || trick.equals("fort")) {
            if (trick.equals("mines")) { Architect.Mines m = new Architect.Mines(); m.at = Tricks.around(home(st, a, heart(st, enemy)), heart(st, enemy), 20, 65); a.mines.add(m); trialMines = m; return "mines at " + m.at.toShortString(); }
            int best = -1;
            for (int i = 0; i < st.points.size(); i++) if (st.points.get(i).owner != enemy && !WorldMaker.planned(st.points.get(i).pos) && (best < 0 || flat(st.points.get(i).pos, heart(st, enemy)) > flat(st.points.get(best).pos, heart(st, enemy)))) best = i;
            if (best < 0) return "no point";
            st.points.get(best).owner = a.f; st.points.get(best).ownerArmy = a.look;
            a.forts.add(best);
            trialFort = st.points.get(best).pos; trialPoint = best;
            return race(a) + " fort at " + trialFort.toShortString();
        }
        if (trick.equals("ambush")) Tricks.ambush(w, st, a, enemy); else if (trick.equals("camp")) Tricks.camp(w, st, a, enemy); else Tricks.attack(w, st, a, enemy, -1, heart(st, enemy), 4);
        trial = a.missions.size() > n ? a.missions.get(a.missions.size() - 1) : null;
        if (trial == null) return "refused";
        if (trial.trick.equals("strike")) return race(a) + " drops " + with(a, trial).size() + " squads at " + trial.via.toShortString() + ", gate " + trial.gate.name();
        // no need to watch them walk the first mile
        BlockPos to = trial.via != null ? trial.via : trial.goal, from = BlockPos.ofFloored(trial.x, 64, trial.z);
        double d = flat(from, to), k = Math.max(0, 1 - 60 / Math.max(1, d));
        for (Mission m : a.missions.subList(n, a.missions.size())) { BlockPos q = m.via != null ? m.via : m.goal; m.x += (q.getX() - m.x) * k; m.z += (q.getZ() - m.z) * k; }
        return race(a) + " sends " + with(a, trial).size() + " squads, trick " + trial.trick;
    }

    // ---- telling and saving

    public static void mines(ServerWorld w) { Architect.mines(w); }
    public static void died(net.minecraft.entity.LivingEntity e, Entity by) { Tricks.died(e, by); }
    public static int guns(int f, int point) { return Architect.guns(f, point); }
    public static void ring(ServerWorld w, int f, int point, BlockPos at) { Architect.ring(w, f, point, at); }

    public static List<String> report(DowState st) {
        List<String> l = new ArrayList<>();
        l.add(Apex.ready() ? "Apex AI: phases, odds and build orders come from your UA files." : "Apex AI: UA's file could not be read, using built-in numbers.");
        for (Army a : armies.values()) {
            long pts = st.points.stream().filter(p -> p.owner == a.f).count();
            l.add(DowWorld.armyLabel(a.f, a.look) + ": tier " + (a.tier - 1) + ", " + a.tech.size() + " researches, " + a.teams.size() + " squads (strength " + Math.round(strength(a)) + "), " + pts + " points, " + a.phase.name().toLowerCase()
                + (a.focus >= 0 && DowData.faction(a.focus) != null ? ", watching " + DowData.faction(a.focus).name() : "") + ", " + a.missions.size() + " on the move" + (league.contains(a.f) ? ", allied" : "")
                + " [" + Math.round(a.req) + " req, " + Math.round(a.pow) + " power, building " + (a.raising.isEmpty() ? "-" : a.raising) + ", training " + (a.training.isEmpty() ? "-" : a.training) + "]");
        }
        return l;
    }

    public static JsonObject write() {
        JsonObject o = new JsonObject();
        o.addProperty("clock", clock);
        o.addProperty("next", next);
        o.addProperty("against", leagueAgainst);
        o.add("truces", Talks.save());
        o.add("habits", Habits.save());
        JsonObject tm = new JsonObject();
        teams.forEach((k, v) -> tm.addProperty("" + k, v));
        o.add("teams", tm);
        JsonArray g = new JsonArray();
        league.forEach(g::add);
        o.add("league", g);
        JsonArray all = new JsonArray();
        for (Army a : armies.values()) {
            JsonObject j = new JsonObject();
            j.addProperty("f", a.f);
            j.addProperty("look", a.look);
            j.addProperty("tier", a.tier);
            j.addProperty("seed", a.seed);
            j.addProperty("cycle", a.cycle);
            j.addProperty("start", a.start);
            j.addProperty("req", a.req);
            j.addProperty("pow", a.pow);
            JsonObject b = new JsonObject();
            a.built.forEach(b::addProperty);
            j.add("built", b);
            JsonArray tech = new JsonArray();
            a.tech.forEach(tech::add);
            j.add("tech", tech);
            j.addProperty("pool", a.pool);
            JsonArray up = new JsonArray();
            a.risen.forEach(up::add);
            j.add("risen", up);
            j.addProperty("settled", a.settled);
            JsonArray ge = new JsonArray();
            for (double v : a.genes.g) ge.add(v);
            ge.add(a.genes.fit); ge.add(a.genes.n);
            j.add("genes", ge);
            JsonArray fo = new JsonArray(), ri = new JsonArray(), ca = new JsonArray(), mi = new JsonArray();
            a.forts.forEach(fo::add);
            a.ringed.forEach(ri::add);
            for (Tricks.Camp c : a.camps) { JsonObject q = new JsonObject(); q.addProperty("pos", c.pos.asLong()); q.addProperty("stands", c.stands); q.addProperty("enemy", c.enemy); q.addProperty("age", c.age); ca.add(q); }
            for (Architect.Mines x : a.mines) { JsonObject q = new JsonObject(); q.addProperty("at", x.at.asLong()); q.addProperty("laid", x.laid); JsonArray l = new JsonArray(); x.left.forEach(p -> l.add(p.asLong())); q.add("left", l); mi.add(q); }
            j.add("forts", fo); j.add("ringed", ri); j.add("camps", ca); j.add("mines", mi);
            JsonArray t = new JsonArray();
            for (Team x : a.teams) { JsonArray q = new JsonArray(); q.add(x.name); q.add(x.alive); q.add(x.mission); q.add(x.rite); t.add(q); }
            j.add("teams", t);
            JsonArray ms = new JsonArray();
            for (Mission m : a.missions) {
                JsonObject q = new JsonObject();
                q.addProperty("id", m.id);
                q.addProperty("kind", m.kind.name());
                q.addProperty("enemy", m.enemy);
                q.addProperty("point", m.point);
                q.addProperty("x", m.x);
                q.addProperty("z", m.z);
                q.addProperty("goal", m.goal.asLong());
                q.addProperty("back", m.back);
                q.addProperty("told", m.told);
                if (m.builder != null) q.addProperty("builder", m.builder.toString());
                q.addProperty("trick", m.trick);
                if (m.via != null) q.addProperty("via", m.via.asLong());
                q.addProperty("hold", m.hold);
                q.addProperty("twin", m.twin);
                q.addProperty("dark", m.dark);
                q.addProperty("here", m.here);
                q.addProperty("lurk", m.lurk);
                q.addProperty("met", m.met);
                q.addProperty("sent", m.sent);
                q.addProperty("did", m.did);
                JsonArray u = new JsonArray();
                m.bodies.forEach(i -> u.add(i.toString()));
                q.add("bodies", u);
                ms.add(q);
            }
            j.add("missions", ms);
            all.add(j);
        }
        o.add("armies", all);
        return o;
    }

    public static void read(JsonObject o) {
        clear();
        if (o == null || !o.has("armies")) return;
        clock = o.get("clock").getAsInt();
        next = o.get("next").getAsInt();
        leagueAgainst = o.get("against").getAsInt();
        if (o.has("truces")) Talks.load(o.getAsJsonArray("truces"));
        if (o.has("habits")) Habits.load(o.getAsJsonObject("habits"));
        teams.clear();
        if (o.has("teams")) o.getAsJsonObject("teams").entrySet().forEach(e -> teams.put(Integer.parseInt(e.getKey()), e.getValue().getAsInt()));
        o.getAsJsonArray("league").forEach(e -> league.add(e.getAsInt()));
        for (JsonElement e : o.getAsJsonArray("armies")) {
            JsonObject j = e.getAsJsonObject();
            Army a = new Army();
            a.f = j.get("f").getAsInt();
            a.look = j.get("look").getAsInt();
            a.tier = j.get("tier").getAsInt();
            a.seed = j.get("seed").getAsInt();
            a.cycle = j.get("cycle").getAsInt();
            a.start = j.get("start").getAsInt();
            a.d = Apex.cycle(a.seed, Math.max(0, a.cycle));
            a.req = j.get("req").getAsDouble();
            a.pow = j.get("pow").getAsDouble();
            j.getAsJsonObject("built").entrySet().forEach(b -> a.built.put(b.getKey(), b.getValue().getAsInt()));
            if (j.has("genes")) {
                JsonArray ge = j.getAsJsonArray("genes");
                for (int i = 0; i < a.genes.g.length; i++) a.genes.g[i] = ge.get(i).getAsDouble();
                a.genes.fit = ge.get(a.genes.g.length).getAsDouble();
                a.genes.n = ge.get(a.genes.g.length + 1).getAsInt();
                j.getAsJsonArray("forts").forEach(x -> a.forts.add(x.getAsInt()));
                j.getAsJsonArray("ringed").forEach(x -> a.ringed.add(x.getAsInt()));
                for (JsonElement x : j.getAsJsonArray("camps")) { JsonObject q = x.getAsJsonObject(); Tricks.Camp c = new Tricks.Camp(); c.pos = BlockPos.fromLong(q.get("pos").getAsLong()); c.stands = q.get("stands").getAsBoolean(); c.enemy = q.get("enemy").getAsInt(); c.age = q.get("age").getAsInt(); a.camps.add(c); }
                for (JsonElement x : j.getAsJsonArray("mines")) { JsonObject q = x.getAsJsonObject(); Architect.Mines m = new Architect.Mines(); m.at = BlockPos.fromLong(q.get("at").getAsLong()); m.laid = q.get("laid").getAsBoolean(); q.getAsJsonArray("left").forEach(p -> m.left.add(BlockPos.fromLong(p.getAsLong()))); a.mines.add(m); }
            }
            if (j.has("settled")) a.settled = j.get("settled").getAsInt();
            if (j.has("pool")) a.pool = j.get("pool").getAsDouble();
            if (j.has("risen")) j.getAsJsonArray("risen").forEach(x -> a.risen.add(x.getAsString()));
            if (j.has("tech")) j.getAsJsonArray("tech").forEach(x -> a.tech.add(x.getAsString()));
            for (JsonElement x : j.getAsJsonArray("teams")) {
                JsonArray q = x.getAsJsonArray();
                Blueprints.Unit u = Blueprints.unit(q.get(0).getAsString(), a.f);
                if (u == null) continue;
                Team t = team(q.get(0).getAsString(), u);
                t.alive = Math.min(t.size, q.get(1).getAsInt());
                t.mission = q.get(2).getAsInt();
                if (q.size() > 3 && !q.get(3).getAsString().isEmpty()) { t.rite = q.get(3).getAsString(); t.size = 1; t.alive = Math.min(1, t.alive); }
                a.teams.add(t);
            }
            for (JsonElement x : j.getAsJsonArray("missions")) {
                JsonObject q = x.getAsJsonObject();
                Mission m = new Mission();
                m.id = q.get("id").getAsInt();
                m.kind = Kind.valueOf(q.get("kind").getAsString());
                m.enemy = q.get("enemy").getAsInt();
                m.point = q.get("point").getAsInt();
                m.x = q.get("x").getAsDouble();
                m.z = q.get("z").getAsDouble();
                m.goal = BlockPos.fromLong(q.get("goal").getAsLong());
                m.back = q.get("back").getAsBoolean();
                m.told = q.get("told").getAsBoolean();
                if (q.has("trick")) {
                    m.trick = q.get("trick").getAsString();
                    if (q.has("via")) m.via = BlockPos.fromLong(q.get("via").getAsLong());
                    m.hold = q.get("hold").getAsInt(); m.twin = q.get("twin").getAsInt(); m.dark = q.get("dark").getAsBoolean(); m.here = q.get("here").getAsBoolean();
                    m.lurk = q.get("lurk").getAsBoolean(); m.met = q.get("met").getAsBoolean(); m.sent = q.get("sent").getAsDouble(); m.did = q.get("did").getAsDouble();
                }
                if (q.has("builder")) m.builder = UUID.fromString(q.get("builder").getAsString());
                q.getAsJsonArray("bodies").forEach(u -> m.bodies.add(UUID.fromString(u.getAsString())));
                m.real = !m.bodies.isEmpty();
                a.missions.add(m);
            }
            armies.put(a.f, a);
        }
    }
}
