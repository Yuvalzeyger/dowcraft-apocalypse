package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.block.FrameBlock;
import gg.dowcraft.block.WallBlock;
import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import gg.dowcraft.world.Walls;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Walls made of real blocks: guns that can hurt buildings in UA knock blocks out of them, builders put the blocks back,
 * and enemy armies wall in their bases. How much a gun does comes from UA's own weapon files (damage against tp_building_med),
 * so bolters and lasguns do nothing to a wall and a Baneblade blows a hole in it.
 */
public final class Siege {
    /** damage = what one shot does to a building in UA, radius = its blast in blocks. */
    public record Gun(float damage, float radius) {}

    private record Hurt(float damage, long time) {}

    private static final Gun NONE = new Gun(0, 0);
    private static final int MAX_BLOCKS = 60;
    private static final Map<String, Gun> guns = new HashMap<>();
    private static final Map<BlockPos, Hurt> cracked = new LinkedHashMap<>();
    private static Method cells, alongX, cx, cy, cz, cblock, cgate;

    private Siege() {}

    public static void register() {
        PlayerBlockBreakEvents.AFTER.register((w, p, pos, state, be) -> {
            // a hole you make yourself is a door, not damage
            if (w instanceof ServerWorld && state.getBlock() instanceof WallBlock && p instanceof ServerPlayerEntity q
                && state.get(WallBlock.FACTION) == DowWorld.playerFaction(q) && Match.state() != null) Match.state().doors.add(pos.asLong());
        });
    }

    public static void reset() { cracked.clear(); }

    // ---- guns

    private static Gun weapon(String path) {
        if (path == null || path.isBlank()) return NONE;
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!p.startsWith("attrib/")) p = "attrib/" + p;
        p = p.replaceAll("\\.(lua|rgd)$", "") + ".rgd";
        byte[] b = UaFiles.read(p);
        if (b == null) return NONE;
        Rgd r = Rgd.parse(b);
        String[] d = {"area_effect", "weapon_damage", "armour_damage"};
        float dmg = (r.num(0, d[0], d[1], d[2], "min_damage") + r.num(0, d[0], d[1], d[2], "max_damage")) / 2, pierce = 0;
        for (int i = 1; i < 32; i++) {
            String e = String.format("entry_%02d", i), t = r.str(d[0], d[1], d[2], "armour_piercing_types", e, "armour_type", "$REF");
            if (t != null && t.contains("tp_building_med")) pierce = r.num(0, d[0], d[1], d[2], "armour_piercing_types", e, "armour_piercing_value");
        }
        // rifles that chip a building for a few points don't break stone
        if (dmg * pierce / 100 < 8) return NONE;
        return new Gun(dmg * pierce / 100, r.num(0, "area_effect", "area_effect_information", "radius") * 0.8f);
    }

    /** The gun of a unit. best = its strongest one against buildings (vehicles), otherwise the first it carries. */
    public static synchronized Gun gun(String ebps, boolean best) {
        return guns.computeIfAbsent(ebps + best, k -> {
            Gun g = NONE;
            try {
                byte[] b = UaFiles.read(ebps);
                if (b == null) b = DowFiles.read(ebps);
                if (b == null) return NONE;
                Rgd r = Rgd.parse(b);
                for (int h = 1; h <= 12; h++) {
                    String[] at = {"combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", "weapon_01", "weapon"};
                    String w = r.str(at);
                    if (w == null || w.isBlank()) continue;
                    byte[] raw = UaFiles.read(file(w));
                    if (raw == null || Rgd.parse(raw).bool("melee_weapon")) continue;
                    Gun x = weapon(w);
                    if (!best) return x;
                    if (x.damage > g.damage) g = x;
                }
            } catch (RuntimeException e) {
                Apocalypse.LOG.warn("No weapon data for {}: {}", ebps, e.toString());
            }
            return g;
        });
    }

    private static String file(String w) {
        String p = w.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!p.startsWith("attrib/")) p = "attrib/" + p;
        return p.replaceAll("\\.(lua|rgd)$", "") + ".rgd";
    }

    /** The weapon file of a gun a trooper was upgraded with, or null for his normal one. */
    static String upgradeWeapon(Sheets.RoleRow r, int up) {
        return up < 0 || up >= r.upgrades().size() || r.upgrades().get(up).melee() ? null : r.upgrades().get(up).weapon();
    }

    private static final Map<String, Gun> upgraded = new HashMap<>();

    private static Gun hand(Sheets.RoleRow r, int up) {
        String w = upgradeWeapon(r, up);
        return w == null ? gun(r.ebps(), false) : upgraded.computeIfAbsent(w, Siege::weapon);
    }

    public static Gun gunOf(Entity e) {
        if (e instanceof ServerPlayerEntity p) {
            if (p.getVehicle() instanceof VehicleEntity v) return gunOf(v);
            DowData.Role r = gg.dowcraft.item.Items2.role(p.getMainHandStack());
            return r == null ? NONE : hand(r.row(), gg.dowcraft.item.Items2.upgrade(p.getMainHandStack()));
        }
        if (e instanceof VehicleEntity v && v.row() != null) return gun(v.row().ebps(), true);
        if (e instanceof WarriorEntity w && w.role() != null) return hand(w.role().row(), w.rangedUp());
        if (e instanceof StructureEntity s && s.row() != null) return gun(s.row().ebps(), true);
        return NONE;
    }

    /** The name of the weapon file somebody shoots with. */
    public static String weaponOf(Entity e) {
        Sheets.RoleRow r = null;
        int up = -1;
        if (e instanceof ServerPlayerEntity p) {
            if (p.getVehicle() instanceof VehicleEntity v) return weaponOf(v);
            DowData.Role x = gg.dowcraft.item.Items2.role(p.getMainHandStack());
            if (x != null) { r = x.row(); up = gg.dowcraft.item.Items2.upgrade(p.getMainHandStack()); }
        } else if (e instanceof WarriorEntity w && w.role() != null) { r = w.role().row(); up = w.rangedUp(); }
        if (r != null) { String u = upgradeWeapon(r, up); return u != null ? gg.dowcraft.apoc.files.Blueprints.base(u) : gg.dowcraft.apoc.files.UaUnits.firstWeapon(r.ebps(), false); }
        String ebps = e instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : e instanceof StructureEntity s && s.row() != null ? s.row().ebps() : null;
        return ebps == null ? "" : first.computeIfAbsent(ebps, k -> gg.dowcraft.apoc.files.UaUnits.firstWeapon(k, false));
    }

    private static final Map<String, String> first = new HashMap<>();
    private static long beat;
    private static int shown;

    /** UA's own hit effect and sound where a shot lands. Not more than a handful each tick, and only where somebody can see it. */
    public static void spark(ServerWorld w, net.minecraft.util.math.Vec3d at, Entity by, Entity hit) {
        if (beat != w.getTime()) { beat = w.getTime(); shown = 0; }
        if (shown >= 5 || w.getClosestPlayer(at.x, at.y, at.z, 56, false) == null) return;
        String s = gg.dowcraft.apoc.files.UaUnits.strikes(weaponOf(by), !(hit instanceof WarriorEntity || hit instanceof ServerPlayerEntity));
        if (!s.isEmpty() && gg.dowcraft.apoc.net.ApocNet.show(w, s, at, null, 1)) shown++;
    }

    public static int side(Entity e) {
        if (e instanceof ServerPlayerEntity p) return DowWorld.playerFaction(p);
        if (e instanceof VehicleEntity v) return v.faction();
        if (e instanceof WarriorEntity w) return w.faction();
        if (e instanceof StructureEntity s) return s.faction();
        return -1;
    }

    /** Small arms hardly scratch a wall. */
    public static float againstWall(Entity by, float amount) {
        return by == null || gunOf(by).damage > 0 ? amount : amount * 0.25f;
    }

    // ---- breaking blocks

    private static float strength(ServerWorld w, BlockPos p, BlockState s) {
        if (s.getBlock() instanceof WallBlock) return s.isOf(DowCraft.WALL_GATE) ? 120 : s.isOf(DowCraft.WALL_TRIM) ? 90 : s.isOf(DowCraft.WALL_LAMP) ? 35 : 60;
        return 10 + s.getHardness(w, p) * 30;
    }

    private static boolean breakable(ServerWorld w, BlockPos p, BlockState s, int faction, int mode) {
        if (s.isAir() || !s.getFluidState().isEmpty() && s.getBlock() instanceof net.minecraft.block.FluidBlock) return false;
        if (s.getBlock() instanceof WallBlock) {
            int f = s.get(WallBlock.FACTION);
            return f != faction && !(faction >= 0 && Teams.allied(f, faction)) || Match.settings().on(WorldOption.FRIENDLY_FIRE);
        }
        return mode == 2 && !(s.getBlock() instanceof FrameBlock) && s.getHardness(w, p) >= 0 && w.getBlockEntity(p) == null;
    }

    public static int impact(ServerWorld w, Vec3d at, Entity by) {
        return impact(w, at, gunOf(by), side(by), times(by));
    }

    /** The slider for whoever fired: titans and relic vehicles have their own, everything else that shoots shells shares one. */
    public static double times(Entity by) {
        return Match.settings().get(by instanceof VehicleEntity v && v.row() != null && Heavy.superheavy(v.row().ebps()) ? WorldOption.DESTROY_TITAN : WorldOption.DESTROY_SHELLS);
    }

    public static int impact(ServerWorld w, Vec3d at, Gun g, int faction) { return impact(w, at, g, faction, Match.settings().get(WorldOption.DESTROY_SHELLS)); }

    /** One hit. The damage eats its way outward from the middle until it is used up. Returns how many blocks broke. */
    public static int impact(ServerWorld w, Vec3d at, Gun g, int faction, double times) {
        int mode = (int) Match.settings().get(WorldOption.SIEGE);
        if (mode == 0 || g.damage <= 0 || times <= 0) return 0;
        // twice the slider: twice as wide a hole, and the strength to dig it
        double reach = Math.min(16, Math.min(6, Math.max(1.8, g.radius)) * Math.sqrt(times) * (times > 1 ? Math.sqrt(times) : 1));
        float left = g.damage * (1 + Math.min(6, g.radius) * 0.5f) * (float) (times * times);
        BlockPos mid = BlockPos.ofFloored(at);
        List<BlockPos> order = new ArrayList<>();
        int r = MathHelper.ceil(reach);
        for (BlockPos p : BlockPos.iterate(mid.add(-r, -r, -r), mid.add(r, r, r))) {
            if (p.toCenterPos().squaredDistanceTo(at) <= reach * reach && breakable(w, p, w.getBlockState(p), faction, mode)) order.add(p.toImmutable());
        }
        order.sort((a, b) -> Double.compare(a.toCenterPos().squaredDistanceTo(at), b.toCenterPos().squaredDistanceTo(at)));
        long now = w.getTime();
        int broke = 0;
        for (BlockPos p : order) {
            if (left <= 0 || broke >= MAX_BLOCKS * Math.max(1, times * times)) break;
            BlockState s = w.getBlockState(p);
            float full = strength(w, p, s);
            Hurt h = cracked.get(p);
            float had = h == null || now - h.time > 6000 ? 0 : h.damage, need = full - had;
            if (left >= need) {
                left -= Math.max(1, need);
                cracked.remove(p);
                w.setBlockBreakingInfo(crack(p), p, -1);
                w.breakBlock(p, !(s.getBlock() instanceof WallBlock));
                broke++;
            } else {
                cracked.put(p, new Hurt(had + left, now));
                w.setBlockBreakingInfo(crack(p), p, (int) MathHelper.clamp((had + left) / full * 10, 0, 9));
                left = 0;
            }
        }
        while (cracked.size() > 4000) cracked.remove(cracked.keySet().iterator().next());
        return broke;
    }

    /** A melta shot bores straight in until its heat is used up. Nothing drops: it has melted. */
    public static int melt(ServerWorld w, BlockPos from, Direction in, float heat, int faction) {
        int mode = (int) Match.settings().get(WorldOption.MELTA), gone = 0;
        if (mode == 0) return 0;
        long now = w.getTime();
        for (int i = 0; i < (heat > 200 ? 6 : 1) && heat > 0; i++) {
            BlockPos p = from.offset(in, i);
            BlockState s = w.getBlockState(p);
            if (s.isAir()) continue;
            if (!breakable(w, p, s, faction, mode)) break;
            float full = strength(w, p, s);
            Hurt h = cracked.get(p);
            float had = h == null || now - h.time > 6000 ? 0 : h.damage, need = full - had;
            if (heat < need) {
                w.spawnParticles(net.minecraft.particle.ParticleTypes.SMOKE, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 4, 0.4, 0.4, 0.4, 0.01);
                cracked.put(p, new Hurt(had + heat, now));
                w.setBlockBreakingInfo(crack(p), p, (int) MathHelper.clamp((had + heat) / full * 10, 0, 9));
                break;
            }
            Heat.hiss(w, p);
            heat -= Math.max(1, need);
            cracked.remove(p);
            w.setBlockBreakingInfo(crack(p), p, -1);
            w.setBlockState(p, s.isOf(net.minecraft.block.Blocks.ICE) ? net.minecraft.block.Blocks.WATER.getDefaultState() : net.minecraft.block.Blocks.AIR.getDefaultState());
            gone++;
        }
        return gone;
    }

    private static int crack(BlockPos p) { return -1000 - (p.hashCode() & 0xFFFFFF); }

    // ---- the shape of a wall

    private static void open() throws ReflectiveOperationException {
        if (cells != null) return;
        alongX = Walls.class.getDeclaredMethod("alongX", float.class);
        alongX.setAccessible(true);
        Class<?> c = Class.forName("gg.dowcraft.world.Walls$Cell");
        cx = c.getDeclaredMethod("x");
        cy = c.getDeclaredMethod("y");
        cz = c.getDeclaredMethod("z");
        cblock = c.getDeclaredMethod("block");
        cgate = c.getDeclaredMethod("gate");
        for (Method m : new Method[] {cx, cy, cz, cblock, cgate}) m.setAccessible(true);
        Method m = Walls.class.getDeclaredMethod("cells", String.class, boolean.class);
        m.setAccessible(true);
        cells = m;
    }

    /** Blocks that belong in this wall and aren't there: position and block, lowest first. */
    public static Map<BlockPos, Block> holes(StructureEntity s, ServerWorld w) {
        Map<BlockPos, Block> out = new LinkedHashMap<>();
        if (!s.isWall() || !s.built()) return out;
        try {
            open();
            Set<Long> doors = Match.state() == null ? Set.of() : Match.state().doors;
            for (Object c : (List<?>) cells.invoke(null, s.part(), (boolean) alongX.invoke(null, s.getYaw()))) {
                int y = (int) cy.invoke(c);
                if (y < 0 || (boolean) cgate.invoke(c)) continue;
                BlockPos p = s.getBlockPos().add((int) cx.invoke(c), y, (int) cz.invoke(c));
                if (w.getBlockState(p).isReplaceable() && !doors.contains(p.asLong())) out.put(p, (Block) cblock.invoke(c));
            }
        } catch (ReflectiveOperationException e) {
            Apocalypse.LOG.warn("Can't read the shape of a wall: {}", e.toString());
        }
        return out;
    }

    public static boolean needsWork(StructureEntity s, ServerWorld w) {
        return s.isAlive() && s.built() && (s.getHealth() < s.getMaxHealth() * 0.98f || s.isWall() && !holes(s, w).isEmpty());
    }

    /** Puts one block back. False when there is nothing left to put back. */
    public static boolean patch(StructureEntity s, ServerWorld w) {
        for (Map.Entry<BlockPos, Block> e : holes(s, w).entrySet()) {
            BlockPos p = e.getKey();
            if (!w.getEntitiesByClass(LivingEntity.class, new Box(p), x -> !(x instanceof StructureEntity)).isEmpty()) continue;
            w.setBlockState(p, e.getValue().getDefaultState().with(WallBlock.FACTION, s.faction()));
            BlockSoundGroup g = w.getBlockState(p).getSoundGroup();
            w.playSound(null, p, g.getPlaceSound(), SoundCategory.BLOCKS, 0.8f, 0.9f);
            return true;
        }
        return false;
    }

    // ---- enemy armies and /fortify

    private static final String[] FRONT = {"gate", "tower", "tower", "wall", "wall", "wall", "wall", "tower", "tower"};
    private static final int[] SLOT = {0, -1, 1, -2, 2, -3, 3, -4, 4};

    private static String partId(int faction, String kind) {
        Sheets.PartRow r = DowData.partRow(faction, kind);
        return r == null ? null : Sheets.FACTIONS.get(faction).id() + ".dc_" + kind;
    }

    /** One piece of a wall front: side 0 to 3 = east, south, west, north of the middle. */
    private static boolean piece(ServerWorld w, BlockPos mid, int radius, int side, int slot, int faction, int army, java.util.UUID owner, int base) {
        Direction out = new Direction[] {Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}[side & 3];
        boolean x = out.getAxis() == Direction.Axis.Z;
        return piece(w, mid.offset(out, radius).add(x ? SLOT[slot] * 3 : 0, 0, x ? 0 : SLOT[slot] * 3), x, FRONT[slot], mid.getY(), 14, faction, army, owner, base);
    }

    private static boolean piece(ServerWorld w, BlockPos at, boolean x, String kind, int level, int slope, int faction, int army, java.util.UUID owner, int base) {
        if (!w.isChunkLoaded(at)) return false;
        at = DowWorld.surface(w, at.getX(), at.getZ());
        if (Math.abs(at.getY() - level) > slope || !w.getFluidState(at.down()).isEmpty()) return false;
        Box room = new Box(at).expand(0.9, 3, 0.9);
        if (!w.getEntitiesByClass(StructureEntity.class, room, s -> !s.isWall()).isEmpty()) return false;
        for (BlockPos p : BlockPos.iterate(at.add(-1, 0, -1), at.add(1, 3, 1))) if (w.getBlockEntity(p) != null) return false;
        for (StructureEntity s : w.getEntitiesByClass(StructureEntity.class, new Box(at).expand(0.5, 6, 0.5), StructureEntity::isWall)) if (Math.abs(s.getX() - at.getX() - 0.5) < 2.5 && Math.abs(s.getZ() - at.getZ() - 0.5) < 2.5) return false;
        String id = partId(faction, kind);
        return id != null && DowWorld.spawnStructure(w, faction, army, id, at, x ? 0 : 90, 0.02f, owner, base) != null;
    }

    /** Every ten seconds: enemy bases with builders start on the next piece of their wall. */
    public static void enemyWalls(ServerWorld w, DowState dow, ApocState st, MatchSettings set) {
        if (!set.on(WorldOption.ENEMY_WALLS)) return;
        for (int i = 0; i < dow.bases.size(); i++) {
            DowState.Base b = dow.bases.get(i);
            int next = st.walls.getOrDefault(i, 0);
            if (b.defeated || b.settlement || b.pos.getY() < -2000 || next >= 36 || !w.isChunkLoaded(b.pos) || w.getClosestPlayer(b.pos.getX(), b.pos.getY(), b.pos.getZ(), 160, false) == null && !Territory.awake(b.pos)) continue;
            if (waiting(w, i) >= 2) continue;
            // the side that faces you comes first
            var p = w.getClosestPlayer(b.pos.getX(), b.pos.getY(), b.pos.getZ(), 160, false);
            if (next == 0) st.wallSide.put(i, p == null ? 0 : facing(p.getX() - b.pos.getX(), p.getZ() - b.pos.getZ()));
            int first = st.wallSide.getOrDefault(i, 0);
            while (next < 36) {
                int side = first + new int[] {0, 1, 3, 2}[next / 9], slot = next % 9;
                next++;
                if (piece(w, b.pos, 42, side, slot, b.faction, b.army, null, i)) break;
            }
            st.walls.put(i, next);
        }
    }

    private static int waiting(ServerWorld w, int base) {
        return DowWorld.sites(w, "b:" + base).size();
    }

    private static int facing(double x, double z) {
        return Math.abs(x) > Math.abs(z) ? (x > 0 ? 0 : 2) : (z > 0 ? 1 : 3);
    }

    /** /fortify: a gate with towers and walls on the side you look at, or on all four. */
    public static String fortify(ServerPlayerEntity p, boolean all) {
        ServerWorld w = p.getServerWorld();
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null || c.hq == null) return "You need a Headquarters first.";
        Vec3d look = p.getRotationVec(1);
        int side = facing(look.x, look.z);
        if (c.hq.getSquaredDistance(p.getPos()) > 120 * 120) return "Stand near your Headquarters.";
        Map<String, Integer> cost = new LinkedHashMap<>();
        gg.dowcraft.apoc.net.Costs.serve(c.faction);
        for (String k : new String[] {"gate", "wall", "wall"}) DowData.partRow(c.faction, k).cost().forEach((i, n) -> cost.merge(i, n * (all ? 4 : 1), Integer::sum));
        gg.dowcraft.apoc.net.Costs.done();
        if (!p.isCreative() && !DowWorld.pay(p, cost)) return "That needs " + words(DowData.price(cost, DowWorld.costMult(p.getServer()))) + ".";
        int made = 0;
        for (int s = all ? 0 : side; s <= (all ? 3 : side); s++) for (int i = 0; i < 9; i++) if (piece(w, c.hq, 26, s, i, c.faction, c.army, p.getUuid(), -1)) made++;
        return made == 0 ? "There is no room for a wall there." : "Marked " + made + " pieces of wall. Your builders are on it.";
    }

    /** A wall around any area: towers on the corners and every fifth piece, a gate in the middle of each side. */
    public static String ring(ServerPlayerEntity p, BlockPos lo, BlockPos hi) {
        ServerWorld w = p.getServerWorld();
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null) return "Choose your army first.";
        int nx = Math.max(1, (hi.getX() - lo.getX()) / 3), nz = Math.max(1, (hi.getZ() - lo.getZ()) / 3);
        if (nx < 4 || nz < 4) return "A wall needs an area of at least 13 by 13 blocks.";
        record Spot(BlockPos at, boolean x, String kind) {}
        Map<Long, Spot> spots = new LinkedHashMap<>();
        for (int side = 0; side < 4; side++) {
            boolean x = side % 2 == 0;
            int n = x ? nx : nz;
            for (int i = 0; i <= n; i++) {
                BlockPos at = x ? new BlockPos(lo.getX() + i * 3, p.getBlockY(), side == 0 ? lo.getZ() : lo.getZ() + nz * 3) : new BlockPos(side == 1 ? lo.getX() : lo.getX() + nx * 3, p.getBlockY(), lo.getZ() + i * 3);
                int g = n / 2;
                String kind = i == 0 || i == n || i == g - 1 || i == g + 1 ? "tower" : i == g ? "gate" : i % 5 == 0 ? "tower" : "wall";
                spots.putIfAbsent(at.asLong(), new Spot(at, x, kind));
            }
        }
        Map<String, Integer> count = new HashMap<>(), cost = new LinkedHashMap<>();
        for (Spot s : spots.values()) count.merge(s.kind, 1, Integer::sum);
        // the mod sells walls in threes, and a gate comes with its two towers
        int gates = count.getOrDefault("gate", 0), walls = (count.getOrDefault("wall", 0) + 2) / 3, towers = Math.max(0, count.getOrDefault("tower", 0) - gates * 2);
        gg.dowcraft.apoc.net.Costs.serve(c.faction);
        for (var e : Map.of("gate", gates, "wall", walls, "tower", towers).entrySet()) if (e.getValue() > 0) DowData.partRow(c.faction, e.getKey()).cost().forEach((i, n) -> cost.merge(i, n * e.getValue(), Integer::sum));
        gg.dowcraft.apoc.net.Costs.done();
        if (!p.isCreative() && !DowWorld.pay(p, cost)) return "That wall needs " + words(DowData.price(cost, DowWorld.costMult(p.getServer()))) + ".";
        int made = 0;
        for (Spot s : spots.values()) if (piece(w, s.at, s.x, s.kind, p.getBlockY(), 24, c.faction, c.army, p.getUuid(), -1)) made++;
        return made == 0 ? "There is no room for a wall there." : "Marked " + made + " pieces of wall. Your builders are on it.";
    }

    private static String words(Map<String, Integer> cost) {
        List<String> l = new ArrayList<>();
        cost.forEach((k, n) -> l.add(n + " " + k.substring(k.indexOf(':') + 1).replace('_', ' ')));
        return String.join(", ", l);
    }
}
