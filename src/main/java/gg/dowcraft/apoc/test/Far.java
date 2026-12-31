package gg.dowcraft.apoc.test;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.kit.Arms;
import gg.dowcraft.apoc.kit.Works;
import gg.dowcraft.apoc.tech.Gear;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Keeps;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Outer;
import gg.dowcraft.apoc.world.Zone;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

/** 0.13: strongholds, critical points, the C'tan, levels from bosses, enchanted squads, field works. */
final class Far {
    private static BlockPos fort;
    private static WarriorEntity hero, man, foe;
    private static VehicleEntity car;
    private static ItemStack held;

    private static void log(String s, Object... a) { Play.log("FAR " + s, a); }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        DowState st = DowWorld.state(s);
        ServerWorld o = s.getOverworld(), n = s.getWorld(World.NETHER), e = s.getWorld(World.END);
        if (t == 5) {
            p.setInvulnerable(true);
            log("points {}", st.points.stream().map(q -> q.type + ":" + q.pos.toShortString()).toList());
            log("end {}", Outer.points().stream().filter(q -> q.type == 1).map(q -> q.pos.toShortString()).toList());
            // every race's ladder
            for (Sheets.RoleRow r : Sheets.ROLES) { var l = Tech.gear(Blueprints.base(r.ebps())); if (l.stream().anyMatch(i -> i.id().contains("commander_level"))) log("ladder {} {} levels {} gear, naming a level {}", r.id(), l.stream().filter(i -> i.id().contains("commander_level")).count(), l.stream().filter(i -> !i.id().contains("commander_level")).count(), l.stream().filter(i -> !i.id().contains("commander_level") && i.needs().stream().anyMatch(x -> x.contains("commander_level"))).count()); }
        }
        if (t == 6) log("ctan {}", Sheets.ROLES.stream().filter(r -> r.faction().equals("necrons") && r.id().matches(".*(bringer|deceiv|dragon|ctan).*")).map(r -> r.id() + " " + gg.dowcraft.apoc.world.Scale.health(r.ebps())).toList());
        if (Boolean.getBoolean("apoc.end")) {
            if (t == 20) p.teleport(e, 0, 90, 0, 0, 0);
            if (t > 20 && t < 1500 && t % 100 == 0) for (var x : e.iterateEntities()) if (x.getCommandTags().contains(Keeps.LORD) || x instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity) log("t{} {} hp {} at {}", t, x.getName().getString(), ((net.minecraft.entity.LivingEntity) x).getHealth(), x.getBlockPos().toShortString());
            if (t == 1500) s.stop(false);
            return;
        }
        if (t == 20) {
            DowState.Choice c = st.choices.get(p.getUuid());
            Sheets.RoleRow boss = Sheets.ROLES.stream().filter(r -> r.faction().equals(Sheets.FACTIONS.get(c.faction).id()) && Tech.gear(Blueprints.base(r.ebps())).stream().anyMatch(i -> i.id().contains("commander_level"))).findFirst().orElseThrow();
            Sheets.RoleRow line = Sheets.ROLES.stream().filter(r -> r.faction().equals(boss.faction()) && r.tier().equals("line")).findFirst().orElseThrow();
            BlockPos at = DowWorld.surface(o, p.getBlockX() + 3, p.getBlockZ() + 3);
            DowWorld.spawnSquad(p, c, 0, boss, at);
            DowWorld.spawnSquad(p, c, 0, line, at.add(3, 0, 0));
            for (WarriorEntity w : o.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(20), w -> p.getUuid().equals(w.owner()))) { if (w.baseRole().row() == boss) hero = w; else if (man == null) man = w; }
            log("hero {} man {}", hero, man);
        }
        if (t == 24) {
            ItemStack h = new ItemStack(Gear.HONOUR, 16);
            p.setStackInHand(Hand.MAIN_HAND, h);
            log("base health {} UA {}", hero.getMaxHealth(), gg.dowcraft.apoc.world.Scale.health(hero.baseRole().row().ebps()));
            for (Tech.Item i : Tech.gear(Blueprints.base(hero.baseRole().row().ebps()))) log("item {} {}", i.name(), i.effects().stream().filter(x -> x.type().contains("health") || x.type().contains("armour") || x.type().contains("damage_weapon")).map(x -> x.type() + " " + x.usage() + " " + x.value() + " " + x.target()).toList());
            for (int i = 0; i < 9; i++) {
                int before = Tech.of(p.getUuid()).size();
                net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker().interact(p, o, Hand.MAIN_HAND, hero, null);
                log("level {}: techs {} -> {}, items left {}", i + 1, before, Tech.of(p.getUuid()).size(), h.getCount());
            }
            int before = Tech.of(p.getUuid()).size();
            hero.setInvulnerable(false);
            hero.kill();
            log("fell: {} -> {}", before, Tech.of(p.getUuid()).size());
            p.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            net.minecraft.nbt.NbtCompound again = new net.minecraft.nbt.NbtCompound();
            again.putBoolean("rearm", true);
            again.putString("unit", Blueprints.base(hero.baseRole().row().ebps()));
            DowState.Choice c = st.choices.get(p.getUuid());
            c.bankReq += 500;
            int bank = c.bankReq;
            Gear.act(p, again);
            log("rearmed: {} for {} (creative {})", Tech.of(p.getUuid()).size(), bank - c.bankReq, p.isCreative());
        }
        if (t == 30) {
            List<Census.Rec> q = new ArrayList<>();
            for (Census.Rec r : Census.all()) if (r.live instanceof WarriorEntity w && w.squad() == man.squad() && p.getUuid().equals(w.owner())) q.add(r);
            log("take: {}", Arms.take(p, List.of(q)));
            for (int i = 0; i < p.getInventory().size(); i++) if (p.getInventory().getStack(i).getName().getString().startsWith("Weapons of")) held = p.getInventory().getStack(i);
            var reg = o.getRegistryManager().get(RegistryKeys.ENCHANTMENT);
            log("item {} enchantable {}", held, held.isEnchantable());
            java.util.TreeMap<String, Integer> seen = new java.util.TreeMap<>();
            var pool = reg.getEntryList(TagKey.of(RegistryKeys.ENCHANTMENT, Identifier.ofVanilla("in_enchanting_table"))).get();
            for (int i = 0; i < 400; i++) for (var x : net.minecraft.enchantment.EnchantmentHelper.generateEnchantments(o.random, held, 30, pool.stream())) seen.merge(x.enchantment.getKey().get().getValue().getPath() + x.level, 1, Integer::sum);
            log("table gives {}", seen);
            var got = net.minecraft.enchantment.EnchantmentHelper.enchant(o.random, held, 30, pool.stream());
            foe = Kit.make(o, 2, 0, man.getBlockPos().add(2, 0, 0), null);
            float h = Match.damage(foe, o.getDamageSources().mobAttack(man), 6);
            p.setStackInHand(Hand.MAIN_HAND, got);
            var res = net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker().interact(p, o, Hand.MAIN_HAND, man, null);
            float h2 = Match.damage(foe, o.getDamageSources().mobAttack(man), 6);
            log("fists {} then {} ({}), left in hand {}", h, h2, res, p.getMainHandStack());
            foe.discard();
        }
        if (t == 36) {
            p.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 64));
            car = gg.dowcraft.DowCraft.VEHICLE.create(o);
            Sheets.VehicleRow r = Sheets.VEHICLES.get(0);
            car.refreshPositionAndAngles(p.getX() - 6, p.getY(), p.getZ(), 0, 0);
            car.setup(r.index(), 0, 0, p.getUuid());
            o.spawnEntity(car);
            p.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
            st.choices.get(p.getUuid()).bankReq = 500;
            for (String k : new String[] {"wall", "cover"}) log("works {}: '{}' blocks left {}", k, Works.build(p, car, k), p.getInventory().count(Items.COBBLESTONE));
        }
        if (t == 70) {
            int k = 0;
            for (BlockPos b : BlockPos.iterate(p.getBlockPos().add(-12, -5, -12), p.getBlockPos().add(12, 8, 12))) if (o.getBlockState(b).isOf(net.minecraft.block.Blocks.COBBLESTONE)) k++;
            log("cobble placed around {}", k);
            p.changeGameMode(net.minecraft.world.GameMode.CREATIVE);
        }
        if (t == 80) {
            var reg = n.getRegistryManager().get(RegistryKeys.STRUCTURE);
            var f = n.getChunkManager().getChunkGenerator().locateStructure(n, net.minecraft.registry.entry.RegistryEntryList.of(reg.getEntry(Identifier.ofVanilla("fortress")).get()), BlockPos.ORIGIN, 20, false);
            fort = f.getFirst();
            log("fortress {}", fort);
            p.teleport(n, fort.getX(), 72, fort.getZ(), 0, 0);
            p.getAbilities().flying = true;
        }
        if (t == 700) {
            for (var x : Outer.points()) if (x.pos.getY() > -2000 && x.pos.isWithinDistance(fort, 300)) log("nether point type {} at {} owner {}", x.type, x.pos.toShortString(), x.owner);
            var d = n.getEntitiesByClass(WarriorEntity.class, new Box(fort).expand(260, 200, 260), x -> x.getCommandTags().contains(Keeps.GUARD));
            var g = n.getEntitiesByClass(StructureEntity.class, new Box(fort).expand(260, 200, 260), x -> x.getCommandTags().contains(Keeps.GUARD));
            log("guards {} {} turrets {} side {}", d.size(), d.stream().map(x -> x.role() == null ? "?" : x.role().name()).distinct().toList(), g.size(), d.isEmpty() ? -1 : d.get(0).faction());
            if (!d.isEmpty()) {
                var z = net.minecraft.entity.EntityType.WITHER_SKELETON.create(n);
                z.refreshPositionAndAngles(d.get(0).getX(), d.get(0).getY(), d.get(0).getZ(), 0, 0);
                log("daemon hates skeleton {} and player's man {}", d.get(0).isEnemy(z), d.get(0).isEnemy(man));
            }
            p.teleport(e, 70, 75, 0, 0, 0);
        }
        if (t == 1300) {
            for (var x : Outer.points()) if (x.type == 1) log("critical {} built {}", x.pos.toShortString(), x.pos.getY() > -2000);
            for (var x : e.iterateEntities()) if (x.getCommandTags().contains(Keeps.LORD)) log("lord {} hp {} at {}", ((WarriorEntity) x).bossName(), ((WarriorEntity) x).getMaxHealth(), x.getBlockPos().toShortString());
            var c = Outer.points().stream().filter(x -> x.type == 1 && x.pos.getY() > -2000).findFirst().orElse(null);
            if (c != null) log("build there: {}", Zone.refuse(p, "hq", c.pos.add(10, 0, 0)));
            log("needs met without: {}", Tech.own(DowWorld.playerFaction(p)));
            if (c != null) c.owner = DowWorld.playerFaction(p);
            log("needs met with: {}", Tech.own(DowWorld.playerFaction(p)));
            for (var r : Sheets.TIERS) if (r.tier() == 6) log("tier 6 {} needs {}", r.faction(), r.needs());
        }
        if (t == 1310) {
            town = st.points.stream().filter(q -> Sheets.POINTS.get(Math.min(q.type, Sheets.POINTS.size() - 1)).id().equals("village")).findFirst().orElse(null);
            log("village {}", town == null ? null : town.pos.toShortString());
            if (town != null) p.teleport(o, town.pos.getX() + 3, 120, town.pos.getZ() + 30, 0, 0);
        }
        if (town != null && t == 1700) {
            log("at village {} golems {}", town.pos.toShortString(), golems(o).size());
            DowState.Choice c = st.choices.get(p.getUuid());
            Sheets.RoleRow line = Sheets.ROLES.stream().filter(r -> r.faction().equals(Sheets.FACTIONS.get(c.faction).id()) && r.tier().equals("line")).findFirst().orElseThrow();
            DowWorld.spawnSquad(p, c, 0, line, town.pos.up());
            p.teleport(o, town.pos.getX() + 2, town.pos.getY() + 1, town.pos.getZ() + 2, 0, 0);
            p.getAbilities().flying = false;
        }
        if (town != null && t > 1700 && t < 2300 && t % 100 == 0) log("t{} golems {} soldiers {} owner {} progress", t, golems(o).stream().map(g -> (int) g.getHealth() + (g.getTarget() == null ? " calm" : " on " + g.getTarget().getName().getString())).toList(), o.getEntitiesByClass(WarriorEntity.class, new Box(town.pos).expand(50), WarriorEntity::isAlive).stream().map(v -> (int) v.getHealth()).toList(), town.owner);
        if (t == 2310) {
            DowState.Choice c = st.choices.get(p.getUuid());
            var chaos = Sheets.ROLES.stream().filter(r -> r.faction().equals("chaos")).findFirst().orElseThrow();
            c.faction = java.util.stream.IntStream.range(0, 12).filter(i -> Sheets.FACTIONS.get(i).id().equals("chaos")).findFirst().orElse(1);
            DowState.Choice d = st.choices.get(p.getUuid());
            log("now {}", Sheets.FACTIONS.get(d.faction).id());
            Keeps.rift(p, p.getBlockPos());
            for (var x : Outer.points()) if (x.type == 0 && x.pos.getY() > -2000 && x.pos.isWithinDistance(fort, 300)) x.owner = d.faction;
        }
        if (t == 2440) log("roots {}", Keeps.roots(st.choices.get(p.getUuid()).faction));
        if (t == 2440) log("gifts {}", gg.dowcraft.apoc.rules.Mods.list().stream().filter(m -> m.faction() == st.choices.get(p.getUuid()).faction).map(m -> m.type() + " " + m.value()).distinct().limit(12).toList());
        if (t == (town == null ? 1320 : 2450)) s.stop(false);
    }
    private static DowState.Point town;
    private static List<net.minecraft.entity.passive.IronGolemEntity> golems(ServerWorld o) { return o.getEntitiesByClass(net.minecraft.entity.passive.IronGolemEntity.class, new Box(town.pos).expand(70), g -> g.isAlive()); }
}
