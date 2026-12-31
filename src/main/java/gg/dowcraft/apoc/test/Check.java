package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.kit.Cast;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Heavy;
import gg.dowcraft.apoc.world.Launch;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.dow.Rgd;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/** Compares what the mod loaded with UA's own files: every commander, every superweapon, every titan. -Dapoc.mode=audit. Lines with "!!" are mismatches. */
final class Check {
    private static gg.dowcraft.entity.WarriorEntity lampMan;
    private static net.minecraft.util.math.BlockPos lampOld;
    private static gg.dowcraft.entity.VehicleEntity dozerCar, auraCar;
    private static gg.dowcraft.entity.StructureEntity auraGen;
    private static final gg.dowcraft.entity.WorkerEntity[] auraMen = new gg.dowcraft.entity.WorkerEntity[2];
    private static void log(String s, Object... o) { Play.log("AUDIT " + s, o); }

    /** The ability files a unit names in UA, straight from its file. */
    private static List<String> raw(String ebps) {
        List<String> l = new ArrayList<>();
        byte[] b = UaFiles.read(ebps);
        if (b == null) return l;
        Rgd r = Rgd.parse(b);
        for (int i = 1; i <= 40; i++) { String s = r.str("ability_ext", "abilities", String.format("ability_%02d", i)); if (s != null && !s.isBlank()) l.add(s.replace('\\', '/').replaceAll(".*/", "").replace(".lua", "")); }
        return l;
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        if (System.getProperty("apoc.only", "").equals("aura")) {
            gg.dowcraft.world.DowState.Choice c0 = gg.dowcraft.world.DowWorld.state(s).choices.get(p.getUuid());
            if (c0 == null || c0.hq == null) return;
            net.minecraft.server.world.ServerWorld w0 = p.getServerWorld();
            if (t == 6) {
                int n = 0; StringBuilder sb = new StringBuilder();
                for (Sheets.VehicleRow r : Sheets.VEHICLES) if (gg.dowcraft.apoc.world.Boost.reach(r.ebps()) > 0) { n++; sb.append(r.id()).append(' '); }
                for (Sheets.PartRow r : Sheets.PARTS) if (gg.dowcraft.apoc.world.Boost.reach(r.ebps()) > 0) { n++; sb.append(r.id()).append(' '); }
                log("aura: {} vehicles and buildings raise production around them: {}", n, sb);
                for (Sheets.PartRow r : Sheets.PARTS) if (auraGen == null && r.faction().equals(Sheets.FACTIONS.get(c0.faction).id()) && r.id().contains("plasma_generator") && gg.dowcraft.apoc.world.Boost.reach(r.ebps()) > 0) auraGen = gg.dowcraft.world.DowWorld.spawnStructure(w0, c0.faction, c0.army, r.id(), gg.dowcraft.world.DowWorld.surface(w0, c0.hq.getX() + 30, c0.hq.getZ() - 30), 0, 1, p.getUuid(), -1);
                for (Sheets.VehicleRow r : Sheets.VEHICLES) if (auraCar == null && r.id().contains("convoy")) { auraCar = gg.dowcraft.DowCraft.VEHICLE.create(w0); auraCar.refreshPositionAndAngles(c0.hq.getX() - 40.5, c0.hq.getY() + 1, c0.hq.getZ() - 40.5, 0, 0); auraCar.setup(r.index(), 0, gg.dowcraft.entity.VehicleEntity.AUTO, p.getUuid()); auraCar.setAiDisabled(true); w0.spawnEntity(auraCar); }
                for (int i = 0; i < 2; i++) { gg.dowcraft.entity.WorkerEntity k = gg.dowcraft.DowCraft.WORKER.create(w0); net.minecraft.util.math.BlockPos at = i == 0 ? gg.dowcraft.world.DowWorld.surface(w0, c0.hq.getX() + 33, c0.hq.getZ() - 33) : new net.minecraft.util.math.BlockPos(c0.hq.getX() - 43, c0.hq.getY() + 1, c0.hq.getZ() - 43); k.refreshPositionAndAngles(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 0, 0); k.setup(c0.faction, c0.army, p.getUuid(), 0, c0.hq); k.setAiDisabled(true); w0.spawnEntity(k); auraMen[i] = k; }
            }
            if (t == 60 || t == 120) for (int i = 0; i < 2; i++) if (auraMen[i] != null) { var h = auraMen[i].getStatusEffect(net.minecraft.entity.effect.StatusEffects.HASTE); log("aura: worker by the {} (worker upgrade {}): haste level {}", i == 0 ? "generator " + (auraGen == null ? "MISSING" : "") : "convoy " + (auraCar == null ? "MISSING" : ""), gg.dowcraft.apoc.world.Workers.level(p.getUuid(), c0.faction), h == null ? 0 : h.getAmplifier() + 1); }
            if (t == 61) { gg.dowcraft.apoc.world.Match.settings().set(gg.dowcraft.apoc.rules.WorldOption.WORKER_STEPS, 0); log("aura: worker steps rule off = every upgrade counted as had"); }
            return;
        }
        if (System.getProperty("apoc.only", "").equals("lamps")) {
            gg.dowcraft.world.DowState.Choice c0 = gg.dowcraft.world.DowWorld.state(s).choices.get(p.getUuid());
            if (c0 == null || c0.hq == null) return;
            net.minecraft.server.world.ServerWorld w0 = p.getServerWorld();
            if (t == 6) {
                int[] n = new int[16]; int men = 0, cars = 0;
                for (Sheets.RoleRow r : Sheets.ROLES) { int l = gg.dowcraft.apoc.world.Lamps.level(r.ebps()); n[l]++; if (l > 0) men++; }
                for (Sheets.VehicleRow r : Sheets.VEHICLES) { int l = gg.dowcraft.apoc.world.Lamps.level(r.ebps()); n[l]++; if (l > 0) cars++; }
                log("lamps: soldiers with a light {} of {} | vehicles {} of {} | headlight/searchlight {} torch {} gun or wing light {} backpack {} launcher lamp {} glow {}", men, Sheets.ROLES.size(), cars, Sheets.VEHICLES.size(), n[14], n[12], n[11], n[9], n[8], n[6]);
                w0.setTimeOfDay(18000);
                for (Sheets.RoleRow r : Sheets.ROLES) if (lampMan == null && gg.dowcraft.apoc.world.Lamps.level(r.ebps()) >= 11) { int f = 0; for (int k = 0; k < Sheets.FACTIONS.size(); k++) if (Sheets.FACTIONS.get(k).id().equals(r.faction())) f = k; lampMan = gg.dowcraft.DowCraft.WARRIOR.create(w0); lampMan.refreshPositionAndAngles(p.getX() + 30.5, w0.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, (int) p.getX() + 30, (int) p.getZ() + 30), p.getZ() + 30.5, 0, 0); lampMan.setup(f, 0, gg.dowcraft.DowData.localSlot(r), p.getUuid()); lampMan.setAiDisabled(true); w0.spawnEntity(lampMan); log("lamps: {} (strength {}) stands in the dark", r.id(), gg.dowcraft.apoc.world.Lamps.level(r.ebps())); }
            }
            if (t == 60 && lampMan != null) { log("lamps: lights burning {} ({}) | block light at his feet {}", gg.dowcraft.apoc.world.Lamps.count(), gg.dowcraft.apoc.world.Lamps.why, w0.getLightLevel(net.minecraft.world.LightType.BLOCK, lampMan.getBlockPos())); lampMan.refreshPositionAndAngles(lampMan.getX() + 9, lampMan.getY(), lampMan.getZ(), 0, 0); lampOld = lampMan.getBlockPos().add(-9, 0, 0); }
            if (t == 100 && lampMan != null) { log("lamps: after he walked 9 blocks: lights burning {} | light at his feet {} | where he stood before {}", gg.dowcraft.apoc.world.Lamps.count(), w0.getLightLevel(net.minecraft.world.LightType.BLOCK, lampMan.getBlockPos()), w0.getLightLevel(net.minecraft.world.LightType.BLOCK, lampOld)); lampMan.discard(); }
            if (t == 140 && lampMan != null) log("lamps: after he is gone: lights burning {} | light where he stood {}", gg.dowcraft.apoc.world.Lamps.count(), w0.getLightLevel(net.minecraft.world.LightType.BLOCK, lampMan.getBlockPos()));
            return;
        }
        if (System.getProperty("apoc.only", "").equals("have")) {
            if (t == 6) {
                for (Tech.Item i : Tech.everything()) { String n = i.name().toLowerCase(); if (n.contains("schematic") || n.contains("convoy") || n.contains("dedicated mind") || n.contains("ammo stash") || n.contains("shield boost")) log("have: {} | {} | at {} | {} Req {} Power | needs {} | not with {}", i.name(), i.id().replaceAll(".*/", ""), i.at(), i.req(), i.power(), i.needs(), i.not()); }
                for (Sheets.VehicleRow r : Sheets.VEHICLES) if (r.id().startsWith("inquisition.") && (r.id().contains("rhino") || r.id().contains("chimera") || r.id().contains("land_raider"))) log("have: vehicle {} needs {}", r.id(), gg.dowcraft.apoc.files.UaUnits.limits(r.ebps()));
                for (gg.dowcraft.apoc.files.Ability a : gg.dowcraft.apoc.files.Ability.of("attrib/ebps/races/space_marines/troops/sm_warhound_titan.rgd")) if (!a.passive()) log("have: Warhound ability {} | cost {} Req {} Power | recharge {}", a.name(), (int) a.cost()[0], (int) a.cost()[1], a.recharge());
                for (Sheets.RoleRow r : Sheets.ROLES) if (r.ebps().contains("servitor_maintenance") || r.ebps().contains("inquisition_archivist")) log("have: role {} tier {} | builds {} | repair {} | leader {} | needs {}", r.id(), r.tier(), gg.dowcraft.apoc.files.UaUnits.builds(r.ebps()), gg.dowcraft.apoc.files.UaUnits.repairs(r.ebps()), gg.dowcraft.apoc.kit.Builders.leader(r.ebps()), gg.dowcraft.apoc.files.UaUnits.nameOf(r.ebps()));
                int n5 = 0, bad = 0; StringBuilder sb = new StringBuilder();
                for (Sheets.RoleRow r : Sheets.ROLES) { int tier = gg.dowcraft.apoc.files.UaUnits.tierOf(r.ebps()); if (tier < 5) continue; n5++; float hp = Scale.health(r.ebps()); int arms = Scale.all(r.ebps()).size(), abil = gg.dowcraft.apoc.files.Ability.of(r.ebps()).size(); boolean flag = hp <= 0 || arms == 0 && abil == 0; if (flag) { bad++; sb.append(r.id()).append(" (health ").append(hp).append(", weapons ").append(arms).append(", abilities ").append(abil).append(") "); } }
                for (Sheets.VehicleRow r : Sheets.VEHICLES) { int tier = gg.dowcraft.apoc.files.UaUnits.tierOf(r.ebps()); if (tier < 5) continue; n5++; float hp = Scale.health(r.ebps()); int arms = Scale.all(r.ebps()).size(), abil = gg.dowcraft.apoc.files.Ability.of(r.ebps()).size(); boolean flag = hp <= 0 || arms == 0 && abil == 0; if (flag) { bad++; sb.append(r.id()).append(" (health ").append(hp).append(", weapons ").append(arms).append(", abilities ").append(abil).append(") "); } }
                log("have: tier 5 and above: {} units and vehicles, {} with no health or with neither weapons nor abilities: {}", n5, bad, sb);
                int up5 = 0, upBad = 0; StringBuilder ub = new StringBuilder();
                for (Tech.Item i : Tech.everything()) { if (i.addon() || i.at().isEmpty() || i.at().get(0).startsWith("unit:")) continue; String n = i.id().toLowerCase(); if (!(n.contains("tier5") || n.contains("tier_5") || n.contains("apocalypse") || n.contains("titan"))) continue; up5++; if (i.req() <= 0 && i.power() <= 0 || i.name().isBlank()) { upBad++; ub.append(i.id().replaceAll(".*/", "")).append(' '); } }
                log("have: late research (tier 5, apocalypse, titan in the file name): {} items, {} with no price or no name: {}", up5, upBad, ub);
            }
            return;
        }
        if (System.getProperty("apoc.only", "").equals("v41")) {
            net.minecraft.server.world.ServerWorld w1 = p.getServerWorld();
            if (t == 6) {
                int n = 0; for (Tech.Item i : Tech.everything()) if (i.id().startsWith("addons") && !i.at().isEmpty() && i.at().get(0).startsWith("unit:")) { n++; if (i.at().get(0).contains("inquisitor_lord")) log("v41: path {} | {} Req {} Power | needs {} | not {} | effects {}", i.name(), i.req(), i.power(), i.needs(), i.not(), i.effects().size()); }
                log("v41: commander add-ons loaded: {}", n);
                int sh = 0; for (Sheets.VehicleRow r : Sheets.VEHICLES) if (gg.dowcraft.apoc.world.Shields.has(r.ebps()) > 0) sh++; for (Sheets.RoleRow r : Sheets.ROLES) if (gg.dowcraft.apoc.world.Shields.has(r.ebps()) > 0) sh++;
                log("v41: units and vehicles with void shields: {}", sh);
                for (Sheets.VehicleRow r : Sheets.VEHICLES) if (dozerCar == null && r.ebps().contains("sm_warhound_titan")) { dozerCar = gg.dowcraft.DowCraft.VEHICLE.create(w1); dozerCar.refreshPositionAndAngles(p.getX() + 20, p.getY() + 1, p.getZ(), 0, 0); dozerCar.setup(r.index(), 0, gg.dowcraft.entity.VehicleEntity.AUTO, p.getUuid()); dozerCar.setAiDisabled(true); w1.spawnEntity(dozerCar); log("v41: titan {} health {}", r.id(), dozerCar.getMaxHealth()); }
            }
            if (dozerCar != null && (t == 10 || t == 12 || t == 14 || t == 16)) { float before = dozerCar.getHealth(); dozerCar.timeUntilRegen = 0; dozerCar.damage(w1.getDamageSources().explosion(null, null), dozerCar.getMaxHealth() * 0.1f); log("v41: hit of {} -> hull lost {} | shield left {}", dozerCar.getMaxHealth() * 0.1f, before - dozerCar.getHealth(), gg.dowcraft.apoc.world.Shields.part(dozerCar)); }
            if (dozerCar != null && (t == 120 || t == 260 || t == 480)) log("v41: t {} shield left {}", t, gg.dowcraft.apoc.world.Shields.part(dozerCar));
            if (t == 20) { gg.dowcraft.apoc.world.Nerve.hit(p, 6, false); log("v41: player morale after a hit of 6: {} broken {} (rule on {})", gg.dowcraft.apoc.world.Nerve.left(p.getUuid()), gg.dowcraft.apoc.world.Nerve.broken(p.getUuid()), gg.dowcraft.apoc.world.Nerve.on()); }
            if (t == 120 || t == 400) log("v41: player morale later: {}", gg.dowcraft.apoc.world.Nerve.left(p.getUuid()));
            return;
        }
        if (System.getProperty("apoc.only", "").equals("dozer")) {
            gg.dowcraft.world.DowState.Choice c0 = gg.dowcraft.world.DowWorld.state(s).choices.get(p.getUuid());
            if (c0 == null || c0.hq == null) return;
            net.minecraft.server.world.ServerWorld w0 = p.getServerWorld();
            net.minecraft.util.math.BlockPos o = c0.hq.add(-30, 0, -30);
            int gy = w0.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, o.getX(), o.getZ());
            if (t == 6) {
                for (Sheets.VehicleRow r : Sheets.VEHICLES) if (dozerCar == null && Heavy.dozer(r)) { dozerCar = gg.dowcraft.DowCraft.VEHICLE.create(w0); dozerCar.refreshPositionAndAngles(o.getX() + 0.5, gy, o.getZ() + 0.5, -90, 0); dozerCar.setup(r.index(), 0, gg.dowcraft.entity.VehicleEntity.AUTO, p.getUuid()); dozerCar.setAiDisabled(true); dozerCar.addCommandTag(Heavy.DOZER); w0.spawnEntity(dozerCar); log("dozer: {} at {}", r.id(), gy); }
                for (int x = 4; x <= 6; x++) for (int y = 0; y < 3; y++) for (int z = -3; z <= 3; z++) w0.setBlockState(new net.minecraft.util.math.BlockPos(o.getX() + x, gy + y, o.getZ() + z), net.minecraft.block.Blocks.STONE.getDefaultState());
            }
            if (t > 8 && t < 70 && dozerCar != null) dozerCar.refreshPositionAndAngles(o.getX() + 0.5 + (t - 8) * 0.15, gy, o.getZ() + 0.5, -90, 0);
            if (t == 75) { int left = 0; for (int x = 4; x <= 6; x++) for (int y = 0; y < 3; y++) for (int z = -3; z <= 3; z++) if (!w0.getBlockState(new net.minecraft.util.math.BlockPos(o.getX() + x, gy + y, o.getZ() + z)).isAir()) left++; log("dozer: stone left {} of 63 (the wall is 7 wide, the tank {} wide)", left, dozerCar == null ? 0 : dozerCar.getWidth()); }
            return;
        }
        if (t == 5) {
            for (Sheets.VehicleRow r : Sheets.VEHICLES) log("SUP {}|{}|steps " + Scale.steps(r.ebps()) + "|room {}|guns {}|repair {}|builds {}|big {}|dps {}|tier {}|{}", r.id(), gg.dowcraft.apoc.files.UaUnits.nameOf(r.ebps()), gg.dowcraft.apoc.kit.Hold.room(r.ebps()), Scale.all(r.ebps()).size(), gg.dowcraft.apoc.files.UaUnits.repairs(r.ebps()), gg.dowcraft.apoc.files.UaUnits.builds(r.ebps()), Heavy.superheavy(r.ebps()), Math.round(Scale.all(r.ebps()).stream().mapToDouble(a -> a.perSecond()).sum()), gg.dowcraft.apoc.files.UaUnits.tierOf(r.ebps()), String.join(" / ", gg.dowcraft.apoc.files.UaUnits.help(r.ebps())));
            int n = 0, bad = 0;
            for (Sheets.RoleRow r : Sheets.ROLES) {
                if (!r.tier().equals("commander")) continue;
                n++;
                List<String> want = raw(r.ebps());
                List<Ability> got = Ability.of(r.ebps());
                List<String> lost = new ArrayList<>(want);
                for (Ability a : got) lost.removeIf(x -> a.id().toLowerCase().contains(x.toLowerCase().replace(".rgd", "")));
                int gear = Tech.gear(gg.dowcraft.apoc.files.Blueprints.base(r.ebps())).size();
                float hp = Scale.health(r.ebps());
                boolean flag = !lost.isEmpty() || hp <= 0;
                if (flag) bad++;
                log("{}commander {} | abilities UA {} loaded {} active {}{} | wargear items {} | health {}", flag ? "!! " : "", r.id(), want.size(), got.size(), Ability.active(r.ebps()).size(), lost.isEmpty() ? "" : " LOST " + lost, gear, hp);
            }
            log("commanders {} with mismatches {}", n, bad);
        }
        if (t == 10) {
            int n = 0, bad = 0;
            for (Sheets.PartRow r : Sheets.PARTS) for (Ability a : Ability.active(r.ebps())) {
                if (!Launch.superweapon(a)) continue;
                n++;
                boolean hidden = Launch.ender(a), flag = !hidden && ((a.aimed() || a.ground()) && (a.radius() <= 0 || a.least() + a.most() <= 0 && a.changes().isEmpty() && a.spawns().isEmpty() && a.child().isEmpty()));
                if (flag) bad++;
                log("{}super {} @ {} | {} | damage {}-{} radius {} delay {} recharge {} cost {}/{} | changes {} child {} spawns {} | needs {}", flag ? "!! " : "", a.name(), r.id(), hidden ? "HIDDEN" : a.aimed() ? "aimed" : a.ground() ? "ground" : "instant", (int) a.least(), (int) a.most(), a.radius(), a.delay(), (int) a.recharge(), (int) a.cost()[0], (int) a.cost()[1], a.changes().size(), a.child(), a.spawns(), Cast.waits(a, java.util.Set.of()));
            }
            log("superweapons {} with nothing to do {}", n, bad);
        }
        if (t == 15) {
            int n = 0, bad = 0;
            for (Sheets.VehicleRow r : Sheets.VEHICLES) {
                if (!Heavy.superheavy(r.ebps())) continue;
                n++;
                List<Scale.Arm> arms = Scale.all(r.ebps());
                int raw = 0;
                byte[] b = UaFiles.read(r.ebps());
                StringBuilder gone = new StringBuilder();
                int more = 0;
                if (b != null) { Rgd g = Rgd.parse(b); for (int h = 1; h <= 12; h++) { String w = g.str("combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", "weapon_01", "weapon"); if (w != null && !w.isBlank()) { raw++; Scale.Arm x = Scale.arm(w); if (x.perSecond() <= 0) gone.append(x.name()).append(UaFiles.read("attrib/weapon/" + x.name() + ".rgd") == null ? " (no file here)" : " (no damage in UA: a dummy)").append(", "); } for (int k = 2; k <= 6; k++) { String u = g.str("combat_ext", "hardpoints", String.format("hardpoint_%02d", h), "weapon_table", String.format("weapon_%02d", k), "weapon"); if (u != null && !u.isBlank()) more++; } } }
                StringBuilder q = new StringBuilder();
                for (Scale.Arm a : arms) q.append(a.name()).append(a.melee() ? " melee" : "").append(" dps ").append((int) a.perSecond()).append(" r ").append((int) a.range()).append(" blast ").append(a.blast()).append("; ");
                float hp = Scale.health(r.ebps());
                boolean flag = raw != arms.size() || arms.isEmpty() || hp <= 0;
                if (flag) bad++;
                log("{}titan {} | health {} | turn {} deg/s | guns UA {} loaded {} | upgrade weapons in UA (not used yet) {} | abilities UA {} loaded {} | {}{}", flag ? "!! " : "", r.id(), hp, Heavy.turnRate(r.ebps()), raw, arms.size(), more, raw(r.ebps()).size(), Ability.of(r.ebps()).size(), q, gone.isEmpty() ? "" : " | NOT LOADED: " + gone);
            }
            log("titans {} with mismatches {}", n, bad);
        }
        // ---- the wargear ladder, for real: every commander in the field, every Honour he can take
        net.minecraft.server.world.ServerWorld w = s.getOverworld();
        gg.dowcraft.world.DowState.Choice c = gg.dowcraft.world.DowWorld.state(s).choices.get(p.getUuid());
        if (t == 20) {
            p.changeGameMode(net.minecraft.world.GameMode.CREATIVE);
            int i = 0;
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.tier().equals("commander")) { var e = gg.dowcraft.DowCraft.WARRIOR.create(w); e.refreshPositionAndAngles(c.hq.getX() + 10 + i % 12 * 2, c.hq.getY() + 1, c.hq.getZ() + 10 + i / 12 * 2, 0, 0); int f = 0; for (int k = 0; k < Sheets.FACTIONS.size(); k++) if (Sheets.FACTIONS.get(k).id().equals(r.faction())) f = k; e.setup(f, 0, gg.dowcraft.DowData.localSlot(r), p.getUuid()); e.setAiDisabled(true); w.spawnEntity(e); i++; }
        }
        if (t == 40) gg.dowcraft.apoc.tech.Gear.test(p);
        if (t == 50) {
            java.util.Set<String> have = Tech.of(p.getUuid());
            int n = 0, bad = 0, none = 0;
            for (Sheets.RoleRow r : Sheets.ROLES) {
                if (!r.tier().equals("commander")) continue;
                List<Tech.Item> l = Tech.gear(gg.dowcraft.apoc.files.Blueprints.base(r.ebps()));
                n++;
                if (l.isEmpty()) { none++; log("gear {} | no levels or wargear in UA's file", r.id()); continue; }
                int got = 0, levels = 0, top = 0, rivals = 0;
                List<String> left = new ArrayList<>();
                for (Tech.Item x : l) { boolean lv = x.id().matches(".*commander_level\\d.*"); if (lv) levels++; if (have.contains(x.id())) { got++; if (lv) top++; } else if (Tech.blocked(x, have) != null) rivals++; else left.add(x.name()); }
                boolean flag = !left.isEmpty();
                if (flag) bad++;
                log("{}gear {} | pieces {} taken {} ruled out by a choice {} | levels {} reached {}{}", flag ? "!! " : "", r.id(), l.size(), got, rivals, levels, top, left.isEmpty() ? "" : " | NOT REACHED: " + left);
            }
            log("gear: commanders {} without any {} with pieces no Honour reaches {}", n, none, bad);
        }
        if (t == 55) {
            for (Sheets.VehicleRow r : Sheets.VEHICLES) if (r.id().equals("space_marines.sm_warhound_titan")) { var v = gg.dowcraft.DowCraft.VEHICLE.create(w); v.refreshPositionAndAngles(c.hq.getX() - 20, c.hq.getY() + 1, c.hq.getZ() + 20, 0, 0); v.setup(r.index(), 0, gg.dowcraft.entity.VehicleEntity.AUTO, p.getUuid()); w.spawnEntity(v); for (int i = 0; i < 5; i++) log("arm {}: {}", i, gg.dowcraft.apoc.kit.Titans.upgrade(p, v)); log("arm steps {} price1 {} price2 {}", Scale.steps(r.ebps()), java.util.Arrays.toString(Scale.upgradePrice(r.ebps(), 1)), java.util.Arrays.toString(Scale.upgradePrice(r.ebps(), 2))); }
            for (Sheets.PartRow r : Sheets.PARTS) if (r.id().equals("guard.guard_nuclear_facility")) { var b = gg.dowcraft.world.DowWorld.spawnStructure(w, c.faction, c.army, r.id(), gg.dowcraft.world.DowWorld.surface(w, c.hq.getX() + 30, c.hq.getZ() - 30), 0, 1, p.getUuid(), -1); log("map launch far: {} | forced chunks {}", Launch.pressAt(p, b.getId(), 0, c.hq.getX() + 600, c.hq.getZ() + 600), w.getForcedChunks().size()); }
        }
        // ---- every superweapon fired for real at fresh targets
        if (t == 60) { supers.clear(); for (Sheets.PartRow r : Sheets.PARTS) for (Ability a : Launch.list(r)) if (Launch.superweapon(a) && (a.aimed() || a.ground()) && supers.stream().noneMatch(x -> x.id().equals(a.id()))) supers.add(a); gg.dowcraft.apoc.world.Match.settings().set(gg.dowcraft.apoc.rules.WorldOption.BLAST_BLOCKS, 0); spot = gg.dowcraft.world.DowWorld.surface(w, c.hq.getX() - 70, c.hq.getZ() - 70); p.teleport(w, spot.getX() + 0.5, spot.getY() + 30, spot.getZ() + 0.5, 0, 90); p.getAbilities().flying = true; p.sendAbilitiesUpdate(); }
        if (t >= 70 && (t - 70) % 50 == 0 && (t - 70) / 50 < supers.size()) { int k = (t - 70) / 50; spot = gg.dowcraft.world.DowWorld.surface(w, c.hq.getX() - 70 - k * 170, c.hq.getZ() - 70); p.teleport(w, spot.getX() + 0.5, spot.getY() + 30, spot.getZ() + 0.5, 0, 90); }
        if (t >= 80 && (t - 80) % 50 == 0 && (t - 80) / 50 < supers.size()) {
            Ability a = supers.get((t - 80) / 50);
            spot = gg.dowcraft.world.DowWorld.surface(w, spot.getX(), spot.getZ());
            int orks = 0; for (int k = 0; k < Sheets.FACTIONS.size(); k++) if (Sheets.FACTIONS.get(k).id().equals("orks")) orks = k;
            for (var e : dummies) if (e != null) e.discard();
            dummies.clear();
            double r = Math.max(4, Math.min(30, a.radius()));
            dummies.add(Fix.put(w, orks, "orks.ork_slugga_boy", spot.add(1, 1, 0), null));
            dummies.add(Fix.put(w, orks, "orks.ork_slugga_boy", spot.add((int) (r * 0.8), 1, 0), null));
            dummies.add(Fix.put(w, orks, "orks.ork_slugga_boy", spot.add((int) (r * 1.6) + 4, 1, 0), null));
            for (var e : dummies) if (e != null) e.setAiDisabled(true);
            hut = gg.dowcraft.world.DowWorld.spawnStructure(w, orks, 0, Sheets.PARTS.stream().filter(x -> x.faction().equals("orks") && x.kind().equals("trainer")).findFirst().get().id(), spot.add(0, 0, (int) Math.min(12, r * 0.6) + 3), 0, 1, null, -1);
            hutHp = hut == null ? 0 : hut.getHealth();
            Launch.strike(w, spot.toCenterPos().add(0, 1, 0), a, c.faction, 2);
            Cast.start(p, a, null, spot.toCenterPos(), c.faction);
        }
        if (t >= 80 && (t - 80) % 50 == 38 && (t - 80) / 50 < supers.size()) {
            Ability a = supers.get((t - 80) / 50);
            boolean mid = dummies.get(0) == null || !dummies.get(0).isAlive(), edge = dummies.get(1) == null || !dummies.get(1).isAlive(), out = dummies.get(2) == null || !dummies.get(2).isAlive();
            boolean flag = !mid && a.least() + a.most() > 0 || out;
            log("{}fired {} | radius {} damage {}-{} | soldier in the middle {} | at 80% of the radius {} | outside it {} | building {} -> {}", flag ? "!! " : "", a.name(), a.radius(), (int) a.least(), (int) a.most(), mid ? "dead" : "alive " + dummies.get(0).getHealth(), edge ? "dead" : "alive " + dummies.get(1).getHealth(), out ? "DEAD" : "alive", hutHp, hut == null || !hut.isAlive() ? "destroyed" : String.valueOf(hut.getHealth()));
            if (hut != null) hut.discard();
        }
    }

    private static final List<Ability> supers = new ArrayList<>();
    private static final List<gg.dowcraft.entity.WarriorEntity> dummies = new ArrayList<>();
    private static gg.dowcraft.entity.StructureEntity hut;
    private static float hutHp;
    private static net.minecraft.util.math.BlockPos spot;
}
