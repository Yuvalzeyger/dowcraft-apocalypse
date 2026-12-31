package gg.dowcraft.apoc.ai;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.kit.Hold;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Heavy;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** How enemy armies get to you: on foot, in their transports, by air, or in boats across the sea. */
public final class Convoy {
    static final int FOOT = 0, WHEELS = 1, AIR = 2;

    private static final class Ride {
        UUID id;
        Commander.Mission m;
        int f, age, gone;
        boolean air, boat, left;
        int turn;
        double px, pz;
        BlockPos at;
    }

    private static final List<Ride> rides = new ArrayList<>();
    private static int beat;

    private Convoy() {}

    public static void clear() { rides.clear(); }

    /** Asks the world's biome map, so nothing has to be loaded or generated. */
    public static boolean ocean(ServerWorld w, double x, double z) {
        var c = w.getChunkManager();
        return c.getChunkGenerator().getBiomeSource().getBiome((int) Math.floor(x) >> 2, w.getSeaLevel() - 1 >> 2, (int) Math.floor(z) >> 2, c.getNoiseConfig().getMultiNoiseSampler()).isIn(BiomeTags.IS_OCEAN);
    }

    private static boolean crosses(ServerWorld w, double x, double z, BlockPos to) {
        double d = Math.hypot(to.getX() - x, to.getZ() - z);
        for (double k = 0; k < d; k += 48) if (ocean(w, x + (to.getX() - x) * k / d, z + (to.getZ() - z) * k / d)) return true;
        return false;
    }

    /** The race's cheapest transport for this many squads. Trucks come with the second tier, aircraft with the fourth. */
    static int craft(Commander.Army a, boolean air, boolean sea) {
        if (a.tier < (air ? 4 : 2)) return -1;
        int best = -1;
        double low = 1e9;
        for (Sheets.VehicleRow v : Sheets.VEHICLES) {
            if (!v.faction().equals(Stock.race(a.f)) || v.kind().equals("air") != air || sea && !air && Heavy.water(v.ebps()) == 0 || Hold.room(v.ebps()) < 2 || !Match.allowedUnit(a.f, v.ebps())) continue;
            Apex.Price c = Apex.price(v.ebps(), 1);
            double p = c.req() + c.power();
            if (p > 0 && p < low) { low = p; best = v.index(); }
        }
        return best;
    }

    /** Chosen once when they set out: who can afford wings flies over the sea, who has trucks drives. */
    static void plan(ServerWorld w, Commander.Army a, Commander.Mission m) {
        if (m.goal.equals(m.planned)) return;
        m.planned = m.goal;
        m.way = FOOT;
        m.car = -1;
        if (!Match.settings().on(WorldOption.ENEMY_RIDES)) return;
        double d = Math.hypot(m.goal.getX() - m.x, m.goal.getZ() - m.z);
        boolean sea = crosses(w, m.x, m.z, m.goal);
        if (d < 90 && !sea) return;
        for (int way : sea ? new int[] {AIR, WHEELS} : d > 900 ? new int[] {WHEELS, AIR} : new int[] {WHEELS}) {
            int r = craft(a, way == AIR, sea);
            if (r < 0) continue;
            Apex.Price c = Apex.price(Sheets.VEHICLES.get(r).ebps(), 1);
            // on the way home they are already paid for
            if (!m.back) { if (a.req < c.req() * 1.3 || a.pow < c.power() * 1.3) continue; a.req -= c.req() * 0.5; a.pow -= c.power() * 0.5; }
            m.way = way;
            m.car = r;
            return;
        }
    }

    static double pace(ServerWorld w, Commander.Mission m) {
        return m.way == AIR ? 12 : m.way == WHEELS ? 7 : ocean(w, m.x, m.z) ? 3 : 4.2;
    }

    /** Machines, daemons and beasts of the hive walk along the sea floor and come out of the surf. */
    private static boolean dives(int f) { return Stock.race(f).matches("necrons|daemons|tyranids"); }

    /** Dry ground between them and what they want, some way short of it. */
    private static BlockPos landing(ServerWorld w, double x, double z, BlockPos goal) {
        double dx = x - goal.getX(), dz = z - goal.getZ(), d = Math.max(1, Math.hypot(dx, dz));
        for (int k : new int[] {38, 50, 64, 80, 28, 18, 8}) {
            if (k > d + 6) continue;
            double px = goal.getX() + dx / d * k, pz = goal.getZ() + dz / d * k;
            if (!ocean(w, px, pz) && w.isChunkLoaded(BlockPos.ofFloored(px, 64, pz)) && dry(w, px, pz)) return DowWorld.surface(w, (int) px, (int) pz);
        }
        return goal;
    }

    private static boolean dry(ServerWorld w, double x, double z) {
        BlockPos p = DowWorld.surface(w, (int) Math.floor(x), (int) Math.floor(z));
        return w.getFluidState(p).isEmpty() && w.getFluidState(p.down()).isEmpty();
    }

    /** True when they came (or wait) in some other way than on foot. */
    static boolean appear(ServerWorld w, Commander.Army a, Commander.Mission m) {
        if (!Match.settings().on(WorldOption.ENEMY_RIDES)) return false;
        boolean sea = ocean(w, m.x, m.z);
        if (m.way == FOOT && !sea) return false;
        if (sea && m.way == FOOT && dives(a.f)) return true;
        List<Commander.Team> l = Commander.with(a, m);
        List<WarriorEntity> men = new ArrayList<>();
        BlockPos land = m.way == AIR || sea ? landing(w, m.x, m.z, m.goal) : m.goal;
        int i = 0, squads = 0;
        for (Commander.Team t : l) {
            if (!t.vehicle) squads++;
            for (int k = 0; k < t.alive && m.bodies.size() + men.size() < 48; k++, i++) {
                // tanks cannot swim or squeeze in: they were put ashore first
                double x = (t.vehicle && land != m.goal ? land.getX() : m.x) + (i % 7) * 2 - 6, z = (t.vehicle && land != m.goal ? land.getZ() : m.z) + (i / 7) * 2 - 4;
                Entity e = Commander.body(w, a, m, t, DowWorld.surface(w, (int) x, (int) z));
                if (e == null) continue;
                if (e instanceof WarriorEntity s) men.add(s); else { w.spawnEntity(e); m.bodies.add(e.getUuid()); }
            }
        }
        if (m.way != FOOT) load(w, a, m, men, squads, land);
        else boats(w, a, m, men);
        m.real = true;
        return true;
    }

    private static Ride ride(Entity e, Commander.Army a, Commander.Mission m, BlockPos at) {
        Ride r = new Ride();
        r.id = e.getUuid(); r.m = m; r.f = a.f; r.at = at; r.air = m.way == AIR; r.boat = e instanceof BoatEntity;
        rides.add(r);
        return r;
    }

    private static void load(ServerWorld w, Commander.Army a, Commander.Mission m, List<WarriorEntity> men, int squads, BlockPos land) {
        int room = Hold.room(Sheets.VEHICLES.get(m.car).ebps()), cars = Math.max(1, Math.min(4, (squads + room - 1) / room));
        List<VehicleEntity> all = new ArrayList<>();
        for (int i = 0; i < cars; i++) {
            BlockPos p = DowWorld.surface(w, (int) m.x + i * 9 - cars * 4, (int) m.z + i % 2 * 7);
            VehicleEntity v = DowCraft.VEHICLE.create(w);
            if (v == null) continue;
            v.refreshPositionAndAngles(p.getX() + 0.5, p.getY() + (m.way == AIR ? 26 : 0), p.getZ() + 0.5, 0, 0);
            v.setup(m.car, gg.dowcraft.apoc.files.Twins.paint(a.f, a.look), VehicleEntity.AUTO, null);
            v.addCommandTag("apoc_convoy");
            w.spawnEntity(v);
            v.order(land, null);
            ride(v, a, m, land);
            all.add(v);
        }
        for (int i = 0; i < men.size(); i++) {
            WarriorEntity s = men.get(i);
            VehicleEntity v = all.isEmpty() ? null : all.get(i * all.size() / men.size());
            if (v == null || !Hold.force(v, s)) w.spawnEntity(s);
            m.bodies.add(s.getUuid());
        }
    }

    private static void boats(ServerWorld w, Commander.Army a, Commander.Mission m, List<WarriorEntity> men) {
        BoatEntity.Type kind = switch (Stock.race(a.f)) { case "orks" -> BoatEntity.Type.BAMBOO; case "eldar", "tau", "dark_eldar" -> BoatEntity.Type.BIRCH; default -> BoatEntity.Type.DARK_OAK; };
        for (int i = 0; i < men.size(); i += 2) {
            double x = m.x + (i / 2 % 5) * 4 - 8, z = m.z + (i / 10) * 4;
            BoatEntity b = new BoatEntity(w, x, w.getSeaLevel(), z);
            b.setVariant(kind);
            b.addCommandTag("apoc_convoy");
            boolean wet = w.getFluidState(BlockPos.ofFloored(x, w.getSeaLevel() - 1, z)).isIn(FluidTags.WATER);
            if (wet) w.spawnEntity(b);
            for (int k = i; k < Math.min(men.size(), i + 2); k++) {
                WarriorEntity s = men.get(k);
                if (wet) s.refreshPositionAndAngles(x, w.getSeaLevel(), z, 0, 0);
                w.spawnEntity(s);
                m.bodies.add(s.getUuid());
                if (wet) s.startRiding(b, true);
            }
            if (wet) ride(b, a, m, m.goal);
        }
    }

    /** Where the ones still aboard are, so the army knows where it is itself. */
    static Vec3d where(ServerWorld w, Commander.Mission m) {
        for (Ride r : rides) if (r.m == m) { Entity e = w.getEntity(r.id); if (e != null) return e.getPos(); }
        return null;
    }

    static void vanish(ServerWorld w, Commander.Mission m) {
        for (Ride r : new ArrayList<>(rides)) if (r.m == m) {
            Entity e = w.getEntity(r.id);
            if (e instanceof VehicleEntity v) Hold.empty(v);
            if (e != null) e.discard();
            rides.remove(r);
        }
    }

    private static void push(Entity e, double x, double y, double z) { e.setVelocity(x, y, z); e.velocityModified = true; }

    public static void tick(ServerWorld w) {
        beat++;
        if (beat % 100 == 0) for (Census.Rec c : Census.all()) if (c.live instanceof VehicleEntity v && v.getCommandTags().contains("apoc_convoy") && rides.stream().noneMatch(r -> r.id.equals(c.id))) { Hold.unload(v, 1); v.removeCommandTag("apoc_convoy"); if (v.row() != null && v.row().kind().equals("air")) v.discard(); }
        for (Ride r : new ArrayList<>(rides)) {
            Entity e = w.getEntity(r.id);
            if (e == null || !e.isAlive()) { rides.remove(r); continue; }
            r.age++;
            if (r.boat) { row(w, r, (BoatEntity) e); continue; }
            VehicleEntity v = (VehicleEntity) e;
            if (r.m.back && r.gone == 0) r.at = r.m.goal;
            if (r.air) fly(w, r, v); else if (r.age % 20 == 0) drive(w, r, v);
        }
    }

    private static void row(ServerWorld w, Ride r, BoatEntity b) {
        if (!b.hasPassengers()) { if (r.age > 40) { b.discard(); rides.remove(r); } return; }
        double dx = r.m.goal.getX() - b.getX(), dz = r.m.goal.getZ() - b.getZ(), d = Math.max(0.1, Math.hypot(dx, dz));
        dx /= d; dz /= d;
        if (r.turn > 0) { r.turn--; double q = r.left ? 0.9 : -0.9, x = dx * Math.cos(q) - dz * Math.sin(q); dz = dx * Math.sin(q) + dz * Math.cos(q); dx = x; }
        boolean beach = !w.getFluidState(BlockPos.ofFloored(b.getX() + dx * 2.2, w.getSeaLevel() - 1, b.getZ() + dz * 2.2)).isIn(FluidTags.WATER);
        boolean slow = r.age > 60 && r.age % 20 == 0 && Math.hypot(b.getX() - r.px, b.getZ() - r.pz) < 1;
        if (r.age % 20 == 0) { r.px = b.getX(); r.pz = b.getZ(); }
        BlockPos p = null;
        if (beach || d < 6 || slow) for (int k = 2; k < 9 && p == null; k++) if (dry(w, b.getX() + dx * k, b.getZ() + dz * k)) p = DowWorld.surface(w, (int) Math.floor(b.getX() + dx * k), (int) Math.floor(b.getZ() + dz * k));
        // a rock, ice or another boat in the way: steer round it
        if (p == null && slow) { r.turn = 45; r.left = w.random.nextBoolean(); }
        if (p == null && d < 6) p = DowWorld.surface(w, b.getBlockX(), b.getBlockZ());
        if (p != null) {
            for (Entity m : new ArrayList<>(b.getPassengerList())) {
                m.stopRiding();
                m.requestTeleport(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                if (m instanceof WarriorEntity s) { s.setObjective(r.m.goal); s.setHome(r.m.goal); }
            }
            b.discard();
            rides.remove(r);
            return;
        }
        b.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        push(b, dx * 0.3, b.getVelocity().y, dz * 0.3);
    }

    private static boolean danger(Ride r, Entity e, double far) {
        for (Census.Rec c : Census.all()) if (c.faction != r.f && c.live != null && !Commander.friendly(r.f, c.faction) && Math.hypot(c.x - e.getX(), c.z - e.getZ()) < far) return true;
        return false;
    }

    private static void out(Ride r, VehicleEntity v) {
        Hold.unload(v, 1);
        r.gone = r.age;
        ServerWorld w = (ServerWorld) v.getWorld();
        for (UUID u : r.m.bodies) if (w.getEntity(u) instanceof WarriorEntity s) { s.setObjective(r.m.goal); s.setHome(r.m.goal); }
    }

    private static void drive(ServerWorld w, Ride r, VehicleEntity v) {
        double d = Math.hypot(r.at.getX() - v.getX(), r.at.getZ() - v.getZ());
        if (r.gone == 0) {
            boolean stuck = r.age > 200 && Math.hypot(v.getX() - v.lastRenderX, v.getZ() - v.lastRenderZ) < 0.02 && v.getVelocity().horizontalLength() < 0.02;
            if (d < 34 || v.getHealth() < v.getMaxHealth() * 0.6f || danger(r, v, 30) || stuck) out(r, v); else if (!Marcher.heading(r.id, r.at)) v.order(r.at, null);
        } else if (r.age - r.gone > 60) {
            // empty it stays and fights beside them, then drives home with the rest
            if (!Marcher.heading(r.id, r.m.goal)) v.order(r.m.goal, null);
        }
    }

    private static void fly(ServerWorld w, Ride r, VehicleEntity v) {
        if (r.age % 5 != 0) return;
        if (r.gone == 0 && r.age % 20 == 0 && !r.m.back && w.isChunkLoaded(r.at) && !dry(w, r.at.getX(), r.at.getZ())) r.at = landing(w, v.getX(), v.getZ(), r.m.goal);
        BlockPos to = r.gone > 0 ? r.at.add(v.getBlockX() > r.at.getX() ? 300 : -300, 0, 0) : r.at;
        double dx = to.getX() - v.getX(), dz = to.getZ() - v.getZ(), d = Math.max(0.1, Math.hypot(dx, dz));
        double ground = DowWorld.surface(w, v.getBlockX(), v.getBlockZ()).getY(), up = r.gone > 0 ? 40 : d < 50 ? 4 + d / 2.4 : 25;
        if (r.gone == 0 && d < 7) r.turn++;
        // down, or over treetops it cannot get through: then they jump
        if (r.gone == 0 && d < 7 && (v.getY() - ground < 9 || r.turn > 16)) { out(r, v); return; }
        if (r.gone > 0 && r.age - r.gone > 240) { v.discard(); rides.remove(r); return; }
        double s = Math.min(0.75, 0.12 + d / 40);
        v.order(to, null);
        push(v, dx / d * s, Math.max(-0.5, Math.min(0.5, (ground + up - v.getY()) / 12)), dz / d * s);
    }
}
