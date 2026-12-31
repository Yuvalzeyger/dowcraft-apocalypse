package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.StructureEntity;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;

public final class Teams {
    private Teams() {}

    private static boolean together() {
        return Match.server() != null && (Match.settings().get(WorldOption.UNITED) == 1 || Match.survivalRule(Match.settings()));
    }

    /** Two enemy armies that work together against the players. */
    public static boolean allied(LivingEntity a, LivingEntity b) {
        if (Match.server() == null || a.getWorld().isClient) return false;
        int p = army(a), q = army(b);
        if (p >= 0 && q >= 0 && gg.dowcraft.apoc.ai.Commander.allies(p, q)) return true;
        if (!together()) return false;
        int x = side(a), y = side(b);
        return x >= 0 && y >= 0 && allied(x, y);
    }

    public static boolean allied(int x, int y) { return gg.dowcraft.apoc.ai.Commander.allies(x, y) || together() && notPlayers(x) && notPlayers(y); }

    // ---- possessed: a unit that keeps its race and looks but fights for another army

    public static final String TURNED = "apoc_side_";
    /** The army a possessed unit fights for now, or -1. Kept as a tag on the unit, so it lasts. */
    public static int turned(LivingEntity e) {
        if (e.getCommandTags().isEmpty()) return -1;
        for (String t : e.getCommandTags()) if (t.startsWith(TURNED)) try { return Integer.parseInt(t.substring(TURNED.length())); } catch (NumberFormatException x) { return -1; }
        return -1;
    }
    public static void turn(LivingEntity e, int side) { e.getCommandTags().removeIf(t -> t.startsWith(TURNED)); e.addCommandTag(TURNED + side); }

    /** Enemy or not when a possessed unit is one of the two; null when neither is, or the other has no army. */
    public static Boolean turnedFoe(LivingEntity me, LivingEntity other) {
        int a = turned(me), b = turned(other);
        if (a < 0 && b < 0) return null;
        if (a < 0) a = army(me);
        if (b < 0) b = army(other);
        if (a < 0 || b < 0) return null;
        if (other instanceof net.minecraft.server.network.ServerPlayerEntity q && (q.isCreative() || q.isSpectator())) return false;
        return a != b && !gg.dowcraft.apoc.ai.Commander.allies(a, b);
    }

    private static int army(LivingEntity e) {
        if (e instanceof gg.dowcraft.entity.WarriorEntity w) return w.faction();
        if (e instanceof gg.dowcraft.entity.VehicleEntity v) return v.faction();
        if (e instanceof gg.dowcraft.entity.WorkerEntity k) return k.faction();
        if (e instanceof StructureEntity s) return s.faction();
        if (e instanceof net.minecraft.server.network.ServerPlayerEntity p) return gg.dowcraft.world.DowWorld.playerFaction(p);
        Census.Rec r = Census.get(e.getUuid());
        return r == null ? -1 : r.faction;
    }

    /** The army of a computer-run unit or building, or -1. */
    private static int side(LivingEntity e) {
        if (e instanceof StructureEntity s) return s.owner() == null ? s.faction() : -1;
        Census.Rec r = Census.get(e.getUuid());
        return r == null || r.owner != null ? -1 : r.faction;
    }

    private static boolean notPlayers(int f) {
        return gg.dowcraft.world.DowWorld.state(Match.server()).choices.values().stream().noneMatch(c -> c.faction == f);
    }
}
