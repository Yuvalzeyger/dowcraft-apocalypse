package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Jobs;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.block.entity.BrewingStandBlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** All jobs at once, each with its own worker: -Dapoc.mode=chore -Dapoc.alljobs=true. */
final class Chore {
    private static final List<WorkerEntity> crew = new ArrayList<>();
    private static BlockPos a, b, far, cave;
    private static AnimalEntity stray;
    private static void log(String s, Object... o) { Play.log("CHORE " + s, o); }

    private static Map<String, Integer> in(ServerWorld w, BlockPos... at) {
        Map<String, Integer> m = new TreeMap<>();
        for (BlockPos p : at) if (w.getBlockEntity(p) instanceof ChestBlockEntity c) for (int i = 0; i < c.size(); i++) { ItemStack s = c.getStack(i); if (!s.isEmpty()) m.merge(s.getItem().toString().replace("minecraft:", "") + (s.isDamaged() ? "(dmg " + s.getDamage() + ")" : "") + (s.contains(net.minecraft.component.DataComponentTypes.POTION_CONTENTS) ? ":" + s.get(net.minecraft.component.DataComponentTypes.POTION_CONTENTS).potion().map(x -> x.getIdAsString().replace("minecraft:", "")).orElse("?") : ""), s.getCount(), Integer::sum); }
        return m;
    }

    private static <T extends net.minecraft.entity.mob.MobEntity> T mob(ServerWorld w, EntityType<T> t, BlockPos p) { T e = t.create(w); e.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0); e.setPersistent(); w.spawnEntity(e); return e; }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq;
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 2) {
            p.setInvulnerable(true);
            for (int i = 1; i <= 5; i++) Tech.know(p.getUuid(), race + "/" + Extra.WORK + i);
            BlockPos g = DowWorld.surface(w, h.getX() + 12, h.getZ() + 12);
            p.teleport(w, g.getX(), g.getY() + 1, g.getZ() - 3, 0, 0);
            a = g; b = g.east(2);
            w.setBlockState(a, Blocks.CHEST.getDefaultState()); w.setBlockState(b, Blocks.CHEST.getDefaultState());
            w.setBlockState(g.east(4), Blocks.FURNACE.getDefaultState()); w.setBlockState(g.east(6), Blocks.BREWING_STAND.getDefaultState());
            ChestBlockEntity ca = (ChestBlockEntity) w.getBlockEntity(a), cb = (ChestBlockEntity) w.getBlockEntity(b);
            ItemStack pick = new ItemStack(Items.IRON_PICKAXE); pick.setDamage(200);
            ItemStack[] one = {new ItemStack(Items.TORCH, 16), new ItemStack(Items.COAL, 8), new ItemStack(Items.RAW_IRON, 8), pick, new ItemStack(Items.WHEAT, 64), new ItemStack(Items.OAK_LOG, 16), new ItemStack(Items.COBBLESTONE, 16), new ItemStack(Items.BLAZE_POWDER, 2), new ItemStack(Items.NETHER_WART, 3), new ItemStack(Items.SUGAR, 3)};
            for (int i = 0; i < one.length; i++) ca.setStack(i, one[i]);
            for (int i = 0; i < 3; i++) cb.setStack(i, PotionContentsComponent.createStack(Items.POTION, Potions.WATER));
            cb.setStack(5, new ItemStack(Items.COAL, 3)); cb.setStack(6, new ItemStack(Items.WHEAT, 20)); cb.setStack(7, new ItemStack(Items.BEEF, 4)); cb.setStack(8, new ItemStack(Items.POTATO, 64)); cb.setStack(9, new ItemStack(Items.BEETROOT, 64));
            mob(w, EntityType.COW, g.add(3, 1, 6)); mob(w, EntityType.COW, g.add(5, 1, 6)); mob(w, EntityType.SHEEP, g.add(7, 1, 6));
            stray = mob(w, EntityType.PIG, DowWorld.surface(w, h.getX() - 45, h.getZ()).up());
            VillagerEntity v = mob(w, EntityType.VILLAGER, g.add(-6, 1, 8)); v.setVillagerData(v.getVillagerData().withProfession(net.minecraft.village.VillagerProfession.FARMER)); v.setAiDisabled(true);
            log("villager wants {}", v.getOffers().stream().map(o -> o.getDisplayedFirstBuyItem() + " -> " + o.getSellItem()).toList());
            far = DowWorld.surface(w, h.getX() + 70, h.getZ());
            c.bases.add(far);
            w.setBlockState(far.add(2, 0, 2), Blocks.CHEST.getDefaultState());
            ((ChestBlockEntity) w.getBlockEntity(far.add(2, 0, 2))).setStack(0, new ItemStack(Items.GOLD_INGOT, 9));
            cave = new BlockPos(h.getX() - 14, h.getY() - 14, h.getZ() - 14);
            for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) for (int y = 0; y < 3; y++) w.setBlockState(cave.add(x, y, z), Blocks.AIR.getDefaultState());
            BlockPos pond = DowWorld.surface(w, h.getX() + 14, h.getZ() - 10).down();
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) w.setBlockState(pond.add(x, 0, z), Blocks.WATER.getDefaultState());
            log("jobs with code {}", Jobs.all().stream().filter(j -> Jobs.built(j.id())).map(Jobs.Job::id).toList());
            for (Jobs.Job j : Jobs.all()) if (Jobs.built(j.id())) {
                WorkerEntity k = DowCraft.WORKER.create(w); k.refreshPositionAndAngles(g.getX() + crew.size() % 6, g.getY() + 1, g.getZ() - 6 - crew.size() / 6, 0, 0); k.setup(c.faction, c.army, p.getUuid(), 0, h); w.spawnEntity(k); k.setInvulnerable(true); crew.add(k);
            }
        }
        if (t == 30) for (Jobs.Job j : Jobs.all()) if (Jobs.built(j.id())) log("{}: {}", j.id(), Jobs.move(p, j.id(), true));
        if (t > 30 && t % 400 == 0 || t == 2390) {
            StringBuilder sb = new StringBuilder();
            for (WorkerEntity k : crew) sb.append(Jobs.of(k)).append("='").append(Jobs.doing(k)).append("' ");
            log("t{} {}", t, sb);
        }
        if (t == 2400) {
            BlockPos g = a;
            int torches = 0;
            for (BlockPos q : BlockPos.iterate(h.add(-30, -3, -30), h.add(30, 6, 30))) if (w.getBlockState(q).isOf(Blocks.TORCH)) torches++;
            log("chests {}", in(w, a, b));
            log("store {}", c.store);
            log("light: torches standing {}", torches);
            log("cook: furnace in {} fuel {} out {}", ((AbstractFurnaceBlockEntity) w.getBlockEntity(g.east(4))).getStack(0), ((AbstractFurnaceBlockEntity) w.getBlockEntity(g.east(4))).getStack(1), ((AbstractFurnaceBlockEntity) w.getBlockEntity(g.east(4))).getStack(2));
            BrewingStandBlockEntity br = (BrewingStandBlockEntity) w.getBlockEntity(g.east(6));
            log("brew: stand {} {} {} ingredient {} fuel {}", br.getStack(0), br.getStack(1), br.getStack(2), br.getStack(3), br.getStack(4));
            log("breed: animals near {}", w.getEntitiesByClass(AnimalEntity.class, new net.minecraft.util.math.Box(h).expand(32), x -> true).stream().map(x -> x.getType().getUntranslatedName() + (x.isBaby() ? " baby" : "") + (x instanceof net.minecraft.entity.passive.SheepEntity sh && sh.isSheared() ? " sheared" : "")).toList());
            log("guide: stray now {} blocks from the Headquarters (was 45)", (int) Math.sqrt(stray.getBlockPos().getSquaredDistance(h)));
            log("carry: far chest {}", in(w, far.add(2, 0, 2)));
            int things = 0; for (BlockPos q : BlockPos.iterate(cave.add(-13, -1, -13), cave.add(13, 3, 13))) if (w.getBlockState(q).isOf(Blocks.CHEST) || w.getBlockState(q).isOf(Blocks.FURNACE) || w.getBlockState(q).isOf(Blocks.CRAFTING_TABLE) || w.getBlockState(q).isOf(Blocks.TORCH)) things++;
            log("caves: things in the test cave {}", things);
            int dug = 0; for (int i = 0; i < 360; i++) { int x = h.getX() + (int) Math.round(Math.cos(Math.toRadians(i)) * 24), z = h.getZ() + (int) Math.round(Math.sin(Math.toRadians(i)) * 24); if (w.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) < h.getY()) dug++; }
            log("moat: lowered spots on the ring {} of 360", dug);
            log("END"); s.stop(false);
        }
    }
}
