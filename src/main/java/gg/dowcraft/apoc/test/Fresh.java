package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.ai.Larder;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Deeds;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Stealth;
import gg.dowcraft.apoc.world.Wards;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Build 0.28: hiding, the computer's food chain, the village, bosses, Tau and Bonesinger, T42, T40. -Dapoc.mode=fresh -Dapoc.race=N */
final class Fresh {
    private static WarriorEntity spy, foe, far;
    private static BlockPos g;
    private static gg.dowcraft.entity.StructureEntity hut;
    private static WarriorEntity far2;
    private static WarriorEntity foe3;
    private static gg.dowcraft.entity.StructureEntity nuke;
    private static WarriorEntity foe2;
    private static gg.dowcraft.entity.StructureEntity half;
    private static void log(String s, Object... o) { Play.log("FRESH " + s, o); }
    private static int side(String race) { for (int i = 0; i < Sheets.FACTIONS.size(); i++) if (Sheets.FACTIONS.get(i).id().equals(race)) return i; return -1; }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 2) {
            g = DowWorld.surface(w, c.hq.getX() + 30, c.hq.getZ() + 30);
            p.setInvulnerable(true);
            p.teleport(w, g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5, 0, 30);
            Match.settings().set(WorldOption.FOOD, 1);
            Match.settings().set(WorldOption.PROTECT_VILLAGE, 1);
            int cap = net.minecraft.entity.SpawnGroup.MONSTER.getCapacity(); Match.settings().set(WorldOption.MOB_COUNT, 1); log("village mobs: monster cap {} -> {}", cap, net.minecraft.entity.SpawnGroup.MONSTER.getCapacity());
            for (int i = 1; i <= 5; i++) Tech.know(p.getUuid(), race + "/" + Extra.WORK + i);
            c.tier = 6; c.bankReq = 500;
            // T42: what every race starts with and may hold
            StringBuilder b = new StringBuilder();
            for (int f = 0; f < 12; f++) { double[] a = Stock.armyStart(f); b.append(Sheets.FACTIONS.get(f).id()).append(' ').append((int) a[0]).append('/').append((int) a[1]).append('+').append(String.format("%.2f", a[2])).append("  "); }
            log("T42 start/cap+growth: {}", b);
            Stock.gift(p, 50);
            log("T42 mine: souls {} faith {} lines {}", Stock.souls(p), Stock.faith(p), Stock.lines());
            // who can hide
            StringBuilder h = new StringBuilder();
            int n = 0;
            for (Sheets.RoleRow r : Sheets.ROLES) if (Stealth.infiltrator(r.ebps())) { n++; if (n <= 14) h.append(r.id()).append(' '); }
            log("infiltrators {}: {}", n, h);
        }
        if (t == 20) {
            Sheets.RoleRow mine = Sheets.ROLES.stream().filter(r -> r.faction().equals(race) && Stealth.infiltrator(r.ebps())).findFirst().orElse(null);
            int enemy = race.equals("guard") ? side("orks") : side("guard");
            String piece = race.equals("guard") ? "slugga" : "guardsmen";
            String eRole = Sheets.ROLES.stream().filter(r -> r.faction().equals(Sheets.FACTIONS.get(enemy).id()) && r.id().contains(piece)).findFirst().map(Sheets.RoleRow::id).orElse(null);
            if (mine != null) spy = Fix.put(w, c.faction, mine.id(), g.add(0, 1, 6), p.getUuid());
            foe = Fix.put(w, enemy, eRole, g.add(14, 1, 6), null);
            if (foe != null) foe.setAiDisabled(true);
            if (spy != null) spy.setAiDisabled(true);
            log("spy {} foe {}", mine == null ? null : mine.id(), eRole);
        }
        if (t == 60 && spy != null && foe != null) log("hidden at 14 blocks: unseen {} invisible {} foe sees enemy {}", Stealth.unseen(spy.getUuid()), spy.isInvisible(), foe.isEnemy(spy));
        if (t == 62 && spy != null) Stealth.acted(spy);
        if (t == 80 && spy != null && foe != null) log("after an ability: unseen {} foe sees enemy {}", Stealth.unseen(spy.getUuid()), foe.isEnemy(spy));
        if (t == 150 && spy != null && foe != null) { log("hidden again: unseen {}", Stealth.unseen(spy.getUuid())); foe.refreshPositionAndAngles(spy.getX() + 1, spy.getY(), spy.getZ(), 0, 0); }
        if (t == 165 && spy != null && foe != null) { log("touched: unseen {} foe sees enemy {}", Stealth.unseen(spy.getUuid()), foe.isEnemy(spy)); foe.discard(); }
        // the village
        if (t == 30 || t == 200) { StringBuilder b = new StringBuilder(); int n = 0; for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(race) && n++ < 4) b.append(r.id()).append(" x").append(String.format("%.4f", Match.timeMul(c.faction, r.ebps(), null))).append("  "); Sheets.RoleRow u = Sheets.ROLES.stream().filter(r -> r.faction().equals(race)).findFirst().get(); Sheets.PartRow hq = Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && r.id().endsWith("hq")).findFirst().orElse(null); log("instant: buildings {} | train {} x{} | rules {}", b, u.id(), hq == null ? "?" : String.format("%.4f", Match.timeMul(c.faction, u.ebps(), hq.ebps())), Match.settings().rules); }
        if (t == 40) { log("spawn: {} | {} | {} | {}", gg.dowcraft.apoc.world.Spawner.spawn(p, "guardsmen", 3, true), gg.dowcraft.apoc.world.Spawner.spawn(p, "leman_russ", 1, false), gg.dowcraft.apoc.world.Spawner.spawn(p, "space_marines.space_marine_barracks", 1, true), gg.dowcraft.apoc.world.Spawner.spawn(p, "xyzzy", 1, true));
            gg.dowcraft.entity.StructureEntity b = DowWorld.spawnStructure(w, c.faction, c.army, Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && !r.id().endsWith("hq")).findFirst().get().id(), DowWorld.surface(w, g.getX() + 20, g.getZ() - 20), 0, 0.05f, p.getUuid(), -1); log("instant: unfinished building at {}", b == null ? -1 : b.progress()); half = b; }
        if (t == 70 && half != null) log("instant: that building now {} | research x{}", half.progress(), Match.settings().eff(WorldOption.SLOW_RESEARCH));
        if (t == 50) for (String n : new String[] {"nuclear_facility", "basilisk_magnus", "orbital_relay", "titan_facility"}) for (Sheets.PartRow r : Sheets.PARTS) if (r.id().contains(n)) {
            StringBuilder b = new StringBuilder(); for (var x : gg.dowcraft.apoc.world.Launch.list(r)) b.append(x.name()).append(x.aimed() ? "(aimed r" + (int) x.range() + " rad" + (int) x.radius() + ")" : x.ground() ? "(ground)" : "").append(", ");
            StringBuilder q = new StringBuilder(); for (var i : gg.dowcraft.apoc.tech.Tech.every(r.faction())) if (i.at().contains(r.id())) q.append(i.addon() ? "+" : "").append(i.name()).append(", ");
            log("launch {} kind {} armoury {} | abilities: {} | research: {}", r.id(), r.kind(), gg.dowcraft.apoc.world.Launch.armoury(r), b, q);
            for (var x : gg.dowcraft.apoc.world.Launch.list(r)) log("launch needs {}: {} | needs list {} | cost {} recharge {}", x.name(), gg.dowcraft.apoc.kit.Cast.waits(x, java.util.Set.of()), x.needs(), java.util.Arrays.toString(x.cost()), x.recharge());
            if (n.equals("nuclear_facility") && nuke == null) { nuke = DowWorld.spawnStructure(w, c.faction, c.army, r.id(), DowWorld.surface(w, g.getX() - 30, g.getZ() - 30), 0, 1, p.getUuid(), -1); p.changeGameMode(net.minecraft.world.GameMode.CREATIVE); }
        }
        if (t == 90 && nuke != null) { p.teleport(w, g.getX() + 0.5, g.getY() + 12, g.getZ() + 0.5, 0, 35); log("launch press: {}", gg.dowcraft.apoc.world.Launch.press(p, nuke.getId(), 0)); foe2 = Fix.put(w, side("orks"), "orks.ork_slugga_boy", DowWorld.surface(w, g.getX(), g.getZ() + 16).up(), null); if (foe2 != null) foe2.setAiDisabled(true); BlockPos tg = DowWorld.surface(w, g.getX(), g.getZ() + 16); hut = DowWorld.spawnStructure(w, side("orks"), 0, Sheets.PARTS.stream().filter(r -> r.faction().equals("orks") && r.kind().equals("trainer")).findFirst().get().id(), tg.add(14, 0, 0), 0, 1, null, -1); far2 = Fix.put(w, side("orks"), "orks.ork_slugga_boy", tg.add(-30, 1, 0), null); if (far2 != null) far2.setAiDisabled(true); log("launch before: hut hp {} of {} | boy at 30 blocks hp {}", hut == null ? -1 : hut.getHealth(), hut == null ? -1 : hut.getMaxHealth(), far2 == null ? -1 : far2.getHealth()); }
        if (t == 95 && nuke != null) p.setSneaking(true);
        if (t == 100) p.setSneaking(false);
        if (t == 400) { BlockPos tg = DowWorld.surface(w, g.getX(), g.getZ() + 16); int air = 0; for (BlockPos q : BlockPos.iterate(tg.add(-36, -20, -36), tg.add(36, -1, 36))) if (w.getBlockState(q).isAir()) air++; log("launch after: hut alive {} hp {} | boy at 30 alive {} hp {} | air blocks under the old ground {} | surface at target now y {} (was {})", hut != null && hut.isAlive(), hut == null ? -1 : hut.getHealth(), far2 != null && far2.isAlive(), far2 == null ? -1 : far2.getHealth(), air, DowWorld.surface(w, tg.getX(), tg.getZ()).getY(), g.getY()); }
        if (t == 105 || t == 200 || t == 400) log("launch target alive {} health {} casts {}", foe2 != null && foe2.isAlive(), foe2 == null ? 0 : foe2.getHealth(), gg.dowcraft.apoc.kit.Cast.casts);
        if (t == 55 && race.equals("guard")) { BlockPos m = DowWorld.surface(w, g.getX() + 40, g.getZ() - 40); gg.dowcraft.entity.StructureEntity b = DowWorld.spawnStructure(w, c.faction, c.army, "guard.guard_basilisk_magnus", m, 0, 1, p.getUuid(), -1); foe3 = Fix.put(w, side("orks"), "orks.ork_slugga_boy", DowWorld.surface(w, m.getX() + 45, m.getZ()).up(), null); if (foe3 != null) foe3.setAiDisabled(true); StringBuilder q = new StringBuilder(); if (b != null) for (var x : gg.dowcraft.apoc.world.Scale.all(b.row().ebps())) q.append(x.name()).append(" dps ").append(x.perSecond()).append(" range ").append(x.range()).append(" blast ").append(x.blast()).append("; "); log("magnus {} guns: {} | foe hp {}", b != null, q, foe3 == null ? -1 : foe3.getHealth()); }
        if ((t == 200 || t == 400) && foe3 != null) log("magnus foe alive {} hp {}", foe3.isAlive(), foe3.getHealth());
        if (t == 52) for (Sheets.PartRow r : Sheets.PARTS) { var l = gg.dowcraft.apoc.world.Launch.list(r); if (l.isEmpty()) continue; StringBuilder b = new StringBuilder(); for (var x : l) b.append(x.name()).append(x.aimed() ? "*" : "").append(" [").append((int) x.recharge()).append("s], "); log("super {} ({}): {}", r.id(), r.kind(), b); }
        if (t == 53) { java.util.Set<String> seen = new java.util.TreeSet<>();
            for (Sheets.PartRow r : Sheets.PARTS) for (var x : gg.dowcraft.apoc.files.Ability.active(r.ebps())) if (gg.dowcraft.apoc.world.Launch.ender(x)) seen.add(x.name() + " | at " + r.id() + " | " + (int) x.cost()[0] + "/" + (int) x.cost()[1] + " | " + (int) x.recharge() + "s | " + String.join(" ", x.help()));
            for (Sheets.RoleRow r : Sheets.ROLES) for (var x : gg.dowcraft.apoc.files.Ability.active(r.ebps())) if (gg.dowcraft.apoc.world.Launch.ender(x)) seen.add(x.name() + " | unit " + r.id() + " | " + (int) x.cost()[0] + "/" + (int) x.cost()[1] + " | " + (int) x.recharge() + "s | " + String.join(" ", x.help()));
            for (Sheets.VehicleRow r : Sheets.VEHICLES) for (var x : gg.dowcraft.apoc.files.Ability.active(r.ebps())) if (gg.dowcraft.apoc.world.Launch.ender(x)) seen.add(x.name() + " | vehicle " + r.id() + " | " + (int) x.cost()[0] + "/" + (int) x.cost()[1] + " | " + (int) x.recharge() + "s | " + String.join(" ", x.help()));
            for (String x : seen) log("ender {}", x); }
        if (t == 54) { java.util.Map<String, String> seen = new java.util.TreeMap<>(); java.util.List<Object[]> all = new java.util.ArrayList<>();
            for (Sheets.PartRow r : Sheets.PARTS) all.add(new Object[] {r.id(), r.ebps()}); for (Sheets.RoleRow r : Sheets.ROLES) all.add(new Object[] {r.id(), r.ebps()}); for (Sheets.VehicleRow r : Sheets.VEHICLES) all.add(new Object[] {r.id(), r.ebps()});
            for (Object[] o : all) for (var x : gg.dowcraft.apoc.files.Ability.active((String) o[1])) { String t2 = (x.name() + " " + String.join(" ", x.help())).toLowerCase(); if (t2.matches("(?s).*(game over|game ender|game-ender|win button|apocalypse superweapon|ends the game|end the game|instant win|wins the game|everything on (the|this) (map|planet)|whole (map|world)|entire (map|world)|planet destroyer).*")) seen.merge(x.name() + " [" + (int) x.cost()[0] + "/" + (int) x.cost()[1] + ", " + (int) x.recharge() + "s]", (String) o[0], (p1, p2) -> p1.contains(p2) || p1.length() > 120 ? p1 : p1 + ", " + p2); }
            for (var e : seen.entrySet()) log("wide {} @ {}", e.getKey(), e.getValue()); }
        if (t == 56) { java.util.Set<String> seen = new java.util.HashSet<>(); for (Sheets.PartRow r : Sheets.PARTS) for (var x : gg.dowcraft.apoc.files.Ability.active(r.ebps())) if (x.name().matches(".*(Cataclysmic|Rein of Fire).*") && seen.add(x.name())) for (String h : x.help()) log("text {}: {}", x.name().replace("Superweapon: ", ""), h); }
        if (t == 5) log("bank before the village: {} / {}", c.bankReq, c.bankPow);
        if (t == 228 && Wards.useless(c.faction)) { for (VillagerEntity v : w.getEntitiesByClass(VillagerEntity.class, new Box(c.hq).expand(200), v -> Wards.of(v) == c.faction)) { float h = v.getHealth(); v.damage(w.getDamageSources().playerAttack(p), 6); log("own village: bank {} / {}, hit my villager {} -> {}, job {}", c.bankReq, c.bankPow, h, v.getHealth(), v.getVillagerData().getProfession()); break; } }
        if (t == 230) log("village: left {} bodies {}", Wards.left(s, c.faction), w.getEntitiesByClass(VillagerEntity.class, new Box(c.hq).expand(200), v -> Wards.of(v) == c.faction).size());
        if (t == 235) { int n = 0; for (VillagerEntity v : w.getEntitiesByClass(VillagerEntity.class, new Box(c.hq).expand(200), v -> Wards.of(v) == c.faction)) { if (n++ < 3) v.damage(w.getDamageSources().magic(), 999); } }
        if (t == 245) log("village after 3 died: left {}", Wards.left(s, c.faction));
        // the computer's fields and wagons
        if (t == 140) {
            StringBuilder b = new StringBuilder();
            for (DowState.Base x : st.bases) { BlockPos f = Larder.field(x.pos); if (f != null) b.append(Sheets.FACTIONS.get(x.faction).id()).append('@').append(f.toShortString()).append(' '); }
            log("fields {}: {} (armies {}, bases {})", Larder.fieldsKnown(), b, Commander.all().size(), st.bases.size());
            BlockPos at = g.add(-10, 0, -10);
            for (int f : Commander.all()) { log("wagon of {}: {}", Sheets.FACTIONS.get(f).id(), Commander.wagonTest(w, f, at)); break; }
            log("field: {}", Larder.fieldTest(w, st, g.add(-24, 0, 10)));
        }
        // Tau and Eldar
        if (t == 170 && (race.equals("tau") || race.equals("eldar"))) {
            StringBuilder b = new StringBuilder();
            for (Deeds.Deed d : Deeds.list(p)) b.append(d.on() ? "+" : "-").append(d.id()).append(' ');
            log("powers {}", b);
            p.teleport(w, g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5, 0, -60);
        }
        if (t == 175 && race.equals("tau")) {
            log("platform: {} | block 12 ahead {}", Deeds.act(p, "feat_platform"), w.getBlockState(BlockPos.ofFloored(p.getEyePos().add(p.getRotationVec(0).multiply(12)))).getBlock().getName().getString());
            log("shield: {}", Deeds.act(p, "feat_shield"));
            log("lift: {}", Deeds.act(p, "feat_lift"));
            p.teleport(w, g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5, 0, 40);
        }
        if (t == 180 && race.equals("tau")) log("wall: {}", Deeds.act(p, "feat_wall"));
        if (t == 175 && race.equals("eldar")) {
            BlockPos a = DowWorld.surface(w, c.hq.getX() + 8, c.hq.getZ() + 8);
            w.setBlockState(a.up(), Blocks.GOLD_BLOCK.getDefaultState());
            p.teleport(w, a.getX() + 0.5, a.getY() + 3, a.getZ() + 0.5, 0, 90);
        }
        if (t == 178 && race.equals("eldar")) { log("webway 1: {}", Deeds.act(p, "feat_webway")); BlockPos a = DowWorld.surface(w, c.hq.getX() + 18, c.hq.getZ() + 8); p.teleport(w, a.getX() + 0.5, a.getY() + 2, a.getZ() + 0.5, 0, 90); }
        if (t == 182 && race.equals("eldar")) {
            log("webway 2: {}", Deeds.act(p, "feat_webway"));
            int gold = 0;
            for (BlockPos q : BlockPos.iterate(p.getBlockPos().add(-6, -4, -6), p.getBlockPos().add(6, 8, 6))) if (w.getBlockState(q).isOf(Blocks.GOLD_BLOCK)) gold++;
            log("gold near me {} | at the old place {}", gold, w.getBlockState(DowWorld.surface(w, c.hq.getX() + 8, c.hq.getZ() + 8)).getBlock().getName().getString());
        }
        // T40: an ally comes when my base is attacked. First let the armies grow up: 25 seconds of theirs in every tick.
        if (t > 195 && t < 400) for (int i = 0; i < 25; i++) Commander.tick(w, st, Match.settings());
        if (t == 400) {
            int ally = Commander.all().stream().filter(f -> f != c.faction).findFirst().orElse(-1);
            log("T40 ally {}: {}", ally < 0 ? "none" : Sheets.FACTIONS.get(ally).id(), ally < 0 ? "" : Commander.allyTest(p, ally));
        }
        if (t == 405) {
            int ally = Commander.all().stream().filter(f -> f != c.faction).findFirst().orElse(-1), bad = -1;
            bad = ally == side("guard") || c.faction == side("guard") ? side("orks") : side("guard");
            String r = Sheets.FACTIONS.get(bad).id(), piece = r.equals("orks") ? "slugga" : "guardsmen", id = Sheets.ROLES.stream().filter(x -> x.faction().equals(r) && x.id().contains(piece)).findFirst().map(Sheets.RoleRow::id).orElse(null);
            int n = 0;
            if (id != null) for (int i = 0; i < 6; i++) { WarriorEntity e = Fix.put(w, bad, id, c.hq.add(10 + i, 1, 12), null); if (e != null) { e.setAiDisabled(true); n++; } }
            log("T40 raiders {} x {} at my base (bases {})", r, n, c.bases.size());
        }
        if (t == 700 || t == 1250) log("T40 later: {}", Commander.allyLater(p));
        if (t == 1255) log("done hidden {} shown {}", Stealth.hiddenNow, Stealth.shownNow);
    }
}
