package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Workers;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * The Techmarine's blessings (worker rework, Yuval 30 Dec): from worker step 3 he blesses a vehicle or a turret, which fires faster
 * while he lives; from step 4 also a building, which trains, researches and earns faster. Ours, not UA's: the rule BUILDER_LEADERS switches it.
 */
public final class Bless {
    /** Techmarine (his entity, or the player who plays him) to what he blessed. */
    private static final Map<UUID, List<UUID>> by = new HashMap<>();
    /** What is blessed now, and by how much (0.5 = half as fast again). Made anew once a second. */
    private static volatile Map<UUID, Double> gun = Map.of(), work = Map.of();
    private static final Map<UUID, BlockPos> where = new HashMap<>();
    /** What the player took a blessing off: a Techmarine left to himself does not bless it again. */
    private static final java.util.Set<UUID> off = new java.util.HashSet<>();
    private static final Map<Object, Double> owed = new HashMap<>();
    private record Priest(UUID id, UUID owner, int faction, LivingEntity body, boolean player) {}

    private Bless() {}

    public static void clear() { by.clear(); gun = Map.of(); work = Map.of(); where.clear(); owed.clear(); off.clear(); }

    public static boolean is(String ebps) { return ebps != null && Blueprints.base(ebps).contains("techmarine") && Builders.leader(ebps) > 0; }
    /** How many things he may bless at this worker step. */
    public static int most(int step) { return Math.max(0, Math.min(3, step - 2)); }
    /** How much faster a blessed vehicle or turret fires. */
    public static double guns(int step) { return step < 3 ? 0 : 0.5 + 0.25 * (Math.min(5, step) - 3); }
    /** How much faster a blessed building works. */
    public static double works(int step) { return step < 4 ? 0 : step == 4 ? 0.5 : 0.75; }
    /** How many things he repairs at once. */
    public static int hands(String ebps, UUID owner, int faction) { return !is(ebps) || !Builders.on() ? 1 : Math.max(1, Math.min(3, Workers.level(owner, faction) - 2)); }

    /** 1, or more for a blessed vehicle or turret. */
    public static double gun(UUID id) { return 1 + gun.getOrDefault(id, 0d); }
    /** 1, or more for a blessed building. */
    public static double work(UUID id) { return id == null ? 1 : 1 + work.getOrDefault(id, 0d); }
    /** 1, or more when a blessed building stands at this place (training jobs know only the place). */
    public static double workAt(BlockPos at) {
        double best = 0;
        if (at != null) for (var e : work.entrySet()) { BlockPos q = where.get(e.getKey()); if (q != null && q.isWithinDistance(at, 14)) best = Math.max(best, e.getValue()); }
        return 1 + best;
    }
    /** Whole steps a job may skip now: the rest is kept for the next call. */
    public static int ahead(Object job, double factor) {
        if (factor <= 1) return 0;
        double d = owed.merge(job, factor - 1, Double::sum);
        int n = (int) d;
        if (n > 0) owed.put(job, d - n);
        return n;
    }

    private static boolean nuke(String ebp) { return ebp != null && ebp.matches(".*(super|nuclear|nuke|silo|titan).*"); }
    private static boolean turret(LivingEntity e) { return e instanceof StructureEntity s && s.row() != null && s.row().kind().equals("turret"); }

    private static List<Priest> priests(MinecraftServer s) {
        List<Priest> l = new ArrayList<>();
        for (Census.Rec r : new ArrayList<>(Census.all())) if (r.kind == Census.Kind.WARRIOR && r.owner != null && r.live instanceof WarriorEntity w && w.isAlive() && w.role() != null && is(w.role().row().ebps())) l.add(new Priest(r.id, r.owner, r.faction, w, false));
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            DowData.Role role = DowWorld.playerFaction(p) < 0 || !p.isAlive() || p.isSpectator() ? null : DowWorld.playerRole(p);
            if (role != null && is(role.row().ebps())) l.add(new Priest(p.getUuid(), p.getUuid(), DowWorld.playerFaction(p), p, true));
        }
        return l;
    }

    /** Once a second: who still lives, what is still blessed, and what a Techmarine without orders blesses by himself. */
    public static void think(MinecraftServer s) {
        if (!Builders.on()) { if (!by.isEmpty()) clear(); return; }
        List<Priest> all = priests(s);
        Map<UUID, Double> g = new HashMap<>(), k = new HashMap<>();
        where.clear();
        by.keySet().removeIf(id -> all.stream().noneMatch(p -> p.id.equals(id)) && (Census.get(id) == null || s.getPlayerManager().getPlayer(id) != null));
        for (Priest p : all) {
            int step = Workers.level(p.owner, p.faction), most = most(step);
            List<UUID> l = by.computeIfAbsent(p.id, x -> new ArrayList<>());
            for (Iterator<UUID> it = l.iterator(); it.hasNext(); ) { Census.Rec r = Census.get(it.next()); if (r == null || r.live == null || !r.live.isAlive() || r.kind == Census.Kind.BUILDING && !turret(r.live) && works(step) <= 0) it.remove(); }
            while (l.size() > most) l.remove(l.size() - 1);
            // left to himself he blesses the nearest vehicle or turret of his army
            if (!p.player && l.size() < most && p.body.getWorld() instanceof ServerWorld w) {
                LivingEntity best = null;
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, p.body.getBoundingBox().expand(24, 10, 24), x -> x.isAlive() && fits(x, p.owner, p.faction) && (x instanceof VehicleEntity || turret(x)) && !blessed(x.getUuid()) && !off.contains(x.getUuid()))) if (best == null || e.squaredDistanceTo(p.body) < best.squaredDistanceTo(p.body)) best = e;
                if (best != null) { l.add(best.getUuid()); glow(w, best); }
            }
            for (UUID id : l) {
                Census.Rec r = Census.get(id);
                if (r == null || r.live == null) continue;
                if (r.live instanceof VehicleEntity || turret(r.live)) g.merge(id, guns(step), Math::max);
                else { k.merge(id, works(step), Math::max); where.put(id, r.live.getBlockPos()); }
            }
        }
        gun = g; work = k;
        owed.keySet().removeIf(o -> o instanceof UUID u && !g.containsKey(u));
    }

    /** Every tick: blessed vehicles are ready to fire again sooner. */
    public static void tick(MinecraftServer s) {
        for (var e : gun.entrySet()) {
            Census.Rec r = Census.get(e.getKey());
            if (r == null || !(r.live instanceof VehicleEntity v) || !v.isAlive()) continue;
            Reload a = (Reload) v;
            int wait = a.apoc$reload();
            if (wait <= 1) continue;
            int n = ahead(e.getKey(), 1 + e.getValue());
            if (n > 0) a.apoc$reload(Math.max(1, wait - n));
        }
    }

    public interface Reload { int apoc$reload(); void apoc$reload(int n); }

    private static boolean blessed(UUID id) { for (List<UUID> l : by.values()) if (l.contains(id)) return true; return false; }
    private static boolean fits(LivingEntity e, UUID owner, int faction) {
        return e instanceof VehicleEntity v ? v.faction() == faction && Objects.equals(v.owner(), owner) : e instanceof StructureEntity s && s.built() && s.faction() == faction && Objects.equals(s.owner(), owner);
    }
    private static void glow(ServerWorld w, LivingEntity e) { w.spawnParticles(ParticleTypes.END_ROD, e.getX(), e.getY() + e.getHeight() * 0.6, e.getZ(), 24, e.getWidth() * 0.4, e.getHeight() * 0.3, e.getWidth() * 0.4, 0.02); }

    /** Sneak and right-click one of your vehicles, turrets or buildings with the Worker Remote: your Techmarine blesses it, or takes the blessing off. Null: not our business. */
    public static String use(ServerPlayerEntity p, LivingEntity e) {
        if (!Builders.on() || !p.isSneaking() || !p.getMainHandStack().isOf(gg.dowcraft.apoc.world.Crew.REMOTE)) return null;
        int f = DowWorld.playerFaction(p);
        if (f < 0 || !fits(e, p.getUuid(), f)) return null;
        Priest who = null;
        for (Priest x : priests(p.getServer())) if (x.owner.equals(p.getUuid()) && x.body.getWorld() == e.getWorld() && (who == null || x.body.squaredDistanceTo(e) < who.body.squaredDistanceTo(e))) who = x;
        if (who == null) return null;
        for (List<UUID> l : by.values()) if (l.remove(e.getUuid())) { off.add(e.getUuid()); think(p.getServer()); return "The blessing is taken off."; }
        int step = Workers.level(p.getUuid(), f);
        boolean arms = e instanceof VehicleEntity || turret(e);
        if (step < 3) return "No: your Techmarine learns to bless with the third worker upgrade (K).";
        if (!arms && works(step) <= 0) return "No: he blesses buildings from the fourth worker upgrade (K). Now only vehicles and turrets.";
        if (!arms && nuke(e instanceof StructureEntity s ? s.row().id() : "")) return "No: this building can't be blessed.";
        if (who.body.squaredDistanceTo(e) > 24 * 24) return "No: your Techmarine must be within 24 blocks of it.";
        List<UUID> l = by.computeIfAbsent(who.id, x -> new ArrayList<>());
        if (l.size() >= most(step)) return "No: he can bless " + most(step) + (most(step) == 1 ? " thing" : " things") + " at a time. Take one blessing off first.";
        l.add(e.getUuid()); off.remove(e.getUuid());
        think(p.getServer());
        if (e.getWorld() instanceof ServerWorld w) glow(w, e);
        int pct = (int) Math.round((arms ? guns(step) : works(step)) * 100);
        return arms ? "Blessed: it fires " + pct + "% faster while your Techmarine lives." : "Blessed: it trains, researches and earns " + pct + "% faster while your Techmarine lives.";
    }

    /** For the words of the unit. */
    public static String words(String ebps) {
        return !is(ebps) || !Builders.on() ? "" : " From the third worker upgrade he blesses a vehicle or turret, which then fires faster (sneak and right-click it with the Worker Remote); from the fourth he repairs two things at once and blesses buildings too.";
    }

    public static NbtCompound write() { NbtCompound n = new NbtCompound(); by.forEach((k, v) -> { NbtList l = new NbtList(); v.forEach(x -> l.add(NbtString.of(x.toString()))); n.put(k.toString(), l); }); return n; }
    public static void read(NbtCompound n) { clear(); for (String k : n.getKeys()) { List<UUID> l = new ArrayList<>(); for (NbtElement e : n.getList(k, NbtElement.STRING_TYPE)) l.add(UUID.fromString(e.asString())); by.put(UUID.fromString(k), l); } }
}
