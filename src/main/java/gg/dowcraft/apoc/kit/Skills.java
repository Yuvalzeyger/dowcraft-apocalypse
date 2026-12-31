package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * What the soldier you play is handy at in Minecraft itself (T56). Ours, not UA's: the rule MC_SKILLS switches it.
 * A table: a pattern on the unit's file name (race folder included), then its skills. The first three that fit count.
 */
public final class Skills {
    private record Row(Pattern who, String... skills) {}

    private static final Row[] TABLE = {
        new Row(Pattern.compile("scout|ranger|pathfinder|kroot|raptor|assault|warp_spider|hormagaunt|genestealer|lictor|stormboy|seraphim|swooping_hawk"), "soft"),
        new Row(Pattern.compile("terminator|dreadnought|daemon|khorne|bloodletter|flamer|necron_lord|sisters.*(retributor|dominion)"), "fireproof"),
        new Row(Pattern.compile("/necrons/|/tyranids/|terminator|plague|death_guard"), "gills"),
        new Row(Pattern.compile("/necrons/|/daemons/"), "nohunger"),
        new Row(Pattern.compile("/dark_eldar/|/tyranids/|/necrons/|scout|sniper|stealth|ranger"), "nightsight"),
        new Row(Pattern.compile("ravener|trygon|ripper|mek|sapper|engineer|enginseer|techmarine|techpriest|tech_priest"), "digger"),
        new Row(Pattern.compile("techmarine|enginseer|techpriest|tech_priest|mek|hellsmith|builder_commander|almoness|bonesinger"), "mender"),
        new Row(Pattern.compile("apothecary|medic|dok|hospitaller|haemonculus|painboy"), "healer"),
        new Row(Pattern.compile("loota|scarab|drone"), "magnet"),
        new Row(Pattern.compile("nob|warboss|ogryn|terminator|wraithguard|carnifex"), "strong"),
        new Row(Pattern.compile("/eldar/|/dark_eldar/|hormagaunt|kroot"), "swift"),
        new Row(Pattern.compile("scout|lictor|mandrake|stealth|flayed|ranger|callidus"), "scentless")};

    private Skills() {}

    public static boolean on() { return Match.server() != null && Match.settings().on(WorldOption.MC_SKILLS); }

    public static List<String> of(String ebps) {
        List<String> l = new ArrayList<>();
        if (ebps == null) return l;
        String n = ebps.toLowerCase();
        for (Row r : TABLE) if (l.size() < 3 && r.who.matcher(n).find()) for (String s : r.skills) if (!l.contains(s) && l.size() < 3) l.add(s);
        return l;
    }

    public static String word(String skill) {
        return switch (skill) {
            case "soft" -> "Falls softly: no harm from less than 10 blocks.";
            case "fireproof" -> "Doesn't burn.";
            case "gills" -> "Needs no air under water.";
            case "nohunger" -> "Never hungry.";
            case "nightsight" -> "Sees in the dark.";
            case "digger" -> "Digs fast.";
            case "mender" -> "Mends the tools and armour of players near him.";
            case "healer" -> "Heals players near him and takes poison from them.";
            case "magnet" -> "Things on the ground come to him.";
            case "strong" -> "Breaks blocks a little faster.";
            case "swift" -> "Running costs him no hunger.";
            default -> "Monsters lose him when he sneaks.";
        };
    }

    /** For the start screen and the codex: only when you would play him. */
    public static List<String> words(String ebps) { List<String> l = new ArrayList<>(); if (on()) for (String s : of(ebps)) l.add("If you play him: " + word(s)); return l; }

    private static void quiet(ServerPlayerEntity p, RegistryEntry<StatusEffect> e, int ticks, int level) { p.addStatusEffect(new StatusEffectInstance(e, ticks, level, true, false, false)); }

    private static void base(ServerPlayerEntity p, RegistryEntry<net.minecraft.entity.attribute.EntityAttribute> a, double v) { var i = p.getAttributeInstance(a); if (i != null && i.getBaseValue() != v) i.setBaseValue(v); }

    /** Once a second for every player. */
    public static void tick(ServerPlayerEntity p) {
        DowData.Role role = on() && DowWorld.playerFaction(p) >= 0 && p.isAlive() && !p.isSpectator() ? DowWorld.playerRole(p) : null;
        List<String> l = role == null ? List.of() : of(role.row().ebps());
        base(p, EntityAttributes.GENERIC_SAFE_FALL_DISTANCE, l.contains("soft") ? 10 : 3);
        base(p, EntityAttributes.PLAYER_BLOCK_BREAK_SPEED, l.contains("strong") ? 1.3 : 1);
        for (String s : l) switch (s) {
            case "fireproof" -> quiet(p, StatusEffects.FIRE_RESISTANCE, 60, 0);
            case "gills" -> quiet(p, StatusEffects.WATER_BREATHING, 60, 0);
            case "nohunger" -> p.getHungerManager().setFoodLevel(20);
            case "nightsight" -> quiet(p, StatusEffects.NIGHT_VISION, 320, 0);
            case "digger" -> quiet(p, StatusEffects.HASTE, 60, 1);
            case "mender" -> { if (p.age % 100 < 20) for (PlayerEntity q : p.getWorld().getEntitiesByClass(PlayerEntity.class, p.getBoundingBox().expand(6), x -> true)) { for (int i = 0; i < q.getInventory().size(); i++) { ItemStack st = q.getInventory().getStack(i); if (st.isDamageable() && st.isDamaged()) { st.setDamage(Math.max(0, st.getDamage() - 2)); break; } } } }
            case "healer" -> { for (PlayerEntity q : p.getWorld().getEntitiesByClass(PlayerEntity.class, p.getBoundingBox().expand(6), x -> x.isAlive())) { q.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 60, 0, true, false, true)); q.removeStatusEffect(StatusEffects.POISON); q.removeStatusEffect(StatusEffects.WITHER); } }
            case "magnet" -> { for (ItemEntity i : p.getWorld().getEntitiesByClass(ItemEntity.class, p.getBoundingBox().expand(6), x -> x.age > 20)) i.setVelocity(p.getPos().add(0, 0.5, 0).subtract(i.getPos()).normalize().multiply(0.35)); }
            case "swift" -> { if (p.isSprinting()) p.getHungerManager().setExhaustion(0); }
            case "scentless" -> { if (p.isSneaking()) for (MobEntity m : p.getWorld().getEntitiesByClass(MobEntity.class, p.getBoundingBox().expand(32), x -> x.getTarget() == p && x.squaredDistanceTo(p) > 64 && gg.dowcraft.apoc.world.Census.get(x.getUuid()) == null)) m.setTarget(null); }
            default -> {}
        }
    }
}
