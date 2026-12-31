package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.ai.Apex;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.entity.VehicleEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** What the weight and build of a machine means for the world: superheavies crush what is in their way, some vehicles cross water and some drown in it. */
public final class Heavy {
    /** Skimmers of the Eldar, Dark Eldar, Tau and Necrons, and land speeders. */
    private static final Pattern HOVER = Pattern.compile("falcon|fire_prism|wave_serpent|storm_serpent|vyper|cobra|eldar.*scorpion|night_spinner|raider(?!s)|ravager|venom|reaver_jetbike|dais|devilfish|hammerhead|skyray|sky_ray|piranha|land_speeder|landspeeder|ghost_ark|monolith|destroyer|barge|doomsday|aeonic|warp_spider_tank|screamer|tau_.*tank");
    /** The amphibious Chimera and what is built on its hull. */
    private static final Pattern FLOAT = Pattern.compile("chimera|hellhound|basilisk|manticore|griffon|medusa|hydra|gorgon|deathstrike|colossus");
    private static final Map<String, Integer> kinds = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> big = new ConcurrentHashMap<>();
    private static final Map<UUID, Vec3d> last = new HashMap<>();
    private static final Map<UUID, Integer> wet = new HashMap<>();
    private static int budget;
    /** The tag of a vehicle whose dozer blade is down. */
    public static final String DOZER = "apoc_dozer";
    private static boolean dozing;
    /** The Leman Russ Demolisher and the Vindicators carry a dozer blade. */
    public static boolean dozer(gg.dowcraft.Sheets.VehicleRow r) { return r != null && r.id().toLowerCase(java.util.Locale.ROOT).matches(".*(demolisher|vindicator).*"); }

    private Heavy() {}

    public static void clear() { last.clear(); wet.clear(); }

    private static String name(String ebps) { return ebps.substring(ebps.lastIndexOf('/') + 1); }

    /** Troop carriers on the Rhino hull: they swim, slowly, and can't fire while they do. */
    private static final Pattern POOR = Pattern.compile("rhino|razorback|immolator|repressor");
    /** Sealed hulls and walkers: they drive across the bottom. */
    private static final Pattern SEALED = Pattern.compile("land_raider|landraider|dreadnought|wraithlord|talos|tomb_stalker|killa_kan|deff_dread|defiler|soul_grinder");

    /** 0 sinks, 1 swims, 2 hovers, 3 swims badly, 4 sealed: drives across the bottom (T46). */
    public static int water(String ebps) {
        return kinds.computeIfAbsent(ebps, k -> { String n = name(k); return SEALED.matcher(n).find() || titan(k) ? 4 : HOVER.matcher(n).find() ? 2 : FLOAT.matcher(n).find() ? 1 : POOR.matcher(n).find() ? 3 : 0; });
    }

    /** How fast it is in water compared with land. */
    public static double wet(VehicleEntity v) {
        if (v.row() == null || !v.isTouchingWater()) return 1;
        return switch (water(v.row().ebps())) { case 1 -> 0.7; case 3 -> 0.35; case 4 -> 0.55; default -> 1; };
    }

    /** A Rhino that swims can't fire. */
    public static boolean dumb(VehicleEntity v) { return v.row() != null && v.isTouchingWater() && water(v.row().ebps()) == 3; }

    public static String words(String ebps) { return switch (water(ebps)) { case 1 -> "Swims."; case 2 -> "Hovers over water."; case 3 -> "Swims slowly, and can't fire while it does."; case 4 -> "Sealed: drives across the bottom of lakes and seas."; default -> "Sinks in deep water."; }; }

    private static boolean flies(VehicleEntity v) { return gg.dowcraft.Sheets.FLIGHT.stream().anyMatch(x -> x.kind().equals(v.row().kind())); }

    public static boolean glides(VehicleEntity v) { if (v.row() == null || flies(v)) return false; int k = water(v.row().ebps()); return k == 1 || k == 2 || k == 3; }

    public static boolean titan(String ebps) { return Apex.armour(ebps).contains("titan"); }

    /** Titans and vehicles that take 200 relics or more. */
    public static boolean superheavy(String ebps) { return big.computeIfAbsent(ebps, k -> titan(k) || !k.contains("/orks/") && Stock.cost(k, 1, -1)[Stock.POP] >= 200 || k.contains("/orks/") && k.matches(".*(gargant|squiggoth|battlefortress|stompa).*")); }

    /** Both sides, every tick: the water line. */
    public static void afloat(VehicleEntity v) {
        if (!v.isTouchingWater() || v.row() == null) return;
        // steel doesn't float: it walks or drives along the bottom
        if (!glides(v)) { if (!flies(v) && v.getFluidHeight(FluidTags.WATER) > 0.8 && !v.isOnGround() && !v.horizontalCollision) v.setVelocity(v.getVelocity().x, Math.min(v.getVelocity().y, -0.3), v.getVelocity().z); return; }
        double deep = v.getFluidHeight(FluidTags.WATER), line = water(v.row().ebps()) == 2 ? 0.1 : Math.min(1, v.getHeight() * 0.35);
        if (deep > line) v.setVelocity(v.getVelocity().x, Math.min(0.25, Math.max(v.getVelocity().y, 0) + 0.06), v.getVelocity().z);
        v.setOnGround(true);
    }

    /** Every tick. */
    public static void tick(ServerWorld w, long t) {
        budget = 900;
        int crush = (int) Match.settings().get(WorldOption.TRAMPLE);
        for (Census.Rec r : Census.all()) {
            if (!(r.live instanceof VehicleEntity v) || v.getWorld() != w || !v.isAlive() || v.row() == null || flies(v)) continue;
            if (t % 20 == Math.floorMod(v.getId(), 20)) water(w, v);
            if (t % 40 == 7) { EntityAttributeInstance a = v.getAttributeInstance(EntityAttributes.GENERIC_SAFE_FALL_DISTANCE); if (a != null && a.getBaseValue() < 7) a.setBaseValue(7); }
            if (superheavy(v.row().ebps())) stride(v, t);
            // ordinary vehicles roll up a ledge one block high without having to hop; walkers step over a block and a half
            else if (t % 40 == 11) { EntityAttributeInstance a = v.getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT); double h = walker(v) ? 1.6 : 1.1; if (a != null && a.getBaseValue() < h) a.setBaseValue(h); }
            turn(v);
            if (crush > 0 && t % 4 == Math.floorMod(v.getId(), 4) && superheavy(v.row().ebps())) crush(w, v, crush);
            else if (t % 2 == 0 && v.getCommandTags().contains(DOZER) && Match.settings().on(WorldOption.DOZER)) { dozing = true; try { crush(w, v, 3); } finally { dozing = false; } }
            if (t % 4 == Math.floorMod(v.getId() + 2, 4) && superheavy(v.row().ebps())) stomp(w, v);
        }
    }

    private static final Map<Integer, Float> faced = new java.util.HashMap<>();
    private static final Map<String, Float> rates = new java.util.concurrent.ConcurrentHashMap<>();

    /** Degrees a vehicle may turn in a second. Titans and other giants: UA's own rotation rate, between 8 and 40. Everything else on tracks, wheels or legs: 110. */
    public static float turnRate(String ebps) {
        return rates.computeIfAbsent(ebps, k -> {
            if (!superheavy(k)) return 110f;
            float r = 0;
            try { byte[] b = gg.dowcraft.apoc.files.UaFiles.read(k); if (b != null) r = gg.dowcraft.dow.Rgd.parse(b).num(0, "moving_ext", "rotation_rate"); } catch (RuntimeException ignored) {}
            // UA writes 900 for the Imperator: a number that means "do not limit", and it is the slowest of them all
            return r <= 0 || r > 180 ? 8f : Math.max(8f, Math.min(40f, r));
        });
    }

    /** Steered by its hull (tanks, trucks, bikes, walkers, titans), not by where the driver looks (aircraft and skimmers). */
    /** A true aircraft (not a skimmer), with the rule for it on. */
    public static boolean plane(VehicleEntity v) { return v.row() != null && flies(v) && Apex.armour(v.row().ebps()).contains("air") && Match.settings().on(WorldOption.FLIGHT_MODEL); }

    /** High enough over the ground to count as flying. */
    public static boolean aloft(VehicleEntity v) { return !v.isOnGround() && v.getY() - v.getWorld().getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, v.getBlockX(), v.getBlockZ()) > 1.5; }

    /** Degrees a second an aircraft turns: the giants wide, fighters tight. */
    public static float bankRate(gg.dowcraft.Sheets.VehicleRow r) { return superheavy(r.ebps()) ? 35 : 80; }

    public static boolean hull(VehicleEntity v) { return v.row() != null && !flies(v); }

    /** Walks on legs and is no giant: Dreadnoughts, Sentinels, Killa Kans, Wraithlords, battlesuits. */
    public static boolean walker(VehicleEntity v) { return v.row() != null && !superheavy(v.row().ebps()) && v.row().id().toLowerCase(java.util.Locale.ROOT).matches(".*(dreadnought|sentinel|killa|kan|dread|wraithlord|walker|defiler|penitent|crisis|talos|spyder|broadside|battlesuit).*"); }

    /** Degrees a second the hull turns under a driver's hands: giants at UA's own rate, bikes 200, walkers 130, the rest 100. */
    public static float steerRate(gg.dowcraft.Sheets.VehicleRow r) {
        if (superheavy(r.ebps())) return turnRate(r.ebps());
        String n = r.id().toLowerCase(java.util.Locale.ROOT);
        return n.matches(".*(bike|jetbike|trike|buggy|trakk|speeder).*") ? 200 : n.matches(".*(dreadnought|sentinel|killa|kan|dread|wraithlord|walker|defiler|penitent|crisis|talos|spyder).*") ? 130 : 100;
    }

    /** Big machines turn slowly: the body follows where it wants to face, so many degrees a tick and no more. */
    private static void turn(VehicleEntity v) {
        // a driver steers within the hull's own rate already
        if (v.hasControllingPassenger()) { faced.put(v.getId(), v.getYaw()); return; }
        float max = turnRate(v.row().ebps()) / 20f, now = v.getYaw();
        Float was = faced.get(v.getId());
        if (was == null || v.age < 5) { faced.put(v.getId(), now); return; }
        float d = net.minecraft.util.math.MathHelper.wrapDegrees(now - was);
        if (Math.abs(d) > max) {
            now = was + Math.signum(d) * max;
            v.setYaw(now);
            v.prevYaw = now - Math.signum(d) * max;
            v.setBodyYaw(now);
            v.setHeadYaw(now);
        }
        faced.put(v.getId(), now);
    }

    /** Nothing that big fits any path Minecraft can find, so it goes straight there and steps over what it can. */
    private static void stride(VehicleEntity v, long t) {
        if (t % 40 == 0) {
            EntityAttributeInstance a = v.getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT);
            double h = Math.max(1.1, Math.min(6, v.getHeight() * 0.22));
            if (a != null && a.getBaseValue() < h) a.setBaseValue(h);
        }
        if (v.hasControllingPassenger() || v.mode() == 2) return;
        Vec3d to = v.orderPos() != null ? v.orderPos().toCenterPos() : null;
        if (v.getTarget() != null && v.getTarget().isAlive() && v.distanceTo(v.getTarget()) > 24 && to == null) to = v.getTarget().getPos();
        if (to == null || Math.hypot(to.x - v.getX(), to.z - v.getZ()) < 5) return;
        v.getNavigation().stop();
        v.getMoveControl().moveTo(to.x, v.getY(), to.z, 1);
    }

    private static void water(ServerWorld w, VehicleEntity v) {
        EntityAttributeInstance a = v.getAttributeInstance(EntityAttributes.GENERIC_WATER_MOVEMENT_EFFICIENCY);
        if (!v.isTouchingWater()) { wet.remove(v.getUuid()); return; }
        // tracks, legs and hulls of tens of tonnes aren't slowed the way a swimmer is
        if (a != null && a.getBaseValue() < 1) a.setBaseValue(1);
        if (glides(v) || water(v.row().ebps()) == 4) return;
        boolean under = w.getFluidState(BlockPos.ofFloored(v.getX(), v.getY() + v.getHeight() - 0.2, v.getZ())).isIn(FluidTags.WATER);
        if (!under) { wet.remove(v.getUuid()); return; }
        int n = wet.merge(v.getUuid(), 1, Integer::sum);
        if (n == 1 && v.owner() != null && w.getServer().getPlayerManager().getPlayer(v.owner()) instanceof ServerPlayerEntity p) p.sendMessage(Text.literal(v.getName().getString() + " is flooding. The water is deeper than it is high.").formatted(Formatting.RED), false);
        if (n > 4) v.damage(w.getDamageSources().drown(), v.getMaxHealth() * 0.04f);
    }

    private static boolean soft(BlockState b) { return b.isIn(BlockTags.LEAVES) || b.isIn(BlockTags.LOGS) || b.isReplaceable() || b.isIn(BlockTags.FLOWERS) || b.isIn(BlockTags.SAPLINGS) || b.isIn(BlockTags.CROPS) || b.isOf(Blocks.BAMBOO) || b.isOf(Blocks.CACTUS) || b.isOf(Blocks.SUGAR_CANE) || b.isIn(BlockTags.WART_BLOCKS) || b.isOf(Blocks.MUSHROOM_STEM) || b.isOf(Blocks.RED_MUSHROOM_BLOCK) || b.isOf(Blocks.BROWN_MUSHROOM_BLOCK); }

    public static boolean natural(BlockState b) { return soft(b) || b.isIn(BlockTags.OVERWORLD_CARVER_REPLACEABLES) || b.isIn(BlockTags.SNOW) || b.isIn(BlockTags.ICE) || b.isIn(BlockTags.BASE_STONE_NETHER) || b.isIn(BlockTags.COAL_ORES) || b.isIn(BlockTags.IRON_ORES) || b.isIn(BlockTags.COPPER_ORES) || b.isOf(Blocks.END_STONE); }

    private static final Map<UUID, Vec3d> trod = new HashMap<>();

    /** Rule STOMP_KILLS: foot soldiers under a walking giant take 55 damage, friends too. Only while it moves; never giants on foot, vehicles or buildings. */
    private static void stomp(ServerWorld w, VehicleEntity v) {
        int mode = (int) Match.settings().get(WorldOption.STOMP_KILLS);
        Vec3d now = v.getPos(), was = trod.put(v.getUuid(), now);
        if (mode <= 0 || was == null || was.squaredDistanceTo(now) < 0.02) return;
        float[] box = Sizes.box(v.row().ebps());
        double wide = Math.min(9, Math.max(v.getWidth(), box == null ? 0 : box[0]) / 2 + 0.8);
        for (net.minecraft.entity.LivingEntity e : w.getEntitiesByClass(net.minecraft.entity.LivingEntity.class, new net.minecraft.util.math.Box(now.x - wide, now.y - 1, now.z - wide, now.x + wide, now.y + 3, now.z + wide), e -> e.isAlive() && e != v)) {
            if (e instanceof VehicleEntity || e instanceof gg.dowcraft.entity.StructureEntity || e.getHeight() > 3.2f || v.hasPassenger(e)) continue;
            if (e instanceof net.minecraft.server.network.ServerPlayerEntity p && (p.isCreative() || p.isSpectator())) continue;
            // 55 points to whoever is under the foot, friend or foe (Yuval, 31 Dec)
            float n = 55;
            e.timeUntilRegen = 0;
            Scale.fixed = n;
            try { e.damage(w.getDamageSources().mobAttack(v), n); } finally { Scale.fixed = -1; }
            w.spawnParticles(ParticleTypes.CRIT, e.getX(), e.getY() + 0.3, e.getZ(), 8, 0.4, 0.1, 0.4, 0.1);
        }
        if (trod.size() > 500) trod.clear();
    }

    private static void crush(ServerWorld w, VehicleEntity v, int level) {
        Vec3d now = v.getPos(), was = last.put(v.getUuid(), now);
        if (was == null || was.squaredDistanceTo(now) < 0.01 && !v.horizontalCollision) return;
        float[] box = Sizes.box(v.row().ebps());
        double times = dozing ? 1 : Match.settings().get(WorldOption.DESTROY_STOMP);
        if (times <= 0) return;
        double wide = Math.min(16, (Math.max(v.getWidth(), box == null ? 0 : box[0]) / 2 * 1.2 + 0.4) * times);
        int high = (int) Math.min(22, Math.ceil(v.getHeight()) + 1), feet = (int) Math.floor(v.getY() + 0.4), r = (int) Math.ceil(wide * 1.5) + 2;
        Vec3d go = now.subtract(was).multiply(1, 0, 1);
        go = go.lengthSquared() < 1e-4 ? Vec3d.fromPolar(0, v.getYaw()) : go.normalize();
        double cx = now.x, cz = now.z;
        BlockPos.Mutable p = new BlockPos.Mutable();
        BlockState heard = null;
        int n = 0;
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
            double bx = Math.floor(cx) + x + 0.5, bz = Math.floor(cz) + z + 0.5;
            double along = (bx - now.x) * go.x + (bz - now.z) * go.z, side = Math.abs((bx - now.x) * go.z - (bz - now.z) * go.x);
            if (side > wide || along < -wide || along > wide + 1.4 || !w.isChunkLoaded(p.set(bx, feet, bz))) continue;
            boolean front = along > -0.5;
            int top = feet + high;
            for (int y = feet; y <= top && budget > 0; y++) {
                BlockState b = w.getBlockState(p.set((int) Math.floor(bx), y, (int) Math.floor(bz)));
                if (b.isAir() || !b.getFluidState().isEmpty() || b.hasBlockEntity() || b.getHardness(w, p) < 0) continue;
                boolean plant = soft(b);
                if (!plant && (level < 2 || !front || level == 2 && !natural(b) || level == 3 && b.getBlock().getBlastResistance() > (dozing ? 1000 : 100))) continue;
                // a tree comes down whole, not with its crown hanging in the air
                if (b.isIn(BlockTags.LOGS) && y >= top - 1 && top < feet + high + 24) top++;
                w.setBlockState(p, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                budget--;
                if (++n % 9 == 1) w.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, b), bx, y + 0.5, bz, 6, 0.4, 0.4, 0.4, 0.05);
                if (heard == null || !b.isIn(BlockTags.LEAVES)) heard = b;
            }
        }
        if (heard != null && n > 2) w.playSound(null, v.getBlockPos(), heard.getSoundGroup().getBreakSound(), net.minecraft.sound.SoundCategory.BLOCKS, 1.6f, 0.6f);
    }
}
