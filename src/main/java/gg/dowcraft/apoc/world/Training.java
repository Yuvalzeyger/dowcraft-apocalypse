package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

/** Units on their way out of a building. Times come from UA: one soldier's time, for each soldier of the squad. */
public final class Training {
    private static final class Job {
        boolean jam;
        UUID player;
        boolean vehicle;
        int faction, army, row;
        BlockPos at;
        long left, start;
        String building, name;
        int id = ++ids;
        Map<String, Integer> paid = Map.of();
        double[] special = new double[3];
    }

    private static int ids;
    private static Map<String, Integer> paidNow = Map.of();
    private static double[] specialNow = new double[3];

    /** What the order that comes next really took. */
    public static void paid(ServerPlayerEntity p, Map<String, Integer> cost, double[] special) {
        paidNow = p.isCreative() ? Map.of() : new HashMap<>(gg.dowcraft.DowData.price(cost, DowWorld.costMult(p.getServer())));
        specialNow = p.isCreative() ? new double[3] : special.clone();
    }

    private static boolean may(ServerPlayerEntity p, Job j) { return j.player.equals(p.getUuid()) || DowWorld.sameBase(p, j.player); }

    /** Takes one order back and returns all it cost. */
    public static String cancel(ServerPlayerEntity p, int id) {
        for (Iterator<Job> it = jobs.iterator(); it.hasNext(); ) {
            Job j = it.next();
            if (j.id != id || !may(p, j)) continue;
            it.remove();
            DowState st = DowWorld.state(p.getServer());
            DowState.Choice c = st.choices.get(j.player);
            if (c != null) j.paid.forEach((k, n) -> { if (k.equals("dowcraft:requisition")) c.bankReq += n; else if (k.equals("dowcraft:power")) c.bankPow += n; else c.store.merge(k, n, Integer::sum); });
            ServerPlayerEntity who = p.getServer().getPlayerManager().getPlayer(j.player);
            if (who != null) gg.dowcraft.apoc.tech.Stock.back(who, j.special);
            st.markDirty();
            return "Cancelled: " + j.name + ". You got everything back.";
        }
        return "That one is ready already.";
    }

    /** What this player waits for, for the screen. */
    public static NbtList mine(ServerPlayerEntity p) {
        NbtList l = new NbtList();
        for (Job j : jobs) if (may(p, j)) {
            NbtCompound n = new NbtCompound();
            n.putInt("id", j.id);
            n.putString("name", j.name);
            n.putString("at", gg.dowcraft.apoc.files.UaUnits.nameOf(j.building));
            n.putInt("left", (int) ((j.left + 19) / 20));
            n.putInt("all", (int) Math.max(1, (j.start + 19) / 20));
            l.add(n);
        }
        return l;
    }

    /** Orders of these units that are still under way. */
    public static int waiting(UUID owner, int faction, java.util.Set<String> ebp) {
        int n = 0;
        for (Job j : jobs) if (owner == null ? j.faction == faction : j.player.equals(owner)) if (ebp.contains(gg.dowcraft.apoc.files.Blueprints.base(j.vehicle ? Sheets.VEHICLES.get(j.row).ebps() : Sheets.ROLES.get(j.row).ebps()))) n++;
        return n;
    }

    private static final List<Job> jobs = new ArrayList<>();
    private static final Map<String, Float> times = new HashMap<>();

    private Training() {}

    public static void clear() { jobs.clear(); }

    /** Seconds for one of these in UA (or in the base game when UA doesn't have it). */
    public static float seconds(String ebps) {
        return times.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.read(k);
            return b == null ? 10f : Rgd.parse(b).num(10, "cost_ext", "time_cost", "time_seconds");
        });
    }

    public static void squad(ServerPlayerEntity p, int faction, Sheets.RoleRow row, BlockPos at, String building, String name) {
        add(p, faction, false, row.index(), row.ebps(), Math.max(1, row.squadStart()), at, building, name);
    }

    public static void vehicle(ServerPlayerEntity p, int faction, Sheets.VehicleRow row, BlockPos at, String building, String name) {
        add(p, faction, true, row.index(), row.ebps(), 1, at, building, name);
    }

    private static void add(ServerPlayerEntity p, int faction, boolean vehicle, int row, String ebps, int count, BlockPos at, String building, String name) {
        Job j = new Job();
        j.player = p.getUuid();
        j.faction = faction;
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        j.army = c == null ? 0 : c.army;
        j.vehicle = vehicle;
        j.row = row;
        j.at = at;
        j.building = building;
        j.name = name;
        double s = seconds(ebps) * count * Match.timeMul(faction, ebps, building);
        j.left = Math.max(1, Math.round(Math.min(240, s) * Math.max(0.05, Match.settings().eff(WorldOption.SLOW_RESEARCH)) * 20));
        j.start = j.left;
        j.paid = paidNow; j.special = specialNow;
        paidNow = Map.of(); specialNow = new double[3];
        jobs.add(j);
        long wait = 0;
        for (Job o : jobs) if (o.building.equals(building) && o.player.equals(j.player)) wait += o.left;
        p.sendMessage(Text.literal(name + ": ready in " + Math.max(1, wait / 20) + " s").formatted(Formatting.GREEN), true);
    }

    public static int waiting(int faction, boolean vehicle) {
        int n = 0;
        for (Job j : jobs) if (j.faction == faction && j.vehicle == vehicle) n++;
        return n;
    }

    /** Is this vehicle being made at the building that stands here? */
    public static boolean waits(UUID player, int row, BlockPos near) { for (Job j : jobs) if (j.vehicle && j.row == row && j.player.equals(player) && j.at.isWithinDistance(near, 40)) return true; return false; }

    /** "name|seconds left" for the screen. */
    public static List<String> list(int faction) {
        List<String> l = new ArrayList<>();
        for (Job j : jobs) if (j.faction == faction && l.size() < 6) l.add(j.name + "|" + (j.left + 19) / 20);
        return l;
    }

    public static void tick(MinecraftServer server) {
        java.util.Set<String> busy = new java.util.HashSet<>();
        for (Iterator<Job> it = jobs.iterator(); it.hasNext(); ) {
            Job j = it.next();
            if (!busy.add(j.player + j.building)) continue;
            if (Biomass.stall(j.player, server)) continue;
            // UA's "production switched off" (Gaze of Murder, the Tzeentch rituals, Bio-Electric Field): a building under it stands still
            if (server.getTicks() % 10 == 0) j.jam = !server.getOverworld().getEntitiesByClass(gg.dowcraft.entity.StructureEntity.class, new net.minecraft.util.math.Box(j.at).expand(6), s -> gg.dowcraft.apoc.kit.Buffs.flag(s.getUuid(), "enable_production") < 0).isEmpty();
            if (j.jam) continue;
            j.left -= gg.dowcraft.apoc.kit.Bless.ahead(j, gg.dowcraft.apoc.kit.Bless.workAt(j.at));
            if (--j.left > 0) continue;
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(j.player);
            ServerWorld w = server.getOverworld();
            if (p == null || !w.isChunkLoaded(j.at) || p.getServerWorld() != w) { j.left = 20; continue; }
            it.remove();
            BlockPos door = gg.dowcraft.apoc.kit.Fortress.door(w, j.at, j.player, j.building);
            DowState.Choice c = DowWorld.state(server).choices.get(j.player);
            if (c == null) continue;
            if (j.vehicle) {
                VehicleEntity v = DowCraft.VEHICLE.create(w);
                if (v == null) continue;
                BlockPos at = DowWorld.surface(w, door.getX(), door.getZ());
                v.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYaw(), 0);
                v.setup(j.row, j.army, VehicleEntity.AUTO, j.player);
                if (gg.dowcraft.apoc.kit.Fortress.is(v)) {
                    if (gg.dowcraft.apoc.kit.Fortress.rise(w, v, j.at)) { Speech.answer(v, "unit_complete"); continue; }
                    c.bankPow += (int) Rgd.parse(UaFiles.read(v.row().ebps())).num(0, "cost_ext", "time_cost", "cost", "power");
                    p.sendMessage(Text.literal("The Monolith that was to rise is gone. You get the Power back.").formatted(Formatting.RED), false);
                    continue;
                }
                w.spawnEntity(v);
                Speech.answer(v, "unit_complete");
                Orders.fresh(p, v);
            } else {
                DowWorld.spawnSquad(p, c, j.faction, Sheets.ROLES.get(j.row), door);
                w.getEntitiesByClass(gg.dowcraft.entity.WarriorEntity.class, new net.minecraft.util.math.Box(door).expand(12), m -> m.age < 2 && p.getUuid().equals(m.owner())).forEach(m -> { Speech.answer(m, "unit_complete"); Orders.fresh(p, m); });
            }
            p.sendMessage(Text.literal(j.name + " ready").formatted(Formatting.GREEN), true);
        }
    }

    public static NbtList write() {
        NbtList l = new NbtList();
        for (Job j : jobs) {
            NbtCompound n = new NbtCompound();
            n.putUuid("p", j.player);
            n.putBoolean("v", j.vehicle);
            n.putInt("f", j.faction);
            n.putInt("a", j.army);
            n.putInt("r", j.row);
            n.putLong("at", j.at.asLong());
            n.putLong("l", j.left);
            n.putString("b", j.building);
            n.putString("n", j.name);
            n.putLong("s", j.start);
            NbtCompound paid = new NbtCompound();
            j.paid.forEach(paid::putInt);
            n.put("paid", paid);
            for (int i = 0; i < 3; i++) n.putDouble("x" + i, j.special[i]);
            l.add(n);
        }
        return l;
    }

    public static void read(NbtList l) {
        jobs.clear();
        for (int i = 0; i < l.size(); i++) {
            NbtCompound n = l.getCompound(i);
            Job j = new Job();
            j.player = n.getUuid("p");
            j.vehicle = n.getBoolean("v");
            j.faction = n.getInt("f");
            j.army = n.getInt("a");
            j.row = n.getInt("r");
            j.at = BlockPos.fromLong(n.getLong("at"));
            j.left = j.start = n.getLong("l");
            j.building = n.getString("b");
            j.name = n.getString("n");
            if (n.getLong("s") > 0) j.start = n.getLong("s");
            NbtCompound paid = n.getCompound("paid");
            j.paid = new HashMap<>();
            for (String k : paid.getKeys()) j.paid.put(k, paid.getInt(k));
            for (int x = 0; x < 3; x++) j.special[x] = n.getDouble("x" + x);
            jobs.add(j);
        }
    }
}
