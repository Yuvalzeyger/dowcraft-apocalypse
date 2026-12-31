package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.Formatting;

/** Squads riding in transports. How many fit, and who, is up to UA's files. */
public final class Hold {
    /** Every vehicle has one: the soldiers inside, written down. */
    public interface Bay { NbtList apoc$bay(); net.minecraft.inventory.SimpleInventory apoc$cargo(); void apoc$cargo(int chests); int apoc$chests(); void apoc$second(boolean on); boolean apoc$second(); }

    private record Space(int own, Set<String> takes, boolean titan, int extra) {
        /** UA's titans that have no hold get a small one, if the rules say so. */
        int spots() { return own > 0 || !titan || !Match.settings().on(WorldOption.TITAN_HOLD) ? own : extra; }
    }
    private record Size(int spots, String type) {}

    private static final Map<String, Space> spaces = new ConcurrentHashMap<>();
    private static final Map<String, Size> sizes = new ConcurrentHashMap<>();
    /** Who is running to which transport. */
    private static final Map<UUID, UUID> going = new HashMap<>();
    /** Transports a player drives, and the squads that got in with him. */
    private static final Map<UUID, UUID> driven = new HashMap<>();
    private static final Map<Integer, Integer> inside = new HashMap<>();

    private Hold() {}

    public static void clear() { going.clear(); driven.clear(); inside.clear(); riders.clear(); }

    private static Space space(String ebps) {
        return ebps == null ? new Space(0, Set.of(), false, 0) : spaces.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.read(k);
            if (b == null) return new Space(0, Set.of(), false, 0);
            Rgd r = Rgd.parse(b);
            Set<String> l = new HashSet<>();
            for (int i = 1; i <= 8; i++) { String t = r.str("squad_hold_ext", String.format("acceptable_type_%02d", i), "$REF"); if (t != null && t.contains("transport_")) l.add(Blueprints.base(t).replaceFirst("^tp_", "")); }
            int n = (int) r.num(0, "squad_hold_ext", "nr_available_spots");
            float high = r.num(0, "entity_blueprint_ext", "scale_y") * 2;
            return new Space(n, l, gg.dowcraft.apoc.world.Heavy.titan(k), high >= 18 ? 4 : high >= 10 ? 2 : 0);
        });
    }

    private static Size size(LivingEntity x) {
        if (x instanceof VehicleEntity v) {
            // a tank takes the place of two squads, what is itself a giant of two hundred relics stays outside
            if (v.row() == null || v.row().kind().equals("air") || gg.dowcraft.apoc.world.Heavy.titan(v.row().ebps())) return new Size(99, "vehicle");
            return new Size(gg.dowcraft.apoc.world.Heavy.superheavy(v.row().ebps()) ? 4 : 2, "vehicle");
        }
        WarriorEntity w = (WarriorEntity) x;
        String e = w.baseRole() == null ? null : w.baseRole().row().ebps();
        return e == null ? new Size(1, "") : sizes.computeIfAbsent(e, k -> {
            String q = Blueprints.squadOf(Blueprints.base(k));
            if (q == null || q.isEmpty()) return new Size(1, "transport_infantry");
            for (String f : UaFiles.list("attrib/sbps/races/")) if (f.endsWith("/" + q + ".rgd")) {
                Rgd r = Rgd.parse(UaFiles.read(f));
                String t = r.str("squad_transportable_ext", "transport_type", "$REF");
                return new Size((int) Math.max(1, r.num(1, "squad_transportable_ext", "nr_spots")), t == null ? "" : Blueprints.base(t).replaceFirst("^tp_", ""));
            }
            return new Size(1, "transport_infantry");
        });
    }

    /** Squads a transport carries: UA's number, times what the rules say, because our maps are far bigger. */
    public static int room(String ebps) { return (int) Math.round(space(ebps).spots() * Match.settings().get(WorldOption.TRANSPORT_ROOM)); }

    /** What is left for squads once chests have taken their part. */
    public static int room(VehicleEntity v) { return Math.max(0, room(v.row().ebps()) - ((Bay) v).apoc$chests() - Titans.droppers(v)); }

    /** Every transport takes men on foot. Terminators need twice the space. */
    private static int needs(Space s, Size z) {
        if (z.spots > 90) return -1;
        if (s.titan && Match.settings().on(WorldOption.TITAN_HOLD)) return z.spots;
        if (z.type.equals("vehicle")) return -1;
        // a hold for Terminators or walkers has room for ordinary men too; whoever is big takes twice the space
        boolean big = z.type.contains("terminator"), foot = z.type.isEmpty() || big || z.type.contains("infantry") || z.type.contains("grey_knight") || z.type.contains("horror") || z.type.contains("lieutenant") || z.type.contains("general");
        if (!foot && !s.takes.isEmpty() && !s.takes.contains(z.type)) return -1;
        return big ? Math.max(2, z.spots) : z.spots;
    }
    /** Places this one needs in a hold that takes these types; below zero he can't go in. */
    static int spots(LivingEntity w, Set<String> takes) {
        Size z = size(w);
        if (w instanceof VehicleEntity) return z.spots > 90 ? -1 : z.spots;
        return needs(new Space(1, takes, false, 0), z);
    }

    private static NbtList bay(VehicleEntity v) { return ((Bay) v).apoc$bay(); }

    static String team(LivingEntity x) { return x instanceof WarriorEntity w && w.squad() > 0 ? w.owner() + ":" + w.squad() : x.getUuidAsString(); }

    /** Places taken: a squad needs its own once, however many of it are in. */
    public static int used(VehicleEntity v) {
        Map<String, Integer> m = new HashMap<>();
        for (NbtElement e : bay(v)) m.put(((NbtCompound) e).getString("team"), ((NbtCompound) e).getInt("spots"));
        return m.values().stream().mapToInt(Integer::intValue).sum();
    }

    private static boolean fits(VehicleEntity v, LivingEntity w) {
        if (v == w) return false;
        Space s = space(v.row().ebps());
        Size z = size(w);
        int need = needs(s, z);
        if (s.spots() <= 0 || need < 0) return false;
        String t = team(w);
        for (NbtElement e : bay(v)) if (((NbtCompound) e).getString("team").equals(t)) return true;
        return used(v) + need <= room(v);
    }

    /** Squads inside count towards the army's limit. */
    public static int aboard(int faction) { return inside.getOrDefault(faction, 0); }

    private static boolean enter(VehicleEntity v, LivingEntity w) { return fits(v, w) && force(v, w); }

    private static final Set<UUID> riders = new HashSet<>();

    /** Whether this soldier sits in some transport right now. */
    public static boolean holds(UUID id) { return riders.contains(id); }

    /** In he goes, whatever the rules: enemy commanders plan their own loads. */
    public static boolean force(VehicleEntity v, LivingEntity w) {
        NbtCompound n = new NbtCompound(), b = new NbtCompound();
        if (!w.saveSelfNbt(b)) return false;
        n.put("body", b);
        n.putString("team", team(w));
        n.putInt("spots", Math.max(1, needs(space(v.row().ebps()), size(w))));
        bay(v).add(n);
        riders.add(w.getUuid());
        gg.dowcraft.apoc.world.Mapped.halt(w.getUuid());
        w.discard();
        return true;
    }

    /** Read back from a save. */
    public static void know(NbtList bay) { for (NbtElement e : bay) { NbtCompound b = ((NbtCompound) e).getCompound("body"); if (b.containsUuid("UUID")) riders.add(b.getUuid("UUID")); } }

    /** Gone with everybody in it, because the army is only counted again. */
    public static void empty(VehicleEntity v) { for (NbtElement e : bay(v)) { NbtCompound b = ((NbtCompound) e).getCompound("body"); if (b.containsUuid("UUID")) riders.remove(b.getUuid("UUID")); } bay(v).clear(); }

    /** Everyone out, with this share of their health. Says how many. */
    public static int unload(VehicleEntity v, float health) {
        NbtList l = bay(v);
        if (l.isEmpty() || !(v.getWorld() instanceof ServerWorld w)) return 0;
        int k = 0;
        for (NbtElement e : l) {
            Entity x = EntityType.getEntityFromNbt(((NbtCompound) e).getCompound("body"), w).orElse(null);
            if (x == null) continue;
            double a = k * 2.4, r = v.getWidth() / 2 + 1.5 + k * 0.08 + (x instanceof VehicleEntity ? 5 : 0);
            int px = (int) Math.floor(v.getX() + Math.cos(a) * r), pz = (int) Math.floor(v.getZ() + Math.sin(a) * r);
            var at = gg.dowcraft.world.DowWorld.surface(w, px, pz);
            // from the air they jump: a parachute's worth of slow falling
            double y = v.getY() - at.getY() > 6 ? v.getY() - 1 : Math.abs(at.getY() - v.getY()) > 6 ? v.getY() + 0.2 : at.getY();
            x.refreshPositionAndAngles(px + 0.5, y, pz + 0.5, v.getYaw(), 0);
            if (x instanceof LivingEntity m) {
                if (y > at.getY() + 4) m.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(net.minecraft.entity.effect.StatusEffects.SLOW_FALLING, 300, 0, true, false));
                if (health < 1) m.setHealth(Math.max(1, m.getHealth() * health));
            }
            if (x instanceof WarriorEntity m) m.order(at, null); else if (x instanceof VehicleEntity m) m.order(null, null);
            riders.remove(x.getUuid());
            if (w.spawnEntity(x)) k++;
        }
        l.clear();
        gg.dowcraft.apoc.world.Speech.answer(v, "unloadtransport");
        return k;
    }

    /** The picked squads run to your nearest transports that still have room. */
    public static String board(ServerPlayerEntity p, List<List<Census.Rec>> picked) {
        List<VehicleEntity> cars = new ArrayList<>();
        for (Census.Rec r : Census.all()) if (r.live instanceof VehicleEntity v && p.getUuid().equals(v.owner()) && v.isAlive() && room(v) > 0) cars.add(v);
        gg.dowcraft.entity.StructureEntity door = Garrison.looked(p);
        Map<UUID, Integer> free = new HashMap<>();
        for (VehicleEntity v : cars) free.put(v.getUuid(), room(v) - used(v));
        int ok = 0, none = 0;
        for (var q : picked) {
            LivingEntity first = q.stream().map(r -> r.live).filter(x -> x instanceof WarriorEntity || x instanceof VehicleEntity c && cars.stream().anyMatch(o -> o != c && fits(o, c))).findFirst().orElse(null);
            if (first == null) continue;
            if (door != null && !(first instanceof VehicleEntity)) { gg.dowcraft.entity.StructureEntity d = Garrison.find(p, first, door); if (d == door) { Garrison.send(q, d); if (ok++ == 0) gg.dowcraft.apoc.world.Speech.answer(first, "loadtransport"); continue; } }
            VehicleEntity v = cars.stream().filter(c -> c != first && (!(first instanceof VehicleEntity) || space(c.row().ebps()).titan) && free.get(c.getUuid()) >= needs(space(c.row().ebps()), size(first)) && fits(c, first)).min(Comparator.comparingDouble(c -> c.squaredDistanceTo(first))).orElse(null);
            if (v == null) {
                gg.dowcraft.entity.StructureEntity d = Garrison.find(p, first, door);
                if (d == null) { none++; continue; }
                Garrison.send(q, d);
                if (ok++ == 0) gg.dowcraft.apoc.world.Speech.answer(first, "loadtransport");
                continue;
            }
            free.merge(v.getUuid(), -needs(space(v.row().ebps()), size(first)), Integer::sum);
            for (Census.Rec r : q) if (r.live instanceof WarriorEntity || r.live instanceof VehicleEntity && r.live != v) going.put(r.id, v.getUuid());
            if (ok++ == 0) gg.dowcraft.apoc.world.Speech.answer(first, "loadtransport");
        }
        return ok == 0 ? "No transport or building of yours near them has room." : ok + (ok == 1 ? " squad is" : " squads are") + " getting in" + (none > 0 ? ", " + none + " found no room." : ".");
    }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        inside.clear();
        Map<Integer, Set<String>> teams = new HashMap<>();
        for (Census.Rec r : Census.all()) if (r.live instanceof VehicleEntity v && r.owner != null) for (NbtElement e : bay(v)) teams.computeIfAbsent(r.faction, k -> new HashSet<>()).add(((NbtCompound) e).getString("team"));
        Garrison.count(teams);
        Garrison.tick(s);
        teams.forEach((f, t) -> inside.put(f, t.size()));
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            VehicleEntity now = p.getVehicle() instanceof VehicleEntity v ? v : null;
            UUID was = driven.get(p.getUuid());
            if (now != null && !now.getUuid().equals(was)) {
                driven.put(p.getUuid(), now.getUuid());
                int k = 0;
                if (room(now) > 0) for (Census.Rec r : new ArrayList<>(Census.all())) if (r.live instanceof WarriorEntity w && p.getUuid().equals(w.owner()) && w.orderPos() == null && w.squaredDistanceTo(p) < 16 * 16 && fits(now, w)) { going.put(w.getUuid(), now.getUuid()); k++; }
                if (k > 0) p.sendMessage(Text.literal(k + " of your troops are getting in. They get out when you do.").formatted(Formatting.GOLD), true);
            } else if (now == null && was != null) {
                driven.remove(p.getUuid());
                if (p.getServerWorld().getEntity(was) instanceof VehicleEntity v && v.isAlive()) { int k = unload(v, 1); if (k > 0) p.sendMessage(Text.literal(k + " got out with you.").formatted(Formatting.GOLD), true); }
            }
        }
        for (var e : new LinkedHashMap<>(going).entrySet()) {
            Census.Rec w = Census.get(e.getKey()), v = Census.get(e.getValue());
            if (w == null || v == null || !(w.live instanceof WarriorEntity || w.live instanceof VehicleEntity) || !(v.live instanceof VehicleEntity c) || !c.isAlive() || !fits(c, w.live)) { going.remove(e.getKey()); continue; }
            LivingEntity m = w.live;
            double d = Math.hypot(m.getX() - c.getX(), m.getZ() - c.getZ());
            boolean there = d < c.getWidth() / 2 + m.getWidth() / 2 + 3.2 && Math.abs(m.getY() - c.getY()) < 8;
            if (there) going.remove(e.getKey());
            if (there && enter(c, m)) continue;
            BlockPos to = there ? m.getBlockPos() : c.getBlockPos();
            if (m instanceof WarriorEntity s1) s1.order(to, null); else if (m instanceof VehicleEntity s2) s2.order(to, null);
        }
    }
}
