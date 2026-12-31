package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.world.Quests;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import gg.dowcraft.world.Missions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;

/** An enemy's point seen from nearby: does he build there, by hand? And do missions move on? */
final class Land {
    private static DowState.Point point;
    private static java.util.List<String[]> jobs;

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        if (Boolean.getBoolean("apoc.village")) { village(s, w, st, p, t); return; }
        if (t == 5) {
            p.setInvulnerable(true);
            for (int i : Quests.offers(p)) Play.log("offer {} {}", Sheets.MISSIONS.get(i).name(), Sheets.MISSIONS.get(i).blurb());
            Missions.accept(p, Quests.offers(p).get(0));
            Missions.progress(p, Sheets.MISSIONS.get(Quests.offers(p).get(0)).kind(), 99);
            int o = Quests.offers(p).get(1);
            Missions.accept(p, o);
            Missions.progress(p, Sheets.MISSIONS.get(o).kind(), 9999);
            for (int i : Quests.offers(p)) Play.log("then {} {}", Sheets.MISSIONS.get(i).name(), Sheets.MISSIONS.get(i).blurb());
            DowState.Base b = st.bases.get(0);
            point = st.points.stream().min(java.util.Comparator.comparingDouble(q -> q.pos.getSquaredDistance(b.pos.withY(q.pos.getY())))).orElseThrow();
            point.owner = b.faction;
            point.ownerArmy = b.army;
            Play.log("base {} point {} {}", b.pos, point.pos, Sheets.FACTIONS.get(b.faction).id());
        }
        if (t >= 5 && t % 20 == 5) {
            p.requestTeleport(point.pos.getX() + 62, DowWorld.surface(w, point.pos.getX() + 62, point.pos.getZ()).getY() + 1, point.pos.getZ());
        }
        if (t > 5 && t % 300 == 0) {
            Box b = new Box(point.pos).expand(75, 200, 75);
            StringBuilder o = new StringBuilder();
            for (StructureEntity e : w.getEntitiesByClass(StructureEntity.class, b, e -> !e.isWall() && e.owner() == null)) o.append(e.row().id()).append(e.built() ? " done " : " site ").append(Math.round(Math.hypot(e.getX() - point.pos.getX(), e.getZ() - point.pos.getZ()))).append("; ");
            Play.log("t={} buildings {} builders {} soldiers {} ground {}", t / 20, o, w.getEntitiesByClass(WorkerEntity.class, b, e -> e.owner() == null).size(), w.getEntitiesByClass(WarriorEntity.class, b, e -> e.owner() == null).size(), w.getBlockState(DowWorld.surface(w, st.bases.get(0).pos.getX() + 14, st.bases.get(0).pos.getZ() + 4).down()));
            if (t == 300 || t == 1200) gg.dowcraft.apoc.ai.Commander.gift(point.owner, 4000);
        }
    }

    private static void village(MinecraftServer s, ServerWorld w, DowState st, ServerPlayerEntity p, int t) {
        if (Boolean.getBoolean("apoc.folk") && t >= 400) {
            var c = st.choices.get(p.getUuid());
            if (Boolean.getBoolean("apoc.size")) { s.stop(false); return; }
            if (jobs == null) {
                jobs = new java.util.ArrayList<>();
                for (int f = 0; f < 12; f++) for (String x : gg.dowcraft.apoc.world.Villages.ways(f)) jobs.add(new String[] {"" + f, x});
                p.changeGameMode(net.minecraft.world.GameMode.CREATIVE);
            }
            int k = (t - 400) / 120, u = (t - 400) % 120;
            if (k >= jobs.size()) { s.stop(false); return; }
            int f = Integer.parseInt(jobs.get(k)[0]);
            if (u == 0) {
                for (WarriorEntity e : w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(160), e -> true)) e.discard();
                for (StructureEntity e : w.getEntitiesByClass(StructureEntity.class, p.getBoundingBox().expand(160), e -> true)) e.discard();
                c.faction = f; c.army = 0; c.tier = 1 + k % 5; point.owner = f; point.ownerArmy = 0;
                c.bankReq = c.bankPow = 0;
                for (var r : Sheets.PARTS) if (r.faction().equals(Sheets.FACTIONS.get(f).id()) && r.kind().equals("listening_post")) { DowWorld.spawnStructure(w, f, 0, r.id(), point.pos, 0, 1, p.getUuid(), -1); break; }
                p.getInventory().clear();
            }
            if (u == 8) Play.log("WAY {} {} tier {}: {}", Sheets.FACTIONS.get(f).id(), jobs.get(k)[1], c.tier, gg.dowcraft.apoc.world.Villages.stage(w, st, p, point.number, f, jobs.get(k)[1]));
            if (u > 8 && u % 10 == 0) gg.dowcraft.apoc.world.Villages.now(point.number);
            if (u == 60 && jobs.get(k)[1].equals("cult")) { WarriorEntity e = gg.dowcraft.DowCraft.WARRIOR.create(w); e.setPosition(p.getPos()); e.setup(0, 0, 0, null); w.spawnEntity(e); }
            if (u == 115) {
                java.util.Map<String, Long> m = new java.util.TreeMap<>();
                for (WarriorEntity e : w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(120), e -> p.getUuid().equals(e.owner()))) m.merge(e.role().name() + (e.hasCustomName() ? "/" + e.getCustomName().getString() : "") + " " + (int) e.getMaxHealth(), 1L, Long::sum);
                StringBuilder inv = new StringBuilder();
                for (var x : p.getInventory().main) if (!x.isEmpty()) inv.append(x.getCount()).append(' ').append(x.getItem()).append(", ");
                Play.log("   {} | bank {}/{} | troops {} | bag {}", gg.dowcraft.apoc.world.Villages.state(point.number), c.bankReq, c.bankPow, m, inv);
                for (var g : w.getEntitiesByClass(net.minecraft.entity.passive.VillagerEntity.class, p.getBoundingBox().expand(120), x -> x.getCommandTags().contains("apoc_governor"))) if (k % 3 == 0) Play.log("   governor {} {}", g.getVillagerData().getProfession().id(), g.getOffers().stream().map(o -> o.getFirstBuyItem().count() + " " + o.getFirstBuyItem().item().value() + o.getSecondBuyItem().map(q -> "+" + q.count() + " " + q.item().value()).orElse("") + " -> " + o.getSellItem().getCount() + " " + o.getSellItem().getName().getString()).toList());
            }
            if (t % 40 == 5) p.requestTeleport(point.pos.getX() + 6, DowWorld.surface(w, point.pos.getX() + 6, point.pos.getZ()).getY() + 1, point.pos.getZ());
            return;
        }
        if (t == 5) {
            p.setInvulnerable(true);
            int type = Sheets.POINTS.stream().filter(r -> r.id().equals("village")).findFirst().orElseThrow().index();
            point = st.points.stream().filter(q -> q.type == type).findFirst().orElseThrow();
            var v = gg.dowcraft.apoc.world.Villages.write();
            Play.log("village {} saved {}", point.pos, v);
            var start = w.getStructureAccessor().getStructureContaining(new net.minecraft.util.math.BlockPos(point.pos.getX() - 5, 70, point.pos.getZ() - 5), net.minecraft.registry.tag.StructureTags.VILLAGE);
            for (int y = 50; y < 160 && !start.hasChildren(); y += 4) { w.getChunk(point.pos.getX() >> 4, point.pos.getZ() >> 4); start = w.getStructureAccessor().getStructureContaining(new net.minecraft.util.math.BlockPos(point.pos.getX() - 5, y, point.pos.getZ() - 5), net.minecraft.registry.tag.StructureTags.VILLAGE); }
            Play.log("SIZE big {} pieces {} box {}", gg.dowcraft.apoc.world.BigVillages.on, start.getChildren().size(), start.getBoundingBox());
            for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) w.setChunkForced((point.pos.getX() >> 4) + x, (point.pos.getZ() >> 4) + z, true);
            // as if the village had grown fond of us
            var c = v.toString().contains("love") ? v : v;
            for (int i = 0; i < 6; i++) { st.choices.get(p.getUuid()).bankReq = 500; p.requestTeleport(point.pos.getX() + 6, 100, point.pos.getZ()); gg.dowcraft.apoc.world.Villages.act(p, point.number, "supply"); };
        }
        if (t >= 5 && t % 40 == 5) p.requestTeleport(point.pos.getX() + 6, DowWorld.surface(w, point.pos.getX() + 6, point.pos.getZ()).getY() + 1, point.pos.getZ());
        if (t == 300 || t == 1200) {
            Box b = p.getBoundingBox().expand(70, 60, 70);
            Play.log("t={} owner {} villagers {} golems {} soldiers {} state {}", t, point.owner, w.getEntitiesByClass(net.minecraft.entity.passive.VillagerEntity.class, b, e -> true).size(), w.getEntitiesByClass(net.minecraft.entity.passive.IronGolemEntity.class, b, e -> true).size(), w.getEntitiesByClass(WarriorEntity.class, b, e -> true).size(), gg.dowcraft.apoc.world.Villages.write());
            for (int i = 0; i < 0; i++) p.getInventory().insertStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.BREAD, 64));
            for (String x : new String[] {"worker", "levy"}) gg.dowcraft.apoc.world.Villages.act(p, point.number, x);
        }
        if (t == 1300) for (int i = 0; i < 8; i++) {
            WarriorEntity e = gg.dowcraft.DowCraft.WARRIOR.create(w);
            e.setPosition(p.getPos());
            e.setup(st.bases.get(0).faction, st.bases.get(0).army, 0, null);
            w.spawnEntity(e);
            Quests.champion(e, w.getDamageSources().playerAttack(p));
        }
        if (t == 1300) for (var i : w.getEntitiesByClass(net.minecraft.entity.ItemEntity.class, p.getBoundingBox().expand(20), e -> true)) Play.log("prize {} {}", i.getStack().getCount(), i.getStack().getName().getString());
    }
}
