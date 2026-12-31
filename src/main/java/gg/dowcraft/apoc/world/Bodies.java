package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * The fallen stay on the field for five minutes (T44), and some armies use them (T45): Tyranids and Kroot eat, Dark Eldar take
 * what is left of the soul, Necrons rise again near a Lord, a Tomb Spyder or a Monolith, Orks loot, Sisters give the last rites.
 * Workers on the job "bodies" clear them away. A body is a place in a list, shown as a wisp of ash; it is not an item yet.
 */
public final class Bodies {
    public static final class Body {
        public final BlockPos at; public final int faction, army, slot; public final UUID owner; public final String ebp; public final long died;
        long watched;
        Body(BlockPos at, int faction, int army, int slot, UUID owner, String ebp, long died) { this.at = at; this.faction = faction; this.army = army; this.slot = slot; this.owner = owner; this.ebp = ebp; this.died = died; }
    }

    private static final List<Body> all = new ArrayList<>();
    private static final int LIFE = 6000;

    private Bodies() {}

    public static void clear() { all.clear(); }
    public static boolean on() { return Match.server() != null && Match.settings().on(WorldOption.CORPSES); }
    public static int count() { return all.size(); }
    private static String race(int f) { return f < 0 || f >= Sheets.FACTIONS.size() ? "" : Sheets.FACTIONS.get(f).id(); }

    /** A soldier died. Daemons leave nothing. */
    public static void fell(LivingEntity e) {
        if (!on() || !(e instanceof WarriorEntity w) || e.getWorld() != Match.server().getOverworld() || w.role() == null) return;
        String ebp = w.role().row().ebps().toLowerCase();
        if (race(w.faction()).equals("daemons") || ebp.matches(".*(daemon|horror|screamer|flamer).*")) return;
        if (all.size() >= 400) all.remove(0);
        all.add(new Body(e.getBlockPos(), w.faction(), w.army(), w.slot(), w.owner(), ebp, e.getWorld().getTime()));
    }

    public static Body nearest(BlockPos at, double far) {
        Body best = null;
        for (Body b : all) if (b.at.isWithinDistance(at, far) && (best == null || b.at.getSquaredDistance(at) < best.at.getSquaredDistance(at))) best = b;
        return best;
    }

    public static void remove(Body b) { all.remove(b); }

    private static LivingEntity near(ServerWorld w, Body b, double far, java.util.function.Predicate<Census.Rec> who) {
        for (Census.Rec r : Census.all()) if (r.live != null && r.live.isAlive() && r.live.getWorld() == w && who.test(r) && r.live.squaredDistanceTo(b.at.toCenterPos()) < far * far) return r.live;
        return null;
    }

    private static ServerPlayerEntity player(MinecraftServer s, Census.Rec r) { return r == null || r.owner == null ? null : s.getPlayerManager().getPlayer(r.owner); }

    /** Once a second. */
    public static void tick(MinecraftServer s, ServerWorld w, DowState st) {
        if (!on()) { all.clear(); return; }
        long now = w.getTime();
        boolean puff = now % 40 < 20;
        for (Body b : new ArrayList<>(all)) {
            if (now - b.died > LIFE || now < b.died) { all.remove(b); continue; }
            if (!w.isChunkLoaded(b.at)) continue;
            if (puff && w.getClosestPlayer(b.at.getX(), b.at.getY(), b.at.getZ(), 48, false) != null) w.spawnParticles(ParticleTypes.ASH, b.at.getX() + 0.5, b.at.getY() + 0.3, b.at.getZ() + 0.5, 6, 0.3, 0.1, 0.3, 0);
            if (now - b.died < 60) continue;
            // Tyranids and Kroot eat: any body, the eater is healed by a quarter
            LivingEntity e = near(w, b, 6, r -> r.kind == Census.Kind.WARRIOR && (race(r.faction).equals("tyranids") || r.ebp.contains("kroot") || r.ebp.contains("flesh_hound")) && r.live.getHealth() < r.live.getMaxHealth());
            if (e != null) { Census.Rec er = Census.get(e.getUuid()); if (er != null && er.owner != null) Biomass.feed(s, er.owner, race(b.faction).equals("tyranids") ? Biomass.BODY_OF_KIN : Biomass.BODY); e.heal(e.getMaxHealth() * 0.25f); w.spawnParticles(ParticleTypes.ITEM_SLIME, b.at.getX() + 0.5, b.at.getY() + 0.5, b.at.getZ() + 0.5, 10, 0.3, 0.2, 0.3, 0.02); all.remove(b); continue; }
            // Rippers carry it to the swarm
            e = near(w, b, 8, r -> r.kind == Census.Kind.WORKER && race(r.faction).equals("tyranids") && r.owner != null && Biomass.has(s, r.owner));
            if (e != null) { Biomass.feed(s, Census.get(e.getUuid()).owner, race(b.faction).equals("tyranids") ? Biomass.BODY_OF_KIN : Biomass.BODY); w.spawnParticles(ParticleTypes.ITEM_SLIME, b.at.getX() + 0.5, b.at.getY() + 0.5, b.at.getZ() + 0.5, 10, 0.3, 0.2, 0.3, 0.02); all.remove(b); continue; }
            // Dark Eldar: what is left of the soul
            e = near(w, b, 8, r -> r.kind != Census.Kind.BUILDING && race(r.faction).equals("dark_eldar") && r.faction != b.faction);
            if (e != null) { ServerPlayerEntity p = player(s, Census.get(e.getUuid())); if (p != null) Stock.gift(p, 4); else gg.dowcraft.apoc.ai.Commander.gift(Census.get(e.getUuid()).faction, 8); all.remove(b); continue; }
            // Orks loot it after five seconds: scrap
            if (now - b.died > 100) {
                e = near(w, b, 8, r -> race(r.faction).equals("orks") && (r.kind == Census.Kind.WORKER || r.kind == Census.Kind.WARRIOR && r.live.squaredDistanceTo(b.at.toCenterPos()) < 25));
                if (e != null) { Census.Rec r = Census.get(e.getUuid()); DowState.Choice c = r.owner == null ? null : st.choices.get(r.owner); if (c != null) c.bankReq += 10; else gg.dowcraft.apoc.ai.Commander.gift(r.faction, 10); all.remove(b); continue; }
            }
            // Sisters: last rites for their own, after ten seconds beside her
            if (race(b.faction).equals("sisters")) {
                e = near(w, b, 10, r -> r.kind == Census.Kind.WARRIOR && r.faction == b.faction);
                if (e == null) b.watched = 0; else if (b.watched == 0) b.watched = now; else if (now - b.watched >= 200) { ServerPlayerEntity p = player(s, Census.get(e.getUuid())); if (p != null) Stock.gift(p, 3); w.spawnParticles(ParticleTypes.END_ROD, b.at.getX() + 0.5, b.at.getY() + 1, b.at.getZ() + 0.5, 12, 0.2, 0.6, 0.2, 0.02); all.remove(b); continue; }
            }
            // Necrons rise again near a Lord, a Tomb Spyder or their Monolith: now and then, at half health
            if (race(b.faction).equals("necrons") && now - b.died > 200 && w.random.nextInt(12) == 0) {
                e = near(w, b, 16, r -> r.faction == b.faction && java.util.Objects.equals(r.owner, b.owner) && (r.ebp.contains("lord") || r.ebp.contains("tomb_spyder") || r.ebp.contains("monolith")));
                if (e != null) {
                    WarriorEntity up = DowCraft.WARRIOR.create(w);
                    up.refreshPositionAndAngles(b.at.getX() + 0.5, b.at.getY(), b.at.getZ() + 0.5, 0, 0);
                    up.setup(b.faction, b.army, b.slot, b.owner);
                    if (b.owner == null) up.setHome(b.at);
                    w.spawnEntity(up);
                    up.setHealth(up.getMaxHealth() * 0.5f);
                    w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, b.at.getX() + 0.5, b.at.getY() + 1, b.at.getZ() + 0.5, 20, 0.3, 0.8, 0.3, 0.05);
                    all.remove(b);
                }
            }
        }
    }

    /** Mass Resurrection: every fallen soldier of this side within reach stands up at once, at half health. Returns how many. */
    public static int raise(ServerWorld w, net.minecraft.util.math.Vec3d at, double far, int faction, UUID owner) {
        int n = 0;
        for (Body b : new ArrayList<>(all)) {
            if (b.faction != faction || !java.util.Objects.equals(b.owner, owner) || b.at.getSquaredDistance(at.x, at.y, at.z) > far * far || n >= 40) continue;
            WarriorEntity up = DowCraft.WARRIOR.create(w);
            up.refreshPositionAndAngles(b.at.getX() + 0.5, b.at.getY(), b.at.getZ() + 0.5, 0, 0);
            up.setup(b.faction, b.army, b.slot, b.owner);
            if (b.owner == null) up.setHome(b.at);
            w.spawnEntity(up);
            up.setHealth(up.getMaxHealth() * 0.5f);
            w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, b.at.getX() + 0.5, b.at.getY() + 1, b.at.getZ() + 0.5, 20, 0.3, 0.8, 0.3, 0.05);
            all.remove(b);
            n++;
        }
        return n;
    }
}
