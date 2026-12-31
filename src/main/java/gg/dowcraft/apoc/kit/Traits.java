package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.dow.Rgd;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** What makes one soldier feel different from another in your own hands: pace, weight, charge, recoil and senses, all from UA's file of that unit. */
public final class Traits {
    public record Body(double speed, double mass, double regen, double charge, double keen, double sight, double setup, double moving, String armour) {}

    /** Whoever starts as a plain soldier is the leader of an honour guard squad: UA's honour guards have about half again the health of their unit, and hit harder. */
    public static final double HONOUR_HP = 1.5, HONOUR_HIT = 1.25;
    public static boolean honour(DowData.Role r) { return r != null && !r.row().tier().equals("commander") && !r.row().tier().equals("boss"); }

    private static final Body PLAIN = new Body(16, 25, 0, 10, 0, 35, 0, 0, "tp_infantry_med");
    private static final Map<String, Body> bodies = new ConcurrentHashMap<>();
    private static final Map<UUID, String> told = new HashMap<>();
    private static final Map<UUID, Long> still = new HashMap<>();
    private static final Map<UUID, Vec3d> last = new HashMap<>();
    private static final Map<UUID, Long> fired = new HashMap<>();
    private static final Identifier SPEED = id("body_speed"), HOLD = id("body_hold"), SIZE = id("body_size"), JUMP = id("body_jump");

    private static Identifier id(String s) { return Identifier.of(Apocalypse.ID, s); }

    private Traits() {}

    public static void clear() { told.clear(); still.clear(); last.clear(); fired.clear(); }

    public static Body of(String ebps) {
        return ebps == null ? PLAIN : bodies.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.own(k);
            if (b == null) return PLAIN;
            Rgd r = Rgd.parse(b);
            double setup = 0, moving = 0;
            for (int h = 1; h <= 4; h++) {
                String w = r.str("combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", "weapon_01", "weapon");
                byte[] g = w == null || w.isBlank() ? null : UaFiles.read("attrib/weapon/" + Blueprints.base(w) + ".rgd");
                if (g == null) continue;
                Rgd x = Rgd.parse(g);
                if (x.bool("melee_weapon")) continue;
                setup = x.num(0, "setup_time"); moving = x.num(0, "accuracy_reduction_when_moving");
                break;
            }
            return new Body(r.num(16, "moving_ext", "speed_max"), Math.max(4, r.num(25, "special_attack_physics_ext", "mass")), r.num(0, "health_ext", "regeneration_rate"), r.num(10, "melee_ext", "charge_range"),
                r.num(0, "sight_ext", "keen_sight_radius"), r.num(35, "sight_ext", "sight_radius"), setup, moving, gg.dowcraft.apoc.ai.Apex.armour(Blueprints.base(k)));
        });
    }

    /** How fast you run: UA's speeds, drawn a little closer together so a Terminator can still get about. */
    public static double pace(Body b) { return Math.max(0.62, Math.min(1.45, Math.pow(b.speed / 16, 0.7))); }

    private static double weight(Body b) { return Math.max(0, Math.min(0.9, (b.mass - 25) / 60)); }

    /** Once a second for every player. */
    public static void wear(ServerPlayerEntity p, DowData.Role role, int f, String ebp) {
        boolean on = role != null && Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.SOLDIER_FEEL);
        Body b = on ? of(role.row().ebps()) : PLAIN;
        UUID id = p.getUuid();
        double speed = role == null ? 1 : (on ? pace(b) : 1) * Math.min(2, Match.mul(f, "speed_maximum_modifier", ebp, id));
        if (Buffs.stuck(id)) speed = 0;
        Match.attribute(p, EntityAttributes.GENERIC_MOVEMENT_SPEED, SPEED, speed, false);
        Match.attribute(p, EntityAttributes.GENERIC_JUMP_STRENGTH, JUMP, Buffs.stuck(id) ? 0 : on && b.speed >= 22 ? 1.12 : 1, false);
        double size = on ? Math.max(0.9, Math.min(1.1, 0.96 + (b.mass - 25) / 400)) : 1;
        Match.attribute(p, EntityAttributes.GENERIC_SCALE, SIZE, size, false);
        var hold = p.getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE);
        if (hold != null) { hold.removeModifier(HOLD); if (on && weight(b) > 0) hold.addTemporaryModifier(new net.minecraft.entity.attribute.EntityAttributeModifier(HOLD, weight(b), net.minecraft.entity.attribute.EntityAttributeModifier.Operation.ADD_VALUE)); }
        long now = p.getServerWorld().getTime();
        Vec3d was = last.put(id, p.getPos());
        if (was == null || was.squaredDistanceTo(p.getPos()) > 0.04) still.put(id, now);
        if (!on) return;
        if (b.regen > 0 && p.getHealth() < p.getMaxHealth()) p.heal(Scale.points(b.regen));
        // scouts and their kind vanish while they crouch or keep still, until they strike
        if (!gg.dowcraft.apoc.world.Stealth.on() && Buffs.hidden(id) && now - fired.getOrDefault(id, -999L) > 60 && (p.isSneaking() || now - still.getOrDefault(id, now) > 40)) p.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, 45, 0, true, false, true));
        double keen = Math.max(b.keen, Buffs.add(id, "keen_sight_radius_modifier"));
        if (keen >= 10) for (LivingEntity x : p.getServerWorld().getEntitiesByClass(LivingEntity.class, new Box(p.getBlockPos()).expand(Math.min(40, keen)), x -> x.isAlive() && x != p && x.isInvisible() && gg.dowcraft.apoc.world.Siege.side(x) != f)) x.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 40, 0, true, false));
        if (!role.row().id().equals(told.put(id, role.row().id()))) introduce(p, role, b);
    }

    /** What your hits are worth: a charge that lands, a heavy gun fired on the run, and what abilities do to you. */
    public static float strength(ServerPlayerEntity p, int f, boolean ranged) {
        DowData.Role r = DowWorldRole(p);
        if (r == null) return 1;
        UUID id = p.getUuid();
        fired.put(id, p.getServerWorld().getTime());
        if (!gg.dowcraft.apoc.world.Stealth.on()) p.removeStatusEffect(StatusEffects.INVISIBILITY);
        float n = (float) ((Buffs.mul(id, "max_damage_weapon_modifier") + Buffs.mul(id, "min_damage_weapon_modifier")) / 2);
        if (honour(r) && !Become.plain(p)) n *= (float) HONOUR_HIT;
        if (ranged) n *= (float) Math.min(1.5, Buffs.mul(id, "accuracy_weapon_modifier") * Buffs.mul(id, "entity_accuracy_modifier"));
        n *= (float) Buffs.pace(id);
        if (!Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.SOLDIER_FEEL)) return n;
        Body b = of(r.row().ebps());
        boolean moves = p.getServerWorld().getTime() - still.getOrDefault(id, 0L) < 12 && !p.isSneaking();
        if (ranged && moves) n *= (float) (1 - Math.min(0.7, b.setup > 0 ? 0 : b.moving * 0.6));
        if (!ranged && p.isSprinting() && b.charge > 10) n *= (float) Math.min(1.6, 1 + (b.charge - 10) / 25);
        return n;
    }

    private static DowData.Role DowWorldRole(ServerPlayerEntity p) { return gg.dowcraft.world.DowWorld.playerRole(p); }

    /** In plain words, what is special about playing this soldier. */
    public static List<String> words(Sheets.RoleRow row) { List<String> all = new ArrayList<>(words0(row)); all.addAll(Skills.words(row.ebps())); return all; }

    private static List<String> words0(Sheets.RoleRow row) {
        List<String> l = new ArrayList<>();
        Body b = of(row.ebps());
        int s = (int) Math.round((pace(b) - 1) * 100);
        if (Math.abs(s) >= 5) l.add((s > 0 ? "Runs " + s + "% faster" : "Walks " + -s + "% slower") + " than a Tactical Marine");
        if (weight(b) >= 0.3) l.add("Too heavy to push around");
        if (row.ability().equals("jump_pack")) l.add((gg.dowcraft.apoc.files.UaUnits.teleports(row.ebps()) ? "Teleports with R" : "Leaps with R") + (gg.dowcraft.apoc.files.UaUnits.jumpNeeds(row.ebps()).isEmpty() ? "" : " (after research)"));
        for (Ability a : Ability.of(row.ebps())) if (a.passive() && Cast.fresh(a) == null && a.changes().stream().anyMatch(c -> c.type().startsWith("enable_infiltration") && c.value() > 0)) { l.add("Infiltrates: hidden until he uses an ability, touches an enemy or comes into a detector's sight"); break; }
        if (b.charge >= 15) l.add("Charges: a sprinting hit does up to " + (int) Math.round(Math.min(0.6, (b.charge - 10) / 25) * 100) + "% more");
        if (b.setup > 0) l.add("Heavy gun: it sets itself up for " + (b.setup % 1 == 0 ? "" + (int) b.setup : "" + b.setup) + " seconds when you fire, and you can't walk while you shoot");
        else if (b.moving >= 0.35) l.add("Shoots best standing still");
        if (b.regen >= 3) l.add("Wounds close by themselves");
        if (b.keen >= 10) l.add("Sees hidden enemies within " + (int) Math.min(40, b.keen) + " blocks");
        return l;
    }

    private static void introduce(ServerPlayerEntity p, DowData.Role r, Body b) {
        List<String> l = words(r.row());
        List<Ability> can = Cast.buttons(p, r);
        List<String> later = Cast.later(p, r);
        if (l.isEmpty() && can.isEmpty() && later.isEmpty()) return;
        p.sendMessage(Text.literal("Playing as " + r.name()).formatted(Formatting.GOLD, Formatting.BOLD));
        for (String s : l) p.sendMessage(Text.literal(" - " + s).formatted(Formatting.GRAY));
        if (!can.isEmpty()) p.sendMessage(Text.literal(" - Abilities: ").formatted(Formatting.GRAY).append(Text.literal(String.join(", ", can.stream().map(Ability::name).distinct().toList())).formatted(Formatting.WHITE)));
        if (!later.isEmpty()) p.sendMessage(Text.literal(" - Not yet: ").formatted(Formatting.GRAY).append(Text.literal(String.join(", ", later.subList(0, Math.min(6, later.size()))) + (later.size() > 6 ? " and " + (later.size() - 6) + " more" : "")).formatted(Formatting.DARK_GRAY)));
        if (r.row().tier().equals("commander") && !later.isEmpty()) p.sendMessage(Text.literal(" - Kill enemy commanders and champions for Honours: each one is a level with its wargear.").formatted(Formatting.GRAY));
    }
}
