package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Deeds;
import gg.dowcraft.apoc.world.Workers;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.projectile.thrown.PotionEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;

/** The new mechanics: bank, enchanting, soul powers, Daemon trade, potions on soldiers, potion dropper, biome gathering. -Dapoc.mode=deed -Dapoc.race=N (0 marines, 8 dark eldar, 10 daemons). */
final class Deed {
    private static WarriorEntity own, foe, shot;
    private static WorkerEntity man;
    private static VehicleEntity car;
    private static ZombieEntity zed;
    private static float before;
    private static void log(String s, Object... o) { Play.log("DEED " + s, o); }
    private static String list(ServerPlayerEntity p) { StringBuilder b = new StringBuilder(); for (Deeds.Deed d : Deeds.list(p)) b.append(d.on() ? "+" : "-").append(d.id()).append(' '); return b.toString(); }
    private static String fx(net.minecraft.entity.LivingEntity e) { return e == null ? "-" : e.getStatusEffects().stream().map(x -> x.getEffectType().getIdAsString().replace("minecraft:", "") + (x.getAmplifier() + 1)).sorted().toList().toString(); }

    private static int enemy(DowState st, int mine) { for (int i = 0; i < Sheets.FACTIONS.size(); i++) if (i != mine && Sheets.FACTIONS.get(i).id().equals(mine == 4 ? "space_marines" : "guard")) return i; return 0; }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq;
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 2) {
            p.setInvulnerable(true);
            p.teleport(w, h.getX() + 8, h.getY() + 1, h.getZ() + 8, 0, 60);
            for (int i = 1; i <= 5; i++) Tech.know(p.getUuid(), race + "/" + Extra.WORK + i);
            c.tier = 6;
            p.addExperienceLevels(30);
            log("race {} step {} carried {} list {}", race, Workers.level(p.getUuid(), c.faction), Deeds.carried(p), list(p));
            man = DowCraft.WORKER.create(w); man.refreshPositionAndAngles(p.getX() + 2, p.getY(), p.getZ() + 2, 0, 0); man.setup(c.faction, c.army, p.getUuid(), 0, h); w.spawnEntity(man); man.setInvulnerable(true);
            int e = enemy(st, c.faction);
            String mine = Sheets.ROLES.stream().filter(x -> x.faction().equals(race) && x.tier().equals("line")).findFirst().map(Sheets.RoleRow::id).orElse(null), theirs = Sheets.ROLES.stream().filter(x -> x.faction().equals(Sheets.FACTIONS.get(e).id()) && x.tier().equals("line")).findFirst().map(Sheets.RoleRow::id).orElse(null);
            log("tiers {}", Sheets.ROLES.stream().map(Sheets.RoleRow::tier).distinct().toList());
            if (mine != null && !race.equals("daemons")) { own = Fix.put(w, c.faction, mine, p.getBlockPos().add(4, 0, 0), p.getUuid()); }
            foe = Fix.put(w, e, theirs, p.getBlockPos().add(0, 0, 5), null);
            foe.setAiDisabled(true);
            zed = EntityType.ZOMBIE.create(w); zed.refreshPositionAndAngles(p.getX() - 4, p.getY(), p.getZ() + 3, 0, 0); zed.setAiDisabled(true); zed.setPersistent(); w.spawnEntity(zed);
        }
        if (t == 40) {
            log("bank in5: {} | carried {} banked {}", Deeds.act(p, "bank_in5"), Deeds.carried(p), Deeds.banked(s, p.getUuid()));
            log("bank in: {} | carried {} banked {}", Deeds.act(p, "bank_in"), Deeds.carried(p), Deeds.banked(s, p.getUuid()));
            log("bank out5: {} | carried {} level {} banked {}", Deeds.act(p, "bank_out5"), Deeds.carried(p), p.experienceLevel, Deeds.banked(s, p.getUuid()));
            p.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD)); p.getInventory().offerOrDrop(new ItemStack(Items.LAPIS_LAZULI, 8));
            log("list with sword {}", list(p));
            log("enchant 3: {} | sword {} lapis {} banked {}", Deeds.act(p, "enchant3"), p.getMainHandStack().getEnchantments().getEnchantments().stream().map(x -> x.getIdAsString()).toList(), p.getInventory().count(Items.LAPIS_LAZULI), Deeds.banked(s, p.getUuid()));
            if (race.equals("dark_eldar")) { Stock.gift(p, 600); log("souls {} list {}", (int) Stock.souls(p), list(p)); }
            if (race.equals("daemons")) { Deeds.bank(s, p.getUuid(), 2000); log("daemon list {}", list(p)); }
        }
        if (t == 60 && race.equals("dark_eldar")) {
            for (String id : new String[] {"soul_feast", "soul_shroud"}) log("{}: {} | own {} foe {} zombie {} me {} souls {}", id, Deeds.act(p, id), fx(own), fx(foe), fx(zed), fx(p), (int) Stock.souls(p));
            log("again at once: {}", Deeds.act(p, "soul_feast"));
        }
        if (t == 80 && race.equals("dark_eldar")) { log("reap: {} | zombie alive {} souls {}", Deeds.act(p, "soul_reap"), zed.isAlive(), (int) Stock.souls(p)); float hp = foe.getHealth(); log("kiss: {} | foe {} hp {} -> {} own {}", Deeds.act(p, "soul_kiss"), fx(foe), hp, foe.getHealth(), fx(own)); }
        if (t == 60 && race.equals("daemons")) {
            log("buy diamond: {} | then price list: {}", Deeds.act(p, "buy_diamond"), Deeds.list(p).stream().filter(x -> x.id().equals("buy_diamond")).findFirst().get().help());
            log("buy diamond: {} | banked {} store {}", Deeds.act(p, "buy_diamond"), Deeds.banked(s, p.getUuid()), c.store);
            int was = Deeds.banked(s, p.getUuid());
            zed.damage(w.getDamageSources().playerAttack(p), 9999);
            log("killed a zombie: bank {} -> {}", was, Deeds.banked(s, p.getUuid()));
            Tech.know(p.getUuid(), race + "/" + Extra.PILLAGE + 1); Tech.know(p.getUuid(), race + "/" + Extra.PILLAGE + 2);
            for (int i = 1; i <= 3; i++) { Tech.Item it = Tech.get(race + "/" + Extra.PILLAGE + i); log("research {}", it == null ? null : it.name() + " " + it.req() + "/" + it.power() + " needs " + it.needs()); }
            for (int i = 0; i < 2; i++) { VillagerEntity v = EntityType.VILLAGER.create(w); v.refreshPositionAndAngles(p.getX() - 3 - i, p.getY(), p.getZ() - 3, 0, 0); v.setVillagerData(v.getVillagerData().withProfession(net.minecraft.village.VillagerProfession.FARMER).withLevel(2)); w.spawnEntity(v); v.getOffers(); v.addCommandTag("deedtest"); }
        }
        if (t == 70 && race.equals("daemons")) {
            c.store.clear();
            for (VillagerEntity v : w.getEntitiesByClass(VillagerEntity.class, p.getBoundingBox().expand(12), x -> x.getCommandTags().contains("deedtest"))) { log("villager offers {}", v.getOffers().size()); v.damage(w.getDamageSources().playerAttack(p), 9999); log("villager dead: store {}", c.store); }
            int e = enemy(st, c.faction);
            String theirs = Sheets.ROLES.stream().filter(x -> x.faction().equals(Sheets.FACTIONS.get(e).id()) && x.tier().equals("line")).findFirst().map(Sheets.RoleRow::id).orElse(null);
            foe = Fix.put(w, e, theirs, man.getBlockPos().add(2, 0, 0), null); foe.setAiDisabled(true); foe.setInvulnerable(true);
        }
        if (t == 75 && race.equals("daemons")) {
            int e = enemy(st, c.faction);
            String theirs = Sheets.ROLES.stream().filter(x -> x.faction().equals(Sheets.FACTIONS.get(e).id()) && x.tier().equals("line")).findFirst().map(Sheets.RoleRow::id).orElse(null);
            WarriorEntity other = Fix.put(w, e, theirs, man.getBlockPos().add(30, 0, 0), null); other.setAiDisabled(true); other.setInvulnerable(true);
            WarriorEntity mine = w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(40), x -> p.getUuid().equals(x.owner())).stream().findFirst().orElse(null);
            log("before: foe is enemy of my daemon {} ; of the other guard {}", mine == null ? null : mine.isEnemy(foe), other.isEnemy(foe));
            log("possess: {} | foe alive {} soul alive {} owner mine {} role {} census side {} (daemons are {})", Deeds.act(p, "possess"), foe.isAlive(), man.isAlive(), p.getUuid().equals(foe.owner()), foe.role().row().id(), gg.dowcraft.apoc.world.Census.get(foe.getUuid()).faction, c.faction);
            WarriorEntity got = w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(80), x -> gg.dowcraft.apoc.world.Teams.turned(x) >= 0).stream().findFirst().orElse(null);
            if (got != null && got != foe) { log("(he took the other guard)"); other = foe; foe = got; }
            log("taken: owner mine {} census side {}", p.getUuid().equals(foe.owner()), gg.dowcraft.apoc.world.Census.get(foe.getUuid()).faction);
            log("after: my daemon attacks him {} ; he attacks my daemon {} ; he attacks me {} ; the other guard attacks him {} ; he attacks the other guard {}", mine == null ? null : mine.isEnemy(foe), mine == null ? null : foe.isEnemy(mine), foe.isEnemy(p), other.isEnemy(foe), foe.isEnemy(other));
            log("possess again: {}", Deeds.act(p, "possess").substring(0, 8));
            Deeds.clear();
            WorkerEntity soul = freshMan(w, c, p, h);
            WorkerEntity their = DowCraft.WORKER.create(w); their.refreshPositionAndAngles(soul.getX() + 2, soul.getY(), soul.getZ(), 0, 0); their.setup(e, 0, null, 0, soul.getBlockPos()); w.spawnEntity(their); their.setInvulnerable(true);
            gg.dowcraft.apoc.world.Census.refresh();
            log("possess a worker: {} | owner mine {} jobs known now {}", Deeds.act(p, "possess"), p.getUuid().equals(their.owner()), gg.dowcraft.apoc.world.Jobs.known(p.getUuid(), c.faction).stream().map(x -> x.id()).toList());
            log("fish with him: {} | gather wood: {}", gg.dowcraft.apoc.world.Jobs.move(p, "fish", true), gg.dowcraft.apoc.world.Crew.move(p, c.faction, 1, true));
        }
        // potions on soldiers, for every race
        if (t == 100) {
            int e = enemy(st, c.faction);
            String theirs = Sheets.ROLES.stream().filter(x -> x.faction().equals(Sheets.FACTIONS.get(e).id()) && x.tier().equals("line")).findFirst().map(Sheets.RoleRow::id).orElse(null);
            shot = Fix.put(w, e, theirs, p.getBlockPos().add(-6, 0, -6), null); shot.setAiDisabled(true);
            ItemStack splash = PotionContentsComponent.createStack(Items.SPLASH_POTION, Potions.STRONG_POISON);
            PotionEntity pot = new PotionEntity(w, shot.getX(), shot.getY() + 3, shot.getZ()); pot.setItem(splash); pot.setVelocity(0, -0.5, 0); w.spawnEntity(pot);
            before = shot.getHealth();
        }
        if (t == 160) {
            log("splash poison on a soldier: effects {} health {} -> {}", fx(shot), before, shot.getHealth());
            log("strength on a soldier: weapon x{} ; weakness x{}", brewed(shot, StatusEffects.STRENGTH, 1), brewed(shot, StatusEffects.WEAKNESS, 0));
            for (Sheets.VehicleRow v : Sheets.VEHICLES) if (car == null && v.faction().equals(race)) { car = DowCraft.VEHICLE.create(w); car.setup(v.index(), 0, VehicleEntity.AUTO, p.getUuid()); BlockPos q = shot.getBlockPos().add(5, 0, 0); car.refreshPositionAndAngles(q.getX(), q.getY(), q.getZ(), 0, 0); w.spawnEntity(car); }
            if (car != null) {
                var bay = (gg.dowcraft.apoc.kit.Hold.Bay) car;
                bay.apoc$cargo(1);
                gg.dowcraft.apoc.kit.Titans.droppers(car, 1);
                log("car {} cargo size {}", car.row().id(), bay.apoc$cargo().size());
                if (bay.apoc$cargo().size() > 0) bay.apoc$cargo().setStack(0, PotionContentsComponent.createStack(Items.SPLASH_POTION, Potions.STRONG_HARMING).copyWithCount(1));
                shot.clearStatusEffects(); shot.setHealth(shot.getMaxHealth()); before = shot.getHealth();
            }
        }
        if (t == 300) {
            log("potion dropper: foe health {} -> {} potions left {}", before, shot.getHealth(), car == null || ((gg.dowcraft.apoc.kit.Hold.Bay) car).apoc$cargo().size() == 0 ? "-" : ((gg.dowcraft.apoc.kit.Hold.Bay) car).apoc$cargo().getStack(0).getCount());
            String biome = w.getBiome(h).getKey().map(k -> k.getValue().getPath()).orElse("");
            c.store.clear();
            for (int i = 0; i < 300; i++) Workers.bring(s, man.isAlive() ? man : freshMan(w, c, p, h), p.getUuid(), Items.OAK_LOG, 1);
            log("biome {} gives {} | 300 loads of wood: {}", biome, gg.dowcraft.apoc.world.Trees.land(biome).stream().map(b -> b.item() + " " + b.chance() + "%").toList(), c.store);
            for (String r : new String[] {"space_marines", "chaos", "orks", "eldar", "guard", "necrons", "tau", "sisters", "dark_eldar", "tyranids", "daemons", "inquisition"}) { var l = gg.dowcraft.apoc.plan.Zones.lamp(r); log("lamp {} {} + {}", r, l[0].getBlock().getName().getString(), l[1].getBlock().getName().getString()); }
            log("END"); s.stop(false);
        }
    }

    private static WorkerEntity freshMan(ServerWorld w, DowState.Choice c, ServerPlayerEntity p, BlockPos h) { man = DowCraft.WORKER.create(w); man.refreshPositionAndAngles(p.getX() + 2, p.getY(), p.getZ() + 2, 0, 0); man.setup(c.faction, c.army, p.getUuid(), 0, h); w.spawnEntity(man); return man; }

    private static String brewed(net.minecraft.entity.LivingEntity e, net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect> fx, int amp) {
        e.clearStatusEffects(); e.addStatusEffect(new StatusEffectInstance(fx, 200, amp));
        String s = String.format("%.2f", Deeds.brew(e, true)); e.clearStatusEffects(); return s;
    }
}
