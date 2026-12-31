package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.apoc.world.Trees;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Techmarines, Hellsmiths, Meks and the like: they fight, repair, and most of them build. UA's files say who can do what and how fast. */
public final class Builders {
    private record Foreman(int faction, UUID owner, ServerWorld w, BlockPos at, boolean builds) {}
    private static List<Foreman> now = List.of();
    private static final Map<UUID, Long> clicked = new HashMap<>();

    private Builders() {}

    public static void clear() { now = List.of(); clicked.clear(); }

    public static boolean on() { return Match.settings().on(WorldOption.BUILDER_LEADERS); }

    /** UA's repair rate of a builder leader; 0 for ordinary troops that only patch things up a little (Scarabs, weapon servitors). */
    public static double leader(String ebps) { double r = UaUnits.repairs(ebps); return r >= 40 || r > 0 && UaUnits.builds(ebps) ? r : 0; }
    public static String seen = "";

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        List<Foreman> l = new ArrayList<>();
        for (Census.Rec r : new ArrayList<>(Census.all())) if (r.kind == Census.Kind.WARRIOR && r.live instanceof WarriorEntity w && w.isAlive() && w.getWorld() instanceof ServerWorld sw && w.role() != null) {
            String e = w.role().row().ebps();
            double rate = leader(e);
            if (rate <= 0) continue;
            boolean b = UaUnits.builds(e);
            l.add(new Foreman(r.faction, r.owner, sw, w.getBlockPos(), b));
            work(sw, w, r.faction, r.owner, rate, b);
        }
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            DowData.Role role = DowWorld.playerFaction(p) < 0 || !p.isAlive() || p.isSpectator() ? null : DowWorld.playerRole(p);
            double rate = role == null ? 0 : leader(role.row().ebps());
            if (rate <= 0) continue;
            l.add(new Foreman(DowWorld.playerFaction(p), p.getUuid(), p.getServerWorld(), p.getBlockPos(), UaUnits.builds(role.row().ebps())));
            mend(p.getServerWorld(), p, DowWorld.playerFaction(p), p.getUuid(), rate);
        }
        now = l;
        seen = l.size() + " of " + Census.all().size();
    }

    private static boolean ours(StructureEntity s, int faction, UUID owner) { return s.isAlive() && s.faction() == faction && Objects.equals(s.owner(), owner); }

    private static double edge(LivingEntity a, LivingEntity b) {
        Box q = b.getBoundingBox();
        double x = Math.max(0, Math.max(q.minX - a.getX(), a.getX() - q.maxX)), z = Math.max(0, Math.max(q.minZ - a.getZ(), a.getZ() - q.maxZ));
        return Math.sqrt(x * x + z * z);
    }

    private static boolean hit(LivingEntity e) { return e.age - e.getLastAttackedTime() < 60 && e.getAttacker() != null; }

    private static void work(ServerWorld w, WarriorEntity m, int faction, UUID owner, double rate, boolean builds) {
        // a foe he has killed is no reason to stop working
        if (m.getTarget() != null && m.getTarget().isAlive() || hit(m)) return;
        if (builds) {
            StructureEntity best = null;
            for (StructureEntity s : w.getEntitiesByClass(StructureEntity.class, m.getBoundingBox().expand(40, 16, 40), x -> !x.built() && ours(x, faction, owner))) if (edge(m, s) < 24 && (best == null || edge(m, s) < edge(m, best))) best = s;
            if (best != null) {
                if (edge(m, best) <= 8) { build(best, (int) Math.round(20 * Trees.of(m, owner, faction, Trees.Effect.BUILD))); m.getLookControl().lookAt(best); m.swingHand(net.minecraft.util.Hand.MAIN_HAND); }
                else if (m.orderPos() == null && m.getNavigation().isIdle()) m.getNavigation().startMovingTo(best, 1);
                return;
            }
        }
        mend(w, m, faction, owner, rate);
    }

    /** As much as one worker of this army adds in so many ticks. */
    public static void build(StructureEntity s, int ticks) {
        var f = DowData.faction(s.faction());
        float rate = f == null || f.worker() == null ? 1 : f.worker().row().buildRate();
        s.build(ticks * rate / Math.max(1, s.row().buildSeconds() * 20f * (s.owner() != null ? DowWorld.buildTimeMult(s.getServer()) : 1)));
    }

    private static void mend(ServerWorld w, LivingEntity m, int faction, UUID owner, double rate) {
        if (!Match.settings().on(WorldOption.REPAIR) || hit(m)) return;
        String ebps = m instanceof WarriorEntity k && k.role() != null ? k.role().row().ebps() : m instanceof ServerPlayerEntity q && DowWorld.playerRole(q) != null ? DowWorld.playerRole(q).row().ebps() : null;
        int hands = Bless.hands(ebps, owner, faction);
        List<LivingEntity> l = new ArrayList<>(w.getEntitiesByClass(LivingEntity.class, m.getBoundingBox().expand(16, 8, 16), x -> x.isAlive() && x != m && x.getHealth() < x.getMaxHealth() - 0.05 && edge(m, x) <= 10 && friend(x, faction)));
        // with servo-arms he sees to himself too, and that takes one of his hands
        if (hands > 1 && m.getHealth() < m.getMaxHealth() - 0.05) l.add(m);
        l.sort(java.util.Comparator.comparingDouble(e -> e.getHealth() / e.getMaxHealth()));
        double fast = rate * Trees.of(m, owner, faction, Trees.Effect.REPAIR);
        for (int i = 0; i < Math.min(hands, l.size()); i++) mend(w, m, l.get(i), fast);
    }

    private static boolean friend(LivingEntity e, int faction) {
        int f = e instanceof StructureEntity s && s.built() ? s.faction() : e instanceof VehicleEntity v ? v.faction() : -1;
        return f >= 0 && (f == faction || gg.dowcraft.apoc.world.Teams.allied(f, faction));
    }

    private static void mend(ServerWorld w, LivingEntity by, LivingEntity e, double rate) {
        e.setHealth(Math.min(e.getMaxHealth(), e.getHealth() + Scale.points(rate)));
        w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, e.getX(), e.getY() + e.getHeight() * 0.4, e.getZ(), 8, e.getWidth() * 0.4, e.getHeight() * 0.25, e.getWidth() * 0.4, 0.05);
        if (w.getTime() % 40 < 20) w.playSound(null, by.getBlockPos(), SoundEvents.BLOCK_ANVIL_USE, SoundCategory.NEUTRAL, 0.3f, 1.4f);
    }

    /** Workers near a builder leader do everything a quarter faster. */
    public static double foreman(LivingEntity worker, UUID owner, int faction) { return worker != null && on() && near(worker.getWorld(), worker.getBlockPos(), owner, faction, 16, false) ? 1.25 * Trees.aura(worker.getUuid(), Trees.Effect.WORK) : worker == null ? 1 : Trees.aura(worker.getUuid(), Trees.Effect.WORK); }

    private static boolean near(net.minecraft.world.World w, BlockPos at, UUID owner, int faction, int far, boolean builds) {
        for (Foreman f : now) if (f.w == w && f.faction == faction && Objects.equals(f.owner, owner) && (!builds || f.builds) && f.at.isWithinDistance(at, far)) return true;
        return false;
    }

    /** With one of them near, small things can be built outside the control area. */
    public static boolean forward(ServerPlayerEntity p, String kind, String id, BlockPos at) {
        return on() && (kind.equals("turret") || kind.equals("listening_post") || id.contains(".dc_") || id.contains("mine")) && near(p.getWorld(), at, p.getUuid(), DowWorld.playerFaction(p), 24, true);
    }

    /** You are one yourself: right-click with an empty hand and lend a hand. */
    public static boolean hands(ServerPlayerEntity p, LivingEntity e) {
        if (!on() || !p.getMainHandStack().isEmpty() || p.isSneaking() || DowWorld.playerFaction(p) < 0) return false;
        DowData.Role role = DowWorld.playerRole(p);
        double rate = role == null ? 0 : leader(role.row().ebps());
        int f = DowWorld.playerFaction(p);
        boolean frame = e instanceof StructureEntity s && !s.built() && ours(s, f, p.getUuid());
        if (rate <= 0 || !frame && !(friend(e, f) && e.getHealth() < e.getMaxHealth() - 0.05) || frame && !UaUnits.builds(role.row().ebps())) return false;
        long now = p.getWorld().getTime();
        if (now - clicked.getOrDefault(p.getUuid(), -99L) < 20) return true;
        clicked.put(p.getUuid(), now);
        p.swingHand(net.minecraft.util.Hand.MAIN_HAND, true);
        if (frame) { build((StructureEntity) e, 100); p.getServerWorld().playSound(null, e.getBlockPos(), SoundEvents.BLOCK_ANVIL_USE, SoundCategory.NEUTRAL, 0.3f, 1.4f); }
        else mend(p.getServerWorld(), p, e, rate * 5);
        return true;
    }

    /** What he can do, in plain words; empty for everybody else. */
    public static String words(String ebps) {
        if (leader(ebps) <= 0) return "";

        return (UaUnits.builds(ebps) ? "Builds and repairs like three workers." : "Repairs like three workers.") + (on() ? " Workers near him work faster." + (UaUnits.builds(ebps) ? " With him you can build turrets and walls away from your base." : "") : "") + Bless.words(ebps);
    }
}
