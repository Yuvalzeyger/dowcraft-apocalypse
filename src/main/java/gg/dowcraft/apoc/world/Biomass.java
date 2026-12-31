package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Tyranid biomass (Yuval, 30 Dec): the swarm eats to live. Every number here is on the sheet BIOMASS.md; change both together.
 * Gain: grass a Ripper eats, bodies, kills. Upkeep: once a minute, by what the swarm has. At nothing: weak and slow until it has fed.
 */
public final class Biomass {
    // ---- the formula sheet
    public static final double START = 150;
    /** A minute's upkeep for one soldier, one vehicle or monster, one finished building. Workers eat nothing. */
    public static final double SOLDIER = 0.5, VEHICLE = 3, BUILDING = 1;
    /** What comes in. */
    public static final double GRASS = 1, BODY = 10, BODY_OF_KIN = 2, KILL_SOLDIER = 6, KILL_MONSTER = 5, KILL_ANIMAL = 1, KILL_KIN = 1, KILL_VEHICLE = 15;
    /** Starving: what its units still deal, how much more they take, how fast buildings and other income still work, what feeding is worth. */
    public static final double WEAK = 0.2, SOFT = 1.8, SLOW = 0.2, HUNGER_GAIN = 2;
    /** Digestion pool (worker upgrade 5): biomass for one Requisition's worth of a thing, and what a surge costs and pays. */
    public static final double DIGEST = 4, SURGE_COST = 100, SURGE_REQ = 300, SURGE_POW = 200;
    /** A tunnel costs this a block. Adrenal glands (upgrade 4): Rippers work this much faster while the swarm holds more than ADRENAL_FROM. */
    public static final double TUNNEL = 0.5, ADRENAL = 1.3, ADRENAL_FROM = 100;
    public static final int MINUTE = 1200;

    private static final Set<UUID> hungry = new HashSet<>();

    private Biomass() {}

    public static void clear() { hungry.clear(); }
    public static boolean on() { return Match.server() != null && Match.settings().on(WorldOption.BIOMASS); }
    private static boolean tyranids(int f) { return f >= 0 && f < Sheets.FACTIONS.size() && Sheets.FACTIONS.get(f).id().equals("tyranids"); }
    /** A player who plays Tyranids, with the rule on. */
    public static boolean has(MinecraftServer s, UUID who) { if (who == null || !on()) return false; DowState.Choice c = DowWorld.state(s).choices.get(who); return c != null && tyranids(c.faction); }

    private static NbtCompound vault(MinecraftServer s) { return ApocState.get(s).tech.getCompound("biomass"); }
    public static double get(MinecraftServer s, UUID who) { NbtCompound v = vault(s); return v.contains(who.toString()) ? v.getDouble(who.toString()) : START; }
    private static void set(MinecraftServer s, UUID who, double n) { NbtCompound v = vault(s); v.putDouble(who.toString(), Math.max(0, n)); ApocState.get(s).tech.put("biomass", v); ApocState.get(s).markDirty(); }

    /** Food comes in: twice as much while the swarm starves. */
    public static void feed(MinecraftServer s, UUID who, double n) { if (has(s, who)) set(s, who, get(s, who) + n * (hungry.contains(who) ? HUNGER_GAIN : 1)); }
    public static boolean spend(MinecraftServer s, UUID who, double n) { if (get(s, who) < n) return false; set(s, who, get(s, who) - n); return true; }

    public static boolean starves(UUID who) { return who != null && hungry.contains(who); }
    /** What a starving swarm's units deal, and how much more they take. */
    public static float deals(UUID owner) { return starves(owner) ? (float) WEAK : 1; }
    public static float takes(UUID owner) { return starves(owner) ? (float) SOFT : 1; }
    /** Its buildings and other income work this fast. */
    public static double pace(UUID owner) { return starves(owner) ? SLOW : 1; }
    /** Training and research of a starving swarm go on only one second in five. */
    public static boolean stall(UUID owner, MinecraftServer s) { return starves(owner) && s.getTicks() / 20 % 5 != 0; }

    public static double upkeep(UUID who) {
        double n = 0;
        for (Census.Rec r : Census.all()) if (who.equals(r.owner)) n += r.kind == Census.Kind.WARRIOR ? SOLDIER : r.kind == Census.Kind.VEHICLE ? VEHICLE : r.kind == Census.Kind.BUILDING && r.built ? BUILDING : 0;
        return n;
    }

    /** Something died by the swarm's hand. */
    public static void died(LivingEntity e, DamageSource src) {
        if (e.getWorld().isClient || e.getServer() == null || !on() || src.getAttacker() == null) return;
        UUID who = src.getAttacker() instanceof ServerPlayerEntity p ? p.getUuid() : Census.get(src.getAttacker().getUuid()) == null ? null : Census.get(src.getAttacker().getUuid()).owner;
        if (!has(e.getServer(), who)) return;
        Census.Rec r = Census.get(e.getUuid());
        boolean kin = r != null && tyranids(r.faction);
        double n = e instanceof StructureEntity ? 0 : kin ? KILL_KIN : e instanceof VehicleEntity ? KILL_VEHICLE : e instanceof WarriorEntity || e instanceof WorkerEntity || e instanceof ServerPlayerEntity ? KILL_SOLDIER : e instanceof HostileEntity ? KILL_MONSTER : e instanceof AnimalEntity ? KILL_ANIMAL : 2;
        feed(e.getServer(), who, n);
    }

    public static String line(MinecraftServer s, UUID who) { return "Biomass: " + (int) get(s, who) + " (the swarm eats " + String.format("%.0f", upkeep(who)) + " a minute)" + (starves(who) ? ". STARVING: weak and slow until it has fed" : ""); }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        if (!on()) { hungry.clear(); return; }
        if (s.getOverworld().getTime() % MINUTE < 20) meal(s);
    }

    /** Meal time, once a minute: everybody takes his share. */
    public static void meal(MinecraftServer s) {
        for (var e : DowWorld.state(s).choices.entrySet()) {
            UUID who = e.getKey();
            if (!tyranids(e.getValue().faction) || e.getValue().hq == null) continue;
            double need = upkeep(who), have = get(s, who);
            boolean was = hungry.contains(who);
            set(s, who, have - need);
            if (have - need <= 0) hungry.add(who); else hungry.remove(who);
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(who);
            if (p == null) continue;
            if (hungry.contains(who) && !was) p.sendMessage(Text.literal("The swarm starves. Its creatures are weak and its hives slow until it has fed: bodies, kills, grass for the Rippers. Food counts double now.").formatted(Formatting.RED), false);
            else if (!hungry.contains(who) && was) p.sendMessage(Text.literal("The swarm has fed. It is strong again.").formatted(Formatting.GREEN), false);
            else p.sendMessage(Text.literal(line(s, who)), true);
        }
    }
}
