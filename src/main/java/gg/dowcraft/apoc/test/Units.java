package gg.dowcraft.apoc.test;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.dow.DowFiles;

/** Writes down every unit, building and tier, and what is missing for each. */
final class Units {
    private Units() {}
    private static void log(String s, Object... a) { Apocalypse.LOG.info("[test] " + s, a); }

    static void dump() {
        String look = System.getProperty("apoc.look");
        if (look != null) {
            for (String id : look.split(",")) for (Sheets.RoleRow r : Sheets.ROLES) if (r.id().equals(id)) {
                var d = role(r);
                var m = gg.dowcraft.apoc.files.Borrow.complete(d.model(), gg.dowcraft.dow.Whm.parse(DowFiles.read(d.model())));
                String vis = d.visLayers(-1, -1);
                log("LOOK {} {} meshes on {} textures {}", id, vis, m.meshes.keySet(), m.textures);
                for (String a : vis.split(",")) { var an = m.anim(a); if (an == null) { log("LOOK   {} missing", a); continue; } StringBuilder b = new StringBuilder(); an.vis.forEach((k, v) -> { if (v.length > 1 && v[v.length - 1] >= 0.5f) b.append(k).append(' '); }); log("LOOK   {} {}", a, b); }
            }
            return;
        }
        for (Sheets.RoleRow r : Sheets.ROLES) {
            var d = role(r);
            String m = d == null ? null : d.model();
            log("ROLE {} {} '{}' hp {} squad {}-{} cost {} needs {} ups {} ranged {} melee {} model {} vis {} icon {} lead {}", r.index(), r.id(), d == null ? "?" : d.name(), d == null ? 0 : Math.round(d.mcHealth()), r.squadStart(), r.squadMax(), r.cost(), r.needs(), r.upgrades().size(),
                d != null && d.ranged() != null, d != null && d.melee() != null, m != null && DowFiles.exists(m), d == null ? "" : d.visLayers(-1, -1), DowFiles.exists(r.iconFile()), !r.leader().equals("-"));
        }
        for (var f : DowData.factions()) for (var v : f.vehicles()) log("VEH {} {} '{}' hp {} {} {} speed {} cost {} needs {} weapon {} vis {} icon {}", v.row().index(), v.row().id(), v.name(), Math.round(v.mcHealth()), v.row().kind(), v.row().vclass(), v.row().speed(), v.row().cost(), v.row().needs(), v.weapon() != null, v.row().visLayers(), DowFiles.exists(v.row().iconFile()));
        for (var f : DowData.factions()) for (var v : f.parts()) log("PART {} {} '{}' {} size {} trains {} needs {} cost {} model {}", v.row().index(), v.row().id(), v.name(), v.row().kind(), v.row().size(), v.row().trains(), v.row().needs(), v.row().cost(), v.row().model());
        for (var f : DowData.factions()) for (var i : gg.dowcraft.apoc.tech.Tech.of(f.row().id())) log("TECH {} '{}' tier {} at {} cost {}/{} {}s needs {} not {} effects {} help {}", i.id(), i.name(), i.tier(), i.at(), i.req(), i.power(), i.seconds(), i.needs(), i.not(), i.effects().size(), i.help().size());
        java.util.TreeSet<String> want = new java.util.TreeSet<>();
        for (Sheets.RoleRow r : Sheets.ROLES) { want.add(r.iconFile()); var d = role(r); if (d != null && d.model() != null) want.add(d.model()); r.upgrades().forEach(u -> want.add("art/ui/ingame/" + u.icon() + ".tga")); }
        for (Sheets.VehicleRow r : Sheets.VEHICLES) want.add(r.iconFile());
        for (var f : DowData.factions()) for (var v : f.vehicles()) if (v.model() != null) want.add(v.model());
        for (Sheets.PartRow r : Sheets.PARTS) if (r.model() != null) want.add(r.model().model());
        for (var f : DowData.factions()) { for (var i : gg.dowcraft.apoc.tech.Tech.of(f.row().id())) want.add("art/ui/ingame/" + i.icon() + ".tga"); for (var v : f.parts()) want.add(v.icon() == null ? "-" : "art/ui/ingame/" + v.icon() + ".tga"); }
        java.util.List<String> eb = new java.util.ArrayList<>();
        for (Sheets.RoleRow r : Sheets.ROLES) eb.add(r.ebps());
        for (Sheets.VehicleRow r : Sheets.VEHICLES) eb.add(r.ebps());
        for (String e : eb) { byte[] b = DowFiles.read(e); if (b != null) { String m = UaUnits.model(gg.dowcraft.dow.Rgd.parse(b).root); if (m != null) want.add(m); } }
        try { java.nio.file.Files.write(java.nio.file.Path.of("want.txt"), want); } catch (java.io.IOException e) { log("{}", e.toString()); }
        for (var t : Sheets.TIERS) log("TIER {} '{}' {} needs {} icon {} secs {}", t.id(), DowData.tierName(t), t.cost(), t.needs(), t.icon(), UaUnits.tierSeconds.get(t.faction() + t.tier()));
    }

    private static DowData.Role role(Sheets.RoleRow r) { for (var f : DowData.factions()) for (var x : f.roles()) if (x.row().id().equals(r.id())) return x; return null; }
}
