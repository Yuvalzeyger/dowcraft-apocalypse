package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.ai.Apex;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.BoltEntity;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Turns UA's numbers into Minecraft's. A fresh Tactical Marine is a little weaker than an enderman: 28 health to its 40, and his knife hits for 6 to its 7. Research closes the gap.
 * Everything else follows from his UA numbers, so all the differences between units stay UA's own.
 */
public final class Scale {
    private static final float ENDERMAN_HEALTH = 28, ENDERMAN_HIT = 6, MOST = 1024;
    private static final String MARINE = "attrib/ebps/races/space_marines/troops/space_marine_tactical_bolter.rgd";

    /** One UA weapon: damage a second before armour, reach and blast in metres. */
    public record Arm(String name, float perSecond, float range, float blast, boolean melee, Map<String, Float> pierce) {
        float against(String armour) { return perSecond * pierce.getOrDefault(armour, 0f) / 100; }
    }

    private static final Map<String, Float> health = new HashMap<>();
    private static final Map<String, List<Arm>> arms = new HashMap<>();
    private static final Map<String, Arm> byFile = new HashMap<>();
    private static Float hit;
    /** Blast damage fades with distance; set while a blast is dealt out. */
    private static float near = 1;

    private Scale() {}

    public static boolean on() { return Match.settings().on(WorldOption.UA_STATS); }

    // ---- health

    private static synchronized float ua(String ebps) {
        return health.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.own(k);
            return b == null ? 0f : Rgd.parse(b).num(0, "health_ext", "hitpoints");
        });
    }

    private static float full(String ebps) {
        float marine = ua(MARINE), x = ebps == null ? 0 : ua(ebps);
        return marine <= 0 || x <= 0 ? 0 : Math.max(4, x * ENDERMAN_HEALTH / marine);
    }

    /** Health in Minecraft points, or 0 to keep the mod's own. */
    public static float health(String ebps) { return on() ? Math.min(MOST, full(ebps)) : 0; }

    /** So many UA health points in Minecraft's. */
    public static float points(double ua) { float m = ua(MARINE); return m <= 0 ? 0 : (float) (ua * ENDERMAN_HEALTH / m); }

    /** What an ability's UA damage does. Guns here kill faster than in UA, so abilities sit between UA's share of health and the guns, or nobody would bother with them. */
    public static float ability(double ua) { float h = points(1); return h <= 0 || k() <= 0 ? 0 : (float) (ua * Math.sqrt(h * k()) / Math.max(0.1, Match.settings().get(WorldOption.BATTLE_LENGTH))); }

    /** What this thing's armour is called in UA. */
    public static String armourOf(LivingEntity v) {
        String ebp = v instanceof WarriorEntity w && w.baseRole() != null ? w.baseRole().row().ebps() : v instanceof VehicleEntity x && x.row() != null ? x.row().ebps()
            : v instanceof StructureEntity s && s.row() != null ? s.row().ebps() : v instanceof WorkerEntity w && w.worker() != null ? w.worker().row().ebps() : null;
        if (v instanceof ServerPlayerEntity p) { DowData.Role r = gg.dowcraft.world.DowWorld.playerRole(p); if (r != null) ebp = r.row().ebps(); }
        return ebp == null ? "tp_infantry_med" : Apex.armour(Blueprints.base(ebp));
    }

    /** A building or tank with more health than Minecraft allows takes less from each hit. */
    public static float toughness(LivingEntity v) {
        String e = v instanceof VehicleEntity x && x.row() != null ? x.row().ebps() : v instanceof StructureEntity s && s.row() != null ? s.row().ebps() : null;
        return e == null ? 1 : Math.max(1, full(e) / MOST);
    }

    // ---- weapons

    public static synchronized Arm arm(String path) {
        return byFile.computeIfAbsent(Blueprints.base(path), n -> {
            byte[] b = UaFiles.read("attrib/weapon/" + n + ".rgd");
            if (b == null) return new Arm(n, 0, 0, 0, false, Map.of());
            Rgd r = Rgd.parse(b);
            String[] d = {"area_effect", "weapon_damage", "armour_damage"};
            Map<String, Float> p = new HashMap<>();
            for (int i = 1; i < 40; i++) {
                String e = String.format("entry_%02d", i), t = r.str(d[0], d[1], d[2], "armour_piercing_types", e, "armour_type", "$REF");
                if (t != null) p.put(Blueprints.base(t), r.num(0, d[0], d[1], d[2], "armour_piercing_types", e, "armour_piercing_value"));
            }
            float mean = (r.num(0, d[0], d[1], d[2], "min_damage") + r.num(0, d[0], d[1], d[2], "max_damage")) / 2, acc = r.num(1, "accuracy");
            boolean melee = r.bool("melee_weapon");
            float blast = r.num(0, "area_effect", "area_effect_information", "radius");
            if (mean <= 0) {
                // some weapons (the Exorcist's missiles) do nothing themselves: what they hit with is an ability set off on impact
                gg.dowcraft.apoc.files.Ability x = gg.dowcraft.apoc.files.Ability.get(r.str("impact_ability"));
                for (int i = 0; i < 6 && x != null && x.most() <= 0; i++) x = x.child().isEmpty() ? null : gg.dowcraft.apoc.files.Ability.get(x.child());
                if (x != null && x.most() > 0) { mean = (x.least() + x.most()) / 2; blast = Math.max(blast, x.radius()); if (!x.pierce().isEmpty()) { p.clear(); p.putAll(x.pierce()); } }
            }
            return new Arm(n, mean * (melee || acc <= 0 ? 1 : Math.min(1, acc)) / Math.max(0.2f, r.num(1, "reload_time")), r.num(0, "max_range"), blast, melee, p);
        });
    }

    private static synchronized List<Arm> arms(String ebps) {
        return arms.computeIfAbsent(ebps, k -> {
            List<Arm> l = new ArrayList<>();
            byte[] b = UaFiles.read(k);
            if (b == null) return l;
            Rgd r = Rgd.parse(b);
            for (int h = 1; h <= 12; h++) {
                String w = r.str("combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", "weapon_01", "weapon");
                if (w == null || w.isBlank()) continue;
                Arm a = arm(w);
                if (a.perSecond > 0) l.add(a);
            }
            return l;
        });
    }

    /** A second of fire from one gun. */
    public static float one(Arm a, LivingEntity victim) {
        if (!on() || k() <= 0) return 4;
        float n = best(a, victim) * k() * near;
        if (ours(victim) || victim instanceof PlayerEntity) n /= (float) Math.max(0.1, Match.settings().get(WorldOption.BATTLE_LENGTH));
        return victim instanceof VehicleEntity v && v.row() != null ? over(n, v.row().ebps()) : n;
    }

    /** What a beast does with its teeth in a second, in Minecraft points. */
    public static float bite(String ebps) { return on() && k() > 0 ? against(ebps, "tp_infantry_med") * k() : 0; }

    /** What all weapons of this unit do a second to that armour, as UA counts. */
    public static float against(String ebps, String armour) { float n = 0; for (Arm a : arms(ebps)) n = Math.max(n, a.against(armour)); return n; }

    /** The guns this army really carries: research can swap a unit's standard weapon for the next in its list. */
    private static List<Arm> arms(String ebps, int faction) {
        if (faction < 0) return arms(ebps);
        String ebp = Blueprints.base(ebps);
        int[] at = new int[13];
        boolean odd = false;
        for (int h = 1; h <= 12; h++) { at[h] = (int) Math.round(Mods.get(faction, "default_weapon_modifier_hardpoint" + h, 0, ebp)); odd |= at[h] > 0; }
        if (!odd) return arms(ebps);
        return arms.computeIfAbsent(ebps + java.util.Arrays.toString(at), k -> {
            List<Arm> l = new ArrayList<>();
            byte[] b = UaFiles.read(ebps);
            if (b == null) return l;
            Rgd r = Rgd.parse(b);
            for (int h = 1; h <= 12; h++) for (int n = 1 + at[h]; n >= 1; n--) {
                String w = r.str("combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", String.format("weapon_%02d", n), "weapon");
                if (w == null || w.isBlank()) continue;
                Arm a = arm(w);
                if (a.perSecond > 0) { l.add(a); break; }
            }
            return l;
        });
    }

    /** Research aimed at a weapon by name: the average over what this unit fires with. */
    public static double weapons(int faction, String type, Entity by, boolean ranged) {
        String e = by instanceof WarriorEntity w && w.role() != null ? w.role().row().ebps() : ebpsOf(by);
        if (e == null) return 1;
        double all = Mods.mul(faction, type), sum = 0;
        int n = 0;
        if (by instanceof WarriorEntity w && w.role() != null) { Arm a = hand(w.role(), w.rangedUp(), w.meleeUp(), ranged, faction); return a == null || all == 0 ? 1 : Mods.mul(faction, type, a.name) / all; }
        for (Arm a : arms(e, faction)) if (a.melee != ranged) { sum += Mods.mul(faction, type, a.name); n++; }
        return n == 0 || all == 0 ? 1 : sum / n / all;
    }

    /** The marine's knife against ordinary infantry is the enderman's 7 a second. */
    private static float k() {
        if (hit == null) {
            float m = 0;
            for (Arm a : arms(MARINE)) if (a.melee) m = Math.max(m, a.against("tp_infantry_med"));
            hit = m <= 0 ? 0f : ENDERMAN_HIT / m;
        }
        return hit;
    }

    private static Arm hand(DowData.Role r, int up, int blade, boolean ranged) { return hand(r, up, blade, ranged, -1); }

    private static Arm hand(DowData.Role r, int up, int blade, boolean ranged, int faction) {
        int u = ranged ? up : blade;
        List<Sheets.Upgrade> ups = r.row().upgrades();
        if (u >= 0 && u < ups.size() && ups.get(u).melee() != ranged) { Arm a = arm(ups.get(u).weapon()); if (a.perSecond > 0) return a; }
        for (Arm a : arms(r.row().ebps(), faction)) if (a.melee != ranged) return a;
        return null;
    }

    /** What the armour of this thing is called in UA. Minecraft's own mobs count as whatever a weapon is best against: infantry, daemon or monster. */
    private static float best(Arm a, LivingEntity v) {
        String ebp = v instanceof WarriorEntity w && w.baseRole() != null ? w.baseRole().row().ebps() : v instanceof VehicleEntity x && x.row() != null ? x.row().ebps()
            : v instanceof StructureEntity s && s.row() != null ? s.row().ebps() : v instanceof WorkerEntity w && w.worker() != null ? w.worker().row().ebps() : null;
        if (ebp != null) return a.against(Apex.armour(Blueprints.base(ebp)));
        if (v instanceof PlayerEntity) return a.against(armourOf(v));
        float n = 0;
        for (var e : a.pierce.entrySet()) if (e.getKey().startsWith("tp_infantry") || e.getKey().startsWith("tp_daemon") || e.getKey().startsWith("tp_monster")) n = Math.max(n, a.against(e.getKey()));
        return n;
    }

    private static boolean ours(LivingEntity v) { return v instanceof WarriorEntity || v instanceof VehicleEntity || v instanceof StructureEntity || v instanceof WorkerEntity; }

    /** Damage of this hit by UA's numbers, or -1 when it isn't a UA weapon. */
    public static float damage(LivingEntity victim, DamageSource src) {
        if (fixed >= 0) return fixed;
        if (!on() || k() <= 0) return -1;
        Entity by = src.getAttacker();
        boolean ranged = src.getSource() instanceof BoltEntity;
        if (by == null || !ranged && src.getSource() != by) return -1;
        float n = 0;
        if (by instanceof ServerPlayerEntity p && !(p.getVehicle() instanceof VehicleEntity)) {
            DowData.Role r = gg.dowcraft.item.Items2.role(p.getMainHandStack());
            if (r == null) return -1;
            int up = gg.dowcraft.item.Items2.upgrade(p.getMainHandStack());
            Arm a = hand(r, up, up, ranged);
            boolean butt = a == null && !ranged;
            if (butt) a = hand(r, up, up, true);
            if (a == null) return -1;
            // a half-charged swing is worth half
            n = best(a, victim) * (ranged ? gg.dowcraft.apoc.kit.Guns.pace(r.row(), up, r.shotCooldown()) / 20f : butt ? 0.4f : 1);
        } else if (by instanceof WarriorEntity w && w.role() != null) {
            Arm a = hand(w.role(), w.rangedUp(), w.meleeUp(), ranged, w.faction());
            if (a == null) return -1;
            n = best(a, victim) * (ranged ? gg.dowcraft.apoc.kit.Guns.worth(w, w.role().shotCooldown()) / 20f : Math.max(0.5f, Math.min(3, w.role().meleeCooldown() <= 0 ? 1 : 1 / w.role().meleeCooldown())));
        } else {
            VehicleEntity v = by instanceof VehicleEntity x ? x : by instanceof ServerPlayerEntity p && p.getVehicle() instanceof VehicleEntity x ? x : null;
            StructureEntity s = by instanceof StructureEntity x ? x : null;
            if (v == null && s == null || v != null && v.vehicle() == null || s != null && s.row() == null) return -1;
            // all guns of a tank fire at once in UA; here they share one shot
            for (Arm a : arms(v != null ? v.row().ebps() : s.row().ebps(), v != null ? v.faction() : s.faction())) if (a.melee != ranged) n += best(a, victim);
            if (n <= 0 && arms(v != null ? v.row().ebps() : s.row().ebps()).isEmpty()) return -1;
            n *= v != null && ranged ? v.vehicle().shotCooldown() / 20f : 1;
        }
        n = Elements.strike(by, victim, ranged, n * k() * near);
        // a champion hits you hard, but one blow shouldn't end it
        if (victim instanceof PlayerEntity && !ranged && n > ENDERMAN_HIT) n = ENDERMAN_HIT + (n - ENDERMAN_HIT) * 0.25f;
        if (ours(victim) || victim instanceof PlayerEntity && ranged) n /= (float) Math.max(0.1, Match.settings().get(WorldOption.BATTLE_LENGTH));
        if (victim instanceof StructureEntity s && s.row() != null) return over(n, s.row().ebps()) / (float) gg.dowcraft.apoc.kit.Garrison.tough(s);
        if (victim instanceof VehicleEntity v && v.row() != null) return over(n, v.row().ebps());
        return n;
    }

    /** Already worked out by whoever strikes; below zero, count as always. */
    public static float fixed = -1;

    /** A second of fire from the first so many kinds of guns of a building. */
    public static float guns(StructureEntity s, LivingEntity victim, int kinds) {
        if (!on() || k() <= 0 || s.row() == null) return 4 * kinds;
        float n = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Arm a : arms(s.row().ebps())) {
            if (a.melee || !seen.add(a.name.replaceFirst("_(north|south|east|west)$", "")) || seen.size() > kinds) continue;
            n += best(a, victim);
        }
        n *= k() * near;
        if (ours(victim) || victim instanceof PlayerEntity) n /= (float) Math.max(0.1, Match.settings().get(WorldOption.BATTLE_LENGTH));
        return victim instanceof VehicleEntity v && v.row() != null ? over(n, v.row().ebps()) : n;
    }

    /** Minecraft stops at 1,024 health, so what has more takes less from each hit. */
    private static float over(float n, String ebps) { return n / Math.max(1, full(ebps) / MOST); }

    /** What a gun in the hand does a shot, for its label. */
    public static float shown(DowData.Role r, int up) {
        Arm a = on() ? hand(r, up, up, true) : null;
        return a == null || k() <= 0 ? -1 : a.against("tp_infantry_med") * k() * gg.dowcraft.apoc.kit.Guns.pace(r.row(), up, r.shotCooldown()) / 20f / (float) Math.max(0.1, Match.settings().get(WorldOption.BATTLE_LENGTH));
    }

    // ---- reach and blast

    private static String ebpsOf(Entity by) {
        if (by instanceof ServerPlayerEntity p) by = p.getVehicle();
        return by instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : by instanceof StructureEntity s && s.row() != null ? s.row().ebps() : null;
    }

    /** Every weapon UA gives this unit, in the file's order. */
    public static List<Arm> all(String ebps) { return arms(ebps); }

    private static final Map<String, List<List<String>>> racks = new HashMap<>();

    /** Every weapon each hardpoint of a vehicle can carry, in UA's order: the first is what it starts with, the rest are its upgrades. */
    private static synchronized List<List<String>> rack(String ebps) {
        return racks.computeIfAbsent(ebps, k -> {
            List<List<String>> l = new ArrayList<>();
            byte[] b = UaFiles.read(k);
            if (b == null) return l;
            Rgd r = Rgd.parse(b);
            for (int h = 1; h <= 12; h++) {
                List<String> one = new ArrayList<>();
                for (int n = 1; n <= 8; n++) { String w = r.str("combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", String.format("weapon_%02d", n), "weapon"); if (w != null && !w.isBlank()) one.add(w); }
                if (!one.isEmpty()) l.add(one);
            }
            return l;
        });
    }

    /** How many times its weapons can be upgraded. */
    public static int steps(String ebps) { int n = 0; for (List<String> h : rack(ebps)) n = Math.max(n, h.size() - 1); return n; }

    /** Its guns after this many upgrades: every hardpoint carries its next weapon, or keeps its last. Empty mounts stay out. */
    public static List<Arm> armsAt(String ebps, int step) {
        if (step <= 0) return arms(ebps);
        List<Arm> l = new ArrayList<>();
        for (List<String> h : rack(ebps)) { Arm a = arm(h.get(Math.min(step, h.size() - 1))); if (a.perSecond > 0) l.add(a); }
        return l;
    }

    /** What the upgrade to this step costs in UA: the prices of the weapons that are new at it. {Requisition, Power}. */
    public static double[] upgradePrice(String ebps, int step) {
        double[] c = new double[2];
        for (List<String> h : rack(ebps)) if (step < h.size()) {
            byte[] b = UaFiles.read("attrib/weapon/" + Blueprints.base(h.get(step)) + ".rgd");
            if (b == null) continue;
            Rgd r = Rgd.parse(b);
            c[0] += r.num(0, "cost", "cost", "requisition"); c[1] += r.num(0, "cost", "cost", "power");
        }
        return c;
    }

    /** How far a vehicle's guns reach in blocks. Artillery outranges everything, but stays inside loaded land. */
    public static float reach(String ebps, float mods) {
        if (!on()) return mods;
        float r = 0;
        for (Arm a : arms(ebps)) if (!a.melee) r = Math.max(r, a.range);
        return r <= 0 ? mods : Math.min((float) Match.settings().get(WorldOption.ARTILLERY), Math.max(mods, r * 0.85f));
    }

    /** Shells hurt everyone around the spot they land on. */
    public static void blast(ServerWorld w, Vec3d at, BoltEntity bolt, Entity direct) {
        if (!on()) return;
        Entity by = bolt.getOwner();
        float r = 0;
        String e = ebpsOf(by);
        if (e != null) { for (Arm a : arms(e)) if (!a.melee) r = Math.max(r, a.blast); }
        else if (by instanceof WarriorEntity m && m.role() != null) { Arm a = hand(m.role(), m.rangedUp(), -1, true); if (a != null) r = a.blast; }
        else if (by instanceof ServerPlayerEntity p) { DowData.Role x = gg.dowcraft.item.Items2.role(p.getMainHandStack()); Arm a = x == null ? null : hand(x, gg.dowcraft.item.Items2.upgrade(p.getMainHandStack()), -1, true); if (a != null) r = a.blast; }
        r = Math.min(12, r * 0.85f);
        if (r < 1.2f) return;
        int side = Siege.side(by);
        for (LivingEntity x : w.getEntitiesByClass(LivingEntity.class, Box.of(at, r * 2, r * 2, r * 2), x -> x != direct && x != by && x.isAlive())) {
            int f = Siege.side(x);
            if (f >= 0 && side >= 0 && (f == side || Teams.allied(f, side)) && !Match.settings().on(WorldOption.FRIENDLY_FIRE)) continue;
            double d = Math.sqrt(x.squaredDistanceTo(at));
            if (d > r) continue;
            // a shell throws men off their feet, as UA's explosions do; machines and buildings stand
            if (!(x instanceof VehicleEntity) && !(x instanceof gg.dowcraft.entity.StructureEntity) && x.getHeight() < 3.2f && !(x instanceof ServerPlayerEntity q && q.isCreative())) { double push = (0.35 + r * 0.07) * (1 - d / r * 0.6); x.takeKnockback(push, at.x - x.getX(), at.z - x.getZ()); x.addVelocity(0, Math.min(0.5, push * 0.5), 0); x.velocityModified = true; }
            near = (float) (1 - 0.7 * d / r);
            try {
                x.timeUntilRegen = 0;
                x.damage(w.getDamageSources().thrown(bolt, by), 1);
            } finally { near = 1; }
        }
    }
}
