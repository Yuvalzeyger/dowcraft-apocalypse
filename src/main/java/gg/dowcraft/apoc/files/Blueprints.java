package gg.dowcraft.apoc.files;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.Rgd;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Matches Dawn of War names (squads, entities, races) with the rows of the Minecraft mod. */
public final class Blueprints {
    public record Squad(String name, String race, String trooper, String leader, float req, float power, float morale, float moraleRate, String armour) {}

    /** What the mod can put in the world for a squad name. exact = the same unit, not a stand-in. */
    public record Unit(Sheets.RoleRow role, Sheets.VehicleRow vehicle, boolean exact) {}

    public static final String[] RACES = {"space_marine_race", "chaos_marine_race", "ork_race", "eldar_race", "guard_race", "necron_race", "tau_race", "sisters_race", "dark_eldar_race", "tyranids_race", "deamons_race", "inquisition_daemonhunt_race"};
    private static final Map<String, String> RACE_OF = Map.of("space_marines", "space_marine_race", "chaos", "chaos_marine_race", "orks", "ork_race", "eldar", "eldar_race",
            "guard", "guard_race", "necrons", "necron_race", "tau", "tau_race", "sisters", "sisters_race", "dark_eldar", "dark_eldar_race");
    private static final Map<String, Squad> squads = new HashMap<>();
    private static final Set<String> entities = new HashSet<>();
    private static final Map<String, List<String>> squadsOf = new HashMap<>();
    private static final Map<String, Unit> units = new HashMap<>();
    private static boolean loaded;

    private Blueprints() {}

    public static String race(int faction) {
        if (faction < 0 || faction >= Sheets.FACTIONS.size()) return "npc_race";
        String id = Sheets.FACTIONS.get(faction).id();
        if (Newcomers.is(id)) return Newcomers.file(id);
        return RACE_OF.getOrDefault(Sheets.FACTIONS.get(faction).id(), Sheets.FACTIONS.get(faction).id() + "_race");
    }

    /** "attrib/ebps/races/x/troops/name.rgd" or "...\\name.lua" to "name". */
    public static String base(String path) {
        if (path == null) return "";
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        p = p.substring(p.lastIndexOf('/') + 1);
        int dot = p.lastIndexOf('.');
        return dot > 0 ? p.substring(0, dot) : p;
    }

    public static synchronized void load() {
        if (loaded) return;
        loaded = true;
        long t = System.nanoTime();
        Set<String> paths = new HashSet<>(UaFiles.list("attrib/sbps"));
        paths.addAll(DowFiles.list("attrib/sbps"));
        for (String p : paths) {
            if (!p.endsWith(".rgd")) continue;
            String name = base(p);
            byte[] b = UaFiles.read(p);
            if (b == null || squads.containsKey(name)) continue;
            try {
                Rgd r = Rgd.parse(b);
                String trooper = base(r.str("squad_loadout_ext", "trooper_base", "type"));
                String leader = base(r.str("squad_leader_ext", "leader", "type"));
                String[] seg = p.split("/");
                String race = seg.length > 3 ? seg[3] : "";
                squads.put(name, new Squad(name, race, trooper, leader, 0, 0, r.num(0, "squad_morale_ext", "max"), r.num(0, "squad_morale_ext", "rate_per_second"), ""));
                if (!trooper.isEmpty()) squadsOf.computeIfAbsent(trooper, k -> new ArrayList<>()).add(name);
            } catch (RuntimeException e) {
                squads.put(name, new Squad(name, "", "", "", 0, 0, 0, 0, ""));
            }
        }
        for (String p : UaFiles.list("attrib/ebps")) if (p.endsWith(".rgd")) entities.add(base(p));
        for (String p : DowFiles.list("attrib/ebps")) if (p.endsWith(".rgd")) entities.add(base(p));
        Apocalypse.LOG.info("{} squads and {} entities known, {} ms", squads.size(), entities.size(), (System.nanoTime() - t) / 1_000_000);
    }

    public static Squad squad(String name) {
        load();
        return squads.get(base(name));
    }

    public static boolean squadExists(String name) {
        load();
        return squads.containsKey(base(name));
    }

    public static boolean entityExists(String name) {
        load();
        return entities.contains(base(name));
    }

    /** All squads whose soldiers are this entity. */
    public static List<String> squadsOf(String entity) {
        load();
        return squadsOf.getOrDefault(base(entity), List.of());
    }

    public static String squadOf(String entity) {
        List<String> l = squadsOf(entity);
        if (l.isEmpty()) return base(entity);
        String best = l.get(0);
        for (String s : l) if (s.length() < best.length() || s.length() == best.length() && s.compareTo(best) < 0) best = s;
        return best;
    }

    private static String factionId(int faction) {
        return Sheets.FACTIONS.get(Math.floorMod(faction, Sheets.FACTIONS.size())).id();
    }

    /** The unit to use for a UA squad in this army. Units that aren't in the mod yet get the closest one of the same race. */
    public static Unit unit(String squadName, int faction) {
        load();
        String key = faction + "|" + base(squadName);
        return units.computeIfAbsent(key, k -> findUnit(base(squadName), factionId(faction)));
    }

    private static Unit findUnit(String name, String faction) {
        Squad s = squads.get(name);
        String trooper = s == null ? name : s.trooper();
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(faction) && base(r.ebps()).equals(trooper)) return new Unit(r, null, true);
        for (Sheets.VehicleRow v : Sheets.VEHICLES) if (v.faction().equals(faction) && base(v.ebps()).equals(trooper)) return new Unit(null, v, true);
        String n = (name + " " + trooper).toLowerCase(Locale.ROOT);
        int best = -1;
        Unit found = null;
        for (Sheets.RoleRow r : Sheets.ROLES) {
            if (!r.faction().equals(faction)) continue;
            int score = shared(n, base(r.ebps())) * 10;
            if (r.tier().equals("line")) score += 3;
            if (n.matches(".*(commander|lord|captain|hero|leader|champion|chaplain|librarian|farseer|warboss|archon|general|boss).*") && r.tier().equals("commander")) score += 14;
            if (n.matches(".*(elite|terminator|veteran|nob|guard|honou?r|incub|warrior_elite|obliterator).*") && r.tier().equals("elite")) score += 8;
            if (score > best) { best = score; found = new Unit(r, null, false); }
        }
        if (n.matches(".*(titan|tank|vehicle|dread|walker|predator|raider|russ|baneblade|gargant|stompa|squiggoth|monolith|hammerhead|rhino|chimera|transport|falcon|prism|skimmer|ravager|raider|exorcist|immolator|devilfish|skyray|krootox|kan|trukk|defiler|bomber|speeder|whirlwind|sentinel|hellhound|basilisk).*")) {
            for (Sheets.VehicleRow v : Sheets.VEHICLES) {
                if (!v.faction().equals(faction)) continue;
                int score = 15 + shared(n, base(v.ebps())) * 10;
                if (score > best) { best = score; found = new Unit(null, v, false); }
            }
        }
        return found;
    }

    private static int shared(String a, String b) {
        int n = 0;
        for (String w : b.split("_")) if (w.length() > 3 && !w.equals("marine") && !w.equals("marines") && !w.equals("space") && !w.equals("squad") && !w.equals("dark") && !w.equals("eldar") && !w.equals("chaos") && !w.equals("necron") && !w.equals("guard") && !w.equals("sisters") && a.contains(w)) n++;
        return n;
    }

    /** The building row for a UA building name in this army, or null. */
    public static Sheets.PartRow building(String name, int faction) {
        String n = base(name);
        String f = factionId(faction);
        Sheets.PartRow same = null;
        for (Sheets.PartRow p : Sheets.PARTS) {
            if (!p.faction().equals(f)) continue;
            if (base(p.ebps()).equals(n)) return p;
            if (n.contains(base(p.ebps())) && (same == null || base(p.ebps()).length() > base(same.ebps()).length())) same = p;
        }
        if (same != null) return same;
        String kind = n.contains("turret") ? "turret" : n.contains("hq") ? "hq" : n.contains("listening") ? "listening_post" : n.contains("generator") ? "generator" : null;
        if (kind != null) for (Sheets.PartRow p : Sheets.PARTS) if (p.faction().equals(f) && p.kind().equals(kind)) return p;
        return null;
    }
}
