package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.Placement;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PlantBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.Heightmap;

/**
 * Makes enemy land feel owned. Points they hold get a listening post, a garrison and later a turret; the ground around their bases slowly
 * turns into what suits them; you are told when you cross the line. The nearest enemy bases also stay loaded, so they live on while nobody
 * is there, the way they would with a player standing in them.
 */
public final class Territory {
    private static final Random rnd = new Random();
    private static final Set<Long> awake = new HashSet<>();
    private static final Map<UUID, String> inside = new HashMap<>();
    private static final Map<UUID, Long> told = new HashMap<>();
    private static final Map<Integer, Long> manned = new HashMap<>();

    private static final Map<String, Block[]> GROUND = Map.of(
        "necrons", new Block[] {Blocks.COBBLED_DEEPSLATE, Blocks.TUFF, Blocks.BLACK_CONCRETE_POWDER, Blocks.DEEPSLATE},
        "chaos", new Block[] {Blocks.NETHERRACK, Blocks.CRIMSON_NYLIUM, Blocks.SOUL_SOIL, Blocks.NETHERRACK},
        "orks", new Block[] {Blocks.COARSE_DIRT, Blocks.MUD, Blocks.ROOTED_DIRT, Blocks.GRAVEL},
        "eldar", new Block[] {Blocks.MOSS_BLOCK, Blocks.CALCITE, Blocks.MOSS_BLOCK, Blocks.SMOOTH_QUARTZ},
        "tau", new Block[] {Blocks.SMOOTH_SANDSTONE, Blocks.WHITE_TERRACOTTA, Blocks.SANDSTONE, Blocks.TERRACOTTA},
        "guard", new Block[] {Blocks.COARSE_DIRT, Blocks.GRAVEL, Blocks.PACKED_MUD, Blocks.COARSE_DIRT},
        "space_marines", new Block[] {Blocks.STONE, Blocks.GRAVEL, Blocks.ANDESITE, Blocks.STONE_BRICKS},
        "sisters", new Block[] {Blocks.CALCITE, Blocks.POLISHED_ANDESITE, Blocks.GRAVEL, Blocks.DIORITE},
        "dark_eldar", new Block[] {Blocks.BLACKSTONE, Blocks.SOUL_SAND, Blocks.GILDED_BLACKSTONE, Blocks.BLACKSTONE});

    private static int turn;

    private Territory() {}

    public static void clear() { awake.clear(); inside.clear(); told.clear(); manned.clear(); }

    /** True where a base is being kept running with nobody near. */
    public static boolean awake(BlockPos p) { return awake.contains(key(p)); }
    private static long key(BlockPos p) { return ((long) (p.getX() >> 4) << 32) ^ (p.getZ() >> 4 & 0xffffffffL); }

    /** Once a second, in the Overworld. */
    public static void tick(ServerWorld w, DowState st) {
        long now = w.getTime() / 20;
        if (now % 5 == 0) keepAwake(w, st);
        if (now % 2 == 0) enter(w, st);
        if (now % 7 == 0 && Match.settings().on(WorldOption.OUTPOSTS)) outpost(w, st, now);
        builders(w);
        if (Match.settings().on(WorldOption.ENEMY_GROUND)) ground(w, st);
    }

    // ---- bases that live on

    private static void keepAwake(ServerWorld w, DowState st) {
        awake.clear();
        int n = (int) Match.settings().get(WorldOption.LIVING_BASES);
        if (n <= 0 || w.getPlayers().isEmpty()) return;
        List<DowState.Base> l = new ArrayList<>();
        for (int i = 0; i < st.bases.size(); i++) { DowState.Base b = st.bases.get(i); if (!b.defeated && !Outer.nether(i)) l.add(b); }
        l.sort(Comparator.comparingDouble(b -> near(w, b.pos)));
        for (DowState.Base b : l) {
            if (n-- <= 0 || near(w, b.pos) > 3000) break;
            Mapped.wake(w, b.pos, 6);
            awake.add(key(b.pos));
        }
    }

    private static double near(ServerWorld w, BlockPos p) {
        double d = Double.MAX_VALUE;
        for (ServerPlayerEntity q : w.getPlayers()) d = Math.min(d, Math.hypot(q.getX() - p.getX(), q.getZ() - p.getZ()));
        return d;
    }

    // ---- crossing the line

    private static void enter(ServerWorld w, DowState st) {
        for (ServerPlayerEntity p : w.getPlayers()) {
            int mine = DowWorld.playerFaction(p);
            if (mine < 0 || p.isSpectator()) continue;
            String at = "";
            int who = -1, army = 0;
            double best = 1;
            for (int i = 0; i < st.bases.size(); i++) {
                DowState.Base b = st.bases.get(i);
                double d = Math.hypot(p.getX() - b.pos.getX(), p.getZ() - b.pos.getZ()) / 130;
                if (!b.defeated && !Outer.nether(i) && b.faction != mine && d < best) { best = d; who = b.faction; army = b.army; at = "b" + i; }
            }
            if (who < 0) for (DowState.Point q : st.points) {
                double d = Math.hypot(p.getX() - q.pos.getX(), p.getZ() - q.pos.getZ()) / 50;
                if (q.owner >= 0 && q.owner != mine && d < best) { best = d; who = q.owner; army = q.ownerArmy; at = "p" + q.number; }
            }
            String was = inside.put(p.getUuid(), at);
            if (who < 0 || at.equals(was) || w.getTime() - told.getOrDefault(p.getUuid(), -9999L) < 1200) continue;
            told.put(p.getUuid(), w.getTime());
            boolean friend = Commander.allies(mine, who);
            Hud.title(p, at.startsWith("b") ? "Enemy territory".replace("Enemy", friend ? "Allied" : "Enemy") : friend ? "Allied outpost" : "Enemy outpost", DowWorld.armyLabel(who, army), friend ? Formatting.GREEN : Formatting.RED);
        }
    }

    // ---- outposts on their points

    private static void outpost(ServerWorld w, DowState st, long now) {
        // the next call begins where this one stopped, or two points that can't get on would keep all others waiting
        int n = st.points.size(), served = 0;
        for (int k = 0, first = n == 0 ? 0 : turn % n; k < n; k++) {
            int i = (first + k) % n;
            if (serve(w, st, now, i) && ++served >= 3) { turn = i + 1; return; }
        }
        turn = 0;
    }

    /** One point: a post, guns, then men. False if there is nothing to do there now. */
    private static boolean serve(ServerWorld w, DowState st, long now, int i) {
        DowState.Point p = st.points.get(i);
        if (Boolean.getBoolean("apoc.test") && i == Commander.trialPoint) gg.dowcraft.apoc.Apocalypse.LOG.info("[test] WITS point owner {} loaded {} leads {}", p.owner, w.isChunkLoaded(p.pos), Commander.leads(p.owner));
        if (p.owner < 0 || WorldMaker.planned(p.pos) || !w.isChunkLoaded(p.pos) || !Commander.leads(p.owner)) return false;
        double close = near(w, p.pos);
        if (Boolean.getBoolean("apoc.test") && i == Commander.trialPoint) gg.dowcraft.apoc.Apocalypse.LOG.info("[test] WITS post close {} attacked {} {} manned {} base {}", close, p.attacker, p.progress, now - manned.getOrDefault(i, -9999L), Commander.baseNear(st, p.owner, p.pos));
        // nobody should see a garrison pop up, and a point under attack gets no miracles
        if (close < 45 || close > 190 || p.attacker >= 0 && p.progress > 0 || now - manned.getOrDefault(i, -9999L) < 90) return false;
        Box box = new Box(p.pos).expand(26, 30, 26);
        List<StructureEntity> have = w.getEntitiesByClass(StructureEntity.class, box, s -> s.owner() == null && !s.isWall());
        for (StructureEntity s : have) if (s.faction() != p.owner && st.bases.stream().noneMatch(b -> !b.defeated && b.pos.isWithinDistance(s.getBlockPos(), 60))) s.discard();
        boolean post = have.stream().anyMatch(s -> s.isAlive() && s.faction() == p.owner && s.row().kind().equals("listening_post"));
        long guns = have.stream().filter(s -> s.isAlive() && s.faction() == p.owner && s.row().kind().equals("turret")).count();
        int tier = Commander.tier(p.owner), more = Commander.guns(p.owner, i);
        if (post && more > 0) Commander.ring(w, p.owner, i, p.pos);
        int base = Commander.baseNear(st, p.owner, p.pos);
        if (base < 0) return false;
        // a builder walks out from their base and puts it up piece by piece; nothing appears out of thin air
        boolean site = have.stream().anyMatch(s -> s.isAlive() && s.faction() == p.owner && !s.built());
        if (site) {
            if (w.getEntitiesByClass(gg.dowcraft.entity.WorkerEntity.class, new Box(p.pos).expand(140), k -> k.owner() == null && k.faction() == p.owner && k.getCommandTags().contains("apoc_outpost") && k.getCommandTags().contains("apoc_at" + i)).isEmpty() && Commander.spend(p.owner, 50, 0)) {
                BlockPos from = road(w, st, p, base);
                var builder = DowWorld.spawnWorker(w, p.owner, p.ownerArmy, null, -2 - i, from, p.pos);
                if (builder != null) { builder.addCommandTag("apoc_outpost"); builder.addCommandTag("apoc_at" + i); }
            }
            manned.put(i, now - 60);
            return true;
        }
        if (!post) { boolean paid = Commander.spend(p.owner, 100, 0); if (Boolean.getBoolean("apoc.test") && i == Commander.trialPoint) gg.dowcraft.apoc.Apocalypse.LOG.info("[test] WITS post paid {} at {}", paid, p.pos); if (paid) put(w, p, "listening_post", 7, -2 - i); manned.put(i, now - 80); return true; }
        if (guns < (tier >= 5 ? 2 : tier >= 3 ? 1 : 0) + more) { if (Commander.spend(p.owner, 100, 60)) put(w, p, "turret", 11, -2 - i); manned.put(i, now - 80); return true; }
        int men = w.getEntitiesByClass(WarriorEntity.class, box, s -> s.owner() == null && s.faction() == p.owner).size(), want = Math.min(8, 2 + tier);
        if (men >= want) return false;
        Sheets.RoleRow r = Commander.footman(p.owner);
        if (r == null || !Commander.spend(p.owner, 60, 0)) return false;
        for (int k = men; k < want; k++) {
            WarriorEntity s = DowCraft.WARRIOR.create(w);
            if (s == null) break;
            BlockPos at = road(w, st, p, base).add(rnd.nextInt(5) - 2, 0, rnd.nextInt(5) - 2);
            at = DowWorld.surface(w, at.getX(), at.getZ());
            s.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, rnd.nextInt(360), 0);
            s.setup(p.owner, p.ownerArmy, DowData.localSlot(r), null);
            BlockPos stand = p.pos.add(rnd.nextInt(15) - 7, 0, rnd.nextInt(15) - 7);
            s.setHome(stand);
            s.setObjective(stand);
            s.addCommandTag("apoc_garrison");
            w.spawnEntity(s);
        }
        manned.put(i, now);
        return true;
    }

    /** A spot on the way from their base, far enough that nobody sees them set out. */
    private static BlockPos road(ServerWorld w, DowState st, DowState.Point p, int base) {
        BlockPos b = st.bases.get(base).pos;
        double dx = b.getX() - p.pos.getX(), dz = b.getZ() - p.pos.getZ(), d = Math.max(1, Math.hypot(dx, dz));
        for (int k = (int) Math.min(56, d); k > 16; k -= 8) { BlockPos at = new BlockPos(p.pos.getX() + (int) (dx / d * k), 64, p.pos.getZ() + (int) (dz / d * k)); if (w.isChunkLoaded(at)) return DowWorld.surface(w, at.getX(), at.getZ()); }
        return DowWorld.surface(w, p.pos.getX() + 10, p.pos.getZ() + 10);
    }

    /** Outpost builders walk to their site and put it up with their own hands, about 40 seconds a building. */
    private static void builders(ServerWorld w) {
        // cliffs and slopes keep builders from some sites: they hand things up from where they stand, and slowly get there anyway
        Set<StructureEntity> open = new HashSet<>();
        for (var p : w.getPlayers()) open.addAll(w.getEntitiesByClass(StructureEntity.class, p.getBoundingBox().expand(200, 200, 200), x -> x.isAlive() && x.owner() == null && !x.isWall() && !x.built()));
        for (StructureEntity x : open) {
            double d = 999;
            for (var k : w.getEntitiesByClass(gg.dowcraft.entity.WorkerEntity.class, x.getBoundingBox().expand(110, 90, 110), k -> k.isAlive() && k.owner() == null && k.faction() == x.faction()))
                d = Math.min(d, Math.max(0, Math.hypot(k.getX() - x.getX(), k.getZ() - x.getZ()) - x.footprint() / 2));
            if (d < 999) x.build(d < 14 ? 0.012f : x.part().equals("hq") ? 0.004f : 0.0025f);
        }
        for (var p : w.getPlayers()) for (var k : w.getEntitiesByClass(gg.dowcraft.entity.WorkerEntity.class, p.getBoundingBox().expand(200, 200, 200), k -> k.owner() == null && k.getCommandTags().contains("apoc_outpost"))) {
            StructureEntity s = w.getEntitiesByClass(StructureEntity.class, k.getBoundingBox().expand(110, 60, 110), x -> x.isAlive() && x.owner() == null && x.faction() == k.faction() && !x.built() && !x.isWall() && x.base() <= -2)
                .stream().min(java.util.Comparator.comparingDouble(k::squaredDistanceTo)).orElse(null);
            if (s == null) continue;
            Box b = s.getBoundingBox();
            double dx = Math.max(0, Math.max(b.minX - k.getX(), k.getX() - b.maxX)), dz = Math.max(0, Math.max(b.minZ - k.getZ(), k.getZ() - b.maxZ)), d = Math.hypot(dx, dz);
            if (d < 5) {
                k.getLookControl().lookAt(s);
                k.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                s.build(0.025f);
                w.spawnParticles(net.minecraft.particle.ParticleTypes.CRIT, s.getX() + rnd.nextFloat() * 3 - 1.5, s.getY() + 1 + rnd.nextFloat(), s.getZ() + rnd.nextFloat() * 3 - 1.5, 4, 0.2, 0.2, 0.2, 0.1);
            } else {
                double full = Math.hypot(s.getX() - k.getX(), s.getZ() - k.getZ()), f = Math.min(1, 20 / full);
                BlockPos at = DowWorld.surface(w, (int) (k.getX() + (s.getX() - k.getX()) * f), (int) (k.getZ() + (s.getZ() - k.getZ()) * f));
                k.getNavigation().startMovingTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 1.1);
                // water in the way: he wades and swims across, straight at the site
                int nx = (int) Math.floor(k.getX() + (s.getX() - k.getX()) / full * 1.5), nz = (int) Math.floor(k.getZ() + (s.getZ() - k.getZ()) / full * 1.5), top = w.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, nx, nz);
                if ((k.isTouchingWater() || !w.getFluidState(new BlockPos(nx, top - 1, nz)).isEmpty()) && Math.abs(top - k.getY()) < 4) { k.getNavigation().stop(); k.setVelocity((s.getX() - k.getX()) / full * 0.35, Math.max(k.getVelocity().y, 0.12), (s.getZ() - k.getZ()) / full * 0.35); k.velocityModified = true; if (k.squaredDistanceTo(nx, top, nz) < 9) k.requestTeleport(nx + 0.5, top - 0.3, nz + 0.5); }
            }
        }
    }

    private static void put(ServerWorld w, DowState.Point p, String kind, int away, int base) {
        String race = Sheets.FACTIONS.get(p.owner).id();
        Sheets.PartRow r = Sheets.PARTS.stream().filter(x -> x.faction().equals(race) && x.kind().equals(kind)).findFirst().orElse(null);
        if (r == null) return;
        float wide = Placement.width(r.size());
        // hills and shores: look further out each time, and in the end build on piles in the water
        for (int t = 0; t < 44; t++) {
            boolean piles = t >= 32;
            double a = rnd.nextDouble() * Math.PI * 2, d = away + wide / 2 + (piles ? 0 : t * 0.5);
            int x = p.pos.getX() + (int) (Math.cos(a) * d), z = p.pos.getZ() + (int) (Math.sin(a) * d);
            BlockPos at = piles ? new BlockPos(x, w.getTopY(net.minecraft.world.Heightmap.Type.WORLD_SURFACE, x, z), z) : DowWorld.surface(w, x, z);
            if (t == 43 && Boolean.getBoolean("apoc.test")) gg.dowcraft.apoc.Apocalypse.LOG.info("[test] WITS no place for {}: {} loaded {} fluid {} size {} kin {}", r.id(), at, w.isChunkLoaded(at), w.getFluidState(at.down()), wide, w.getEntitiesByClass(StructureEntity.class, new Box(at).expand(wide / 2 + 1, 4, wide / 2 + 1), q -> true).size());
            if (!w.isChunkLoaded(at) || !piles && (Math.abs(at.getY() - p.pos.getY()) > 5 + t / 4 || !w.getFluidState(at.down()).isEmpty()) || !w.getEntitiesByClass(StructureEntity.class, new Box(at).expand(wide / 2 + 1, 4, wide / 2 + 1), s -> true).isEmpty()) continue;
            if (piles) {
                int r0 = (int) Math.ceil(wide / 2) + 1;
                BlockState stone = gg.dowcraft.apoc.plan.Houses.stone(p.owner);
                for (int i = -r0; i <= r0; i++) for (int k = -r0; k <= r0; k++) for (int y = 1; y <= 14; y++) { BlockPos q = new BlockPos(x + i, at.getY() - y, z + k); if (y > 1 && !((i + r0) % 4 == 0 && (k + r0) % 4 == 0)) break; if (!w.getBlockState(q).isReplaceable() && w.getFluidState(q).isEmpty()) break; w.setBlockState(q, stone, 2); }
            } else DowWorldCalls.foundation(w, p.owner, at, wide);
            DowWorld.spawnStructure(w, p.owner, p.ownerArmy, r.id(), at, (float) Math.toDegrees(Math.atan2(at.getZ() - p.pos.getZ(), at.getX() - p.pos.getX())) - 90, 0.02f, null, base);
            return;
        }
    }

    // ---- the ground itself

    private static void ground(ServerWorld w, DowState st) {
        for (int i = 0; i < st.bases.size(); i++) {
            DowState.Base b = st.bases.get(i);
            if (b.defeated || Outer.nether(i) || WorldMaker.planned(b.pos) || !w.isChunkLoaded(b.pos)) continue;
            Block[] to = GROUND.get(Sheets.FACTIONS.get(b.faction).id());
            if (to == null) continue;
            int r = Math.min(64, 26 + Commander.tier(b.faction) * 7);
            for (int k = 0; k < 14; k++) {
                double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * r;
                turn(w, b.pos.getX() + (int) (Math.cos(a) * d), b.pos.getZ() + (int) (Math.sin(a) * d), d / r, to);
            }
        }
    }

    private static void turn(ServerWorld w, int x, int z, double out, Block[] to) {
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return;
        BlockPos p = new BlockPos(x, w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
        BlockState s = w.getBlockState(p);
        // patches, not a carpet: a smooth noise decides where
        double n = Math.sin(x * 0.21 + Math.cos(z * 0.13) * 2) + Math.sin(z * 0.19 + Math.cos(x * 0.11) * 2);
        if (n < -0.6 + out * 1.9) return;
        if (!(s.isOf(Blocks.GRASS_BLOCK) || s.isOf(Blocks.DIRT) || s.isOf(Blocks.PODZOL) || s.isOf(Blocks.SAND) || s.isOf(Blocks.RED_SAND) || s.isOf(Blocks.MYCELIUM))) return;
        BlockPos up = p.up();
        BlockState o = w.getBlockState(up);
        if (o.getBlock() instanceof PlantBlock) w.breakBlock(up, false);
        else if (!o.isAir() && !o.isOf(Blocks.SNOW)) return;
        w.setBlockState(p, to[Math.floorMod((int) Math.floor((n + 2) * 5), to.length)].getDefaultState(), 2);
    }
}
