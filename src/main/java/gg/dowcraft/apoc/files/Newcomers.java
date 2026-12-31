package gg.dowcraft.apoc.files;

import gg.dowcraft.Sheets;
import gg.dowcraft.dow.Rgd;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The three races of UA that the original mod doesn't have. Their units, buildings and tech come from UA's files like everyone else's; this gives them a name, a base, a builder and colours. */
public final class Newcomers {
    /** id in the mod, UA's race file, UA's folder, blocks for its bases, headquarters, building that goes on points, builder, cost of him. */
    private record Race(String id, String file, String folder, String base, String trim, String texture, String hq, String post, String worker, String idle, String walk, String build, String vis, int cost, String flag, String name) {}

    private static final List<Race> ALL = List.of(
        new Race("tyranids", "tyranids_race", "tyranids", "minecraft:nether_wart_block", "minecraft:purple_terracotta", "minecraft:block/nether_wart_block", "tyranids_hq", "tyranids_capillary_vein", "tyranids_ripperswarm", "idle_1", "run_1", "build_1", "-", 3, "chaos", "Tyranids"),
        new Race("daemons", "deamons_race", "daemons", "minecraft:crimson_hyphae", "minecraft:magma_block", "minecraft:block/crimson_stem", "daemon_hq", "daemon_listening_post", "daemon_lost_soul", "idle_1", "idle_1", "idle_1", "-", 4, "chaos", "Chaos Daemons"),
        new Race("inquisition", "inquisition_daemonhunt_race", "inquisition_daemonhunt", "minecraft:polished_deepslate", "minecraft:red_concrete", "minecraft:block/polished_deepslate", "inquisition_tower_hq", "inquisition_imperial_icon", "inquisition_servitor_maintenance", "idle_1", "run_1", "repair_1", "vis_body,vis_head_1,vis_maintenance_arm_left,vis_maintenance_arm_right", 2, "sisters", "Inquisition"));

    private Newcomers() {}

    private static boolean here(Race r) { return UaFiles.own("attrib/racebps/" + r.file + ".rgd") != null; }

    /** UA's folder for a race. */
    public static String folder(String race) { for (Race r : ALL) if (r.id.equals(race)) return r.folder; return race; }
    public static String name(String race) { for (Race r : ALL) if (r.id.equals(race)) return r.name; return null; }
    public static String file(String race) { for (Race r : ALL) if (r.id.equals(race)) return r.file; return race; }
    public static boolean is(String race) { for (Race r : ALL) if (r.id.equals(race)) return true; return false; }

    public static void fill(List<Sheets.FactionRow> factions, List<Sheets.WorkerRow> workers, List<Sheets.PartRow> parts, List<Sheets.MusicRow> music, Map<String, String> races) {
        ApocConfig.load();
        if (!ApocConfig.uaUnits || !UaFiles.ready()) return;
        for (Race r : ALL) {
            if (!here(r)) continue;
            races.put(r.id, r.file);
            factions.add(new Sheets.FactionRow(factions.size(), r.id, r.file, r.folder, r.folder, r.base, r.trim, r.texture));
            String at = "attrib/ebps/races/" + r.folder;
            String look = UaUnits.modelOf(at + "/troops/" + r.worker + ".rgd");
            workers.add(new Sheets.WorkerRow(workers.size(), r.id + ".worker", r.id, at + "/troops/" + r.worker + ".rgd", look, r.idle, r.walk, r.build, r.vis, r.cost, 6, 1));
            parts.add(part(parts.size(), r, r.hq, "hq", List.of("worker"), 150, price(18, 0), 18));
            parts.add(part(parts.size(), r, r.post, "listening_post", List.of(), 20, price(4, 0), 7));
            // block walls: the same three pieces every race has
            for (Sheets.PartRow p : List.copyOf(parts)) if (p.faction().equals(r.flag.equals("sisters") ? "sisters" : "chaos") && Set.of("wall", "tower", "gate").contains(p.kind()))
                parts.add(new Sheets.PartRow(parts.size(), r.id + p.id().substring(p.id().indexOf('.')), r.id, p.ebps(), p.kind(), p.trains(), p.buildSeconds(), p.cost(), p.model(), p.size(), List.of()));
            for (Sheets.MusicRow m : List.copyOf(music)) if (r.flag.equals(m.faction())) music.add(new Sheets.MusicRow(r.id + m.id().substring(m.id().indexOf('.')), m.kind(), r.id, m.file()));
        }
    }

    private static Map<String, Integer> price(int req, int pow) { Map<String, Integer> m = new LinkedHashMap<>(); m.put("dowcraft:requisition", req); if (pow > 0) m.put("dowcraft:power", pow); return m; }

    private static Sheets.PartRow part(int i, Race r, String name, String kind, List<String> trains, int secs, Map<String, Integer> cost, int size) {
        String e = "attrib/ebps/races/" + r.folder + "/structures/" + name + ".rgd", m = UaUnits.modelOf(e);
        UaUnits.own(m);
        return new Sheets.PartRow(i, r.id + "." + name, r.id, e, kind, trains, secs, cost, new Sheets.PartModel(m, "ua", "ua", List.of()), size, List.of());
    }

    /** Points fly the colours of the closest race that has a flag in UA. */
    public static List<Sheets.PointRow> flags(List<Sheets.PointRow> old) {
        List<Sheets.PointRow> l = new ArrayList<>();
        for (Sheets.PointRow p : old) {
            Map<String, String> f = new HashMap<>(p.flagLayers());
            for (Race r : ALL) if (f.containsKey(r.flag)) f.putIfAbsent(r.id, f.get(r.flag));
            l.add(new Sheets.PointRow(p.index(), p.id(), p.nameRef(), p.count(), p.captureSeconds(), p.requisitionPerMin(), p.power(), p.marker(), p.model(), p.idle(), p.ownedIdle(), f, p.size()));
        }
        return l;
    }
}
