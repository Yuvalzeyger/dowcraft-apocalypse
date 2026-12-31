package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.kit.Buffs;
import gg.dowcraft.apoc.kit.Cast;
import gg.dowcraft.apoc.kit.Traits;
import gg.dowcraft.entity.WarriorEntity;
import net.minecraft.entity.LivingEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Uses every ability of every unit once against a dummy, and says what each soldier feels like. */
final class Kit {
    private static final List<Object[]> jobs = new ArrayList<>();
    private static WarriorEntity by;
    private static int at, dealt, changed, nothing, none;
    private static float before;
    private static final List<String> odd = new ArrayList<>();

    static WarriorEntity make(ServerWorld w, int faction, int role, BlockPos p, java.util.UUID owner) {
        WarriorEntity e = DowCraft.WARRIOR.create(w);
        e.setPosition(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
        e.setup(faction, 0, role, owner);
        e.setAiDisabled(true);
        w.spawnEntity(e);
        return e;
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        if (t == 5) {
            TreeMap<String, int[]> n = new TreeMap<>();
            for (var r : Sheets.ROLES) {
                List<Ability> all = Ability.of(r.ebps()), act = Ability.active(r.ebps());
                int[] c = n.computeIfAbsent(r.faction(), k -> new int[3]);
                c[0]++; c[1] += act.size(); c[2] += all.size() - act.size();
                for (Ability a : act) jobs.add(new Object[] {r, a});
                if (r.faction().equals("space_marines")) Play.log("FEEL {} {} | {}", r.id(), Traits.words(r), act.stream().map(Ability::name).toList());
            }
            n.forEach((k, v) -> Play.log("KIT {} {} units, {} abilities on command, {} always on", k, v[0], v[1], v[2]));
            p.setInvulnerable(true);
            if (Boolean.getBoolean("apoc.brief")) {
                gg.dowcraft.apoc.kit.Strike.report().forEach(l -> Play.log("STRIKE {}", l));
                java.util.Set<String> seen = new java.util.HashSet<>();
                int[] c = new int[5];
                for (Object[] j : jobs) { Ability a = (Ability) j[1]; if (!seen.add(a.id())) continue; var k = a.look(); c[0]++; if (k.any()) c[1]++; else Play.log("PLAIN {} | {}", a.id(), a.name()); if (!k.start().isEmpty()) c[2]++; if (!k.ground().isEmpty()) c[3]++; if (!k.hit().isEmpty()) c[4]++; Play.log("NAMEA {} | {}", a.id(), a.name()); }
                Play.log("LOOKS {} abilities, {} with UA effects ({} start, {} ground, {} hit)", c[0], c[1], c[2], c[3], c[4]);
                for (var f : gg.dowcraft.DowData.factions()) { var ks = gg.dowcraft.apoc.files.Starters.kinds(f.row().id());
                    for (String k : ks.isEmpty() ? List.of("") : ks.stream().map(gg.dowcraft.apoc.files.Starters.Kind::id).toList()) Play.log("START {} {}: {}", f.row().id(), k, gg.dowcraft.apoc.files.Starters.slots(f, k, false).stream().map(i -> f.roles().get(i).row().id().replaceAll(".*[.]", "") + ":" + gg.dowcraft.apoc.files.UaUnits.tierOf(f.roles().get(i).row().ebps())).toList()); }
                for (var b : Sheets.PARTS) {
                    java.util.Set<String> crew = new java.util.TreeSet<>();
                    for (String q : gg.dowcraft.apoc.files.UaUnits.crew(b.ebps())) { String nq = gg.dowcraft.apoc.files.Blueprints.base(q); String hit = null;
                        for (var r : Sheets.ROLES) if (r.faction().equals(b.faction()) && gg.dowcraft.apoc.files.Blueprints.squadsOf(r.ebps()).contains(nq)) hit = r.id();
                        for (var r : Sheets.VEHICLES) if (r.faction().equals(b.faction()) && gg.dowcraft.apoc.files.Blueprints.squadsOf(r.ebps()).contains(nq)) hit = r.id();
                        crew.add(hit == null ? "?" + nq : hit); }
                    java.util.Set<String> now = new java.util.TreeSet<>(b.trains()), more = new java.util.TreeSet<>(now), less = new java.util.TreeSet<>(crew);
                    more.removeAll(crew); less.removeAll(now);
                    if (!now.isEmpty() || !crew.isEmpty()) Play.log("TRAIN {}|{}|now {}|extra {}|lacks {}", b.id(), b.kind(), now.size(), more, less);
                }
                for (var q : List.of("necrons", "sisters")) for (var r : gg.dowcraft.apoc.ai.Apex.programme(gg.dowcraft.apoc.files.Blueprints.race(gg.dowcraft.DowData.faction(q).row().index())).buildings()) { var pr = gg.dowcraft.apoc.files.Blueprints.building(r.name(), gg.dowcraft.DowData.faction(q).row().index()); Play.log("APEXB {} {} tier {} at1 {} in {} price {}", q, r.name(), r.tier(), r.at(1), pr == null ? "-" : pr.ebps(), gg.dowcraft.apoc.ai.Apex.price(r.name(), 1)); }
                for (var tw : Sheets.TIERS) Play.log("TIERR {} {} needs {} cost {}", tw.faction(), tw.tier(), tw.needs(), tw.cost());
                for (var race : Sheets.FACTIONS) for (var i : gg.dowcraft.apoc.tech.Tech.of(race.id())) for (String nd : i.needs()) if (nd.contains("own:")) Play.log("OWN {}|{}|tier {}|{}", race.id(), i.name(), i.tier(), nd);
                for (var b : Sheets.PARTS) { var nd = b.needs(); if (nd != null && nd.toString().contains("own:")) Play.log("OWNB {}|{}", b.id(), nd); }
                for (var r : Sheets.ROLES) { var b = Traits.of(r.ebps()); Play.log("ROLE {}|{}|{}|{}|spd {}|setup {}|{}|{}|abil {}|act {}|pas {}", r.id(), r.tier(), r.slot(), gg.dowcraft.apoc.files.Blueprints.base(r.ebps()), b.speed(), b.setup(), r.rangedMesh(), r.meleeMesh(), r.ability(), Ability.active(r.ebps()).size(), Ability.of(r.ebps()).stream().filter(Ability::passive).count()); }
                for (var f : gg.dowcraft.DowData.factions()) for (var r : f.roles()) Play.log("SHOWN {} | {}", r.row().id(), r.name());
                for (var r : Sheets.ROLES) Play.log("NAMEU {} | {}", r.id(), gg.dowcraft.apoc.files.UaUnits.nameOf(r.ebps()));
                for (var r : Sheets.VEHICLES) Play.log("NAMEU {} | {}", r.id(), gg.dowcraft.apoc.files.UaUnits.nameOf(r.ebps()));
                for (var r : Sheets.PARTS) Play.log("NAMEU {} | {}", r.id(), gg.dowcraft.apoc.files.UaUnits.nameOf(r.ebps()));
                s.stop(false);
                return;
            }
        }
        if (t < 40 || t % 2 != 0) return;
        if (t == 40) s.getTickManager().startSprint(200000);
        if (mark != null && done(t)) mark = null;
        if (mark != null) return;
        if (at >= jobs.size()) { Play.log("ALL {} hurt {} changed {} spawned {} nothing {}", jobs.size(), dealt, changed, spawned, nothing); for (int k = 0; k < odd.size(); k += 12) Play.log("ODD {}", String.join(" ", odd.subList(k, Math.min(odd.size(), k + 12)))); s.stop(false); return; }
        Object[] j = jobs.get(at);
        Sheets.RoleRow r = (Sheets.RoleRow) j[0];
        now = (Ability) j[1];
        BlockPos q = DowWorld.surface(w, p.getBlockX() + 10, p.getBlockZ());
        int f = gg.dowcraft.apoc.files.UaUnits.factionOf(r.id()), o = f == 0 ? 2 : 0, idx = 0;
        for (var x : Sheets.ROLES) { if (x == r) break; if (x.faction().equals(r.faction())) idx++; }
        by = make(w, f, idx, q, null);
        BlockPos z = q.add(3, 0, 1);
        if (pass == 0) mark = make(w, o, 0, z, null);
        else if (pass == 1) { var v = DowCraft.VEHICLE.create(w); v.refreshPositionAndAngles(z.getX() + 1, z.getY(), z.getZ(), 0, 0); v.setup(java.util.stream.IntStream.range(0, Sheets.VEHICLES.size()).filter(i -> Sheets.VEHICLES.get(i).faction().equals(o == 2 ? "orks" : "space_marines") && !Sheets.VEHICLES.get(i).kind().equals("air")).findFirst().orElse(0), o, gg.dowcraft.entity.VehicleEntity.AUTO, null); w.spawnEntity(v); mark = v; }
        else { var b = DowWorld.spawnStructure(w, o, 0, o == 2 ? "orks.ork_hq" : "space_marines.space_marine_barracks", z.add(6, 0, 0), 0, 1, null, -1); mark = b; }
        before = mark.getHealth(); began = t; many = -1;
        Ability a = now;
        Ability use = new Ability(a.id(), a.name(), a.help(), a.icon(), a.act(), a.range(), a.radius(), a.filter(), a.least(), a.most(), a.morale(), a.pierce(), a.only(), a.force(), a.duration(), a.recharge(), a.refresh(), Math.min(1, a.delay()), a.cost(), a.child(), a.changes(), a.self(), a.ground(), a.spawns(), a.shot(), a.needs(), 0);
        Cast.harms = Cast.alters = 0;
        Cast.start(by, use, a.kind() ? by : mark, a.kind() ? null : a.radius() > 0.6f || a.ground() ? mark.getPos() : null, f);
    }

    private static LivingEntity mark;
    private static Ability now;
    private static int pass, began, many, spawned;

    private static int count(ServerWorld w) { int n = 0; for (var e : w.iterateEntities()) if (e instanceof WarriorEntity || e instanceof gg.dowcraft.entity.VehicleEntity || e instanceof gg.dowcraft.entity.StructureEntity) n++; return n; }

    /** Looks what came of it: at once if something did, or after a while. */
    private static boolean done(int t) {
        ServerWorld w = (ServerWorld) by.getWorld();
        boolean hurt = Cast.harms > 0, change = Cast.alters > 0;
        if (many < 0) { many = count(w); if (Cast.harms + Cast.alters == 0) return false; }
        boolean more = count(w) > many;
        if (!hurt && !change && !more && t - began < 70) return false;
        if (hurt) dealt++; else if (more) spawned++; else if (change) changed++;
        if (hurt || change || more) { pass = 0; at++; }
        else if (++pass > 2) { pass = 0; at++; nothing++; odd.add(now.id().replaceAll("^.*/", "") + "(" + now.act().charAt(0) + (now.most() > 0 ? "h" : "") + (now.changes().isEmpty() ? "" : "c") + (now.spawns().isEmpty() ? "" : "s") + ")"); }
        for (var e : new ArrayList<LivingEntity>(w.getEntitiesByClass(LivingEntity.class, by.getBoundingBox().expand(80), e -> !(e instanceof ServerPlayerEntity)))) e.discard();
        Cast.clear();
        return true;
    }
}
