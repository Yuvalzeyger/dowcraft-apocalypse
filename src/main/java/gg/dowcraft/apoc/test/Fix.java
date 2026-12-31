package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.Starters;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.kit.Traits;
import gg.dowcraft.apoc.net.Costs;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.*;
import gg.dowcraft.entity.BeastEntity;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.entity.EntityType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.RecipeType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** The small things of 0.22, one after the other. */
final class Fix {
    private static StructureEntity hq, gen;
    private static WarriorEntity man, foe;
    private static DowState.Point point;
    private static StructureEntity gun;
    private static WarriorEntity foe2;
    private static float at0;
    private static int bank, pow;
    private static final List<WarriorEntity> squad = new ArrayList<>();

    private static void log(String s, Object... a) { Play.log("FIX " + s, a); }
    private static Sheets.RoleRow role(String id) { return Sheets.ROLES.stream().filter(r -> r.id().equals(id)).findFirst().orElse(null); }
    static WarriorEntity put(ServerWorld w, int f, String id, BlockPos at, java.util.UUID owner) {
        WarriorEntity e = DowCraft.WARRIOR.create(w);
        e.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        e.setup(f, 0, DowData.localSlot(role(id)), owner);
        if (owner == null) e.setHome(at);
        w.spawnEntity(e);
        return e;
    }
    private static StructureEntity build(ServerWorld w, DowState.Choice c, ServerPlayerEntity p, String id, BlockPos at) { return DowWorld.spawnStructure(w, c.faction, c.army, id, DowWorld.surface(w, at.getX(), at.getZ()), 0, 1, p.getUuid(), -1); }
    private static StructureEntity mine(ServerPlayerEntity p, String kind) { return (StructureEntity) Census.all().stream().filter(r -> r.kind == Census.Kind.BUILDING && p.getUuid().equals(r.owner) && r.live instanceof StructureEntity s && s.part().equals(kind)).findFirst().map(r -> r.live).orElse(null); }
    private static void train(ServerPlayerEntity p, StructureEntity s, String id) {
        int i = s.row().trains().indexOf(id);
        String no = i < 0 ? "not in its list" : Match.refuse(p, s.row(), 2, i);
        log("train {} at {}: {}", id, s.row().id(), no);
        if (i >= 0) DowWorld.hqAction(p, s.getId(), 2, i);
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq;
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 2) {
            c.bankReq = 300;
            for (int f : gg.dowcraft.apoc.ai.Commander.all()) log("truce with 300: {} reach {}", Sheets.FACTIONS.get(f).id(), gg.dowcraft.apoc.ai.Talks.reach(st, c.faction));
            c.bankReq = 90000; c.bankPow = 90000; c.tier = 6;
            p.teleport(w, h.getX() + 14, h.getY() + 1, h.getZ() + 14, 0, 0);
            hq = mine(p, "hq");
            if (race.equals("space_marines")) gen = build(w, c, p, "space_marines.space_marine_barracks", h.add(40, 0, -10));
            for (String id : new String[] {"space_marines.force_commander", "space_marines.force_commander_terminator", "space_marines.chaplain", "space_marines.assault_marine", "necrons.necron_basic_warrior", "chaos.chaos_lord_khorne", "tau.tau_kroot_carnivore"}) { var r = role(id); if (r != null) log("unit {} limits {} replaced {} teleports {} jump {} words {}", id, UaUnits.limits(r.ebps()), UaUnits.replacedBy(r.ebps()), UaUnits.teleports(r.ebps()), UaUnits.jumpNeeds(r.ebps()), Traits.words(r)); }
            for (Sheets.RoleRow r : Sheets.ROLES) if (UaUnits.teleports(r.ebps())) log("teleports {}", r.id());
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.id().contains("grey_knight")) log("knights {} allowed {} start banned {}", r.id(), Match.allowedUnit(0, r.ebps()), Starters.banned(r));
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals("necrons") && (r.cost() + "").contains("requisition")) log("BAD necron price {} {}", r.id(), r.cost());
            for (Tech.Item i : Tech.everything()) if (i.race().equals("necrons") && i.req() > 0) log("BAD necron research {} {}", i.id(), i.req());
            log("cooked {} {} {}", has(s, RecipeType.SMELTING), has(s, RecipeType.SMOKING), has(s, RecipeType.CAMPFIRE_COOKING));
        }
        if (t == 5) {
            float full = hq.getMaxHealth();
            var creeper = EntityType.CREEPER.create(w);
            creeper.refreshPositionAndAngles(hq.getX() + hq.frameRadius() + 2, hq.getY(), hq.getZ(), 0, 0);
            w.spawnEntity(creeper);
            hq.setHealth(full);
            Creepers.blast(creeper);
            log("creeper: headquarters {} of {}", hq.getHealth(), full);
            creeper.discard();
            hq.setHealth(full);
            for (var type : List.of(DowCraft.HOUND, DowCraft.KROOTOX)) { BeastEntity b = (BeastEntity) type.create(w); b.refreshPositionAndAngles(p.getX() + 5, p.getY() + 1, p.getZ(), 0, 0); w.spawnEntity(b); log("beast {} hp {} bite {}", b.kind(), b.getMaxHealth(), b.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ATTACK_DAMAGE)); b.discard(); }
        }
        if (t == 10 && race.equals("space_marines")) {
            StructureEntity chapel = gen;
            p.teleport(w, gen.getX() + 9, gen.getY() + 1, gen.getZ() + 9, 0, 0);
            for (String x : new String[] {"space_marine_hq", "space_marine_barracks", "space_marine_chapel_barracks", "space_marine_armoury"}) { var r = Blueprints.building(x, c.faction); if (r != null) log("{} trains {}", r.id(), r.trains()); }
            bank = c.bankReq; pow = c.bankPow;
            train(p, chapel, "space_marines.force_commander");
            log("jobs {} bank {} {}", Training.mine(p).size(), bank - c.bankReq, pow - c.bankPow);
            if (!Training.mine(p).isEmpty()) log("{}", Training.cancel(p, Training.mine(p).getCompound(0).getInt("id")));
            log("after cancel jobs {} bank {} {}", Training.mine(p).size(), bank - c.bankReq, pow - c.bankPow);
            man = put(w, c.faction, "space_marines.force_commander", h.add(18, 0, 6), p.getUuid());
        }
        if (t == 30 && race.equals("space_marines")) {
            train(p, gen, "space_marines.force_commander");
            train(p, gen, "space_marines.force_commander_terminator");
            Tech.Item i = Tech.named("UA_marine_wargear09");
            log("research {}", i == null ? null : i.name());
            if (i != null) Tech.know(p.getUuid(), i.id());
            train(p, gen, "space_marines.force_commander");
            train(p, gen, "space_marines.force_commander_terminator");
            man.damage(w.getDamageSources().genericKill(), 1e6f);
            log("grounded {} / with {}", gg.dowcraft.apoc.kit.Cast.grounded(role("space_marines.force_commander").ebps(), p, Set.of()), gg.dowcraft.apoc.kit.Cast.grounded(role("space_marines.force_commander").ebps(), p, Set.of(Tech.named("UA_marine_wargear08").id())));
        }
        if (t == 50 && race.equals("space_marines")) { log("he fell"); train(p, gen, "space_marines.force_commander_terminator"); for (int i = Training.mine(p).size() - 1; i >= 0; i--) Training.cancel(p, Training.mine(p).getCompound(i).getInt("id")); }
        if (t >= 60 && t <= 220 && t % 40 == 20) {
            String g = switch (race) { case "necrons" -> "necron_plasma_generator"; case "space_marines" -> "space_marine_generator"; case "orks" -> "ork_generator"; default -> ""; };
            var r = g.isEmpty() ? null : Blueprints.building(g, c.faction);
            if (r != null) {
                Costs.serve(c.faction);
                log("{} standing {} price {} time x{} refuse {}", g, Tech.standing(c.faction, g), DowData.price(r.cost(), 1), Match.timeMul(c.faction, r.ebps(), null), Limits.building(p.getUuid(), c.faction, r));
                var q = Blueprints.building(hq.row().ebps().replaceAll(".*/|\\.rgd", ""), c.faction);
                log("second HQ price {}", DowData.price(q.cost(), 1));
                Costs.done();
                for (int k = 0; k < (t == 180 ? 5 : 1); k++) build(w, c, p, r.id(), h.add(-30 - t / 4 - k * 9, 0, 20 + k * 3));
            }
        }
        if (t == 225 && race.equals("space_marines")) {
            StructureEntity g = build(w, c, p, "space_marines.space_marine_turret_bolter", h.add(60, 0, 30));
            gun = g; foe = put(w, 1, Sheets.ROLES.stream().filter(r -> r.faction().equals("chaos") && r.tier().equals("line")).findFirst().get().id(), g.getBlockPos().add(10, 0, 0), null); foe.setAiDisabled(true);
            log("turret armed {} card {}", Outposts.armed(g), Outposts.open(p, g));
            foe2 = foe; at0 = foe.getHealth();
        }
        if (t == 300 && gun != null) { Tech.Item i = Tech.named("space_marine_turret_addon"); log("foe {} -> {} alive {}; missile add-on is its own {} stops", at0, foe2.getHealth(), foe2.isAlive(), Outposts.is(i)); }
        if (t == 240) {
            point = st.points.stream().filter(q -> q.owner != c.faction && !WorldMaker.planned(q.pos)).min(java.util.Comparator.comparingDouble(q -> q.pos.getSquaredDistance(h))).orElse(null);
            String id = DowData.faction(c.faction).roles().stream().map(x -> x.row()).filter(x -> x.tier().equals("line")).findFirst().get().id();
            for (int g = 1; g <= 2; g++) for (int k = 0; k < 3; k++) { BlockPos at = DowWorld.surface(w, h.getX() + 16 + g * 4, h.getZ() - 16 + k * 2); WarriorEntity m = put(w, c.faction, id, at, p.getUuid()); m.setSquad(900 + g); squad.add(m); }
            log("point {} at {} away {}", point == null ? null : point.number, point == null ? null : point.pos, point == null ? 0 : (int) Math.sqrt(point.pos.getSquaredDistance(h)));
            foe = put(w, c.faction == 0 ? 1 : 0, c.faction == 0 ? Sheets.ROLES.stream().filter(r -> r.faction().equals("chaos") && r.tier().equals("line")).findFirst().get().id() : "space_marines.space_marine_tactical_bolter", DowWorld.surface(w, h.getX() + 40, h.getZ() + 40), null);
        }
        if (t == 260 && foe != null) { log("morale before {}", Morale.left(foe)); Morale.hit(foe, 20, false); log("morale after {} broken {}", Morale.left(foe), Morale.broken(foe)); foe.discard(); }
        if (t == 280 && point != null) { log("{}", Marks.toggle(p, point, "none")); w.setChunkForced(point.pos.getX() >> 4, point.pos.getZ() >> 4, true); }
        if (t > 280 && t % 300 == 0 && point != null) log("t{} marked {} owner {} men away {}", t, Marks.count(p.getUuid()), point.owner, squad.stream().map(m -> { var r = Census.get(m.getUuid()); return r == null ? "dead" : "" + (int) Math.hypot(r.x - point.pos.getX(), r.z - point.pos.getZ()); }).toList());
        if (t > 300 && t % 20 == 0) w.getChunkManager().updatePosition(p);
        if (t == 1810) {
            p.getInventory().clear();
            ItemStack arms = new ItemStack(DowCraft.CODEX);
            p.getInventory().insertStack(arms); p.getInventory().insertStack(new ItemStack(Items.DIAMOND, 5));
            p.setInvulnerable(false);
            p.kill();
            log("dead: carries {} dropped diamonds {}", p.getInventory().count(DowCraft.CODEX), w.getEntitiesByClass(net.minecraft.entity.ItemEntity.class, p.getBoundingBox().expand(6), e -> e.getStack().isOf(Items.DIAMOND)).size());
        }
        if (t == 1815) p.networkHandler.player = s.getPlayerManager().respawnPlayer(p, false, net.minecraft.entity.Entity.RemovalReason.KILLED);
        if (t == 1830) { ServerPlayerEntity q = s.getPlayerManager().getPlayer(p.getUuid()); log("back: codex {} diamonds {} rule {}", q.getInventory().count(DowCraft.CODEX), q.getInventory().count(Items.DIAMOND), s.getGameRules().getBoolean(net.minecraft.world.GameRules.KEEP_INVENTORY)); s.stop(false); }
    }

    private static boolean has(MinecraftServer s, RecipeType<?> k) { return s.getRecipeManager().values().stream().anyMatch(r -> r.value().getType() == k && r.value().getResult(s.getRegistryManager()).getItem() == Food.COOKED); }
}
