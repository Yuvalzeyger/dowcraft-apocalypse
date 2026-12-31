package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.kit.Cast;
import gg.dowcraft.apoc.tech.Tech;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** One list of everything that is missing or stands twice. */
public final class Audit {
    private Audit() {}

    static void server() {
        for (Sheets.FactionRow f : Sheets.FACTIONS) {
            String race = f.id();
            Map<String, List<String>> names = new TreeMap<>(), shared = new TreeMap<>();
            for (Sheets.PartRow p : Sheets.PARTS) if (p.faction().equals(race)) names.computeIfAbsent(name(p.ebps(), p.id()), k -> new ArrayList<>()).add(p.id());
            java.util.Set<String> trained = new java.util.HashSet<>();
            for (Sheets.PartRow p : Sheets.PARTS) if (p.faction().equals(race)) trained.addAll(p.trains());
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(race)) {
                if (trained.contains(r.id())) names.computeIfAbsent(name(r.ebps(), r.id()), k -> new ArrayList<>()).add(r.id());
                for (Ability a : Ability.of(r.ebps())) {
                    if ("".equals(Cast.fresh(a))) Play.log("AUDIT gone {} {} ({})", r.id(), a.id(), a.name());
                    if (a.passive() && a.needs().isEmpty() && a.changes().isEmpty() && a.most() <= 0) Play.log("AUDIT idle {} {} ({})", r.id(), a.id(), a.name());
                    shared.computeIfAbsent(a.id() + " (" + a.name() + ")", k -> new ArrayList<>()).add(r.id());
                }
            }
            for (Sheets.VehicleRow r : Sheets.VEHICLES) if (r.faction().equals(race) && trained.contains(r.id())) names.computeIfAbsent(name(r.ebps(), r.id()), k -> new ArrayList<>()).add(r.id());
            names.forEach((n, l) -> { if (l.size() > 1) Play.log("AUDIT double {} '{}' {}", race, n, l); });
            shared.forEach((n, l) -> { if (l.size() > 12) Play.log("AUDIT shared {} {} {}", race, n, l.size()); });
        }
        for (Tech.Item i : Tech.everything()) if (i.help().isEmpty()) Play.log("AUDIT help {} '{}'", i.id(), i.name());
        for (Sheets.RoleRow r : Sheets.ROLES) picture(r.id(), r.iconFile());
        for (Sheets.VehicleRow r : Sheets.VEHICLES) picture(r.id(), r.iconFile());
    }

    private static String name(String ebps, String id) { return UaUnits.nameOf(ebps); }
    private static void picture(String id, String file) { if (file.equals("-") || !gg.dowcraft.apoc.files.UaFiles.exists(file)) Play.log("AUDIT icon {} {}", id, file); }
}
