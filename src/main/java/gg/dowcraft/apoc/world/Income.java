package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;

/**
 * Requisition and Power the way UA pays them: so much a second for every Headquarters, point and generator, straight into the bank.
 * Points and generators run dry in UA: after some minutes they slowly fall to about half.
 */
public final class Income {
    private static final String[] POINT = {"strategic_point_flag", "strategic_objective_struct", "relic_struct"};
    private static final Map<String, Double> age = new HashMap<>();
    private static final Map<UUID, double[]> rest = new HashMap<>();
    /** What an army earns a minute, for the panel. */
    public static final Map<UUID, int[]> rate = new HashMap<>();

    private Income() {}

    /** UA's thermo plasma generators stand on slag and nowhere else. */
    public static boolean onSlag(String ebp) {
        String b = Blueprints.base(ebp);
        return b.matches(".*(thermo_generator|thermo_plasma.*|thermoplasma_generator|advanced_warp_generator|bigger_generator)") && !b.matches(".*(heavy|even_bigger|sp_dxp3).*");
    }

    /** The mod's old income, for wars that are meant to take their time. */
    public static boolean slow(DowState st) { int k = (int) Match.settings().get(WorldOption.INCOME_KIND); return k == 2 || k == 0 && st.survival; }

    private static double left(double[] ua, double seconds) {
        if (ua[2] <= 0 || ua[3] <= 0 || !Match.settings().on(WorldOption.DECAY) || seconds < ua[2]) return 1;
        return 1 - (1 - ua[4]) * Math.min(1, (seconds - ua[2]) / ua[3]);
    }

    /** What one point pays a second: Requisition and Power. The slag deposit pays nothing by itself, it is there to build on. */
    private static double[] point(DowState.Point p, boolean count) {
        if (p.type < 0 || p.type >= POINT.length) return new double[2];
        double[] ua = UaUnits.earns("environment/gameplay/" + POINT[p.type]);
        if (ua == null) return new double[] {Sheets.POINTS.get(p.type).requisitionPerMin() / 3d, 0};
        String k = p.owner + "@" + p.pos.asLong();
        double t = count ? age.merge(k, 1d, Double::sum) : age.getOrDefault(k, 0d);
        double keep = left(ua, t);
        return new double[] {ua[0] * keep, ua[1] * keep};
    }

    /** Requisition a second from this point as it is now, before posts and research. */
    public static double now(DowState.Point p) { return point(p, false)[0]; }

    private static double[] points(DowState st, int f, boolean count) {
        double[] d = new double[2];
        for (DowState.Point p : st.points) if (p.owner == f) { double[] x = point(p, count); d[0] += x[0] * Outposts.pays(p); d[1] += x[1]; }
        for (DowState.Point p : Outer.points()) if (p.owner == f) { double[] x = point(p, count); d[0] += x[0] * Outposts.pays(p); d[1] += x[1] + Sheets.POINTS.get(p.type).power() / 3d; }
        double[] warp = Outer.favour(f);
        d[0] += warp[0] / 3; d[1] += warp[1] / 3;
        return d;
    }

    public static double[] building(String ebp) { double[] d = UaUnits.earns(ebp); return d == null ? new double[2] : d; }

    /** An army without a player: the same money, from the buildings it has on its books. A second's worth. */
    public static double[] army(DowState st, int f, Map<String, Integer> built, int bases) {
        double[] d = points(st, f, true);
        d[0] += 2 * bases;
        int slag = 0;
        for (DowState.Point p : st.points) if (p.owner == f && p.type == 3) slag++;
        for (var e : built.entrySet()) {
            double[] x = building(e.getKey());
            if (e.getKey().contains("_hq") || e.getKey().equals("monolith")) { d[1] += x[1]; continue; }
            int n = onSlag(e.getKey()) ? Math.min(slag, e.getValue()) : e.getValue();
            d[0] += x[0] * n; d[1] += x[1] * n;
        }
        if (Sheets.FACTIONS.get(f).id().equals("necrons")) { d[1] += d[0] * 0.75; d[0] = 0; }
        double k = slow(st) ? 0.25 : 1;
        d[0] *= k * Match.incomeMul(f, false);
        d[1] *= k * Match.incomeMul(f, true);
        return d;
    }

    /** Every second. */
    public static void tick(MinecraftServer s) {
        DowState st = DowWorld.state(s);
        Map<UUID, double[]> sum = new HashMap<>();
        long now = s.getOverworld().getTime();
        boolean dry = Match.settings().get(WorldOption.REDSTONE) == 2, rich = Match.settings().get(WorldOption.REDSTONE) == 1;
        // Necrons know no Requisition: whatever pays them in it is worth three quarters in Power
        for (DowState.Choice c : st.choices.values()) if (c.bankReq > 0 && gg.dowcraft.apoc.tech.Stock.race(c.faction).equals("necrons")) { c.bankPow += c.bankReq * 3 / 4; c.bankReq = 0; }
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.owner != null && r.built) {
            double[] ua = UaUnits.earns(r.ebp);
            if (ua == null) continue;
            double k = left(ua, ua[2] > 0 ? age.merge(r.id.toString(), 1d, Double::sum) : 0);
            if (ua[1] > 0 && (dry || rich)) { boolean fed = Provisions.fed(r.id, now); k *= dry && !fed ? 0 : rich && fed ? 2 : 1; }
            k *= gg.dowcraft.apoc.kit.Bless.work(r.id) * Biomass.pace(r.owner);
            double[] d = sum.computeIfAbsent(r.owner, x -> new double[2]);
            d[0] += ua[0] * k; d[1] += ua[1] * k;
        }
        Map<Integer, Map<String, Integer>> stand = new HashMap<>();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.owner != null && r.built) stand.computeIfAbsent(r.faction, x -> new HashMap<>()).merge(r.ebp, 1, Integer::sum);
        else if (r.live != null && r.owner != null && r.kind != Census.Kind.WORKER && r.kind != Census.Kind.BUILDING && UaUnits.raises(r.ebp)) stand.computeIfAbsent(r.faction, x -> new HashMap<>()).merge(r.ebp, 1, Integer::sum);
        for (var a : gg.dowcraft.apoc.ai.Commander.built().entrySet()) stand.putIfAbsent(a.getKey(), a.getValue());
        gg.dowcraft.apoc.tech.Tech.standing(stand);
        Map<Integer, double[]> land = new HashMap<>();
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            DowState.Choice c = st.choices.get(p.getUuid());
            if (c == null || c.bases.isEmpty() || gg.dowcraft.apoc.ai.Avatar.is(p)) continue;
            double[] d = sum.computeIfAbsent(p.getUuid(), x -> new double[2]), l = land.computeIfAbsent(c.faction, f -> points(st, f, true));
            double k = slow(st) ? 0.25 : 1, r = (d[0] + l[0]) * k * Match.incomeMul(c.faction, false), w = (d[1] + l[1]) * k * Match.incomeMul(c.faction, true);
            if (Sheets.FACTIONS.get(c.faction).id().equals("necrons")) { w += r * 0.75; r = 0; }
            rate.put(p.getUuid(), new int[] {(int) Math.round(r * 60), (int) Math.round(w * 60)});
            double[] o = rest.computeIfAbsent(p.getUuid(), x -> new double[2]);
            o[0] += r; o[1] += w;
            int a = (int) o[0], b = (int) o[1];
            if (a + b == 0) continue;
            o[0] -= a; o[1] -= b;
            c.bankReq += a; c.bankPow += b;
            st.markDirty();
        }
    }

    /** A thermo generator is put down here. Null when it may stand (the deposit is then this player's side's), else why not. */
    public static String claim(net.minecraft.server.network.ServerPlayerEntity p, BlockPos at) {
        DowState st = gg.dowcraft.world.DowWorld.state(p.getServer());
        int f = gg.dowcraft.world.DowWorld.playerFaction(p);
        DowState.Point d = null;
        for (DowState.Point q : st.points) if (q.type == 3 && Math.hypot(q.pos.getX() - at.getX(), q.pos.getZ() - at.getZ()) <= 10 && (d == null || q.pos.getSquaredDistance(at) < d.pos.getSquaredDistance(at))) d = q;
        if (d == null) return "This generator only stands on a slag deposit: within 10 blocks of one.";
        if (d.owner >= 0 && d.owner != f && !Teams.allied(d.owner, f)) return "This slag deposit is somebody else's. Destroy their generator first.";
        DowState.Point at0 = d;
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.live != null && r.live.isAlive() && onSlag(r.ebp) && Math.hypot(r.x - at0.pos.getX(), r.z - at0.pos.getZ()) <= 14) return "A generator already stands on this deposit.";
        d.owner = f;
        DowState.Choice c = st.choices.get(p.getUuid());
        if (c != null) d.ownerArmy = c.army;
        d.attacker = -1;
        st.markDirty();
        return null;
    }

    /** Once a minute: a deposit whose generator is gone belongs to nobody again. */
    public static void slagTick(DowState st) {
        for (DowState.Point d : st.points) {
            if (d.type != 3 || d.owner < 0 || st.choices.values().stream().noneMatch(c -> c.faction == d.owner)) continue;
            boolean stands = false;
            for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.faction == d.owner && onSlag(r.ebp) && Math.hypot(r.x - d.pos.getX(), r.z - d.pos.getZ()) <= 14) { stands = true; break; }
            if (!stands) { d.owner = d.ownerArmy = -1; st.markDirty(); }
        }
    }

    public static boolean slagNear(DowState st, int f, BlockPos at) {
        for (DowState.Point p : st.points) if (p.type == 3 && p.owner == f && p.pos.isWithinDistance(new BlockPos(at.getX(), p.pos.getY(), at.getZ()), 16)) return true;
        return false;
    }

    public static void clear() { age.clear(); rest.clear(); rate.clear(); }
    public static NbtCompound write() { NbtCompound n = new NbtCompound(); age.forEach((k, v) -> n.putInt(k, v.intValue())); return n; }
    public static void read(NbtCompound n) { age.clear(); for (String k : n.getKeys()) age.put(k, (double) n.getInt(k)); }
}
