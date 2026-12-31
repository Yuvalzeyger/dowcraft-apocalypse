package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * What worker upgrades give besides numbers (worker rework, section 3): the things a table row cannot say.
 * Chaos Forced Labor and the Whip, the Sisters' hidden Servitors, Scarab guards, Tau drones that hop, Dark Eldar slaves' last gift.
 * The buttons of these trees (Sacrifice, mines, the kannon, the Almoness' blessings, tunnels...) are in Deeds. Rule WORKER_FEATS.
 */
public final class Feats {
    private static final Map<UUID, Long> guarded = new HashMap<>();
    /** Forced Labor: how much faster, and the share of his health a Heretic loses each second he works, by worker upgrade 0 to 5. */
    public static final double FORCED = 1.3;
    public static final double[] TOLL = {1.2, 1.0, 0.8, 0.6, 0.5, 0.5};

    private Feats() {}

    public static void clear() { guarded.clear(); }
    public static boolean on() { return Match.server() != null && Match.settings().on(WorldOption.WORKER_FEATS) && Workers.on(); }
    private static String race(int f) { return f < 0 || f >= Sheets.FACTIONS.size() ? "" : Sheets.FACTIONS.get(f).id(); }

    /** On top of the tools and the table. */
    public static double pace(UUID owner, int side, String race, int level) {
        if (!on()) return 1;
        if (race.equals("chaos")) return FORCED;
        if (race.equals("tyranids") && level >= 4 && owner != null && Biomass.has(Match.server(), owner) && Biomass.get(Match.server(), owner) > Biomass.ADRENAL_FROM) return Biomass.ADRENAL;
        return 1;
    }

    private static boolean works(WorkerEntity k) { return k.gather() > 0 || k.building() || !((Crew.Busy) k).apoc$busy().isEmpty() || Jobs.of(k) != null; }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        if (!on()) return;
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (r.kind != Census.Kind.WORKER || !(r.live instanceof WorkerEntity k) || !k.isAlive() || !(k.getWorld() instanceof ServerWorld w)) continue;
            String race = race(k.faction());
            int l = Workers.level(r.owner, r.faction);
            switch (race) {
                case "chaos" -> {
                    if (!works(k)) { if (k.getHealth() < k.getMaxHealth()) k.heal(k.getMaxHealth() * 0.01f); break; }
                    // the Whip (upgrade 4): with one of your soldiers watching within 12 blocks the work costs nothing
                    if (l >= 4 && w.getEntitiesByClass(WarriorEntity.class, k.getBoundingBox().expand(12, 6, 12), x -> x.isAlive() && x.faction() == k.faction() && java.util.Objects.equals(x.owner(), k.owner())).size() > 0) break;
                    float floor = l >= 5 ? 1 : k.getMaxHealth() * 0.2f, loss = (float) (k.getMaxHealth() * TOLL[Math.max(0, Math.min(5, l))] / 100);
                    if (k.getHealth() > floor) k.setHealth(Math.max(floor, k.getHealth() - loss));
                }
                case "sisters" -> {
                    // hidden at all times from upgrade 4, except next to what he takes apart
                    if (l >= 4 && w.getEntitiesByClass(StructureEntity.class, k.getBoundingBox().expand(8, 6, 8), x -> x.isAlive() && x.faction() != k.faction()).isEmpty()) { Stealth.cloak(r.id, w.getTime() + 40); if (!Stealth.on()) k.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, 60, 0, true, false, false)); }
                }
                case "necrons" -> {
                    // attack Scarabs come to guard a builder that is hit (upgrade 4), once a minute for each
                    if (l < 4 || k.getAttacker() == null || k.age - k.getLastAttackedTime() > 40 || w.getTime() - guarded.getOrDefault(r.id, -9999L) < 1200) break;
                    Sheets.RoleRow row = Sheets.ROLES.stream().filter(x -> x.faction().equals("necrons") && x.id().contains("scarab") && !x.id().contains("builder")).findFirst().orElse(null);
                    if (row == null) break;
                    guarded.put(r.id, w.getTime());
                    for (int i = 0; i < 2; i++) {
                        WarriorEntity g = DowCraft.WARRIOR.create(w);
                        g.refreshPositionAndAngles(k.getX() + (i == 0 ? 1.5 : -1.5), k.getY(), k.getZ() + 1, 0, 0);
                        g.setup(k.faction(), k.army(), DowData.localSlot(row), k.owner());
                        if (k.owner() == null) g.setHome(k.getBlockPos());
                        w.spawnEntity(g);
                        g.setTarget(k.getAttacker());
                    }
                    w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, k.getX(), k.getY() + 0.5, k.getZ(), 20, 1, 0.3, 1, 0.05);
                }
                case "tau" -> {
                    // drones fly: stuck or far from where they are going, they hop up to so many blocks straight there
                    double fly = Trees.get(race, Trees.WORKER, Trees.Effect.FLY, l);
                    BlockPos to = k.getNavigation().getTargetPos();
                    if (fly <= 0 || to == null || k.getNavigation().isIdle() || to.getSquaredDistance(k.getPos()) < 36 || !(k.horizontalCollision || w.getTime() % 3 == 0)) break;
                    Vec3d go = Vec3d.ofBottomCenter(to).subtract(k.getPos());
                    double far = Math.min(fly, go.horizontalLength());
                    BlockPos at = gg.dowcraft.world.DowWorld.surface(w, (int) Math.floor(k.getX() + go.x / go.horizontalLength() * far), (int) Math.floor(k.getZ() + go.z / go.horizontalLength() * far));
                    if (Math.abs(at.getY() - k.getY()) > fly || !w.isChunkLoaded(at)) break;
                    w.spawnParticles(ParticleTypes.CLOUD, k.getX(), k.getY() + 0.5, k.getZ(), 6, 0.2, 0.2, 0.2, 0.01);
                    k.requestTeleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                }
                default -> {}
            }
        }
    }

    /** A Dark Eldar slave dies (upgrade 4, "pain engines"): his death feeds his master 8 souls. */
    public static void died(LivingEntity e) {
        if (!(e instanceof WorkerEntity k) || e.getServer() == null || !on() || k.owner() == null || !race(k.faction()).equals("dark_eldar") || Workers.level(k.owner(), k.faction()) < 4) return;
        if (e.getServer().getPlayerManager().getPlayer(k.owner()) instanceof ServerPlayerEntity p) Stock.gift(p, 8);
    }
}
