package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.plan.Plan;
import gg.dowcraft.apoc.plan.Zones;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Income;
import gg.dowcraft.apoc.world.Outposts;
import gg.dowcraft.apoc.world.Villages;
import gg.dowcraft.apoc.world.Workers;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Worker upgrades, posts, money and the machines. */
final class Labour {
    private static WorkerEntity man;
    private static StructureEntity post;
    private static BlockPos farm;

    private static String rate(ServerPlayerEntity p) { int[] r = Income.rate.get(p.getUuid()); return r == null ? "-" : r[0] + "|" + r[1]; }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 0) {
            c.bankReq = 90000; c.bankPow = 90000;
            for (Tech.Item i : Tech.of(race)) if (Extra.is(i.id())) Play.log("EXTRA {} {} {}/{} {} s needs {} at {} tier {}", i.id(), i.name(), i.req(), i.power(), i.seconds(), i.needs(), i.at(), i.tier());
            for (Sheets.TierRow r : Sheets.TIERS) if (r.faction().equals(race)) Play.log("TIER {} {} {}", r.tier(), r.name(), r.cost());
            for (Tech.Item i : Tech.of(race)) if (i.id().matches(".*(requisition|power)_(research_)?[1-5].*")) Play.log("MONEY {} {}/{} needs {} fx {}", i.id(), i.req(), i.power(), i.needs(), i.effects());
            BlockPos at = DowWorld.surface(w, c.hq.getX() + 20, c.hq.getZ() + 20);
            DowWorld.spawnWorker(w, c.faction, c.army, p.getUuid(), -1, at, c.hq);
            DowState.Point q = new DowState.Point();
            q.pos = DowWorld.surface(w, c.hq.getX() + 60, c.hq.getZ() + 40); q.owner = c.faction; q.number = 99; q.attacker = -1; q.ownerArmy = c.army;
            st.points.add(q);
            post = DowWorld.spawnStructure(w, c.faction, c.army, Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && r.kind().equals("listening_post")).findFirst().get().id(), q.pos, 0, 1, p.getUuid(), -1);
        }
        if (t == 30) man = w.getEntitiesByClass(WorkerEntity.class, new net.minecraft.util.math.Box(c.hq).expand(80), x -> p.getUuid().equals(x.owner())).stream().findFirst().orElse(null);
        if (t >= 40 && t < 160 && t % 20 == 0) {
            int l = (t - 40) / 20;
            if (l > 0) Tech.know(p.getUuid(), race + "/" + Extra.WORK + l);
            Map<String, Integer> got = new TreeMap<>();
            for (Item i : new Item[] {Items.IRON_INGOT, Items.COBBLESTONE}) { c.store.clear(); for (int k = 0; k < 400; k++) Workers.bring(s, man, p.getUuid(), i, 2); got.clear(); got.putAll(c.store); Play.log("STEP {} pace {} may {} {}", l, String.format("%.2f", Workers.pace(p.getUuid(), c.faction)), l >= Workers.need(i == Items.IRON_INGOT ? 3 : 4), got); }
        }
        if (t == 60) Play.log("RATE start {} post pays {}", rate(p), Outposts.pays(st.points.get(st.points.size() - 1)));
        if (t == 70) { Play.log("CARD {} hp {}", Outposts.open(p, post), post.getMaxHealth()); for (Tech.Item i : Tech.every(race)) if (Outposts.is(i)) { Play.log("POSTUP {} {}/{} needs {} fx {}", i.id(), i.req(), i.power(), i.needs(), i.effects()); } }
        if (t == 65) p.teleport(w, post.getX() + 8, post.getY() + 1, post.getZ() + 8, 0, 0);
        if (t == 80 || t == 120) { c.tier = 6; for (Tech.Item i : Tech.every(race)) if (Outposts.is(i)) Outposts.buy(p, post.getId(), i.id()); Outposts.rush(); }
        if (t == 110 || t == 150) Play.log("RATE after post upgrade {} pays {} hp {}", rate(p), Outposts.pays(st.points.get(st.points.size() - 1)), post.getMaxHealth());
        if (t >= 160 && t < 400 && t % 40 == 0) {
            int k = (t - 160) / 40 + 1;
            for (Tech.Item i : Tech.of(race)) if (i.id().matches(".*requisition_(research_)?" + k + "$")) Tech.know(p.getUuid(), i.id());
            for (Tech.Item i : Tech.of(race)) if (i.id().matches(".*power_(research_)?" + k + "$")) Tech.know(p.getUuid(), i.id());
        }
        if (t >= 199 && t < 440 && t % 40 == 39) Play.log("RATE with money research up to {}: {}", (t - 199) / 40 + 1, rate(p));
        if (t == 200) {
            farm = DowWorld.surface(w, c.hq.getX() - 60, c.hq.getZ() - 40).down();
            int z = 0;
            for (Plan.Kind k : new Plan.Kind[] {Plan.Kind.CANE, Plan.Kind.MELON, Plan.Kind.SMELT}) { Play.log("MACHINE {} {} blocks", k, Zones.test(w, k, farm.add(0, 0, z), farm.add(7, 0, z + 4), c.faction)); z += 12; }
            w.getGameRules().get(net.minecraft.world.GameRules.RANDOM_TICK_SPEED).set(1500, s);
            if (w.getBlockEntity(farm.add(0, 3, 25)) instanceof net.minecraft.inventory.Inventory i) i.setStack(0, new net.minecraft.item.ItemStack(Items.RAW_IRON, 5));
            if (w.getBlockEntity(farm.add(0, 2, 26)) instanceof net.minecraft.inventory.Inventory i) i.setStack(0, new net.minecraft.item.ItemStack(Items.COAL, 5));
        }
        if (t == 700) {
            for (BlockPos q : BlockPos.iterate(farm.add(-2, -3, -2), farm.add(10, 5, 32))) if (w.getBlockEntity(q) instanceof net.minecraft.block.entity.ChestBlockEntity i) for (int k = 0; k < i.size(); k++) if (!i.getStack(k).isEmpty()) Play.log("CHEST {} {}", q.subtract(farm).toShortString(), i.getStack(k));
            Map<String, Integer> m = new TreeMap<>();
            for (var e : w.getEntitiesByClass(net.minecraft.entity.ItemEntity.class, new net.minecraft.util.math.Box(farm).expand(40), x -> true)) m.merge(e.getStack().getItem().toString(), e.getStack().getCount(), Integer::sum);
            Play.log("LYING {}", m);
        }
        if (t == 720) s.stop(false);
    }
}
