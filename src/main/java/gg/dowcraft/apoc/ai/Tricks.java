package gg.dowcraft.apoc.ai;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Heavy;
import gg.dowcraft.apoc.world.Hud;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Outer;
import gg.dowcraft.apoc.world.WorldMaker;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.Heightmap;

/** The General's bag of tricks: ways to attack people other than walking up to the front door. */
final class Tricks {
    /** Waits in cover and holds its fire. */
    static final String LURK = "apoc_lurk";
    private static final int DEEP = 11;
    private static final Random rnd = new Random();

    private Tricks() {}

    /** Whether commanders have a character, or all play like UA's Apex AI. */
    static boolean character() { return (int) Match.settings().get(WorldOption.CHARACTER) > 0; }
    static int wits() { return 1 + (int) Match.settings().get(WorldOption.WITS); }

    /** What this army can do with these squads, by how clever enemies may be. */
    static List<String> can(Commander.Army a, List<Commander.Team> ready, boolean onBase) {
        List<String> l = new ArrayList<>(List.of("front"));
        long foot = ready.stream().filter(t -> !t.vehicle).count();
        int wits = wits();
        if (wits >= 2) { l.add("night"); l.add("flank"); }
        if (wits >= 3 && ready.size() >= 4) { l.add("pincer"); l.add("feint"); }
        if (wits >= 2 && ready.size() >= 2) l.add("sting");
        if (wits >= 3 && ready.size() >= 6) { l.add("wave"); l.add("wreckers"); }
        if (wits >= 4 && onBase && foot >= 2) l.add("tunnel");
        // UA's Apex AI does this too, so it takes no special wits
        if (ready.stream().filter(t -> gate(a, t) != null).count() >= 2) l.add("strike");
        // T61: tricks that exist because this is Minecraft, and the usual ones of war
        String race = Commander.race(a);
        long cars = ready.size() - foot;
        if (wits >= 2 && ready.size() >= 2 && java.util.Set.of("guard", "space_marines", "tau", "sisters").contains(race)) l.add("ridge");
        if (java.util.Set.of("dark_eldar", "daemons", "necrons").contains(race)) l.add("dusk");
        if (race.equals("tyranids") && foot >= 2 && onBase) l.add("burrow");
        if (wits >= 2 && ready.stream().anyMatch(Tricks::flies)) l.add("airraid");
        if (wits >= 2 && ready.size() >= 2 && java.util.Set.of("eldar", "dark_eldar", "tau", "orks").contains(race)) l.add("hitrun");
        if (wits >= 3 && foot >= 2 && ready.stream().anyMatch(t -> t.vehicle && gg.dowcraft.apoc.kit.Hold.room(ebps(t)) >= 2)) l.add("drop");
        if (wits >= 2 && ready.stream().filter(Tricks::jumps).count() >= 2) l.add("leap");
        if (gg.dowcraft.apoc.world.Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.FIRE) && java.util.Set.of("orks", "chaos", "sisters").contains(race) && ready.stream().anyMatch(Tricks::burns)) l.add("torch");
        if (wits >= 3 && cars >= 2 && java.util.Set.of("guard", "space_marines", "orks").contains(race)) l.add("siege");
        if (wits >= 3 && foot >= 2 && !java.util.Set.of("tyranids", "daemons").contains(race)) l.add("bridge");
        Ways.more(race, l, foot, onBase);
        return l;
    }

    private static boolean flies(Commander.Team t) { return t.vehicle && gg.dowcraft.Sheets.FLIGHT.stream().anyMatch(x -> x.kind().equals(gg.dowcraft.Sheets.VEHICLES.get(t.row).kind())); }
    private static boolean jumps(Commander.Team t) { return !t.vehicle && gg.dowcraft.Sheets.ROLES.get(t.row).ability().equals("jump_pack"); }
    private static boolean burns(Commander.Team t) { return !t.vehicle && ebps(t).matches(".*(flam|burna|immolat|dominion|retributor|inferno).*"); }

    /** Only these squads go on the mission (the others it took are free again). False, and nothing changed, when there are none. */
    private static boolean only(Commander.Army a, Commander.Mission m, java.util.function.Predicate<Commander.Team> who, int most) {
        List<Commander.Team> l = a.teams.stream().filter(q -> (q.mission < 0 || q.mission == m.id) && q.alive > 0 && who.test(q)).sorted((q, z) -> Double.compare(z.value, q.value)).limit(most).toList();
        if (l.isEmpty()) return false;
        for (Commander.Team q : a.teams) if (q.mission == m.id) q.mission = -1;
        for (Commander.Team q : l) q.mission = m.id;
        m.sent = Commander.value(a, m);
        return true;
    }

    /** The highest dry ground 40 to 60 blocks from the target that looks down on it by 6 blocks or more; null when the land is flat or not loaded. */
    static BlockPos ridge(ServerWorld w, BlockPos goal) {
        BlockPos best = null;
        for (int ring = 40; ring <= 60; ring += 20) for (int i = 0; i < 12; i++) {
            int x = goal.getX() + (int) (Math.cos(i * Math.PI / 6) * ring), z = goal.getZ() + (int) (Math.sin(i * Math.PI / 6) * ring);
            if (!w.isChunkLoaded(new BlockPos(x, 64, z))) continue;
            int y = w.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (!w.getFluidState(new BlockPos(x, y - 1, z)).isEmpty()) continue;
            if (y >= goal.getY() + 6 && (best == null || y > best.getY())) best = new BlockPos(x, y, z);
        }
        return best;
    }

    static final String WORDS = "bridge: straight at them, laying planks over water and gaps; ridge: guns onto high ground above them first; dusk: wait for night and strike then; burrow: come up from below; airraid: only aircraft, one pass; hitrun: three quick raids from different sides; drop: carried round to the far side; leap: only jump troops, over the walls; torch: flamers first; siege: stand off and shell them, then storm; front: straight at them; sting: small quick raids that leave again; wave: three waves one after another; wreckers: tanks first to open the walls, then infantry; night: wait for darkness; flank: come from the side; pincer: two halves from two sides at once; feint: a few squads draw them off, the rest hits from behind; strike: deep strike right beside them; tunnel: infantry digs under their walls and comes up in the base";

    private static String ebps(Commander.Team t) { return t.vehicle ? gg.dowcraft.Sheets.VEHICLES.get(t.row).ebps() : gg.dowcraft.Sheets.ROLES.get(t.row).ebps(); }
    static gg.dowcraft.apoc.kit.Strike.Gate gate(Commander.Army a, Commander.Team t) { return gg.dowcraft.apoc.kit.Strike.army(a.f, a.built.keySet(), ebps(t)); }

    /** From the sky, the Warp or a teleporter: whoever may deep strike lands beside the target, a little way out so that they can form up. */
    private static boolean drop(ServerWorld w, DowState st, Commander.Army a, int enemy, int point, BlockPos from, BlockPos goal, int squads) {
        List<Commander.Team> l = a.teams.stream().filter(t -> t.mission < 0 && t.alive > 0 && gate(a, t) != null).sorted((x, y) -> Double.compare(y.value, x.value)).limit(Math.max(2, squads)).toList();
        if (l.isEmpty()) return false;
        gg.dowcraft.apoc.kit.Strike.Gate g = gate(a, l.get(0));
        double far = gg.dowcraft.apoc.kit.Strike.far(g), d = Commander.flat(from, goal);
        if (far > 0 && d > far || far == 0 && (int) Match.settings().get(WorldOption.GLOBAL_REACH) == 2 && d > 330) return false;
        Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, 1);
        if (m == null) return false;
        for (Commander.Team t : a.teams) if (t.mission == m.id) t.mission = -1;
        for (Commander.Team t : l) if (gate(a, t) != null && gate(a, t).way().equals(g.way())) t.mission = m.id;
        m.sent = Commander.value(a, m);
        m.trick = "strike";
        double weak = wits() >= 2 && point < 0 ? Habits.weak(st, enemy, from) : 999;
        BlockPos at = around(from, goal, weak < 900 ? weak + rnd.nextInt(30) - 15 : rnd.nextInt(300) - 150, point < 0 ? 42 : 20);
        for (int i = 0; i < 8 && w.isChunkLoaded(at) && !WorldMaker.flat(w, at.getX(), at.getZ(), 6); i++) at = around(from, goal, rnd.nextInt(360), 36 + i * 3);
        m.x = at.getX(); m.z = at.getZ();
        m.via = at;
        m.here = true;
        m.hold = (int) Math.max(3, Math.min(12, g.delay()));
        m.gate = g;
        if (w.isChunkLoaded(at)) gg.dowcraft.apoc.kit.Strike.herald(w, g, at, m.hold * 20);
        return true;
    }

    /** An attack on people. The trick is the General's choice, or one that has worked for this race. */
    static void attack(ServerWorld w, DowState st, Commander.Army a, int enemy, int point, BlockPos goal, int squads) {
        List<Commander.Team> ready = new ArrayList<>(a.teams.stream().filter(t -> t.mission < 0 && t.alive > 0).toList());
        List<String> can = Ways.shy(Commander.race(a), can(a, ready, point < 0));
        String liked = Ways.trick(Commander.race(a), can, new java.util.Random());
        String t = a.plan != null && can.contains(a.plan.trick) ? a.plan.trick : liked != null ? liked : Genes.pick(Commander.race(a), can, a.genes.sly(), wits() >= 2);
        BlockPos from = Commander.home(st, a, goal);
        if (from == null) return;
        if (t.equals("strike") && drop(w, st, a, enemy, point, from, goal, squads)) return;
        switch (t) {
            case "night" -> { Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, squads); if (m != null) { m.trick = t; m.via = around(from, goal, 0, 210); m.hold = 900; m.dark = true; } }
            case "flank" -> { Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, squads); if (m != null) { m.trick = t; double k = Habits.weak(st, enemy, from); m.via = around(from, goal, point < 0 && k < 900 ? k : rnd.nextBoolean() ? 100 : -100, 180); } }
            // in, break something, out again before help comes, and once more from another side
            case "sting" -> {
                int side = rnd.nextInt(360);
                for (int i = 0; i < 2; i++) {
                    Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, Math.min(2, squads / 3)));
                    if (m == null) break;
                    m.trick = t; m.via = around(from, goal, side + 140 * i, 120); m.hold = 20 + 90 * i;
                }
            }
            // three waves on the same spot: the second finds the guns turned, the third finds them empty
            case "wave" -> {
                int side = rnd.nextInt(100) - 50;
                for (int i = 0; i < 3; i++) {
                    Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads / 3));
                    if (m == null) break;
                    m.trick = t; m.via = around(from, goal, side, 170); m.hold = 30 + 45 * i;
                }
            }
            // guns and tanks first, to open the walls; the men follow when they are through
            case "wreckers" -> {
                List<Commander.Team> cars = a.teams.stream().filter(q -> q.mission < 0 && q.alive > 0 && q.vehicle).sorted((q, z) -> Double.compare(z.value, q.value)).limit(4).toList();
                Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, 1), y = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads - 1));
                if (m != null) {
                    if (!cars.isEmpty()) { for (Commander.Team q : a.teams) if (q.mission == m.id) q.mission = -1; for (Commander.Team q : cars) if (q.mission < 0 || y != null && q.mission == y.id) q.mission = m.id; m.sent = Commander.value(a, m); }
                    m.trick = t;
                }
                if (y != null) { y.trick = t; y.via = around(from, goal, rnd.nextInt(60) - 30, 150); y.hold = 70; }
            }
            case "pincer" -> {
                Commander.Mission x = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads / 2)), y = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads - squads / 2));
                if (x == null) return;
                x.trick = t; x.via = around(from, goal, 80, 180);
                if (y != null) { y.trick = t; y.via = around(from, goal, -80, 180); x.twin = y.id; y.twin = x.id; x.hold = y.hold = 240; }
            }
            case "feint" -> {
                Commander.Mission bait = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads / 4), true), y = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads - squads / 4));
                if (bait != null) bait.trick = "bait";
                if (y != null) { y.trick = t; y.via = around(from, goal, 170, 190); y.hold = 60; if (bait != null) y.twin = bait.id; }
            }
            case "tunnel" -> {
                Commander.Mission m = Commander.send(w, st, a, Commander.Kind.CAPTURE, enemy, -1, goal, Math.min(4, squads)); // CAPTURE sends infantry only
                if (m != null) { m.kind = Commander.Kind.ATTACK; m.trick = t; m.via = around(from, goal, rnd.nextInt(60) - 30, 95); }
            }
            // guns and tanks onto the high ground above them; the rest comes from the front half a minute later
            case "ridge" -> {
                BlockPos high = ridge(w, goal);
                Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads / 2)), y = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads - squads / 2));
                if (m != null) { only(a, m, q -> q.vehicle, 4); m.trick = t; m.via = high != null ? high : around(from, goal, 0, 60); m.hold = 30; }
                if (y != null) { y.trick = t; y.hold = 60; }
            }
            case "dusk" -> { Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, squads); if (m != null) { m.trick = t; m.via = around(from, goal, rnd.nextInt(120) - 60, 200); m.hold = 1200; m.dark = true; } }
            case "burrow" -> {
                Commander.Mission m = Commander.send(w, st, a, Commander.Kind.CAPTURE, enemy, -1, goal, Math.min(5, squads));
                if (m != null) { m.kind = Commander.Kind.ATTACK; m.trick = "tunnel"; m.via = around(from, goal, rnd.nextInt(360), 60); }
            }
            case "airraid" -> { Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, squads); if (m != null) { if (only(a, m, Tricks::flies, 6)) m.trick = "sting"; else m.trick = "front"; } }
            case "hitrun" -> {
                int side = rnd.nextInt(360);
                for (int i = 0; i < 3; i++) {
                    Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, Math.min(2, squads / 3)));
                    if (m == null) break;
                    m.trick = "sting"; m.via = around(from, goal, side + 120 * i, 120); m.hold = 20 + 90 * i;
                }
            }
            case "drop" -> { Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, squads); if (m != null) { m.trick = t; double k = Habits.weak(st, enemy, from); m.via = around(from, goal, k < 900 ? k : 180, 220); } }
            case "bridge" -> { Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, squads); if (m != null) { m.trick = t; m.via = null; } }
            case "leap" -> { Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, squads); if (m != null) { only(a, m, Tricks::jumps, 6); m.trick = t; } }
            case "torch" -> {
                Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, 1), y = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads - 1));
                if (m != null) { only(a, m, Tricks::burns, 3); m.trick = t; }
                if (y != null) { y.trick = t; y.via = around(from, goal, rnd.nextInt(60) - 30, 150); y.hold = 60; }
            }
            case "siege" -> {
                Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads / 2)), y = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, Math.max(1, squads - squads / 2));
                if (m != null) { only(a, m, q -> q.vehicle, 4); m.trick = t; m.via = around(from, goal, 0, 70); m.hold = 20; }
                if (y != null) { y.trick = t; y.via = around(from, goal, rnd.nextInt(40) - 20, 110); y.hold = 180; }
            }
            default -> { Commander.Mission m = Commander.send(w, st, a, Commander.Kind.ATTACK, enemy, point, goal, squads); if (m != null) m.trick = "front"; }
        }
    }

    /** "bridge": they come the straight way, and lay planks over the water and the gaps before them. 240 blocks of it at most. */
    static void bridge(ServerWorld w, Commander.Mission m) {
        if (!"bridge".equals(m.trick) || m.span >= 240) return;
        for (java.util.UUID u : m.bodies) {
            if (!(w.getEntity(u) instanceof net.minecraft.entity.LivingEntity e) || !e.isAlive() || e.getVehicle() != null) continue;
            double dx = m.goal.getX() - e.getX(), dz = m.goal.getZ() - e.getZ(), d = Math.hypot(dx, dz);
            if (d < 12) continue;
            int y = e.getBlockY() - 1;
            if (e.isTouchingWater()) y = e.getBlockY();
            for (int i = 0; i <= 3 && m.span < 240; i++) for (int side = -1; side <= 1; side++) {
                BlockPos q = BlockPos.ofFloored(e.getX() + dx / d * i - dz / d * side * 0.9, y, e.getZ() + dz / d * i + dx / d * side * 0.9);
                net.minecraft.block.BlockState b = w.getBlockState(q);
                boolean gap = b.isAir() && w.getBlockState(q.down()).isAir() && w.getBlockState(q.down(2)).isAir();
                if ((!b.getFluidState().isEmpty() || gap) && w.getBlockState(q.up()).getCollisionShape(w, q.up()).isEmpty()) { w.setBlockState(q, net.minecraft.block.Blocks.SPRUCE_PLANKS.getDefaultState()); m.span++; }
            }
        }
    }

    /** A spot this far from the goal, turned by so many degrees from where they come from. */
    static BlockPos around(BlockPos from, BlockPos goal, double turn, double far) {
        double t = Math.atan2(from.getZ() - goal.getZ(), from.getX() - goal.getX()) + Math.toRadians(turn);
        return new BlockPos(goal.getX() + (int) (Math.cos(t) * far), 64, goal.getZ() + (int) (Math.sin(t) * far));
    }

    /** At the waypoint: wait for the dark, for the other half or for the bait to be taken. True while they wait. */
    static boolean waits(ServerWorld w, Commander.Army a, Commander.Mission m) {
        if (m.hold-- <= 0) return false;
        if (m.dark) { long t = w.getTimeOfDay() % 24000; return t < 12800 || t > 22000; }
        if (m.twin < 0) return true;
        for (Commander.Mission o : a.missions) if (o.id == m.twin) return m.trick.equals("feint") ? !o.real || o.tick < 20 : o.via != null && !o.here;
        return false;
    }

    // ---- ambushes

    /** Two squads lie in wait beside a way the enemy uses: between his Headquarters and the point he goes to most likely. */
    static void ambush(ServerWorld w, DowState st, Commander.Army a, int enemy) {
        if (wits() < 3 || a.missions.stream().anyMatch(m -> m.kind == Commander.Kind.AMBUSH) || a.teams.stream().filter(t -> t.mission < 0 && !t.vehicle && t.alive > 0).count() < 4) return;
        BlockPos h = Commander.heart(st, enemy);
        if (h == null) return;
        BlockPos best = null;
        double near = 1e9;
        for (DowState.Point p : st.points) if (p.owner != a.f) {
            double d = Commander.flat(p.pos, h) * (p.owner == enemy ? 0.7 : 1) * (0.7 + rnd.nextDouble() * 0.6);
            if (Commander.flat(p.pos, h) > 90 && d < near) { near = d; best = p.pos; }
        }
        if (best == null && Boolean.getBoolean("apoc.test")) best = around(h, h, 0, 220);
        if (best == null) return;
        BlockPos at = null;
        for (int i = 0; i < 8 && at == null; i++) {
            double k = 0.4 + rnd.nextDouble() * 0.4;
            BlockPos q = new BlockPos((int) (h.getX() + (best.getX() - h.getX()) * k) + rnd.nextInt(33) - 16, 64, (int) (h.getZ() + (best.getZ() - h.getZ()) * k) + rnd.nextInt(33) - 16);
            if (Commander.flat(q, h) < 70) q = around(best, h, rnd.nextInt(30) - 15, 75);
            if (WorldMaker.flat(w, q.getX(), q.getZ(), 8)) at = q;
        }
        if (at == null) return;
        Commander.Mission m = Commander.send(w, st, a, Commander.Kind.CAPTURE, enemy, -1, at, 2);
        if (m != null) { m.kind = Commander.Kind.AMBUSH; m.trick = "ambush"; }
    }

    /** They are in place. Out of sight they are only numbers; before anybody can see the spot they stand behind trees and hills there. */
    static void lurk(ServerWorld w, DowState st, Commander.Army a, Commander.Mission m) {
        if (m.tick > 1500) { Commander.home(a, m); return; }
        PlayerEntity near = w.getClosestPlayer(m.goal.getX(), 64, m.goal.getZ(), 400, false);
        double d = near == null ? 999 : Math.hypot(near.getX() - m.goal.getX(), near.getZ() - m.goal.getZ());

        if (d < 30 || d > 110 || !w.isChunkLoaded(m.goal) || !w.shouldTickEntity(m.goal)) return;
        List<BlockPos> cover = new ArrayList<>(), open = new ArrayList<>();
        BlockPos mid = DowWorld.surface(w, m.goal.getX(), m.goal.getZ());
        for (int i = 0; i < 60; i++) {
            double t = rnd.nextDouble() * Math.PI * 2, r = 7 + rnd.nextInt(14);
            BlockPos p = DowWorld.surface(w, mid.getX() + (int) (Math.cos(t) * r), mid.getZ() + (int) (Math.sin(t) * r));
            if (!w.getFluidState(p.down()).isEmpty() || Math.abs(p.getY() - mid.getY()) > 9) continue;
            boolean hidden = !w.isSkyVisible(p.up()) || w.raycast(new net.minecraft.world.RaycastContext(mid.toCenterPos().add(0, 1.5, 0), p.toCenterPos().add(0, 1, 0), net.minecraft.world.RaycastContext.ShapeType.VISUAL, net.minecraft.world.RaycastContext.FluidHandling.NONE, net.minecraft.block.ShapeContext.absent())).getType() != net.minecraft.util.hit.HitResult.Type.MISS;
            (hidden ? cover : open).add(p);
        }
        cover.addAll(open);
        if (cover.size() < 4) { // water or a cliff: a little further on
            if (Boolean.getBoolean("apoc.test")) gg.dowcraft.apoc.Apocalypse.LOG.info("WITS no cover at {}: {} spots, water {}", mid, cover.size(), !w.getFluidState(mid.down()).isEmpty());
            if (++m.under > 6) { Commander.home(a, m); return; }
            m.goal = around(BlockPos.ORIGIN, m.goal, rnd.nextInt(360), 24);
            return;
        }
        int i = 0;
        for (Commander.Team t : Commander.with(a, m)) for (int k = 0; k < t.alive && m.bodies.size() < 24; k++, i++) {
            BlockPos p = cover.get(i % cover.size());
            Entity e = Commander.body(w, a, m, t, p);
            if (!(e instanceof WarriorEntity s)) continue;
            s.setHome(p);
            s.setObjective(p);
            s.addCommandTag(LURK);
            w.spawnEntity(s);
            m.bodies.add(s.getUuid());
        }
        m.x = m.goal.getX();
        m.z = m.goal.getZ();
        m.real = true;
        m.lurk = true;
    }

    /** They hold their fire until somebody walks into it, or shoots first. True while they lie still. */
    static boolean still(ServerWorld w, DowState st, Commander.Army a, Commander.Mission m) {
        LivingEntity prey = null;
        boolean hit = false;
        for (UUID u : m.bodies) if (w.getEntity(u) instanceof WarriorEntity s) {
            if (s.getHealth() < s.getMaxHealth() * 0.95) hit = true;
            for (Census.Rec r : Census.all()) if (r.faction == m.enemy && r.owner != null && r.live != null && r.kind != Census.Kind.BUILDING && r.live.squaredDistanceTo(s) < 13 * 13) prey = r.live;
            for (ServerPlayerEntity p : w.getPlayers(p -> !p.isSpectator() && !p.isCreative() && DowWorld.playerFaction(p) == m.enemy)) if (p.squaredDistanceTo(s) < 15 * 15) prey = p;
        }
        if (prey == null && !hit) return true;
        // where soldiers need food, the supply vehicle is worth more than the men around it
        if (gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.FOOD) > 0) for (Census.Rec r : Census.all()) if (r.faction == m.enemy && r.owner != null && r.live instanceof VehicleEntity v && gg.dowcraft.apoc.kit.Garage.support(v) && Math.hypot(r.x - m.goal.getX(), r.z - m.goal.getZ()) < 45) { prey = v; break; }
        m.lurk = false;
        m.tick = 0;
        BlockPos at = prey == null ? m.goal : prey.getBlockPos();
        for (UUID u : m.bodies) if (w.getEntity(u) instanceof WarriorEntity s) { s.removeCommandTag(LURK); s.setObjective(at); s.setHome(at); if (prey != null) s.setTarget(prey); }
        w.playSound(null, at, SoundEvents.EVENT_RAID_HORN.value(), SoundCategory.HOSTILE, 8, 0.8f);
        for (ServerPlayerEntity p : w.getPlayers(p -> p.squaredDistanceTo(at.toCenterPos()) < 60 * 60)) Hud.title(p, "Ambush!", DowWorld.armyLabel(a.f, a.look) + " lay in wait here", Formatting.RED);
        return false;
    }

    // ---- tunnels

    /** One second of digging. False once they are out and the fight is on. */
    static boolean dig(ServerWorld w, DowState st, Commander.Army a, Commander.Mission m) {
        BlockPos head = BlockPos.ofFloored(m.x, 64, m.z);
        if (!w.isChunkLoaded(head) && w.isChunkLoaded(m.goal)) { double dx = m.goal.getX() - m.x, dz = m.goal.getZ() - m.z, d = Math.max(1, Math.hypot(dx, dz)); m.x += dx / d * 2; m.z += dz / d * 2; return true; }
        if (!w.isChunkLoaded(head) || !w.isChunkLoaded(m.goal)) { m.trick = "front"; return false; } // nobody there to surprise
        for (int step = 0; step < 2; step++) {
            double dx = m.goal.getX() - m.x, dz = m.goal.getZ() - m.z, d = Math.max(0.1, Math.hypot(dx, dz));
            int x = (int) Math.floor(m.x), z = (int) Math.floor(m.z), top = ground(w, x, z);
            if (m.depth < -900) { m.depth = top; m.path.clear(); }
            boolean up = d < 14 + DEEP || m.rise;
            m.rise = up;
            double want = up ? top : top - DEEP - m.under;
            m.depth += Math.max(-1, Math.min(1, want - m.depth));
            int y = Math.max(w.getBottomY() + 6, (int) m.depth);
            if (!carve(w, x, y, z, up) && !up) {
                // something people built, or a cave wall of odd stuff: near the goal they come up here, further out they dig below it
                if (d < 34 || m.under > 24) { m.rise = true; continue; }
                m.under += 4;
                continue;
            }
            m.path.add(new BlockPos(x, y, z));
            if (m.path.size() > 16) m.path.remove(0);
            BlockPos at = new BlockPos(x, y, z);
            for (ServerPlayerEntity p : w.getPlayers()) {
                if (p.squaredDistanceTo(at.toCenterPos()) < 9 * 9 && y < top - 3) { out(w, a, m, "You broke into their tunnel!"); return true; }
                double far = Math.hypot(p.getX() - x, p.getZ() - z);
                if (step == 0 && m.tick % 3 == 0 && far < 48) {
                    w.playSound(null, x, y, z, SoundEvents.BLOCK_DEEPSLATE_BREAK, SoundCategory.BLOCKS, 3.2f, 0.6f);
                    BlockState g = w.getBlockState(new BlockPos(x, top - 1, z));
                    if (!g.isAir()) w.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, g), x + 0.5, top + 0.1, z + 0.5, 25, 1.2, 0.1, 1.2, 0.05);
                    if (!m.told && far < 40) { m.told = true; Hud.title(p, "", "The ground shakes. Somebody is digging.", Formatting.GOLD); }
                }
            }
            if (up && y >= top - 1) { out(w, a, m, "They came up out of the ground!"); return true; }
            m.x += dx / d;
            m.z += dz / d;
        }
        return true;
    }

    private static int ground(ServerWorld w, int x, int z) {
        int y = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos.Mutable p = new BlockPos.Mutable(x, y - 1, z);
        while (p.getY() > w.getBottomY() + 20 && (w.getBlockState(p).isIn(net.minecraft.registry.tag.BlockTags.LOGS) || w.getBlockState(p).isAir())) p.move(0, -1, 0);
        return p.getY() + 1;
    }

    /** Three wide, three high, only through natural ground. Water and lava at the walls are stopped up. False at something people built. */
    private static boolean carve(ServerWorld w, int x, int y, int z, boolean stairs) {
        List<BlockPos> air = new ArrayList<>();
        for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) for (int h = 0; h < (stairs ? 4 : 3); h++) {
            BlockPos p = new BlockPos(x + i, y + h, z + k);
            BlockState b = w.getBlockState(p);
            if (b.isAir()) continue;
            if (!Heavy.natural(b) && !b.isIn(net.minecraft.registry.tag.BlockTags.BASE_STONE_OVERWORLD) && b.getFluidState().isEmpty() && !b.isOf(Blocks.WALL_TORCH) && !b.isOf(Blocks.TORCH) && !(b.getBlock() instanceof net.minecraft.block.PlantBlock) && !(b.getBlock() instanceof net.minecraft.block.AbstractPlantPartBlock) && !b.isOf(Blocks.BIG_DRIPLEAF) && !b.isOf(Blocks.CLAY) && !b.isOf(Blocks.COBBLED_DEEPSLATE) && !b.isOf(Blocks.AMETHYST_BLOCK) && !b.isOf(Blocks.CALCITE) || w.getBlockEntity(p) != null) { gg.dowcraft.apoc.Apocalypse.LOG.debug("tunnel stopped by {} at {}", b, p); if (Boolean.getBoolean("apoc.test")) gg.dowcraft.apoc.Apocalypse.LOG.info("tunnel stopped by {} at {}", b, p); return false; }
            air.add(p);
        }
        for (int i = -2; i <= 2; i++) for (int k = -2; k <= 2; k++) for (int h = -1; h <= 4; h++) {
            BlockPos p = new BlockPos(x + i, y + h, z + k);
            if (!w.getFluidState(p).isEmpty()) w.setBlockState(p, Blocks.COBBLED_DEEPSLATE.getDefaultState(), 2);
        }
        for (BlockPos p : air) if (w.getBlockState(p).isOf(Blocks.COBBLED_DEEPSLATE) || !w.getBlockState(p).isAir()) w.setBlockState(p, Blocks.AIR.getDefaultState(), 2);
        for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) { BlockPos p = new BlockPos(x + i, y - 1, z + k); if (w.getBlockState(p).isAir() || w.getBlockState(p).getBlock() instanceof net.minecraft.block.FallingBlock) w.setBlockState(p, Blocks.COBBLED_DEEPSLATE.getDefaultState(), 2); }
        if (!stairs && Math.floorMod(x + z, 9) == 0) w.setBlockState(new BlockPos(x, y, z), Blocks.TORCH.getDefaultState(), 2);
        return true;
    }

    private static void out(ServerWorld w, Commander.Army a, Commander.Mission m, String how) {
        int i = 0;
        List<BlockPos> path = new ArrayList<>(m.path);
        if (path.isEmpty()) path.add(BlockPos.ofFloored(m.x, ground(w, (int) m.x, (int) m.z), m.z));
        java.util.Collections.reverse(path);
        for (Commander.Team t : Commander.with(a, m)) for (int k = 0; k < t.alive && m.bodies.size() < 36; k++, i++) {
            BlockPos p = path.get(Math.min(path.size() - 1, i / 3));
            Entity e = Commander.body(w, a, m, t, p);
            if (e == null) continue;
            e.refreshPositionAndAngles(p.getX() + 0.5 + (i % 3 - 1) * 0.7, p.getY(), p.getZ() + 0.5, 0, 0);
            w.spawnEntity(e);
            m.bodies.add(e.getUuid());
        }
        m.real = true;
        m.out = true;
        m.tick = 0;
        BlockPos at = path.get(0);
        w.createExplosion(null, at.getX(), at.getY() + 1, at.getZ(), 1.5f, net.minecraft.world.World.ExplosionSourceType.NONE);
        for (ServerPlayerEntity p : w.getPlayers(p -> p.squaredDistanceTo(at.toCenterPos()) < 120 * 120)) Hud.title(p, "Tunnel attack!", how, Formatting.RED);
    }

    // ---- forward camps

    /** A place to rest and gather close to the enemy, with a turret or two. Attacks start there, and it falls when its guns do. */
    static final class Camp { BlockPos pos; boolean stands; int enemy; int age; }

    static void camp(ServerWorld w, DowState st, Commander.Army a, int enemy) {
        if (wits() < 3 || !a.camps.isEmpty() || a.tier < 2 || a.missions.stream().anyMatch(m -> m.kind == Commander.Kind.CAMP) || a.req < 900 || a.pow < 200) return;
        BlockPos h = Commander.heart(st, enemy), from = h == null ? null : Commander.home(st, a, h);
        if (h == null || Commander.flat(h, from) < (Boolean.getBoolean("apoc.test") ? 150 : 420)) return;
        for (int i = 0; i < (Boolean.getBoolean("apoc.test") ? 40 : 6); i++) {
            BlockPos at = around(from, h, rnd.nextInt(120) - 60, 170 + rnd.nextInt(60));
            if (!WorldMaker.flat(w, at.getX(), at.getZ(), 10) || st.points.stream().anyMatch(p -> Commander.flat(p.pos, at) < 60)) continue;
            Commander.Mission m = Commander.send(w, st, a, Commander.Kind.CAPTURE, enemy, -1, at, 2);
            if (m == null) return;
            m.kind = Commander.Kind.CAMP;
            m.trick = "camp";
            a.req -= 600;
            a.pow -= 150;
            return;
        }
    }

    static void pitch(Commander.Army a, Commander.Mission m) {
        Camp c = new Camp();
        c.pos = m.goal;
        c.enemy = m.enemy;
        a.camps.add(c);
    }

    /** Puts camps up when somebody comes near, and strikes them when their guns are gone. */
    static void camps(ServerWorld w, DowState st, Commander.Army a) {
        for (Camp c : new ArrayList<>(a.camps)) {
            c.age += 5;
            if (c.age > 7200 && !c.stands) { a.camps.remove(c); continue; }
            if (!w.isChunkLoaded(c.pos) || w.getClosestPlayer(c.pos.getX(), 64, c.pos.getZ(), 400, false) == null || !w.shouldTickEntity(c.pos)) continue;
            BlockPos g = DowWorld.surface(w, c.pos.getX(), c.pos.getZ());
            if (!c.stands) {
                c.stands = true;
                c.pos = g;
                boolean any = false;
                for (int i = 0; i < (a.tier >= 4 ? 3 : 2); i++) any |= Architect.turret(w, a, g, 9 + rnd.nextInt(4), i * 2.1 + rnd.nextDouble());
                if (!any) { a.camps.remove(c); continue; }
                Architect.barricade(w, a.f, g, 13);
                w.setBlockState(g, Blocks.CAMPFIRE.getDefaultState());
                for (int i = 0; i < 4; i++) { BlockPos b = DowWorld.surface(w, g.getX() + (i < 2 ? 3 : -3), g.getZ() + (i % 2 == 0 ? 3 : -3)); if (Heavy.natural(w.getBlockState(b)) || w.getBlockState(b).isAir()) w.setBlockState(b, i == 0 ? Blocks.BARREL.getDefaultState() : Blocks.HAY_BLOCK.getDefaultState()); }
                continue;
            }
            if (w.getEntitiesByClass(StructureEntity.class, new Box(c.pos).expand(24, 20, 24), s -> s.isAlive() && s.faction() == a.f && !s.isWall()).isEmpty()) {
                a.camps.remove(c);
                Genes.learn(Commander.race(a), "camp", -0.6);
                for (ServerPlayerEntity p : w.getPlayers(p -> p.squaredDistanceTo(c.pos.toCenterPos()) < 100 * 100)) Hud.title(p, "Camp destroyed", DowWorld.armyLabel(a.f, a.look) + " has to walk all the way again", Formatting.GOLD);
            }
        }
    }

    // ---- how it went

    /** Somebody died by a hand of a mission. */
    static void died(LivingEntity e, Entity by) {
        if (by == null) return;
        if (e.getWorld() instanceof ServerWorld w0) { int f = gg.dowcraft.apoc.world.Siege.side(by instanceof LivingEntity l ? l : null), g = gg.dowcraft.apoc.world.Siege.side(e); if (f >= 0 && g >= 0 && f != g && Commander.people(f)) { BlockPos h = Commander.seat(DowWorld.state(w0.getServer()), g); if (h != null && Commander.flat(h, e.getBlockPos()) < 160) Habits.struck(f, w0); } }
        Census.Rec r = Census.get(e.getUuid());
        double v = e instanceof ServerPlayerEntity ? 400 : r == null ? 0 : Commander.worth(r) / Math.max(0.1, r.maxHp > 0 ? r.hp / r.maxHp : 1);
        if (v <= 0) return;
        for (Commander.Army a : Commander.armies()) for (Commander.Mission m : a.missions) if (m.real && m.bodies.contains(by.getUuid())) { m.did += Math.min(3000, v); return; }
    }

    /** The mission is over: remember what the trick brought. */
    static void judge(Commander.Army a, Commander.Mission m) {
        if (m.judged || m.trick.isEmpty() || m.trick.equals("bait") || m.sent <= 0 || !Commander.people(m.enemy) || !m.met) return;
        m.judged = true;
        double lost = m.sent - Commander.value(a, m);
        if (m.did <= 0 && lost < 1) return; // nobody met
        double s = (m.did - lost) / Math.max(200, m.sent);
        Schemes.result(a, m, s, m.sent, lost, m.did);
        Ways.spoils(a, m.did);
        Genes.learn(Commander.race(a), m.trick, s);
        gg.dowcraft.apoc.Apocalypse.LOG.info("{} used {}: sent {}, lost {}, destroyed {}: {}", Commander.race(a), m.trick, Math.round(m.sent), Math.round(lost), Math.round(m.did), String.format("%.2f", s));
    }
}
