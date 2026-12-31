package gg.dowcraft.apoc.test;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.net.Costs;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Morale;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.Map;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** The price list, army limit sliders, blocks for tiers and research, and food that has to be with the troops. */
final class Book {
    private static StructureEntity hq;
    private static WarriorEntity man;
    private static BlockPos box;
    private static void log(String s, Object... a) { Play.log("BOOK " + s, a); }

    /** The Block Cost Editor's file: is it read while the game runs, and does everybody use it? */
    private static void prices(MinecraftServer s, ServerPlayerEntity p, DowState.Choice c, String race, int t) {
        var f = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("dowcraft-apocalypse-costs.json");
        try {
            if (t == 5) { java.nio.file.Files.deleteIfExists(f); c.bankReq = c.bankPow = 9000; Match.settings().set(WorldOption.BLOCK_COST, 1); }
            if (t == 60 || t == 160 || t == 260 || t == 390) {
                if (t == 260) { Match.settings().set(WorldOption.BLOCK_SCALE, 3); Match.settings().set(WorldOption.BLOCK_COST, 2); }
                Costs.serve(c.faction);
                Tech.Item r = Tech.everything().stream().filter(i -> i.race().equals(race) && !i.at().get(0).startsWith("unit:") && i.req() + i.power() < 500).findFirst().get();
                log("P{} tier {} | next {}", t, all(DowData.tierRow(race, 2).cost()), all(DowData.tierRow(race, 3).cost()));
                for (String k : new String[] {"space_marine_barracks", "dc_wall", "space_marine_generator"}) for (Sheets.PartRow q : Sheets.PARTS) if (q.id().equals(race + "." + k)) log("P{} {} {}", t, k, all(q.cost()));
                for (Sheets.RoleRow q : Sheets.ROLES) if (q.id().equals(race + ".force_commander") || q.id().equals(race + ".space_marine_tactical_bolter")) log("P{} {} {}", t, q.id(), all(q.cost()));
                log("P{} research {} {} {}|{}", t, r.id(), Costs.research(r), Tech.get(r.id()).req(), Tech.get(r.id()).power());
                for (Sheets.PartRow q : Sheets.PARTS) if (q.kind().equals("listening_post")) log("P{} post {} {}", t, q.id(), all(q.cost()));
                Costs.done();
                if (t == 60) java.nio.file.Files.writeString(f, "{\"costs\":{\"" + race + ".tier1\":{\"minecraft:dirt\":3},\"" + race + ".tier2\":{},\"" + race + ".space_marine_barracks\":{\"minecraft:quartz_block\":7,\"nomod:thing\":4},\"" + race + ".dc_wall\":{\"minecraft:oak_log\":2},\"" + race + ".space_marine_tactical_bolter\":{\"minecraft:bread\":5},\"" + race + ".force_commander\":{\"minecraft:apple\":5},\"" + r.id() + "\":{\"minecraft:emerald\":9}},\"money\":{\"" + race + ".space_marine_barracks\":[111,22],\"" + race + ".tier1\":[5,6],\"" + r.id() + "\":[7,8]},\"follow\":[\"" + race + ".force_commander\"]}");
            }
            if (t == 300) java.nio.file.Files.deleteIfExists(f);
            if (t == 400) s.stop(false);
        } catch (java.io.IOException e) { log("P {}", e.toString()); }
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
        var set = Match.settings();
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (Boolean.getBoolean("apoc.prices")) { prices(s, p, c, race, t); return; }
        if (t == 5) {
            for (Sheets.PointRow r : Sheets.POINTS) log("point {}", r);
            Audit.server();
            java.util.TreeMap<String, java.util.TreeSet<String>> odd = new java.util.TreeMap<>();
            for (Sheets.RoleRow r : Sheets.ROLES) for (var x : gg.dowcraft.apoc.files.Ability.of(r.ebps())) for (String n : x.needs()) if (!n.startsWith("@") && !n.startsWith("!") && !n.startsWith("addons/") && Tech.get(n) == null) odd.computeIfAbsent(n + (Tech.named(gg.dowcraft.apoc.files.Blueprints.base(n)) != null ? " KNOWN" : "") + (gg.dowcraft.apoc.files.UaFiles.has("attrib/" + n + ".rgd") || gg.dowcraft.apoc.files.UaFiles.exists("attrib/" + n + ".rgd") ? " file" : ""), k -> new java.util.TreeSet<>()).add((x.passive() ? "~" : "") + x.name() + "/" + r.id().substring(r.id().indexOf('.') + 1));
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.tier().equals("commander")) { var act = gg.dowcraft.apoc.files.Ability.active(r.ebps()); log("LORD {} NOW {} LATER {} GONE {}", r.id(), act.stream().filter(x -> gg.dowcraft.apoc.kit.Cast.fresh(x) == null).map(x -> x.name()).toList(), gg.dowcraft.apoc.kit.Cast.later(act, gg.dowcraft.apoc.kit.Cast::fresh), act.stream().filter(x -> "".equals(gg.dowcraft.apoc.kit.Cast.fresh(x))).map(x -> x.name()).toList()); }
            for (int k = 0; k < 9 && race.equals("space_marines"); k++) { if (k > 0) gg.dowcraft.apoc.tech.Gear.test1(p); var me = DowWorld.playerRole(p); log("ME {} level {}: {} | {}", me.row().id(), k, gg.dowcraft.apoc.kit.Cast.buttons(p, me).stream().map(x -> x.name()).toList(), gg.dowcraft.apoc.kit.Cast.later(p, me)); }
            if (false) odd.forEach((k, v) -> log("ODD {} : {} {}", k, v.size(), v.stream().limit(5).toList()));
            for (Sheets.RoleRow r : Sheets.ROLES) if (false) log("GEAR {} {}", r.id(), Tech.gear(gg.dowcraft.apoc.files.Blueprints.base(r.ebps())).stream().map(g -> gg.dowcraft.apoc.files.Blueprints.base(g.id())).filter(g -> g.contains("level")).toList());
            Costs.serve(-1);
            set.set(WorldOption.BLOCK_COST, 2);
            for (int f = 0; f < 12; f++) {
                String id = Sheets.FACTIONS.get(f).id();
                Costs.serve(f);
                for (int k = 2; k <= 6; k++) { var r = DowData.tierRow(id, k); if (r != null) log("PRICE|{}|tier|{}|{}", id, r.name(), all(r.cost())); }
                for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(id)) log("PRICE|{}|building|{}|{}", id, gg.dowcraft.apoc.files.UaUnits.nameOf(r.ebps()).isBlank() ? "#" + r.id() + " " + DowData.faction(id).part(r.id()).name() : gg.dowcraft.apoc.files.UaUnits.nameOf(r.ebps()), all(r.cost()));
                for (Tech.Item i : Tech.of(id)) if (!Costs.research(i).isEmpty()) log("PRICE|{}|research|{}|{} req, {} power, {}", id, i.name(), i.req(), i.power(), Costs.words(Costs.research(i)));
            }
            Costs.done();
            set.set(WorldOption.BLOCK_COST, 1);
            int a = Match.squadCap(c.faction, false), foe = DowWorld.state(s).bases.get(0).faction, b = Match.squadCap(foe, false);
            set.set(WorldOption.MY_CAP, 2); set.set(WorldOption.FOE_CAP, 0.5);
            log("cap mine {} -> {}, theirs {} -> {}", a, Match.squadCap(c.faction, false), b, Match.squadCap(foe, false));
            log("shows {} | {}", WorldOption.MY_CAP.show(5), WorldOption.MY_CAP.show(2));
            set.set(WorldOption.SLOW_RESEARCH, 0.05);
            hq = (StructureEntity) Census.all().stream().filter(r -> r.kind == Census.Kind.BUILDING && p.getUuid().equals(r.owner)).findFirst().orElseThrow().live;
            p.teleport(w, hq.getX() + 12, hq.getY() + 1, hq.getZ(), 0, 0);
            c.bankReq = c.bankPow = 9000;
            for (String n : DowData.tierRow(race, 2).needs()) if (n.contains(".")) DowWorld.spawnStructure(w, c.faction, c.army, n.replaceFirst("any:", "").split("\\|")[0], DowWorld.surface(w, hq.getBlockX() - 30, hq.getBlockZ()), 0, 1, p.getUuid(), -1);
            log("tier needs {}", DowData.tierRow(race, 2).needs());
        }
        if (t == 20) { DowWorld.hqAction(p, hq.getId(), 6, 0); log("tier {} without blocks: jobs {} bank {}", c.tier, gg.dowcraft.apoc.world.Research.write().size(), c.bankReq); p.getInventory().insertStack(new ItemStack(Items.COBBLESTONE, 64)); p.getInventory().insertStack(new ItemStack(Items.IRON_BLOCK, 20)); DowWorld.hqAction(p, hq.getId(), 6, 0); log("with blocks: jobs {}", gg.dowcraft.apoc.world.Research.write().size()); }
        if (t == 420) log("tier now {} bank {} stone left {} iron left {}", c.tier, c.bankReq, p.getInventory().count(Items.COBBLESTONE), p.getInventory().count(Items.IRON_BLOCK));
        if (t == 430) {
            set.set(WorldOption.FOOD, 3); Morale.on = true;
            BlockPos far = DowWorld.surface(w, hq.getBlockX() + 50, hq.getBlockZ() + 10), home = DowWorld.surface(w, hq.getBlockX() + 12, hq.getBlockZ() + 4);
            w.setBlockState(home, net.minecraft.block.Blocks.CHEST.getDefaultState());
            ((net.minecraft.block.entity.ChestBlockEntity) w.getBlockEntity(home)).setStack(0, new ItemStack(Items.BREAD, 64));
            box = far.add(3, 0, 0);
            Sheets.RoleRow line = Sheets.ROLES.stream().filter(r -> r.faction().equals(race) && r.tier().equals("line")).findFirst().orElseThrow();
            DowWorld.spawnSquad(p, c, c.faction, line, far);
            man = w.getEntitiesByClass(WarriorEntity.class, new net.minecraft.util.math.Box(far).expand(14), m -> p.getUuid().equals(m.owner())).get(0);
            s.getTickManager().startSprint(20000);
        }
        if (t > 440 && t % 1000 == 0) log("t{} at {} pace {} heart {} base bread {} own chest {}", t, man.getBlockPos().getManhattanDistance(box), gg.dowcraft.apoc.world.Provisions.pace(man.getUuid()), Morale.left(man), bread(w, DowWorld.surface(w, hq.getBlockX() + 12, hq.getBlockZ() + 4).down()), bread(w, box));
        if (t > 440 && t % 50 == 0) for (WarriorEntity m : w.getEntitiesByClass(WarriorEntity.class, man.getBoundingBox().expand(60), m -> p.getUuid().equals(m.owner()))) m.requestTeleport(box.getX() - 3.5, box.getY(), box.getZ() + 0.5);
        if (t == 9000) { w.setBlockState(box, net.minecraft.block.Blocks.CHEST.getDefaultState()); ((net.minecraft.block.entity.ChestBlockEntity) w.getBlockEntity(box)).setStack(0, new ItemStack(Items.BREAD, 64)); }
        if (t == (Boolean.getBoolean("apoc.brief") ? 425 : 12000)) s.stop(false);
    }
    private static int bread(ServerWorld w, BlockPos at) { for (int i = 0; i < 3; i++) if (w.getBlockEntity(at.up(i)) instanceof net.minecraft.block.entity.ChestBlockEntity e) return e.getStack(0).getCount(); return -1; }
    private static String all(Map<String, Integer> m) { return m.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(e -> e.getValue() + " " + e.getKey().replaceAll(".*:", "").replace('_', ' ')).collect(java.util.stream.Collectors.joining(", ")); }
}
