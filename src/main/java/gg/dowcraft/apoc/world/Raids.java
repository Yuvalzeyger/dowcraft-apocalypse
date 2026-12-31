package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Attacks by the enemy armies. Takes over from the mod's raids: any target, any mode, and they grow with you. */
public final class Raids {
    private static final Random rnd = new Random();
    private static int survivalTimer = 4800;

    private Raids() {}

    public static void tick(ServerWorld w, DowState st, MatchSettings set) {
        // in Dawn of War mode the mod's own clock calls raid(); Survival has no such clock
        if (st.survival && set.on(WorldOption.RAID_SURVIVAL) && --survivalTimer <= 0) survivalTimer = raid(w, st, set);
    }

    /** Sends a raid if it can. Returns the ticks until the next one. */
    public static int raid(ServerWorld w, DowState st, MatchSettings set) {
        double speed = set.get(WorldOption.RAID_SPEED);
        if (speed <= 0) return 1200;
        int next = (int) (20 * (180 + rnd.nextInt(120)) / speed);
        long clock = w.getTimeOfDay() % 24000;
        boolean dark = clock > 12800 && clock < 23200;
        int when = (int) set.get(WorldOption.RAID_NIGHT);
        if (when == 1 && !dark || when == 2 && dark) return 600;
        Set<Integer> mine = new HashSet<>();
        st.choices.values().forEach(c -> mine.add(c.faction));
        List<DowState.Base> from = new ArrayList<>();
        for (DowState.Base b : st.bases) if (!b.defeated && !mine.contains(b.faction) && Match.mayRaid(b.faction)) from.add(b);
        if (from.isEmpty()) return 1200;
        DowState.Base base = from.get(rnd.nextInt(from.size()));
        List<BlockPos> points = new ArrayList<>(), critical = new ArrayList<>(), homes = new ArrayList<>();
        for (DowState.Point p : st.points) if (mine.contains(p.owner) && !WorldMaker.planned(p.pos)) { points.add(p.pos); if (p.type == 1) critical.add(p.pos); }
        st.choices.values().forEach(c -> homes.addAll(c.bases));
        int target = (int) set.get(WorldOption.RAID_TARGET);
        boolean home = !homes.isEmpty() && (target == 1 || target == 2 && (points.isEmpty() || rnd.nextInt(5) < 2));
        if (Match.takeWantsObjective(base.faction) && !critical.isEmpty()) { points.clear(); points.addAll(critical); home = false; }
        if (!home && (points.isEmpty() || target == 1)) return 1200;
        BlockPos goal = home ? homes.get(rnd.nextInt(homes.size())) : points.get(rnd.nextInt(points.size()));
        if (!w.isChunkLoaded(goal) || w.getClosestPlayer(goal.getX(), goal.getY(), goal.getZ(), 220, false) == null) {
            // nobody there to defend: a raid on a point far away is settled by strength
            if (!home) for (DowState.Point p : st.points) if (p.pos.equals(goal) && rnd.nextInt(3) == 0) {
                boolean ours = Match.mine(p.owner);
                p.owner = base.faction;
                p.ownerArmy = base.army;
                p.progress = 0;
                if (ours) Hud.cue(w.getServer(), DowWorld.armyLabel(base.faction, base.army) + " took " + DowWorld.pointLabel(p), "x " + goal.getX() + ", z " + goal.getZ(), "warning");
                st.markDirty();
            }
            return next;
        }
        send(w, st, set, base, goal, home);
        return next;
    }

    /** How strong a raid is: 1 is the mod's own. */
    public static double power(ServerWorld w, MatchSettings set, int count) {
        double p = set.get(WorldOption.RAID_SIZE);
        if (set.on(WorldOption.RAID_GROWTH)) {
            double army = 0;
            for (Census.Rec r : Census.all()) if (r.owner != null) army += r.kind == Census.Kind.WARRIOR ? 1 : r.kind == Census.Kind.VEHICLE ? 5 : 0;
            p *= 1 + Math.min(3, army / 22) + Math.min(1.5, w.getTimeOfDay() / 24000.0 / 20);
        }
        return p;
    }

    private static void send(ServerWorld w, DowState st, MatchSettings set, DowState.Base base, BlockPos goal, boolean home) {
        st.raidCount++;
        double power = power(w, set, st.raidCount) * (home ? 1.25 : 1);
        double angle = Math.atan2(base.pos.getZ() - goal.getZ(), base.pos.getX() - goal.getX()) + (rnd.nextDouble() - 0.5) * 0.8;
        int far = home ? 58 + rnd.nextInt(16) : 36 + rnd.nextInt(16);
        int cx = goal.getX() + (int) (Math.cos(angle) * far), cz = goal.getZ() + (int) (Math.sin(angle) * far);
        int troops = (int) Math.round(Math.min(34, 4 * power));
        for (int i = 0; i < troops; i++) {
            String kind = i == 0 && (st.raidCount % 3 == 0 || home) ? "commander" : i % 4 == 0 ? "elite" : "line";
            soldier(w, base, kind, cx + (i % 6) * 2 - 6, cz + (i / 6) * 2 - 4, goal);
        }
        DowData.Faction f = DowData.faction(base.faction);
        int vehicles = st.raidCount % 4 == 0 || home && power > 1.6 ? (int) Math.max(1, Math.min(5, Math.round(power * 0.7))) : 0;
        List<DowData.Vehicle> can = new ArrayList<>();
        if (f != null) for (DowData.Vehicle v : f.vehicles()) if (Match.allowedUnit(base.faction, v.row().ebps())) can.add(v);
        for (int i = 0; i < vehicles && !can.isEmpty(); i++) {
            VehicleEntity v = DowCraft.VEHICLE.create(w);
            if (v == null) break;
            BlockPos p = DowWorld.surface(w, cx + i * 6 - 6, cz - 7);
            v.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0);
            v.setup(can.get(rnd.nextInt(can.size())).row().index(), base.army, VehicleEntity.AUTO, null);
            w.spawnEntity(v);
            v.order(goal, null);
        }
        st.markDirty();
        if (Match.settings().on(WorldOption.NEWS)) Hud.cue(w.getServer(), DowWorld.armyLabel(base.faction, base.army) + (home ? " is attacking your base!" : " is attacking one of your points"), "", "warning");
    }

    private static void soldier(ServerWorld w, DowState.Base b, String kind, int x, int z, BlockPos goal) {
        WarriorEntity e = DowCraft.WARRIOR.create(w);
        if (e == null) return;
        BlockPos p = DowWorld.surface(w, x, z);
        e.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0);
        e.setup(b.faction, b.army, DowWorld.slotFor(b.faction, kind, w.random), null);
        e.setHome(goal);
        e.setObjective(goal);
        w.spawnEntity(e);
    }

    static Sheets.FactionRow row(int f) { return Sheets.FACTIONS.get(f); }
}
