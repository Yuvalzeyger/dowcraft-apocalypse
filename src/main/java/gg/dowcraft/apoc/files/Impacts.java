package gg.dowcraft.apoc.files;

import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * What is seen and heard where a shot lands, from UA's own weapon file: a hit on flesh, on light or heavy armour,
 * a miss into grass, dirt, rock or water, and the burst of a weapon with a blast. A few a tick at most.
 */
public final class Impacts {
    /** flesh, light armour, heavy armour, dirt, grass, rock, water, blast */
    private static final Map<String, String[]> known = new ConcurrentHashMap<>();
    private static long beat;
    private static int shown;

    private Impacts() {}

    private static String ev(String s) { return s == null ? "" : s.replace('\\', '/').toLowerCase(java.util.Locale.ROOT).trim(); }

    private static String[] of(String weapon) {
        return known.computeIfAbsent(weapon, k -> {
            String[] e = {"", "", "", "", "", "", "", ""};
            byte[] b = UaFiles.read("attrib/weapon/" + k + ".rgd");
            if (b == null) return e;
            Rgd r = Rgd.parse(b);
            e[0] = ev(r.str("area_effect", "weapon_damage", "hit_events", "entry01", "event"));
            e[1] = ev(r.str("area_effect", "weapon_damage", "hit_events", "entry03", "event"));
            e[2] = ev(r.str("area_effect", "weapon_damage", "hit_events", "entry04", "event"));
            e[3] = ev(r.str("miss_events", "dirtsand")); e[4] = ev(r.str("miss_events", "grass")); e[5] = ev(r.str("miss_events", "rock")); e[6] = ev(r.str("miss_events", "water"));
            e[7] = ev(r.str("area_effect", "area_effect_information", "area_effect_events", "dirtsand"));
            return e;
        });
    }

    /** A shot of this weapon ended here: on somebody, or on the ground. */
    public static void landed(ServerWorld w, Vec3d at, String weapon, Entity hit) {
        if (weapon == null || weapon.isEmpty() || !Match.settings().on(WorldOption.UA_FX)) return;
        long now = w.getTime();
        if (beat != now) { beat = now; shown = 0; }
        if (shown >= 5 || w.getClosestPlayer(at.x, at.y, at.z, 56, false) == null) return;
        String[] e = of(Blueprints.base(weapon));
        String pick;
        if (hit != null) pick = hit instanceof VehicleEntity || hit instanceof StructureEntity ? (e[2].isEmpty() ? e[1] : e[2]) : e[0];
        else {
            BlockState s = w.getBlockState(BlockPos.ofFloored(at.x, at.y - 0.2, at.z));
            pick = !e[7].isEmpty() ? e[7] : !s.getFluidState().isEmpty() ? e[6] : s.isIn(BlockTags.DIRT) && !s.isOf(net.minecraft.block.Blocks.DIRT) ? e[4] : s.isIn(BlockTags.BASE_STONE_OVERWORLD) || s.isIn(BlockTags.STONE_BRICKS) ? e[5] : e[3];
            if (pick.isEmpty()) pick = e[3];
        }
        if (pick.isEmpty()) return;
        if (ApocNet.near(w, pick, at, 64, 1)) shown++;
    }
}
