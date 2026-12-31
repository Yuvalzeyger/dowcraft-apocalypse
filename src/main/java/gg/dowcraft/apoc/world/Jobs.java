package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

/**
 * Jobs for workers beyond gathering and building (worker rework, section 2): one frame for all of them.
 * A job is a row in resources/apoc_trees/trees.txt (id, the worker upgrade that teaches it, which races, title and help)
 * plus a Doer here that is asked once a second for every worker on that job. A new job = one row + one Doer in DOERS.
 * A job without a Doer is not offered in the game. Ours, not UA's: the rule WORKER_STEPS switches it.
 */
public final class Jobs {
    /** Once a second for a worker on this job. Says what he does now ("fishing"), or null when he can't do it here. */
    public interface Doer { String work(ServerWorld w, WorkerEntity k, DowState.Choice c, int step); }

    public record Job(String id, int step, String who, String title, String help, Map<String, Integer> moved) {
        /** The worker upgrade this race needs for it; 99 = never. */
        public int needs(String race) {
            if (System.getProperty("apoc.alljobs") != null) return step;
            boolean fits;
            if (who.equals("all")) fits = true;
            else if (who.startsWith("all-")) fits = !Set.of(who.substring(4).split(",")).contains(race);
            else fits = Set.of(who.split(",")).contains(race);
            // a row of its own for one race counts even when the race is not on the job's list
            return moved.containsKey(race) ? moved.get(race) : fits ? step : 99;
        }
    }

    /** The code behind the jobs. Group 3 of the work order fills this. */
    private static final Map<String, Doer> DOERS = new HashMap<>();
    static { DOERS.put("fish", Jobs::fish); Chores.register(DOERS); }

    private static Map<String, Job> table;
    /** Worker to the job he has, and what he is doing in it. */
    private static final Map<UUID, String> has = new HashMap<>(), does = new HashMap<>();
    private static final Map<UUID, BlockPos> spot = new HashMap<>();
    private static final Map<UUID, Long> next = new HashMap<>();
    private static boolean read;

    private Jobs() {}

    public static void clear() { Chores.clear(); seats.clear(); has.clear(); does.clear(); spot.clear(); next.clear(); read = false; table = null; }

    private static synchronized Map<String, Job> table() {
        if (table != null) return table;
        Map<String, Job> m = new LinkedHashMap<>();
        Trees.size();
        for (String s : new ArrayList<>(Trees.jobs)) try {
            String[] t = s.split("\\s+", 5);
            Job old = m.get(t[1]);
            if (old != null && !t[3].contains("|") && (t.length < 5 || !t[4].contains("|"))) { old.moved.put(t[3], Integer.parseInt(t[2])); continue; }
            String[] say = t[4].split("\\|", 2);
            m.put(t[1], new Job(t[1], Integer.parseInt(t[2]), t[3], say[0].trim(), say.length > 1 ? say[1].trim() : "", new HashMap<>()));
        } catch (Exception e) { Apocalypse.LOG.warn("Worker jobs: not understood: {}", s); }
        return table = m;
    }

    public static List<Job> all() { return List.copyOf(table().values()); }
    public static Job get(String id) { return table().get(id); }
    public static boolean built(String id) { return DOERS.containsKey(id); }
    private static String race(int side) { return side < 0 ? "" : Sheets.FACTIONS.get(side).id(); }

    /** The jobs this player's workers know now and that exist in the game. */
    public static List<Job> known(UUID who, int side) {
        List<Job> l = new ArrayList<>();
        if (!Workers.on()) return l;
        int step = Workers.level(who, side);
        // possessed workers of other races bring their own jobs
        java.util.Set<String> races = new java.util.LinkedHashSet<>(List.of(race(side)));
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WORKER && who.equals(r.owner) && r.live instanceof WorkerEntity k) races.add(race(k.faction()));
        for (Job j : table().values()) if (built(j.id) && races.stream().anyMatch(x -> j.needs(x) <= step)) l.add(j);
        return l;
    }

    // ---- who has which job; kept with the world

    private static void load(MinecraftServer s) {
        if (read) return;
        read = true;
        NbtCompound n = ApocState.get(s).tech.getCompound("jobs");
        for (String k : n.getKeys()) try { has.put(UUID.fromString(k), n.getString(k)); } catch (Exception ignored) {}
    }

    private static void save(MinecraftServer s) {
        NbtCompound n = new NbtCompound();
        has.forEach((k, v) -> n.putString(k.toString(), v));
        ApocState.get(s).tech.put("jobs", n);
        ApocState.get(s).markDirty();
    }

    public static String of(WorkerEntity k) { if (k.getServer() != null) load(k.getServer()); return has.get(k.getUuid()); }
    /** For the worker screen: "fishing", or the job's name while he is on his way. */
    public static String doing(WorkerEntity k) { String id = of(k); if (id == null) return ""; Job j = get(id); return does.getOrDefault(k.getUuid(), j == null ? id : j.title.toLowerCase()); }

    private static List<WorkerEntity> crew(ServerPlayerEntity p) {
        List<WorkerEntity> l = new ArrayList<>();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WORKER && p.getUuid().equals(r.owner) && r.live instanceof WorkerEntity k && k.isAlive()) l.add(k);
        return l;
    }

    public static int count(ServerPlayerEntity p, String id) { int n = 0; for (WorkerEntity k : crew(p)) if (id.equals(of(k))) n++; return n; }

    /** One worker more or fewer for a job; the answer is for the screen. */
    public static String move(ServerPlayerEntity p, String id, boolean more) {
        load(p.getServer());
        Job j = get(id);
        int f = DowWorld.playerFaction(p);
        if (j == null || f < 0 || !built(id)) return "";
        String name = j.title.toLowerCase();
        List<WorkerEntity> crew = crew(p);
        if (!more) {
            WorkerEntity k = crew.stream().filter(x -> id.equals(has.get(x.getUuid()))).findFirst().orElse(null);
            if (k == null) return "Nobody has the job \"" + name + "\".";
            drop(k.getUuid()); save(p.getServer());
            k.getNavigation().stop();
            return "One worker stops: " + name + ".";
        }
        int step = Workers.on() ? Workers.level(p.getUuid(), f) : 5, need = crew.stream().mapToInt(x -> j.needs(race(x.faction()))).min().orElse(j.needs(race(f)));
        if (need > 5) return "Your workers never do that.";
        if (step < need) return "Your workers learn that with worker upgrade " + need + " (K at your Headquarters).";
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null || c.hq == null) return "You need a Headquarters first.";
        WorkerEntity k = crew.stream().filter(x -> x.gather() == 0 && !has.containsKey(x.getUuid()) && j.needs(race(x.faction())) <= step && ((Crew.Busy) x).apoc$busy().isEmpty()).findFirst().orElse(null);
        if (k == null) return crew.isEmpty() ? "You have no workers. Hire some at your Headquarters." : "Nobody is free. Take somebody off another job, or hire more at your Headquarters.";
        has.put(k.getUuid(), id); save(p.getServer());
        return "One worker starts: " + name + ".";
    }

    private static void drop(UUID id) { Chores.forget(id); has.remove(id); does.remove(id); spot.remove(id); next.remove(id); }

    /** For the worker screen. */
    public static NbtList list(ServerPlayerEntity p) {
        NbtList l = new NbtList();
        for (Job j : known(p.getUuid(), DowWorld.playerFaction(p))) {
            NbtCompound n = new NbtCompound();
            n.putString("id", j.id); n.putString("title", j.title); n.putString("help", j.help); n.putInt("n", count(p, j.id));
            l.add(n);
        }
        return l;
    }

    // ---- once a second

    public static void tick(MinecraftServer s, ServerWorld w, DowState st) {
        if (!Workers.on()) return;
        load(s);
        boolean lost = false;
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (r.kind != Census.Kind.WORKER || !(r.live instanceof WorkerEntity k) || !k.isAlive() || k.getWorld() != w) continue;
            if (computer(r.owner)) { army(w, st, k, r); continue; }
            DowState.Choice c = st.choices.get(r.owner);
            if (c == null || c.hq == null) continue;
            int step = Workers.level(r.owner, r.faction);
            // Marines, two jobs at once: who gathers also builds what stands near, without leaving his work
            if (k.gather() > 0 && Trees.get(race(k.faction()), Trees.WORKER, Trees.Effect.TWO_JOBS, step) > 0) second(w, k, r);
            String id = has.get(r.id);
            if (id == null) continue;
            Doer d = DOERS.get(id);
            Job j = get(id);
            if (d == null || j == null || j.needs(race(k.faction())) > step) { drop(r.id); lost = true; continue; }
            // gathering and putting up buildings come first; he goes back to his job afterwards
            if (k.gather() > 0 || k.building() || !((Crew.Busy) k).apoc$busy().isEmpty()) { does.remove(r.id); continue; }
            String now = d.work(w, k, c, step);
            if (now == null) does.put(r.id, "can't: " + j.title.toLowerCase()); else does.put(r.id, now);
        }
        // the dead keep no job
        if (w.getTime() % 1200 < 20) lost |= has.keySet().removeIf(id -> Census.get(id) == null);
        if (lost) save(s);
    }

    /** Nobody's, or a walking computer commander's. */
    static boolean computer(UUID owner) { return owner == null || gg.dowcraft.apoc.ai.Avatar.side(owner) >= 0; }

    /** The jobs a computer army's free workers take by themselves, in this order of liking. */
    private static final String[] ARMY_JOBS = {"moat", "light", "bodies"};
    private static final Map<BlockPos, DowState.Choice> seats = new HashMap<>();

    /** A computer army's worker with nothing to do works on its base the way its race does (rule RACE_WAYS). */
    private static void army(ServerWorld w, DowState st, WorkerEntity k, Census.Rec r) {
        if (!gg.dowcraft.apoc.ai.Ways.on() || k.gather() > 0 || k.building() || !((Crew.Busy) k).apoc$busy().isEmpty()) return;
        DowState.Base base = null;
        for (DowState.Base b : st.bases) if (!b.defeated && b.faction == k.faction() && b.pos.isWithinDistance(k.getBlockPos(), 96) && (base == null || b.pos.getSquaredDistance(k.getBlockPos()) < base.pos.getSquaredDistance(k.getBlockPos()))) base = b;
        if (base == null) return;
        int step = Workers.level(null, k.faction());
        String id = has.get(r.id), race = race(k.faction());
        if (id == null) {
            List<String> can = new ArrayList<>();
            for (String j : ARMY_JOBS) { Job job = get(j); if (job != null && built(j) && job.needs(race) <= step) can.add(j); }
            if (can.isEmpty()) return;
            id = can.get(Math.floorMod(r.id.hashCode(), can.size()));
            has.put(r.id, id);
        }
        DowState.Base seat = base;
        DowState.Choice c = seats.computeIfAbsent(base.pos, p -> { DowState.Choice x = new DowState.Choice(); x.faction = seat.faction; x.army = seat.army; x.hq = seat.pos; return x; });
        Doer d = DOERS.get(id);
        if (d == null) { has.remove(r.id); return; }
        String now = d.work(w, k, c, step);
        does.put(r.id, now == null ? id : now);
        // done or impossible here: next time another job
        if (now == null || now.contains("is done") || now.startsWith("no ") || now.startsWith("everything")) has.remove(r.id);
    }

    private static void second(ServerWorld w, WorkerEntity k, Census.Rec r) {
        StructureEntity best = null;
        for (StructureEntity x : w.getEntitiesByClass(StructureEntity.class, k.getBoundingBox().expand(16, 8, 16), x -> x.isAlive() && !x.built() && Objects.equals(x.owner(), r.owner))) if (best == null || k.squaredDistanceTo(x) < k.squaredDistanceTo(best)) best = x;
        if (best != null) gg.dowcraft.apoc.kit.Builders.build(best, 20);
    }

    /** How much faster he is at a job: tools by upgrade, a foreman near him, his race's tree. */
    public static double pace(WorkerEntity k) { return Workers.pace(k.owner(), k.faction()) * gg.dowcraft.apoc.kit.Builders.foreman(k, k.owner(), k.faction()); }

    // ---- the jobs

    /** Fish: to the nearest water within 48 blocks of the Headquarters; a catch about every 40 seconds with wooden tools. */
    private static String fish(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        UUID id = k.getUuid();
        BlockPos at = spot.get(id);
        if (at == null || !w.getFluidState(at).isIn(FluidTags.WATER)) {
            if (w.getTime() < next.getOrDefault(id, 0L)) return null;
            at = water(w, c.hq, 48);
            if (at == null) { next.put(id, w.getTime() + 600); return null; }
            spot.put(id, at); next.remove(id);
        }
        if (k.squaredDistanceTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5) > 7 * 7) {
            if (k.getNavigation().isIdle()) k.getNavigation().startMovingTo(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 1);
            return "walking to the water";
        }
        k.getNavigation().stop();
        k.getLookControl().lookAt(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        long due = next.getOrDefault(id, 0L);
        if (due == 0) { next.put(id, w.getTime() + Math.round(800 / pace(k))); return "fishing"; }
        if (w.getTime() < due) return "fishing";
        next.put(id, w.getTime() + Math.round(800 / pace(k)));
        k.swingHand(Hand.MAIN_HAND);
        int roll = w.random.nextInt(20);
        Workers.bring(w.getServer(), k, k.owner(), roll < 12 ? Items.COD : roll < 17 ? Items.SALMON : roll < 19 ? Items.TROPICAL_FISH : Items.PUFFERFISH, 1);
        return "fishing";
    }

    private static BlockPos water(ServerWorld w, BlockPos from, int far) {
        BlockPos best = null;
        for (int x = -far; x <= far; x += 3) for (int z = -far; z <= far; z += 3) {
            BlockPos p = new BlockPos(from.getX() + x, 0, from.getZ() + z);
            if (!w.isChunkLoaded(p)) continue;
            BlockPos top = w.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, p).down();
            if (w.getFluidState(top).isIn(FluidTags.WATER) && (best == null || top.getSquaredDistance(from) < best.getSquaredDistance(from))) best = top;
        }
        return best;
    }
}
