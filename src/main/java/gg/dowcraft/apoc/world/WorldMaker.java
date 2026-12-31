package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.files.Twins;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

/**
 * Lays out a Dawn of War world with any distance between the armies. Bases and points far away are only planned at first;
 * they get built when a player comes near, so even 50,000 blocks costs nothing at the start.
 */
public final class WorldMaker {
    /** y of a planned base or point that isn't built yet. */
    static final int PLANNED = -9999;

    private WorldMaker() {}

    /** Two armies of one race don't wear the same colours. */
    private static int look(DowState st, int side, int all, Random rnd) {
        int k = rnd.nextInt(all);
        for (int t = 0; t < 12; t++, k = rnd.nextInt(all)) { int q = k; if (st.bases.stream().noneMatch(o -> Twins.first(o.faction) == Twins.first(side) && o.army == q) && st.choices.values().stream().noneMatch(c -> Twins.first(c.faction) == Twins.first(side) && c.army == q)) break; }
        return k;
    }

    public static void setup(ServerPlayerEntity player, DowState st, int enemies, int picked, MatchSettings set) {
        ServerWorld w = player.getServer().getOverworld();
        Random rnd = new Random(w.getSeed() ^ 262144L);
        int mine = DowWorld.playerFaction(player);
        double distance = set.get(WorldOption.DISTANCE);
        boolean wild = set.on(WorldOption.RANDOM_DISTANCE);
        List<Double> drawn = new ArrayList<>();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < Twins.races(); i++) if (i != mine && (picked == 0 || (picked & 1 << i) != 0)) order.add(i);
        if (order.isEmpty()) for (int i = 0; i < Twins.races(); i++) if (i != mine) order.add(i);
        Collections.shuffle(order, rnd);
        int n = Math.max(1, Math.min(Math.max(1, order.size()), picked != 0 ? order.size() : enemies));
        order = new ArrayList<>(order.subList(0, Math.min(n, order.size())));
        // the second armies: first of the races already here, then of your own, then of the rest
        List<Integer> more = new ArrayList<>(order);
        more.add(mine);
        for (int i = 0; i < Twins.races(); i++) if (!more.contains(i)) more.add(i);
        for (int i = 0; i < Math.min(more.size(), (int) set.get(WorldOption.EXTRA_ARMIES)); i++) order.add(more.get(i) + Twins.races());
        Collections.shuffle(order, rnd);
        n = order.size();
        for (int i = 0; i < Math.min(n, (int) set.get(WorldOption.FRIENDS)); i++) { gg.dowcraft.apoc.ai.Commander.team(mine, 1); gg.dowcraft.apoc.ai.Commander.team(order.get(i), 1); }
        // allies stand on either side of you, not all in a row
        Collections.shuffle(order, rnd);
        BlockPos home = player.getBlockPos();
        double turn = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < n; i++) {
            DowState.Base b = new DowState.Base();
            b.faction = order.get(i);
            DowData.Faction f = DowData.faction(b.faction);
            b.army = f == null || f.armies().isEmpty() ? 0 : look(st, b.faction, f.armies().size(), rnd);
            double a = turn + i * Math.PI * 2 / n + (rnd.nextDouble() - 0.5) * 1.8 / n;
            // 300 gives the mod's own 220 to 400
            double d = distance * (220 + rnd.nextInt(180)) / 310.0;
            // evenly spread over "times further", so 30 blocks is as likely as 30,000
            // past ten armies the ring gets crowded, so every other one stands further out
            if (n > 10) d *= i % 2 == 0 ? 1 : 1.7;
            if (wild) d = NEAR * Math.exp(rnd.nextDouble() * Math.log(50000.0 / NEAR));
            BlockPos p = land(w, home, a, Math.max(1, d), rnd);
            // two armies on one spot wipe each other out in the first minute, and a base on top of yours is no game
            double room = wild ? NEAR * 0.8 : Math.min(160, distance * 0.45);
            for (int t = 0; t < 40 && crowded(st, home, p, room); t++) {
                if (wild) d = NEAR * Math.exp(rnd.nextDouble() * Math.log(50000.0 / NEAR)); else d *= 1.04;
                p = land(w, home, a = rnd.nextDouble() * Math.PI * 2, d, rnd);
            }
            drawn.add(d);
            b.growTimer = 20 * (150 + rnd.nextInt(120));
            if (set.on(WorldOption.CHAOS_NETHER) && b.faction == Outer.chaos()) {
                st.bases.add(b);
                Outer.hide(w, st, b, st.bases.size() - 1, home, wild ? d : distance);
            } else place(w, st, b, p);
        }
        if (wild) { drawn.sort(null); distance = Math.max(60, drawn.get(drawn.size() / 2)); }
        double auto = distance < 200 ? Math.max(60, distance * 1.1) : distance;
        double reach = switch ((int) set.get(WorldOption.POINT_SPREAD)) { case 1 -> 290; case 2 -> 290 + distance * 1.6; default -> auto; };
        List<BlockPos> used = new ArrayList<>();
        for (DowState.Base b : st.bases) used.add(b.pos);
        int number = 0;
        for (Sheets.PointRow row : Sheets.POINTS) {
            if (row.id().equals(Villages.TOWN) || row.index() == 1 && Outer.crowned(set)) continue;
            int count = Math.max(1, (int) Math.round(row.count() * Outer.density(set) * Math.max(1, Math.min(5, Math.sqrt(distance / 300)))));
            // relics only lie at rare places; there are as many as Minecraft has to offer, up to the usual number
            List<BlockPos> rare = null;
            if (row.index() == 2 && set.on(WorldOption.RARE_RELICS)) {
                List<BlockPos> armies = new ArrayList<>();
                armies.add(home);
                for (DowState.Base b : st.bases) if (!Outer.nether(st.bases.indexOf(b))) armies.add(b.pos);
                rare = Sites.find(w, armies, Math.max(count, armies.size()), Math.max(600, reach), rnd);
                count = rare.size();
            }
            for (int i = 0; i < count; i++) {
                BlockPos at = rare == null ? null : rare.get(i);
                for (int t = 0; at == null && t < 24; t++) {
                    boolean close = i < 3;
                    double d = close ? 30 + rnd.nextInt(60) : 60 + Math.sqrt(rnd.nextDouble()) * reach;
                    BlockPos p = land(w, home, rnd.nextDouble() * Math.PI * 2, d, rnd);
                    boolean free = true;
                    for (BlockPos o : used) if (Math.hypot(o.getX() - p.getX(), o.getZ() - p.getZ()) < 40) { free = false; break; }
                    if (free || t == 23) { at = p; break; }
                }
                used.add(at);
                DowState.Point p = new DowState.Point();
                p.type = row.index();
                p.number = ++number;
                p.owner = p.ownerArmy = p.attacker = -1;
                for (DowState.Base b : st.bases) if (!Outer.nether(st.bases.indexOf(b)) && Math.hypot(b.pos.getX() - at.getX(), b.pos.getZ() - at.getZ()) < Math.min(90, distance * 0.4)) { p.owner = b.faction; p.ownerArmy = b.army; }
                p.pos = at;
                if (rare == null && seen(w, home, at)) DowWorldCalls.buildPoint(w, p, row);
                else p.pos = at.withY(PLANNED);
                st.points.add(p);
            }
        }
        Villages.found(w, st, home);
        st.setup = true;
        st.markDirty();
        if (set.on(WorldOption.BORDER)) {
            w.getWorldBorder().setCenter(home.getX() + 0.5, home.getZ() + 0.5);
            w.getWorldBorder().setSize(Math.max(400, distance * 2.9 + 300));
        }
        say(player, st.points.size() + " points and " + st.bases.size() + (st.bases.size() == 1 ? " enemy army" : " enemy armies") + (wild ? ", each at its own distance." : ", about " + String.format("%,d", Math.round(distance)) + " blocks away."), Formatting.YELLOW);
        for (int i = 0; i < st.bases.size(); i++) { DowState.Base b = st.bases.get(i); say(player, DowWorld.armyLabel(b.faction, b.army) + (Outer.nether(i) ? ": in the Nether, x " : ": x ") + b.pos.getX() + ", z " + b.pos.getZ() + (Outer.nether(i) ? "" : " (" + String.format("%,d", Math.round(Math.hypot(b.pos.getX() - home.getX(), b.pos.getZ() - home.getZ()))) + " blocks)"), Formatting.GRAY); }
        say(player, "Stay by a point to capture it. Destroy an army's main building to defeat it.", Formatting.YELLOW);
        double close = 1e9;
        for (DowState.Base x : st.bases) for (DowState.Base y : st.bases) if (x != y) close = Math.min(close, Math.hypot(x.pos.getX() - y.pos.getX(), x.pos.getZ() - y.pos.getZ()));
        Apocalypse.LOG.info("World laid out: {} bases, {} points, distance {}, closest two {}, closest to you {}", st.bases.size(), st.points.size(), Math.round(distance), Math.round(close), Math.round(st.bases.stream().mapToDouble(x -> Math.hypot(x.pos.getX() - home.getX(), x.pos.getZ() - home.getZ())).min().orElse(0)));
    }

    private static void say(ServerPlayerEntity p, String s, Formatting f) {
        p.sendMessage(Text.literal(s).formatted(f));
    }

    private static boolean seen(ServerWorld w, BlockPos home, BlockPos p) {
        return Math.hypot(home.getX() - p.getX(), home.getZ() - p.getZ()) < 150;
    }

    private static void place(ServerWorld w, DowState st, DowState.Base b, BlockPos p) {
        boolean near = near(w, p, 150);
        b.pos = near ? DowWorld.surface(w, p.getX(), p.getZ()) : p.withY(PLANNED);
        st.bases.add(b);
        if (near) DowWorldCalls.buildBase(w, b, st.bases.size() - 1);
    }

    /** A dry spot this far away. The land's height is worked out without making the land. */
    public static BlockPos land(ServerWorld w, BlockPos from, double angle, double distance, Random rnd) {
        BlockPos best = null;
        for (int i = 0; i < 24; i++) {
            double a = angle + (i == 0 ? 0 : (rnd.nextDouble() - 0.5) * Math.min(1.2, i * 0.08));
            double d = distance * (i == 0 ? 1 : 1 + (rnd.nextDouble() - 0.5) * Math.min(0.5, i * 0.03));
            int x = from.getX() + (int) Math.round(Math.cos(a) * d), z = from.getZ() + (int) Math.round(Math.sin(a) * d);
            int y = height(w, x, z);
            BlockPos p = new BlockPos(x, y, z);
            if (best == null) best = p;
            if (y > w.getSeaLevel() + 1 && y < 140 && Math.abs(height(w, x + 14, z) - y) < 9 && Math.abs(height(w, x, z + 14) - y) < 9) return p;
            if (y > w.getSeaLevel() && best.getY() <= w.getSeaLevel()) best = p;
        }
        return best;
    }

    /** Dry and level enough, going by the land's shape alone. */
    public static boolean flat(ServerWorld w, int x, int z, int r) {
        int a = height(w, x, z), lo = a, hi = a;
        if (a < w.getSeaLevel() - 1) return false;
        for (int[] d : new int[][] {{r, 0}, {-r, 0}, {0, r}, {0, -r}}) {
            int h = height(w, x + d[0], z + d[1]);
            lo = Math.min(lo, h);
            hi = Math.max(hi, h);
            if (hi - lo > 7) return false;
        }
        return true;
    }

    public static int height(ServerWorld w, int x, int z) {
        return w.getChunkManager().getChunkGenerator().getHeight(x, z, Heightmap.Type.OCEAN_FLOOR_WG, w, w.getChunkManager().getNoiseConfig());
    }

    public static boolean planned(BlockPos p) {
        return p.getY() == PLANNED;
    }

    /** Builds what was only planned, once a player is close enough to see it. Called every second. */
    public static void wake(ServerWorld w, DowState st) {
        for (int i = 0; i < st.bases.size(); i++) {
            DowState.Base b = st.bases.get(i);
            if (Outer.nether(i) || !planned(b.pos) || !near(w, b.pos, 170) || !ready(w, b.pos, 3)) continue;
            b.pos = DowWorld.surface(w, b.pos.getX(), b.pos.getZ());
            if (!b.defeated) DowWorldCalls.buildBase(w, b, i);
            st.markDirty();
            return; // one at a time
        }
        for (DowState.Point p : st.points) {
            if (!planned(p.pos) || !near(w, p.pos, 130) || !ready(w, p.pos, 1)) continue;
            boolean rare = p.type == 2 && Match.settings().on(WorldOption.RARE_RELICS) && ready(w, p.pos, 3);
            if (p.type == 2 && Match.settings().on(WorldOption.RARE_RELICS) && !rare) continue;
            String place = rare ? Sites.name(w, p.pos) : "";
            p.pos = rare ? Sites.spot(w, p.pos) : p.type == Villages.type() ? Sites.square(w, p.pos) : DowWorld.surface(w, p.pos.getX(), p.pos.getZ());
            String gift = rare ? Elements.found(p, place) : "";
            if (rare) for (ServerPlayerEntity q : w.getPlayers()) if (Math.hypot(q.getX() - p.pos.getX(), q.getZ() - p.pos.getZ()) < 200) q.sendMessage(Text.literal("There is a relic at " + place + ": x " + p.pos.getX() + ", z " + p.pos.getZ() + "." + gift).formatted(Formatting.GOLD), false);
            DowWorldCalls.buildPoint(w, p, Sheets.POINTS.get(p.type));
            DowWorldCalls.updateFlag(w, p);
            st.markDirty();
            return;
        }
    }

    private static boolean near(ServerWorld w, BlockPos p, double r) {
        if (Territory.awake(p)) return true;
        for (ServerPlayerEntity q : w.getPlayers()) if (Math.hypot(q.getX() - p.getX(), q.getZ() - p.getZ()) < r) return true;
        return false;
    }

    private static boolean ready(ServerWorld w, BlockPos p, int r) {
        int cx = p.getX() >> 4, cz = p.getZ() >> 4;
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) if (!w.isChunkLoaded(cx + x, cz + z)) return false;
        return true;
    }

    /** Enemy armies found new bases as days go by. */
    public static void expand(ServerWorld w, DowState st, ApocState own, MatchSettings set) {
        int speed = (int) set.get(WorldOption.EXPANSION);
        if (speed <= 0 || st.survival) return;
        long day = w.getTimeOfDay() / 24000L, wait = speed == 1 ? 5 : speed == 2 ? 2 : 1;
        if (own.lastExpansion == 0) own.lastExpansion = day + 1;
        if (day + 1 - own.lastExpansion < wait) return;
        own.lastExpansion = day + 1;
        List<DowState.Base> live = new ArrayList<>();
        for (int i = 0; i < st.bases.size(); i++) if (!st.bases.get(i).defeated && !Outer.nether(i) && Match.active(st.bases.get(i).faction)) live.add(st.bases.get(i));
        if (live.isEmpty()) return;
        Random rnd = new Random();
        DowState.Base from = live.get(rnd.nextInt(live.size()));
        long same = live.stream().filter(b -> b.faction == from.faction).count();
        if (same >= 3 + speed * 2L || live.size() >= 40) return;
        double d = Math.max(180, Math.min(2500, set.get(WorldOption.DISTANCE) * 0.45)) * (0.7 + rnd.nextDouble() * 0.6);
        BlockPos start = from.pos.withY(64);
        for (int i = 0; i < 12; i++) {
            BlockPos p = land(w, start, rnd.nextDouble() * Math.PI * 2, d, rnd);
            boolean free = p.getY() > w.getSeaLevel();
            for (DowState.Base b : st.bases) if (!b.defeated && Math.hypot(b.pos.getX() - p.getX(), b.pos.getZ() - p.getZ()) < 140) free = false;
            for (BlockPos h : homes(st)) if (Math.hypot(h.getX() - p.getX(), h.getZ() - p.getZ()) < 170) free = false;
            if (!free) continue;
            found(w, st, from.faction, from.army, p);
            return;
        }
    }

    static void found(ServerWorld w, DowState st, int faction, int army, BlockPos p) { found(w, st, faction, army, p, true); }

    private static void found(ServerWorld w, DowState st, int faction, int army, BlockPos p, boolean tell) {
        DowState.Base b = new DowState.Base();
        b.faction = faction;
        b.army = army;
        b.growTimer = 20 * 200;
        place(w, st, b, p);
        st.markDirty();
        // word only gets around when it is close to somebody's own land
        if (!tell && homes(st).stream().noneMatch(h -> Math.hypot(h.getX() - p.getX(), h.getZ() - p.getZ()) < 900)) return;
        Hud.cue(w.getServer(), DowWorld.armyLabel(faction, army) + " has founded a new base", "x " + p.getX() + ", z " + p.getZ(), "warning");
    }

    /** A commander's builder starts a base. In sight only the bare Headquarters goes down, and he puts it up. */
    public static void settle(ServerWorld w, DowState st, int faction, int army, BlockPos p, boolean seen) {
        if (!seen || !near(w, p, 150) || !ready(w, p, 3)) { found(w, st, faction, army, p, false); return; }
        DowState.Base b = new DowState.Base();
        b.faction = faction;
        b.army = army;
        b.growTimer = 20 * 200;
        b.pos = DowWorld.surface(w, p.getX(), p.getZ());
        st.bases.add(b);
        int i = st.bases.size() - 1;
        String race = Sheets.FACTIONS.get(faction).id();
        Sheets.PartRow r = Sheets.PARTS.stream().filter(x -> x.faction().equals(race) && x.kind().equals("hq")).findFirst().orElse(null);
        if (r == null) { DowWorldCalls.buildBase(w, b, i); return; }
        DowWorldCalls.foundation(w, faction, b.pos, gg.dowcraft.entity.Placement.width(r.size()));
        DowWorld.spawnStructure(w, faction, army, r.id(), b.pos, 0, 0.02f, null, i);
        b.built = 1;
        BlockPos side = DowWorld.surface(w, b.pos.getX() + 12, b.pos.getZ() + 4);
        DowWorld.spawnWorker(w, faction, army, null, i, side, b.pos);
        DowWorld.spawnWorker(w, faction, army, null, i, side.add(2, 0, 1), b.pos);
        st.markDirty();
        Hud.cue(w.getServer(), DowWorld.armyLabel(faction, army) + " is building a new base", "x " + b.pos.getX() + ", z " + b.pos.getZ() + ". Destroy the Headquarters before it stands.", "warning");
    }

    /** Every player's Headquarters. */
    /** The closest an army with a random distance starts. */
    private static final int NEAR = 200;

    private static boolean crowded(DowState st, BlockPos home, BlockPos p, double room) {
        if (Math.hypot(home.getX() - p.getX(), home.getZ() - p.getZ()) < room) return true;
        for (DowState.Base b : st.bases) if (!Outer.nether(st.bases.indexOf(b)) && Math.hypot(b.pos.getX() - p.getX(), b.pos.getZ() - p.getZ()) < room) return true;
        return false;
    }

    public static List<BlockPos> homes(DowState st) {
        List<BlockPos> l = new ArrayList<>(st.hqs);
        for (DowState.Choice c : st.choices.values()) l.addAll(c.bases);
        return l;
    }
}
