package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.block.AbstractFireBlock;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Flamers set things alight and meltas melt their way through blocks. Which gun is which comes from UA's weapon names. */
public final class Heat {
    /** power = how much a melta melts with one shot; stone takes 55, obsidian 1510. */
    public record Shot(boolean flame, float power) {
        public boolean melta() { return power > 0; }
        public boolean any() { return flame || power > 0; }
    }

    public static final Shot COLD = new Shot(false, 0);
    private static final Pattern MELTA = Pattern.compile("melta|fusion_|inferno_pistol");
    private static final Pattern FLAME = Pattern.compile("flamer|flamestorm|incinerator|burna|inferno|daemon_fire|firebolt|firesword|warp_fire|holy_fire");
    private static final Pattern NOT = Pattern.compile("bolter|nodmg|melee");
    private static final int BURN = 160, MOST = 150;
    private static final Map<String, List<Shot>> guns = new HashMap<>();
    /** Fires we lit and when to put them out, so a battle doesn't burn the whole map down. */
    private static final Map<BlockPos, Long> fires = new LinkedHashMap<>();
    private static net.minecraft.registry.RegistryKey<net.minecraft.world.World> where;

    private Heat() {}

    public static void reset() { fires.clear(); }

    public static Shot weapon(String path) {
        String n = Blueprints.base(path);
        if (NOT.matcher(n).find()) return COLD;
        if (MELTA.matcher(n).find()) return new Shot(false, n.contains("megamelta") ? 400 : n.contains("multi") || n.contains("heavy") || n.contains("tri_") || n.contains("cascade") ? 45 : n.contains("pistol") ? 12 : 20);
        return FLAME.matcher(n).find() ? new Shot(true, 0) : COLD;
    }

    /** The guns a unit starts with, one for each hardpoint, blades left out. */
    private static synchronized List<Shot> guns(String ebps) {
        return guns.computeIfAbsent(ebps, k -> {
            List<Shot> l = new ArrayList<>();
            byte[] b = UaFiles.read(ebps);
            if (b == null) b = DowFiles.read(ebps);
            if (b == null) return l;
            Rgd r = Rgd.parse(b);
            for (int h = 1; h <= 12; h++) {
                String w = r.str("combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", "weapon_01", "weapon");
                if (w == null || w.isBlank()) continue;
                byte[] g = UaFiles.read("attrib/weapon/" + Blueprints.base(w) + ".rgd");
                if (g != null && !Rgd.parse(g).bool("melee_weapon")) l.add(weapon(w));
            }
            return l;
        });
    }

    /** What this shot is. A tank with several guns fires one of them each time. */
    public static Shot of(Entity by) {
        if (by instanceof ServerPlayerEntity p && !(p.getVehicle() instanceof VehicleEntity)) {
            DowData.Role r = gg.dowcraft.item.Items2.role(p.getMainHandStack());
            return r == null ? COLD : hand(r, gg.dowcraft.item.Items2.upgrade(p.getMainHandStack()));
        }
        if (by instanceof WarriorEntity w) return w.role() == null ? COLD : hand(w.role(), w.rangedUp());
        if (by instanceof ServerPlayerEntity p) by = p.getVehicle();
        String e = by instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : by instanceof StructureEntity s && s.row() != null ? s.row().ebps() : null;
        List<Shot> l = e == null ? List.of() : guns(e);
        return l.isEmpty() ? COLD : l.get(by.getWorld().random.nextInt(l.size()));
    }

    private static Shot hand(DowData.Role r, int up) {
        String w = Siege.upgradeWeapon(r.row(), up);
        if (w != null) return weapon(w);
        List<Shot> l = guns(r.row().ebps());
        return l.isEmpty() ? COLD : l.get(0);
    }

    /** True when a melta melted something, so the shot does nothing more to the wall. */
    public static boolean hit(ServerWorld w, HitResult hit, Entity by, Shot s) {
        return hit(w, hit, by, Siege.side(by), s);
    }

    public static boolean hit(ServerWorld w, HitResult hit, Entity by, int side, Shot s) {
        int fire = (int) Match.settings().get(WorldOption.FIRE);
        if (hit instanceof EntityHitResult e) {
            Entity t = e.getEntity();
            if (fire == 0 || !(t instanceof LivingEntity) || t instanceof VehicleEntity || t instanceof StructureEntity || friend(side, t)) return false;
            t.setOnFireFor(s.flame ? 4 : 2);
            if (s.flame && fire == 2 && w.random.nextInt(3) == 0) light(w, t.getBlockPos());
            return false;
        }
        if (!(hit instanceof BlockHitResult b) || hit.getType() != HitResult.Type.BLOCK) return false;
        boolean melted = false;
        // troops that miss don't dig holes under each other's feet
        if (s.melta() && (by instanceof ServerPlayerEntity || b.getSide() != Direction.UP)) melted = Siege.melt(w, b.getBlockPos(), b.getSide().getOpposite(), s.power, side) > 0;
        if (fire == 2 && (s.flame || melted && w.random.nextInt(3) == 0)) light(w, b.getBlockPos().offset(b.getSide()));
        return melted;
    }

    private static boolean friend(int side, Entity t) {
        int f = Siege.side(t);
        return side >= 0 && f >= 0 && (f == side || Teams.allied(f, side)) && !Match.settings().on(WorldOption.FRIENDLY_FIRE);
    }

    private static void light(ServerWorld w, BlockPos p) {
        if (fires.size() >= MOST || !w.getBlockState(p).isAir()) return;
        BlockState f = AbstractFireBlock.getState(w, p);
        if (!f.canPlaceAt(w, p)) return;
        w.setBlockState(p, f);
        where = w.getRegistryKey();
        fires.put(p.toImmutable(), w.getTime() + BURN);
    }

    /** Fire grenades light the ground around them, melta bombs melt a hole. */
    public static void blast(ServerWorld w, Vec3d at, Entity by, int side, float radius, boolean melta) {
        BlockPos mid = BlockPos.ofFloored(at);
        if (melta) {
            for (BlockPos p : BlockPos.iterate(mid.add(-1, -1, -1), mid.add(1, 1, 1))) if (!w.getBlockState(p).isAir() && p.getSquaredDistance(mid) <= 2) Siege.melt(w, p.toImmutable(), Direction.DOWN, 60, side);
            return;
        }
        int fire = (int) Match.settings().get(WorldOption.FIRE), r = Math.round(Math.min(4, radius));
        if (fire == 0) return;
        for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, new Box(mid).expand(r), x -> !(x instanceof VehicleEntity) && !(x instanceof StructureEntity) && !friend(side, x))) e.setOnFireFor(4);
        if (fire == 2) for (int i = 0; i < 10; i++) {
            BlockPos p = mid.add(w.random.nextBetween(-r, r), 2, w.random.nextBetween(-r, r));
            for (int k = 0; k < 4 && w.getBlockState(p.down()).isAir(); k++) p = p.down();
            light(w, p);
        }
    }

    static void hiss(ServerWorld w, BlockPos p) {
        w.spawnParticles(ParticleTypes.LAVA, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 6, 0.3, 0.3, 0.3, 0);
        w.spawnParticles(ParticleTypes.LARGE_SMOKE, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0.02);
        w.playSound(null, p, SoundEvents.BLOCK_LAVA_EXTINGUISH, SoundCategory.BLOCKS, 0.5f, 1.2f);
    }

    /** Once a second. */
    public static void tick(ServerWorld w) {
        if (fires.isEmpty() || w.getRegistryKey() != where) return;
        long now = w.getTime();
        fires.entrySet().removeIf(e -> {
            if (e.getValue() > now) return false;
            if (w.isChunkLoaded(e.getKey()) && w.getBlockState(e.getKey()).getBlock() instanceof AbstractFireBlock) w.removeBlock(e.getKey(), false);
            return true;
        });
    }
}
