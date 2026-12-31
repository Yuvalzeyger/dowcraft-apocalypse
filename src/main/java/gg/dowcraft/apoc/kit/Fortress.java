package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.mixin.StructureCalls;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Mapped;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.world.DowWorld;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

/**
 * The Necron Monolith wakes up: the Headquarters itself rises and moves. While it does, the building sleeps unseen where it stood; it keeps the base,
 * its research and its queue. When the fortress falls, UA says it "returns to HQ dormant state", so the building stands there again.
 */
public final class Fortress {
    private static final String ASLEEP = "apoc_asleep";
    /** Sleeping building to its fortress. */
    private static final Map<UUID, UUID> seats = new LinkedHashMap<>();
    private static final Map<UUID, Integer> alone = new HashMap<>();

    private Fortress() {}

    public static void clear() { seats.clear(); alone.clear(); }

    public static boolean is(String ebps) { return ebps != null && Blueprints.base(ebps).equals("necron_restored_monolith"); }
    public static boolean is(VehicleEntity v) { return v.row() != null && is(v.row().ebps()); }
    private static boolean seat(StructureEntity s) { return s.row() != null && Blueprints.base(s.row().ebps()).equals("monolith"); }

    /** True on both sides: a sleeping building is the only one that is silent and unseen. */
    public static boolean asleep(StructureEntity s) { return s.getWorld().isClient ? s.isSilent() && s.isInvisible() : s.getCommandTags().contains(ASLEEP); }

    /** Why this Monolith can't rise now, or null. Half its health is UA's own condition. */
    public static String refuse(ServerPlayerEntity p, StructureEntity s, int arg) {
        if (s.row() == null || arg < 0 || arg >= s.row().trains().size()) return null;
        var v = gg.dowcraft.DowData.vehicleRow(s.row().trains().get(arg));
        if (v == null || !is(v.ebps())) return null;
        if (seats.containsKey(s.getUuid())) return "This Monolith is a fortress already.";
        if (gg.dowcraft.apoc.world.Training.waits(p.getUuid(), v.index(), s.getBlockPos())) return "This Monolith is being restored already.";
        return s.getHealth() < s.getMaxHealth() * 0.5f ? "The Monolith needs at least half its health first." : null;
    }

    /** The finished fortress takes the place of the Monolith nearest to where it was ordered. False when there is none left. */
    public static boolean rise(ServerWorld w, VehicleEntity v, BlockPos at) {
        StructureEntity s = null;
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.live instanceof StructureEntity x && x.isAlive() && x.built() && seat(x) && !asleep(x) && x.faction() == v.faction() && java.util.Objects.equals(x.owner(), v.owner()) && x.getBlockPos().isWithinDistance(at, 60) && (s == null || x.squaredDistanceTo(at.toCenterPos()) < s.squaredDistanceTo(at.toCenterPos()))) s = x;
        if (s == null) return false;
        float hp = Math.max(0.5f, s.getHealth() / s.getMaxHealth());
        sleep(w, s);
        v.refreshPositionAndAngles(s.getX(), s.getY() + 0.1, s.getZ(), s.getYaw(), 0);
        w.spawnEntity(v);
        v.setHealth(v.getMaxHealth() * hp);
        seats.put(s.getUuid(), v.getUuid());
        w.playSound(null, s.getBlockPos(), net.minecraft.sound.SoundEvents.BLOCK_END_PORTAL_SPAWN, net.minecraft.sound.SoundCategory.NEUTRAL, 2, 0.6f);
        w.spawnParticles(net.minecraft.particle.ParticleTypes.HAPPY_VILLAGER, s.getX(), s.getY() + 3, s.getZ(), 120, 5, 3, 5, 0);
        ServerPlayerEntity p = v.owner() == null ? null : w.getServer().getPlayerManager().getPlayer(v.owner());
        if (p != null) {
            p.sendMessage(Text.literal("The Monolith is awake.").formatted(Formatting.GREEN, Formatting.BOLD));
            p.sendMessage(Text.literal(" - Right-click to drive, X teleports it to where you look. J: orders, Teleport.").formatted(Formatting.GRAY));
            p.sendMessage(Text.literal(" - Sneak and right-click: Headquarters. New troops come out beside it.").formatted(Formatting.GRAY));
            p.sendMessage(Text.literal(" - If it falls, the Monolith stands in your base again, dormant.").formatted(Formatting.GRAY));
        }
        return true;
    }

    private static void sleep(ServerWorld w, StructureEntity s) {
        s.addCommandTag(ASLEEP);
        s.setInvisible(true);
        s.setSilent(true);
        s.setInvulnerable(true);
        ((StructureCalls) s).apoc$frame(w, false);
    }

    /** A computer army's fortress is its Headquarters on the march: while one walks the world, the Monolith in its base sleeps. */
    private static void foes(ServerWorld w) {
        for (Census.Rec r : Census.all()) {
            if (r.owner != null || r.kind != Census.Kind.VEHICLE || !(r.live instanceof VehicleEntity v) || !v.isAlive() || !is(v) || v.getWorld() != w || seats.containsValue(r.id)) continue;
            StructureEntity s = null;
            for (Census.Rec x : Census.all()) if (x.kind == Census.Kind.BUILDING && x.owner == null && x.faction == r.faction && x.live instanceof StructureEntity y && y.getWorld() == w && y.isAlive() && y.built() && seat(y) && !asleep(y) && (s == null || y.squaredDistanceTo(v) < s.squaredDistanceTo(v))) s = y;
            if (s == null) continue;
            sleep(w, s);
            seats.put(s.getUuid(), r.id);
            // called up to defend its own base: it rises right there
            if (v.age < 60 && s.squaredDistanceTo(v) < 120 * 120) { v.refreshPositionAndAngles(s.getX(), s.getY() + 0.1, s.getZ(), s.getYaw(), 0); w.playSound(null, s.getBlockPos(), net.minecraft.sound.SoundEvents.BLOCK_END_PORTAL_SPAWN, net.minecraft.sound.SoundCategory.NEUTRAL, 2, 0.6f); }
        }
    }

    private static void wake(ServerWorld w, StructureEntity s) {
        s.removeCommandTag(ASLEEP);
        s.setInvisible(false);
        s.setSilent(false);
        s.setInvulnerable(false);
        ((StructureCalls) s).apoc$framed(false);
        ServerPlayerEntity p = s.owner() == null ? null : w.getServer().getPlayerManager().getPlayer(s.owner());
        if (p != null) p.sendMessage(Text.literal("The fortress has fallen. The Monolith is dormant in your base again, at x " + s.getBlockX() + ", z " + s.getBlockZ() + ".").formatted(Formatting.RED));
    }

    /** Once a second: when the fortress is gone, its Monolith comes back. */
    public static void tick(MinecraftServer server) {
        ServerWorld w = server.getOverworld();
        foes(w);
        for (var e : new LinkedHashMap<>(seats).entrySet()) {
            Census.Rec s = Census.get(e.getKey()), v = Census.get(e.getValue());
            if (s == null) { seats.remove(e.getKey()); continue; }
            boolean there = v != null && (v.live == null || v.live.isAlive());
            if (there) alone.remove(e.getKey()); else if (alone.merge(e.getKey(), 1, Integer::sum) < 3) continue;
            // awake land around it: the Headquarters screen has to answer from anywhere
            if (s.owner != null && (s.live == null || w.getTime() % 200 < 20)) Mapped.wake(w, s.pos(), 3);
            if (there || !(s.live instanceof StructureEntity x)) continue;
            wake(w, x);
            seats.remove(e.getKey());
            alone.remove(e.getKey());
        }
    }

    private static VehicleEntity of(Census.Rec s) { UUID u = seats.get(s.id); Census.Rec v = u == null ? null : Census.get(u); return v != null && v.live instanceof VehicleEntity x && x.isAlive() ? x : null; }

    /** He stands by the fortress of this sleeping building. */
    public static boolean close(ServerPlayerEntity p, StructureEntity s) { UUID u = seats.get(s.getUuid()); Census.Rec v = u == null ? null : Census.get(u); return v != null && v.live != null && v.live.getWorld() == p.getWorld() && p.distanceTo(v.live) < 48; }

    /** Sneak and right-click. */
    public static boolean open(ServerPlayerEntity p, VehicleEntity v) {
        for (var e : seats.entrySet()) if (e.getValue().equals(v.getUuid())) {
            Census.Rec s = Census.get(e.getKey());
            if (s == null) return false;
            if (!(s.live instanceof StructureEntity x)) { Mapped.wake(p.getServer().getOverworld(), s.pos(), 3); p.sendMessage(Text.literal("The Monolith's core answers in a moment. Try again.").formatted(Formatting.YELLOW), true); return true; }
            if (p.getServerWorld() != x.getWorld()) { p.sendMessage(Text.literal("The core is out of reach from here.").formatted(Formatting.YELLOW), true); return true; }
            DowWorld.openHq(p, x);
            return true;
        }
        return false;
    }

    static BlockPos beside(ServerWorld w, VehicleEntity v, int k) {
        double a = k * 2.4, r = v.getWidth() / 2 + 2.5 + k * 0.1;
        BlockPos at = DowWorld.surface(w, (int) Math.floor(v.getX() + Math.cos(a) * r), (int) Math.floor(v.getZ() + Math.sin(a) * r));
        return Math.abs(at.getY() - v.getY()) > 6 ? BlockPos.ofFloored(at.getX(), v.getY() + 0.5, at.getZ()) : at;
    }

    /** New troops of a sleeping Monolith come out beside its fortress. */
    public static BlockPos door(ServerWorld w, BlockPos at, UUID owner, String building) {
        if (seats.isEmpty() || building == null || !Blueprints.base(building).equals("monolith")) return at;
        Census.Rec s = seats.keySet().stream().map(Census::get).filter(r -> r != null && java.util.Objects.equals(r.owner, owner) && Math.hypot(r.x - at.getX(), r.z - at.getZ()) < 40).min(Comparator.comparingDouble(r -> Math.hypot(r.x - at.getX(), r.z - at.getZ()))).orElse(null);
        VehicleEntity v = s == null ? null : of(s);
        return v == null || v.getWorld() != w ? at : beside(w, v, w.random.nextInt(8));
    }

    /** Where enemies find what is left of this base's Headquarters: at the fortress. */
    public static BlockPos instead(BlockPos base) {
        for (UUID u : seats.keySet()) { Census.Rec s = Census.get(u); if (s != null && Math.hypot(s.x - base.getX(), s.z - base.getZ()) < 12) { VehicleEntity v = of(s); if (v != null) return v.getBlockPos(); } }
        return base;
    }

    static VehicleEntity nearest(ServerPlayerEntity p, double x, double z) {
        VehicleEntity best = null;
        for (Census.Rec r : Census.all()) if (r.live instanceof VehicleEntity v && v.isAlive() && is(v) && DowWorld.sameBase(p, v.owner()) && (best == null || Math.hypot(v.getX() - x, v.getZ() - z) < Math.hypot(best.getX() - x, best.getZ() - z))) best = v;
        return best;
    }

    public static NbtCompound write() { NbtCompound n = new NbtCompound(); seats.forEach((s, v) -> n.putUuid(s.toString(), v)); return n; }
    public static void read(NbtCompound n) { clear(); for (String k : n.getKeys()) seats.put(UUID.fromString(k), n.getUuid(k)); }
}
