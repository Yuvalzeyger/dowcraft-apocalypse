package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Supplies between allies go by air. Far from every player the flight is only counted; near one it is a real aircraft that can be shot down. */
public final class Delivery {
    private static final double PACE = 14;

    private static final class Flight {
        int side, row;
        Vec3d from, to;
        double done, way;
        Runnable land;
        String whom;
        boolean mine;
        VehicleEntity craft;
        float health = 1;
        /** Drives instead of flying; what it carries lies on the ground if it dies. */
        boolean ground;
        List<net.minecraft.item.ItemStack> cargo = List.of();
    }

    private static final List<Flight> all = new ArrayList<>();

    private Delivery() {}

    public static void clear() { all.clear(); }
    /** The game closes: what is in the air lands now, so nothing is lost. */
    public static void landAll() { for (Flight f : new ArrayList<>(all)) { if (f.craft != null) f.craft.discard(); f.land.run(); } all.clear(); }
    public static boolean busy(int side) { for (Flight f : all) if (f.side == side) return true; return false; }

    /** The race's own aircraft that carries things, or any aircraft it has. */
    private static int craft(int side) {
        int best = -1, room = -1;
        for (Sheets.VehicleRow v : Sheets.VEHICLES) {
            if (!v.faction().equals(Stock.race(side)) || Sheets.FLIGHT.stream().noneMatch(x -> x.kind().equals(v.kind()))) continue;
            int n = Hold.room(v.ebps()) + (v.kind().equals("air") ? 100 : 0);
            if (n > room) { room = n; best = v.index(); }
        }
        return best;
    }

    /** The race's ground vehicle with the most room; none: its cheapest. */
    private static int truck(int side) {
        // one of his own first: the roomiest ground transport that this side really has standing somewhere
        int own = -1, most = 0;
        for (gg.dowcraft.apoc.world.Census.Rec r : gg.dowcraft.apoc.world.Census.all()) if (r.faction == side && r.live instanceof VehicleEntity v && v.isAlive() && v.row() != null && !v.getCommandTags().contains("apoc_cargo") && Sheets.FLIGHT.stream().noneMatch(x -> x.kind().equals(v.row().kind())) && !gg.dowcraft.apoc.world.Heavy.titan(v.row().ebps())) {
            int n = Hold.room(v.row().ebps());
            if (n > most) { most = n; own = v.row().index(); }
        }
        if (own >= 0) return own;
        int best = -1, room = -1;
        for (Sheets.VehicleRow v : Sheets.VEHICLES) {
            if (!v.faction().equals(Stock.race(side)) || Sheets.FLIGHT.stream().anyMatch(x -> x.kind().equals(v.kind())) || gg.dowcraft.apoc.world.Heavy.titan(v.ebps())) continue;
            int n = Hold.room(v.ebps());
            if (n > room) { room = n; best = v.index(); }
        }
        return best;
    }

    private static final java.util.regex.Pattern GATE = java.util.regex.Pattern.compile("eldar_webway_(gate|sail)|dark_eldar_(portal|corruptedgate)");
    private static boolean gate(int side, Vec3d at) {
        for (gg.dowcraft.apoc.world.Census.Rec r : gg.dowcraft.apoc.world.Census.all()) if (r.faction == side && r.kind == gg.dowcraft.apoc.world.Census.Kind.BUILDING && GATE.matcher(r.ebp).matches() && Math.hypot(r.x - at.x, r.z - at.z) < 80) return true;
        return false;
    }

    /** A trade: how it travels is the rule TRADE_ROUTES. The items are only needed so they can lie on the road if the carrier dies. */
    public static int trade(int side, int other, BlockPos from, BlockPos to, Runnable land, String whom, boolean mine, List<net.minecraft.item.ItemStack> cargo) {
        int how = (int) gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.TRADE_ROUTES);
        if (how == 0) { land.run(); return 0; }
        if (how == 2) return send(side, from, to, land, whom, mine);
        Flight f = new Flight();
        f.side = side; f.row = truck(side); f.from = from.toCenterPos(); f.to = to.toCenterPos(); f.land = land; f.whom = whom; f.mine = mine; f.ground = true; f.cargo = List.copyOf(cargo);
        f.way = Math.max(1, Math.hypot(f.to.x - f.from.x, f.to.z - f.from.z));
        // through the Webway: both ends have a gate of the same kin, so only the way to the first gate is driven
        String a = Stock.race(side), b = Stock.race(other);
        if (a.equals(b) && (a.equals("eldar") || a.equals("dark_eldar")) && gate(side, f.from) && gate(other, f.to)) f.way = Math.min(f.way, 80);
        all.add(f);
        return (int) Math.ceil(f.way / pace(f));
    }

    /** Sends one off and says how many seconds it needs. */
    public static int send(int side, BlockPos from, BlockPos to, Runnable land, String whom, boolean mine) {
        Flight f = new Flight();
        f.side = side; f.row = craft(side); f.from = from.toCenterPos(); f.to = to.toCenterPos(); f.land = land; f.whom = whom; f.mine = mine;
        f.way = Math.max(1, Math.hypot(f.to.x - f.from.x, f.to.z - f.from.z));
        all.add(f);
        return (int) Math.ceil(f.way / pace(f));
    }

    /** Never longer than four minutes, however far. */
    private static double pace(Flight f) { return f.ground ? Math.max(6, f.way / 600) : Math.max(PACE, f.way / 240); }

    private static void say(MinecraftServer s, int side, String t, Formatting c) { for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(p) >= 0) p.sendMessage(Text.literal(t).formatted(c), false); }

    private static boolean robber(ServerWorld w, Flight f) {
        for (net.minecraft.entity.LivingEntity e : w.getEntitiesByClass(net.minecraft.entity.LivingEntity.class, f.craft.getBoundingBox().expand(8), x -> x.isAlive() && x != f.craft)) {
            if (e instanceof ServerPlayerEntity p) { int o = DowWorld.playerFaction(p); if (o >= 0 && o != f.side && !p.isSpectator() && !gg.dowcraft.apoc.world.Teams.allied(o, f.side)) return true; continue; }
            gg.dowcraft.apoc.world.Census.Rec r = gg.dowcraft.apoc.world.Census.get(e.getUuid());
            if (r != null && r.faction != f.side && !gg.dowcraft.apoc.world.Teams.allied(r.faction, f.side)) return true;
        }
        return false;
    }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        ServerWorld w = s.getOverworld();
        for (Flight f : new ArrayList<>(all)) {
            if (f.craft != null && (f.craft.isDead() || f.craft.isRemoved() && f.craft.getRemovalReason() == net.minecraft.entity.Entity.RemovalReason.KILLED)) {
                all.remove(f);
                for (net.minecraft.item.ItemStack st : f.cargo) { net.minecraft.entity.ItemEntity e = new net.minecraft.entity.ItemEntity(w, f.craft.getX(), f.craft.getY() + 0.5, f.craft.getZ(), st.copy()); e.setNeverDespawn(); w.spawnEntity(e); }
                say(s, f.side, f.ground ? (f.mine ? "Your goods for " + f.whom + " never arrived: the carrier was destroyed." : "The carrier with your goods was destroyed on the road. What it held lies there.") : f.mine ? "Your delivery to " + f.whom + " was shot down." : "The aircraft with your supplies was shot down.", Formatting.RED);
                continue;
            }
            // robbed: beaten below half with a foe beside it, it drops everything and drives home
            if (f.ground && f.craft != null && !f.cargo.isEmpty() && f.craft.getHealth() < f.craft.getMaxHealth() * 0.5f && gg.dowcraft.apoc.world.Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.TRADE_RAID) && robber(w, f)) {
                all.remove(f);
                for (net.minecraft.item.ItemStack st : f.cargo) { net.minecraft.entity.ItemEntity e = new net.minecraft.entity.ItemEntity(w, f.craft.getX(), f.craft.getY() + 0.5, f.craft.getZ(), st.copy()); e.setNeverDespawn(); w.spawnEntity(e); }
                w.spawnParticles(net.minecraft.particle.ParticleTypes.POOF, f.craft.getX(), f.craft.getY() + 1, f.craft.getZ(), 20, 1, 0.5, 1, 0.02);
                f.craft.discard();
                say(s, f.side, f.mine ? "Your goods for " + f.whom + " were robbed on the road. The carrier got away." : "The carrier with your goods was robbed on the road. What it held lies there.", Formatting.RED);
                continue;
            }
            f.done += pace(f);
            Vec3d at = f.from.lerp(f.to, Math.min(1, f.done / f.way));
            if (f.done >= f.way) {
                all.remove(f);
                if (f.craft != null) f.craft.discard();
                f.land.run();
                w.spawnParticles(net.minecraft.particle.ParticleTypes.HAPPY_VILLAGER, f.to.x, f.to.y + 2, f.to.z, 30, 3, 1, 3, 0);
                if (f.mine) say(s, f.side, "Your delivery reached " + f.whom + ".", Formatting.GREEN);
                continue;
            }
            boolean seen = f.row >= 0 && w.getPlayers().stream().anyMatch(p -> Math.hypot(p.getX() - at.x, p.getZ() - at.z) < 150);
            if (!seen) { if (f.craft != null) { f.health = f.craft.getHealth() / f.craft.getMaxHealth(); f.craft.discard(); f.craft = null; } continue; }
            BlockPos g = BlockPos.ofFloored(at);
            if (!w.isChunkLoaded(g)) continue;
            double y = DowWorld.surface(w, g.getX(), g.getZ()).getY() + (f.ground ? 1 : f.way - f.done < 60 ? 6 + (f.way - f.done) / 3 : 26);
            if (f.craft == null || f.craft.isRemoved()) {
                VehicleEntity v = DowCraft.VEHICLE.create(w);
                if (v == null) continue;
                v.refreshPositionAndAngles(at.x, y, at.z, 0, 0);
                v.setup(f.row, gg.dowcraft.apoc.files.Twins.paint(f.side, 0), VehicleEntity.AUTO, null);
                v.addCommandTag(f.ground ? "apoc_cargo" : "apoc_delivery");
                v.setHealth(Math.max(1, v.getMaxHealth() * f.health));
                w.spawnEntity(v);
                f.craft = v;
            }
            Vec3d next = f.from.lerp(f.to, Math.min(1, (f.done + pace(f)) / f.way));
            Vec3d go = new Vec3d(next.x - f.craft.getX(), y - f.craft.getY(), next.z - f.craft.getZ());
            // it keeps to its timetable: a push that takes it to where it should be a second from now
            f.craft.order(BlockPos.ofFloored(f.to), null);
            if (go.horizontalLength() > 60) f.craft.refreshPositionAndAngles(at.x, y, at.z, f.craft.getYaw(), 0);
            else f.craft.setVelocity(go.multiply(1 / 20.0));
            f.craft.velocityModified = true;
        }
    }
}
