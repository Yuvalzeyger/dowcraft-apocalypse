package gg.dowcraft.apoc.tech;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.MerchantEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * UA's special resources. Relics and the Orks' population are the same counter in the game: it grows by itself up to a limit, and what is
 * alive takes up part of that limit. Souls are for the Dark Eldar, faith for the Sisters. Amounts are UA's own, not divided.
 */
public final class Stock {
    public static final int POP = 0, SOULS = 1, FAITH = 2;
    /** What one of these costs, and what it gives while it stands. */
    private record Info(double[] cost, double cap, double grow, double faith, double faithTimes) {}
    private record Start(double pop, double cap, double grow, double souls, double soulCap) {}

    private static final Map<String, Info> known = new ConcurrentHashMap<>();
    private static final Map<String, Start> starts = new ConcurrentHashMap<>();
    private static Map<String, String> files;
    private static final Map<UUID, double[]> have = new HashMap<>();
    /** For the screens: what the player has and his limits, from the server. */
    public static volatile double[] mine = {0, 0, 0, 0, 0};
    public static volatile String myRace = "";

    private Stock() {}

    private static Map<Integer, Object> file(String path) { byte[] b = UaFiles.own(path); return b == null ? Map.of() : Rgd.parse(b).root; }

    private static Info info(String ebp) {
        return known.computeIfAbsent(ebp, k -> {
            if (files == null) {
                Map<String, String> m = new HashMap<>();
                for (Sheets.PartRow r : Sheets.PARTS) m.put(Blueprints.base(r.ebps()), r.ebps());
                for (Sheets.VehicleRow r : Sheets.VEHICLES) m.put(Blueprints.base(r.ebps()), r.ebps());
                for (Sheets.RoleRow r : Sheets.ROLES) m.put(Blueprints.base(r.ebps()), r.ebps());
                files = m;
            }
            String f = files.get(k);
            double[] s = f == null ? new double[7] : UaUnits.special(file(f));
            return new Info(new double[] {s[0], s[1], s[2]}, s[3], s[4], s[5], s[6] == 0 ? 1 : s[6]);
        });
    }

    private static Start start(String race) {
        return starts.computeIfAbsent(race, k -> {
            double[] s = UaUnits.raceStart(k);
            return new Start(s[0], s[1], s[2], s[3], s[4]);
        });
    }

    public static String race(int faction) { return faction < 0 || faction >= Sheets.FACTIONS.size() ? "" : Sheets.FACTIONS.get(faction).id(); }
    public static boolean orks(String race) { return race.equals("orks"); }
    public static String name(String race, int kind) { return kind == SOULS ? "souls" : kind == FAITH ? "faith" : orks(race) ? "Orks" : race.equals("daemons") ? "daemonic relics" : "relics"; }

    /** Cost of n of these in the three special resources. */
    public static double[] cost(String ebps, int n, int faction) {
        if (!Tech.on()) return new double[3];
        String ebp = Blueprints.base(ebps);
        double[] c = info(ebp).cost.clone();
        for (int i = 0; i < 3; i++) c[i] = Math.max(0, c[i] + (i == POP && c[0] > 0 ? Mods.get(faction, "cost_population_modifier", 0, ebp) : 0)) * n;
        return c;
    }

    // ---- players

    private static double[] of(ServerPlayerEntity p) {
        int f = DowWorld.playerFaction(p);
        return have.computeIfAbsent(p.getUuid(), k -> { Start s = start(race(f)); return new double[] {orks(race(f)) ? s.pop : 0, s.souls, 0}; });
    }

    /** Null if there is enough, else what is missing. */
    public static String refuse(ServerPlayerEntity p, String ebps, int n) {
        if (p.isCreative()) return null;
        int f = DowWorld.playerFaction(p);
        double[] c = cost(ebps, n, f), h = of(p);
        for (int i = 0; i < 3; i++) if (c[i] > 0 && h[i] < c[i]) return i == POP && orks(race(f)) ? "You need room for " + (int) c[i] + " more Orks. Build Waaagh! Banners, or wait." : "Costs " + (int) c[i] + " " + name(race(f), i) + ", you have " + (int) h[i] + ".";
        return null;
    }

    public static void take(ServerPlayerEntity p, double[] c) {
        if (p.isCreative()) return;
        double[] h = of(p);
        for (int i = 0; i < 3; i++) h[i] = Math.max(0, h[i] - c[i]);
        tell(p);
    }

    /** Something was cancelled: what it took comes back. */
    public static void back(ServerPlayerEntity p, double[] c) {
        double[] h = of(p);
        for (int i = 0; i < 3 && i < c.length; i++) h[i] += c[i];
        tell(p);
    }

    public static String refuse(ServerPlayerEntity p, double[] c) {
        double[] h = of(p);
        for (int i = 0; i < 3; i++) if (!p.isCreative() && c[i] > 0 && h[i] < c[i]) return "Costs " + (int) c[i] + " " + name(race(DowWorld.playerFaction(p)), i) + ", you have " + (int) h[i] + ".";
        return null;
    }

    /** All Orks this player has, alive or ready to come: what UA's Ork requirements look at. */
    public static int orkCount(ServerPlayerEntity p) { double[] l = limits(p); return (int) Math.round(of(p)[POP] + l[1]); }

    /** cap, taken, grow, faith a second. */
    private static double[] limits(ServerPlayerEntity p) {
        int f = DowWorld.playerFaction(p);
        Start s = start(race(f));
        double cap = s.cap, grow = s.grow * shrines(f), used = 0, faith = 0, times = 1;
        for (Census.Rec r : Census.all()) {
            if (!p.getUuid().equals(r.owner) || !r.built) continue;
            Info i = info(r.ebp);
            cap += i.cap;
            grow += i.grow;
            faith += i.faith;
            times *= i.faithTimes;
            if (r.kind != Census.Kind.BUILDING) used += cost(r.ebp, 1, f)[POP];
        }
        cap = roomy(f, Mods.get(f, "population_cap_player_modifier", cap), DowWorld.state(p.getServer()).choices.get(p.getUuid()).tier);
        grow = Mods.get(f, "population_growth_rate_player_modifier", grow);
        // every Headquarters is a place of worship; the rest comes from holy icons, saints and research
        if (race(f).equals("sisters")) faith = Mods.get(f, "income_faith_player_modifier", faith + 0.25) * times;
        return new double[] {cap, used, grow, faith};
    }

    /** Relics come from relics: nothing grows until you hold one, and each one counts. Orks breed by themselves. */
    private static int shrines(int f) {
        if (orks(race(f))) return 1;
        int n = 0;
        for (DowState.Point q : DowWorld.state(Match.server()).points) if (q.type == 2 && q.owner == f) n++;
        return n;
    }

    private static final Map<String, Double> dearest = new ConcurrentHashMap<>();

    /** More relics than UA lets you keep, as the rules say, and late in the game always enough for the race's biggest unit. */
    private static double roomy(int f, double cap, int tier) {
        String race = race(f);
        if (orks(race)) return cap;
        cap *= Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.RELIC_CAP);
        if (tier < 5) return cap;
        return Math.max(cap, dearest.computeIfAbsent(race, k -> {
            double d = 0;
            for (Sheets.VehicleRow v : Sheets.VEHICLES) if (v.faction().equals(k)) { double c = info(Blueprints.base(v.ebps())).cost[POP]; if (c < 5000 || k.equals("daemons")) d = Math.max(d, c); }
            for (Sheets.RoleRow v : Sheets.ROLES) if (v.faction().equals(k)) { double c = info(Blueprints.base(v.ebps())).cost[POP]; if (c < 5000 || k.equals("daemons")) d = Math.max(d, c); }
            return d;
        }));
    }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        if (!Tech.on()) return;
        double speed = Match.settings().eff(WorldOption.SPECIAL);
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            int f = DowWorld.playerFaction(p);
            if (f < 0) continue;
            double[] h = of(p), l = limits(p);
            h[POP] = Math.min(Math.max(0, l[0] - l[1]), h[POP] + l[2] * speed);
            h[FAITH] = Math.min(9999, h[FAITH] + l[3] * speed);
            tell(p);
        }
    }

    public static double souls(ServerPlayerEntity p) { return of(p)[SOULS]; }
    public static double faith(ServerPlayerEntity p) { return of(p)[FAITH]; }
    public static void pray(ServerPlayerEntity p, double faith) { double[] h = of(p); h[FAITH] = Math.max(0, h[FAITH] - faith); tell(p); }
    public static void spend(ServerPlayerEntity p, double souls) { double[] h = of(p); h[SOULS] = Math.max(0, h[SOULS] - souls); tell(p); }

    /** A present in what the race treasures: souls, faith, or else relics (never more than there is room for). */
    public static void gift(ServerPlayerEntity p, int n) {
        int f = DowWorld.playerFaction(p);
        if (!Tech.on() || f < 0) return;
        String r = race(f);
        double[] h = of(p), l = limits(p);
        if (r.equals("dark_eldar")) h[SOULS] += n;
        else if (r.equals("sisters")) h[FAITH] += n;
        else h[POP] = Math.min(Math.max(h[POP], l[0] - l[1]), h[POP] + (orks(r) ? n / 20.0 : n));
        tell(p);
    }

    public static void tell(ServerPlayerEntity p) {
        double[] h = of(p), l = limits(p);
        NbtCompound n = new NbtCompound();
        n.putString("t", "stock");
        n.putString("race", race(DowWorld.playerFaction(p)));
        n.putDouble("pop", h[POP]);
        n.putDouble("souls", h[SOULS]);
        n.putDouble("faith", h[FAITH]);
        n.putDouble("cap", l[0]);
        n.putDouble("used", l[1]);
        n.putIntArray("missions", gg.dowcraft.apoc.world.Quests.offers(p).stream().mapToInt(i -> i).toArray());
        gg.dowcraft.apoc.plan.PlanNet.send(p, n);
    }

    public static void hear(NbtCompound n) {
        mine = new double[] {n.getDouble("pop"), n.getDouble("souls"), n.getDouble("faith"), n.getDouble("cap"), n.getDouble("used")};
        myRace = n.getString("race");
        java.util.Set<Integer> q = new java.util.HashSet<>();
        for (int i : n.getIntArray("missions")) q.add(i);
        gg.dowcraft.apoc.world.Quests.mine = q;
    }

    /** The lines for the corner of the screen. */
    public static List<String> lines() {
        List<String> l = new ArrayList<>();
        if (myRace.isEmpty() || !Tech.on()) return l;
        double[] m = mine;
        l.add(orks(myRace) ? "=Orks " + (int) (m[0] + m[4]) + "/" + (int) m[3] + ", " + (int) m[0] + " can come" : "=Relics " + (int) m[0] + "/" + (int) Math.max(0, m[3] - m[4]));
        if (myRace.equals("dark_eldar")) l.add("=Souls " + (int) m[1]);
        if (myRace.equals("sisters")) l.add("=Faith " + (int) m[2]);
        return l;
    }

    private static int[] steps;

    /** Orks: how many there are, then every number UA's Ork technology asks for, smallest first. Null for the rest. */
    public static int[] waaagh() {
        if (!orks(myRace) || !Tech.on()) return null;
        if (steps == null) {
            java.util.TreeSet<Integer> l = new java.util.TreeSet<>();
            java.util.function.Consumer<List<String>> see = n -> { for (String s : n) if (s.startsWith("pop:")) l.add(Integer.parseInt(s.substring(4))); };
            for (Tech.Item i : Tech.of("orks")) if (!Extra.is(i.id())) see.accept(i.needs());
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals("orks")) see.accept(r.needs());
            for (Sheets.VehicleRow r : Sheets.VEHICLES) if (r.faction().equals("orks")) see.accept(r.needs());
            for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals("orks")) see.accept(r.needs());
            steps = l.stream().mapToInt(i -> i).toArray();
        }
        int[] o = new int[steps.length + 1];
        o[0] = (int) (mine[0] + mine[4]);
        System.arraycopy(steps, 0, o, 1, steps.length);
        return steps.length == 0 ? null : o;
    }

    /** Someone died. Dark Eldar close by take the soul. */
    public static void died(LivingEntity e) {
        if (!Tech.on() || e.getWorld().isClient) return;
        MinecraftServer s = e.getServer();
        // UA's 8 for a person, a scrap for an animal or monster, nothing for the soulless
        double worth = e instanceof WarriorEntity w && Sheets.FACTIONS.get(Math.max(0, w.faction())).id().equals("necrons") ? 0 : e instanceof WarriorEntity || e instanceof WorkerEntity || e instanceof MerchantEntity ? 8 : e instanceof MobEntity && !(e instanceof gg.dowcraft.entity.VehicleEntity) && !(e instanceof gg.dowcraft.entity.StructureEntity) && !(e instanceof net.minecraft.entity.passive.AnimalEntity) ? 2 : 0;
        if (worth <= 0 || s == null) return;
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            int f = DowWorld.playerFaction(p);
            if (!race(f).equals("dark_eldar")) continue;
            boolean near = p.getWorld() == e.getWorld() && p.squaredDistanceTo(e) < 48 * 48;
            if (!near) for (Census.Rec r : Census.all()) if (p.getUuid().equals(r.owner) && r.live != null && r.live != e && r.live.getWorld() == e.getWorld() && r.live.squaredDistanceTo(e) < 32 * 32) { near = true; break; }
            if (!near) continue;
            double[] h = of(p);
            h[SOULS] = Math.min(Math.max(1000, start("dark_eldar").soulCap), h[SOULS] + worth * Mods.mul(f, "cannibalize_souls_modifier"));
        }
    }

    // ---- computer armies: only the population counter, by the same numbers

    public static double[] armyStart(int faction) { Start s = start(race(faction)); return new double[] {orks(race(faction)) ? s.pop : 0, s.cap, s.grow * shrines(faction)}; }

    /** cap and growth with these buildings. */
    public static double[] army(int faction, Map<String, Integer> built) {
        Start s = start(race(faction));
        double cap = s.cap, grow = s.grow * shrines(faction);
        for (var e : built.entrySet()) { Info i = info(e.getKey()); cap += i.cap * e.getValue(); grow += i.grow * e.getValue(); }
        return new double[] {roomy(faction, Mods.get(faction, "population_cap_player_modifier", cap), gg.dowcraft.apoc.ai.Commander.tier(faction)), Mods.get(faction, "population_growth_rate_player_modifier", grow)};
    }

    public static int orkTier(double count) { return count >= 140 ? 5 : count >= 90 ? 4 : count >= 60 ? 3 : count >= 30 ? 2 : 1; }

    public static void clear() { have.clear(); }

    public static NbtCompound write() {
        NbtCompound n = new NbtCompound();
        have.forEach((u, h) -> { NbtCompound o = new NbtCompound(); o.putDouble("p", h[0]); o.putDouble("s", h[1]); o.putDouble("f", h[2]); n.put(u.toString(), o); });
        return n;
    }

    public static void read(NbtCompound n) {
        have.clear();
        for (String k : n.getKeys()) { NbtCompound o = n.getCompound(k); have.put(UUID.fromString(k), new double[] {o.getDouble("p"), o.getDouble("s"), o.getDouble("f")}); }
    }
}
