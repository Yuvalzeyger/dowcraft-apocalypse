package gg.dowcraft.apoc.ai;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.plan.Houses;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Heavy;
import gg.dowcraft.entity.Placement;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** The Builder: spends what the General leaves over on turrets, forts around points, minefields and more land. */
public final class Architect {
    private static final Random rnd = new Random();

    /** Buried charges of one army. The plate on top is all you see. */
    static final class Mines { BlockPos at; boolean laid; final Set<BlockPos> left = new HashSet<>(); }

    private Architect() {}

    /** The mines of every computer army near a place, with the army that laid them. */
    public static java.util.Map<BlockPos, Integer> minesNear(BlockPos at, int far) {
        java.util.Map<BlockPos, Integer> m = new java.util.HashMap<>();
        for (Commander.Army a : Commander.armies()) for (Mines x : a.mines) if (x.at != null && x.at.isWithinDistance(at, far + 30)) for (BlockPos q : x.left) if (q.isWithinDistance(at, far)) m.put(q, a.f);
        return m;
    }

    static void tick(ServerWorld w, DowState st, Commander.Army a, MatchSettings set) {
        int wits = Tricks.wits();
        if (wits < 2) return;
        lay(w, a);
        if (clockOff(a) || a.phase == Apex.Phase.STRIKE && a.req < 4000) return;
        double will = a.genes.builder() * (a.plan == null ? 1 : a.plan.build);
        // what isn't needed for the next tier or a base is worth more as steel and stone
        if (a.req < 1400 / Math.max(0.4, will) || a.pow < 250) return;
        int threat = threatened(st, a);
        if (wits >= 3 && a.forts.size() < 1 + (int) (2 * will) && threat >= 0 && !a.forts.contains(threat)) { a.req -= 500; a.forts.add(threat); return; }
        if (wits >= 3 && a.mines.size() < 1 + (int) will && threat >= 0 && a.req > 1000) {
            BlockPos foe = nearest(st, a, st.points.get(threat).pos);
            if (foe != null) {
                BlockPos p = st.points.get(threat).pos, at = Tricks.around(foe, p, rnd.nextInt(50) - 25, 24);
                if (a.mines.stream().noneMatch(m -> Commander.flat(m.at, at) < 30)) { Mines m = new Mines(); m.at = at; a.mines.add(m); a.req -= 200; return; }
            }
        }
        Sheets.PartRow gun = part(a.f, "turret");
        if (gun == null) return;
        String name = Blueprints.base(gun.ebps());
        int most = (int) Math.round((1 + a.tier) * will);
        Apex.Price c = Apex.price(name, 1);
        if (a.built.getOrDefault(name, 0) < most && a.req > c.req() + 800 && a.pow > c.power() + 200) { a.req -= c.req(); a.pow -= c.power(); a.built.merge(name, 1, Integer::sum); }
    }

    private static boolean clockOff(Commander.Army a) { return (Commander.clock() + a.f) % 20 != 0; }

    static Sheets.PartRow part(int f, String kind) {
        String race = Sheets.FACTIONS.get(f).id();
        return Sheets.PARTS.stream().filter(x -> x.faction().equals(race) && x.kind().equals(kind)).findFirst().orElse(null);
    }

    /** The point they hold that lies closest to somebody who is not a friend. */
    private static int threatened(DowState st, Commander.Army a) {
        int best = -1;
        double near = 1e9;
        for (int i = 0; i < st.points.size(); i++) {
            DowState.Point p = st.points.get(i);
            if (p.owner != a.f) continue;
            BlockPos foe = nearest(st, a, p.pos);
            double d = foe == null ? 1e8 : Commander.flat(foe, p.pos) + (a.forts.contains(i) ? 200 : 0);
            if (d < near) { near = d; best = i; }
        }
        return best;
    }

    private static BlockPos nearest(DowState st, Commander.Army a, BlockPos at) {
        BlockPos best = null;
        for (int f : Commander.sidesOf(st)) if (f != a.f && !Commander.friends(st, a.f, f)) { BlockPos h = Commander.heart(st, f); if (h != null && (best == null || Commander.flat(h, at) < Commander.flat(best, at))) best = h; }
        return best;
    }

    // ---- turrets and barricades

    static boolean turret(ServerWorld w, Commander.Army a, BlockPos mid, double far, double turn) {
        Sheets.PartRow r = part(a.f, "turret");
        if (r == null) return false;
        float wide = Placement.width(r.size());
        for (int i = 0; i < 10; i++, turn += 0.6) {
            BlockPos at = DowWorld.surface(w, mid.getX() + (int) (Math.cos(turn) * far), mid.getZ() + (int) (Math.sin(turn) * far));
            if (!w.isChunkLoaded(at) || Math.abs(at.getY() - mid.getY()) > 6 || !w.getFluidState(at.down()).isEmpty() || !w.getEntitiesByClass(StructureEntity.class, new Box(at).expand(wide / 2 + 1, 4, wide / 2 + 1), s -> true).isEmpty()) continue;
            DowWorldCalls.foundation(w, a.f, at, wide);
            return DowWorld.spawnStructure(w, a.f, a.look, r.id(), at, (float) Math.toDegrees(turn) - 90, 1, null, -1500) != null;
        }
        return false;
    }

    /** A broken ring of the race's own stone, two high, with room to shoot over and ways in. */
    static void barricade(ServerWorld w, int f, BlockPos mid, int r) {
        BlockState b = Houses.stone(f);
        int level = DowWorld.surface(w, mid.getX(), mid.getZ()).getY();
        for (int i = 0; i < r * 7; i++) {
            double t = i * Math.PI * 2 / (r * 7);
            if ((int) (t / (Math.PI / 6)) % 3 == 2) continue; // the gaps
            BlockPos p = DowWorld.surface(w, mid.getX() + (int) Math.round(Math.cos(t) * r), mid.getZ() + (int) Math.round(Math.sin(t) * r));
            if (Math.abs(p.getY() - level) > 7 || !Heavy.natural(w.getBlockState(p.down())) || !w.getFluidState(p).isEmpty() || !w.getEntitiesByClass(StructureEntity.class, new Box(p).expand(1), s -> true).isEmpty()) continue;
            int high = i % 6 < 3 ? 2 : 1;
            for (int h = 0; h < high; h++) if (w.getBlockState(p.up(h)).isReplaceable()) w.setBlockState(p.up(h), b);
        }
    }

    /** Extra guns for a point with a fort, and its ring once. */
    static int guns(int f, int point) { for (Commander.Army a : Commander.armies()) if (a.f == f && a.forts.contains(point)) return 2; return 0; }

    static void ring(ServerWorld w, int f, int point, BlockPos at) {
        for (Commander.Army a : Commander.armies()) if (a.f == f && a.forts.contains(point) && a.ringed.add(point)) { barricade(w, f, at, 16); gg.dowcraft.apoc.Apocalypse.LOG.info("{} walls in a point at {}", Commander.race(a), at.toShortString()); }
    }

    // ---- minefields

    private static void lay(ServerWorld w, Commander.Army a) {
        a.mines.removeIf(m -> m.laid && m.left.isEmpty());
        for (Mines m : a.mines) {
            if (m.laid || !w.isChunkLoaded(m.at)) continue;
            var p = w.getClosestPlayer(m.at.getX(), 64, m.at.getZ(), 500, false);
            if (p != null && Math.hypot(p.getX() - m.at.getX(), p.getZ() - m.at.getZ()) < 45) continue;
            m.laid = true;
            for (int i = 0; i < 40 && m.left.size() < 9; i++) {
                BlockPos q = DowWorld.surface(w, m.at.getX() + rnd.nextInt(19) - 9, m.at.getZ() + rnd.nextInt(19) - 9);
                if (!w.getBlockState(q).isReplaceable() || !w.getFluidState(q).isEmpty() || !w.getBlockState(q.down()).isSideSolidFullSquare(w, q.down(), net.minecraft.util.math.Direction.UP) || m.left.stream().anyMatch(o -> o.isWithinDistance(q, 3))) continue;
                w.setBlockState(q, Blocks.STONE_PRESSURE_PLATE.getDefaultState(), 2);
                m.left.add(q);
            }
        }
    }

    /** Five times a second, only for fields somebody could be standing in. */
    static void mines(ServerWorld w) {
        for (Commander.Army a : Commander.armies()) for (Mines m : a.mines) {
            if (!m.laid || !w.isChunkLoaded(m.at) || w.getClosestPlayer(m.at.getX(), 64, m.at.getZ(), 400, false) == null) continue;
            for (BlockPos q : List.copyOf(m.left)) {
                if (!w.getBlockState(q).isOf(Blocks.STONE_PRESSURE_PLATE)) { m.left.remove(q); continue; } // dug up
                if (w.getRandom().nextInt(60) == 0) w.spawnParticles(ParticleTypes.SMOKE, q.getX() + 0.5, q.getY() + 0.1, q.getZ() + 0.5, 1, 0, 0, 0, 0);
                LivingEntity foot = null;
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, new Box(q).expand(0.6, 0.8, 0.6), e -> e.isAlive() && !e.isSpectator())) {
                    int f = e instanceof net.minecraft.server.network.ServerPlayerEntity p ? p.isCreative() ? -1 : DowWorld.playerFaction(p) : of(e.getUuid());
                    if (f >= 0 && f != a.f && !Commander.friendly(a.f, f)) foot = e;
                }
                if (foot == null) continue;
                m.left.remove(q);
                w.setBlockState(q, Blocks.AIR.getDefaultState());
                w.createExplosion(null, q.getX() + 0.5, q.getY() + 0.3, q.getZ() + 0.5, 2.2f, net.minecraft.world.World.ExplosionSourceType.NONE);
            }
        }
    }

    private static int of(UUID u) { Census.Rec r = Census.get(u); return r == null ? -1 : r.faction; }
}
