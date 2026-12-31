package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Remembers every soldier, vehicle, worker and building, also those in land that isn't loaded right now. */
public final class Census {
    public enum Kind { WARRIOR, VEHICLE, WORKER, BUILDING }

    public static final class Rec {
        public UUID id;
        public Kind kind;
        public int faction, army, squad;
        public UUID owner;
        public String ebp = "", sbp = "";
        public double x, y, z;
        public float hp, maxHp;
        public boolean built = true, leader;
        /** Stands in the Nether. */
        public boolean hell;
        public LivingEntity live;

        public BlockPos pos() {
            return BlockPos.ofFloored(x, y, z);
        }
    }

    private static final Map<UUID, Rec> all = new LinkedHashMap<>();

    private Census() {}

    public static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((e, w) -> seen(e));
        ServerEntityEvents.ENTITY_UNLOAD.register(Census::gone);
    }

    private static List<Rec> snapshot;
    private static int counted;

    /** Everyone right now. A list of its own, because reading it can load land with more soldiers on it. */
    public static Collection<Rec> all() {
        if (snapshot == null || counted != all.size()) { snapshot = List.copyOf(all.values()); counted = all.size(); }
        return snapshot;
    }

    private static Map<UUID, Rec> touch() { snapshot = null; return all; }

    public static Rec get(UUID id) {
        return all.get(id);
    }

    public static void clear() {
        touch().clear();
    }

    private static void gone(Entity e, ServerWorld w) {
        Rec r = all.get(e.getUuid());
        if (r == null) return;
        if (e.getRemovalReason() != null && e.getRemovalReason().shouldDestroy()) touch().remove(e.getUuid());
        else {
            fill(r, (LivingEntity) e);
            r.live = null;
        }
    }

    private static boolean ours(Entity e) {
        return e instanceof WarriorEntity || e instanceof VehicleEntity || e instanceof WorkerEntity || e instanceof StructureEntity s && !s.isWall();
    }

    private static void seen(Entity e) {
        if (!ours(e)) return;
        Rec r = touch().computeIfAbsent(e.getUuid(), k -> new Rec());
        r.id = e.getUuid();
        fill(r, (LivingEntity) e);
        r.live = (LivingEntity) e;
    }

    /** Looks at every loaded one again. Cheap: a few numbers each. */
    public static void refresh() {
        touch().values().removeIf(r -> r.live != null && (r.live.isRemoved() || !r.live.isAlive()));
        for (Rec r : all()) if (r.live != null) fill(r, r.live);
    }

    private static void fill(Rec r, LivingEntity e) {
        r.hell = e.getWorld().getRegistryKey() == net.minecraft.world.World.NETHER;
        r.x = e.getX();
        r.y = e.getY();
        r.z = e.getZ();
        r.hp = e.getHealth();
        r.maxHp = e.getMaxHealth();
        if (e instanceof WarriorEntity w) {
            r.kind = Kind.WARRIOR;
            r.faction = Teams.turned(w) >= 0 ? Teams.turned(w) : w.faction();
            r.army = w.army();
            r.owner = w.owner();
            r.squad = w.squad();
            r.leader = w.leader();
            DowData.Role role = w.baseRole();
            if (role != null) { r.ebp = Blueprints.base(role.row().ebps()); if (r.sbp.isEmpty()) r.sbp = Blueprints.squadOf(r.ebp); }
        } else if (e instanceof VehicleEntity v) {
            if (r.kind == null && v.owner() == null && v.getServer() != null && !v.getCommandTags().contains("apoc_convoy")) gg.dowcraft.apoc.files.Twins.claim(v, gg.dowcraft.world.DowWorld.state(v.getServer()));
            r.kind = Kind.VEHICLE;
            r.faction = v.faction();
            r.owner = v.owner();
            r.army = v.army();
            DowData.Vehicle row = v.vehicle();
            if (row != null) r.ebp = Blueprints.base(row.row().ebps());
        } else if (e instanceof WorkerEntity w) {
            r.kind = Kind.WORKER;
            r.faction = Teams.turned(w) >= 0 ? Teams.turned(w) : w.faction();
            r.army = w.army();
            r.owner = w.owner();
            DowData.Worker row = w.worker();
            if (row != null) r.ebp = Blueprints.base(row.row().ebps());
        } else if (e instanceof StructureEntity s) {
            r.kind = Kind.BUILDING;
            r.faction = s.faction();
            r.army = s.army();
            r.owner = s.owner();
            r.built = s.built();
            Sheets.PartRow row = s.row();
            if (row != null) r.ebp = Blueprints.base(row.ebps());
        }
    }

    public static NbtList write() {
        refresh();
        NbtList l = new NbtList();
        for (Rec r : all()) {
            NbtCompound n = new NbtCompound();
            n.putUuid("id", r.id);
            n.putByte("k", (byte) r.kind.ordinal());
            n.putInt("f", r.faction);
            n.putInt("a", r.army);
            n.putInt("s", r.squad);
            if (r.owner != null) n.putUuid("o", r.owner);
            n.putString("e", r.ebp);
            if (!r.sbp.isEmpty()) n.putString("q", r.sbp);
            n.putDouble("x", r.x);
            n.putDouble("y", r.y);
            n.putDouble("z", r.z);
            n.putFloat("h", r.hp);
            n.putFloat("m", r.maxHp);
            n.putBoolean("b", r.built);
            if (r.hell) n.putBoolean("w", true);
            l.add(n);
        }
        return l;
    }

    public static void read(NbtList l) {
        for (int i = 0; i < l.size(); i++) {
            NbtCompound n = l.getCompound(i);
            if (all.containsKey(n.getUuid("id"))) continue;
            Rec r = new Rec();
            r.id = n.getUuid("id");
            r.kind = Kind.values()[Math.floorMod(n.getByte("k"), Kind.values().length)];
            r.faction = n.getInt("f");
            r.army = n.getInt("a");
            r.squad = n.getInt("s");
            if (n.containsUuid("o")) r.owner = n.getUuid("o");
            r.ebp = n.getString("e");
            r.sbp = n.getString("q");
            r.x = n.getDouble("x");
            r.y = n.getDouble("y");
            r.z = n.getDouble("z");
            r.hp = n.getFloat("h");
            r.maxHp = n.getFloat("m");
            r.built = n.getBoolean("b");
            r.hell = n.getBoolean("w");
            touch().put(r.id, r);
        }
    }
}
