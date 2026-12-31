package gg.dowcraft.apoc.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** What clever commanders notice about the people they fight: what they build, where their base is weak, when they are out and when they attack. */
public final class Habits {
    private static final String[] WAYS = {"east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"};

    static final class One {
        double seen, out, foot, tanks, day, night;
        double[] guns = new double[8];
        int hit = -99999;
    }

    private static final Map<Integer, One> all = new TreeMap<>();

    private Habits() {}

    static void clear() { all.clear(); }

    /** Every ten seconds. */
    static void watch(ServerWorld w, DowState st) {
        for (int f : Commander.sidesOf(st)) {
            if (!Commander.people(f)) continue;
            One o = all.computeIfAbsent(f, k -> new One());
            BlockPos h = Commander.heart(st, f);
            if (h == null) continue;
            for (ServerPlayerEntity p : w.getServer().getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(p) == f) { o.seen++; if (p.getServerWorld() != w || Commander.flat(p.getBlockPos(), h) > 160) o.out++; }
            double foot = 0, tanks = 0;
            double[] g = new double[8];
            for (Census.Rec r : Census.all()) {
                if (r.faction != f || r.owner == null) continue;
                double v = Commander.worth(r);
                if (r.kind == Census.Kind.WARRIOR) foot += v; else if (r.kind == Census.Kind.VEHICLE) tanks += v;
                double d = Commander.flat(r.pos(), h);
                if (d < 12 || d > 140 || r.kind == Census.Kind.BUILDING && !r.ebp.contains("turret")) continue;
                g[way(h, r.pos())] += r.kind == Census.Kind.BUILDING ? v * 1.5 + 100 : v;
            }
            o.foot = o.foot * 0.9 + foot * 0.1;
            o.tanks = o.tanks * 0.9 + tanks * 0.1;
            for (int i = 0; i < 8; i++) o.guns[i] = o.guns[i] * 0.9 + g[i] * 0.1;
        }
    }

    /** One of theirs killed one of ours, at our place. */
    static void struck(int by, ServerWorld w) {
        One o = all.get(by);
        if (o == null || Commander.clock() - o.hit < 300) return;
        o.hit = Commander.clock();
        long t = w.getTimeOfDay() % 24000;
        if (t > 12800 && t < 23000) o.night++; else o.day++;
    }

    private static int way(BlockPos h, BlockPos p) { return Math.floorMod((int) Math.round(Math.atan2(p.getZ() - h.getZ(), p.getX() - h.getX()) / (Math.PI / 4)), 8); }

    /** The side of the base with the fewest guns, as an angle in degrees from the way we would come. 999 = no idea. */
    static double weak(DowState st, int f, BlockPos from) {
        One o = all.get(f);
        BlockPos h = Commander.heart(st, f);
        if (o == null || h == null || o.seen < 12) return 999;
        int best = -1, came = way(h, from);
        double least = 1e9, sum = 0;
        for (int i = 0; i < 8; i++) {
            double v = o.guns[i] + 0.4 * (o.guns[(i + 1) % 8] + o.guns[(i + 7) % 8]) + 25 * Math.min(Math.floorMod(i - came, 8), Math.floorMod(came - i, 8));
            sum += o.guns[i];
            if (v < least) { least = v; best = i; }
        }
        if (sum < 100) return 999;
        double d = Math.toDegrees(best * Math.PI / 4 - Math.atan2(from.getZ() - h.getZ(), from.getX() - h.getX()));
        return Math.IEEEremainder(d, 360);
    }

    /** Is he far from home now? */
    static boolean away(ServerWorld w, DowState st, int f) {
        BlockPos h = Commander.heart(st, f);
        boolean any = false;
        for (ServerPlayerEntity p : w.getServer().getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(p) == f) { any = true; if (h == null || p.getServerWorld() == w && Commander.flat(p.getBlockPos(), h) < 220) return false; }
        return any;
    }

    /** For the language model and /ai. */
    public static String words(int f) {
        One o = all.get(f);
        if (o == null || o.seen < 12) return "";
        List<String> l = new ArrayList<>();
        double t = o.foot + o.tanks;
        if (t > 100) l.add(o.tanks > 0.6 * t ? "mostly vehicles" : o.tanks < 0.2 * t ? "mostly infantry" : "infantry and vehicles together");
        int strong = 0, weak = 0;
        double sum = 0;
        for (int i = 0; i < 8; i++) { sum += o.guns[i]; if (o.guns[i] > o.guns[strong]) strong = i; if (o.guns[i] < o.guns[weak]) weak = i; }
        if (sum > 100) l.add("guns mostly to the " + WAYS[strong] + ", few to the " + WAYS[weak]);
        double out = o.out / o.seen;
        l.add(out > 0.6 ? "seldom at home" : out < 0.25 ? "nearly always at home" : "out about half the time");
        if (o.day + o.night >= 2) l.add(o.night > o.day * 1.5 ? "attacks at night" : o.day > o.night * 1.5 ? "attacks by day" : "attacks at any hour");
        return String.join(", ", l);
    }

    static JsonObject save() {
        JsonObject r = new JsonObject();
        all.forEach((f, o) -> { JsonArray a = new JsonArray(); for (double d : new double[] {o.seen, o.out, o.foot, o.tanks, o.day, o.night}) a.add(Math.round(d)); for (double g : o.guns) a.add(Math.round(g)); r.add("" + f, a); });
        return r;
    }

    static void load(JsonObject r) {
        all.clear();
        if (r != null) r.entrySet().forEach(e -> { JsonArray a = e.getValue().getAsJsonArray(); One o = new One(); o.seen = a.get(0).getAsDouble(); o.out = a.get(1).getAsDouble(); o.foot = a.get(2).getAsDouble(); o.tanks = a.get(3).getAsDouble(); o.day = a.get(4).getAsDouble(); o.night = a.get(5).getAsDouble(); for (int i = 0; i < 8; i++) o.guns[i] = a.get(6 + i).getAsDouble(); all.put(Integer.parseInt(e.getKey()), o); });
    }
}
