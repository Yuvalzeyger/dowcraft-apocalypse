package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.network.ServerPlayerEntity;

/** Who may capture a point: every squad UA lets capture, and every commander. Computer armies capture as before. */
public final class Points {
    private static final Map<String, Boolean> can = new ConcurrentHashMap<>();
    private static List<String> files;
    private static final Map<java.util.UUID, Long> told = new ConcurrentHashMap<>();

    private Points() {}

    private static boolean on() { return Match.server() != null && Match.settings().on(WorldOption.CAPTURERS); }

    /** UA's squad file: squad_capture_strategic_point_ext / able_to_capture. Unknown squads may. */
    public static boolean captures(String sbp) {
        if (sbp == null || sbp.isEmpty()) return true;
        return can.computeIfAbsent(sbp, k -> {
            if (files == null) files = new ArrayList<>(UaFiles.list("attrib/sbps/races/"));
            for (String f : files) if (f.endsWith("/" + k + ".rgd")) {
                byte[] b = UaFiles.read(f);
                if (b == null) return true;
                return Rgd.parse(b).root.get(Rgd.hash("squad_capture_strategic_point_ext")) instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get(Rgd.hash("able_to_capture")));
            }
            return true;
        });
    }

    private static boolean may(DowData.Role r) { return r == null || r.row().tier().equals("commander") || captures(Blueprints.squadOf(r.row().ebps())); }

    public static boolean may(ServerPlayerEntity p) {
        if (!on() || may(DowWorld.playerRole(p))) return true;
        long now = p.getServerWorld().getTime();
        if (now - told.getOrDefault(p.getUuid(), -9999L) > 200) { told.put(p.getUuid(), now); p.sendMessage(net.minecraft.text.Text.literal("The soldier you play can't capture points. Send a squad that can, or a commander.").formatted(net.minecraft.util.Formatting.YELLOW), true); }
        return false;
    }

    /** Your own soldiers; the computer's are left alone. */
    public static boolean may(WarriorEntity w) { return !on() || w.owner() == null && !gg.dowcraft.apoc.ai.Commander.capturers(w.faction()) || may(w.baseRole()); }

    public static List<WarriorEntity> only(List<WarriorEntity> l) {
        if (!on()) return l;
        List<WarriorEntity> r = new ArrayList<>();
        for (WarriorEntity w : l) if (may(w)) r.add(w);
        return r;
    }
}
