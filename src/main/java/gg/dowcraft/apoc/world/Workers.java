package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.plan.Plan;
import gg.dowcraft.apoc.plan.Plans;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.block.Fertilizable;
import net.minecraft.block.SaplingBlock;
import net.minecraft.entity.ItemEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.Heightmap;

/** What builders learn: five steps of research, each worth more than the one before, and different for each race. */
public final class Workers {
    /** Walking and every job: wood, stone, iron, diamond, netherite tools. Marines are a grade ahead. */
    private static final double[] FASTER = {1, 1.15, 1.3, 1.5, 1.75, 2, 2.25};
    /** What they carry home: a little more from the third step, far more for the looters and the Marines. */
    private static final double[] MORE = {1, 1, 1, 1.1, 1.2, 1.3}, MUCH = {1, 1, 1, 1.2, 1.5, 1.8};
    private static final Set<String> BIG = Set.of("orks", "dark_eldar", "tyranids", "space_marines");
    private static final Item[] STONES = {Items.COBBLESTONE, Items.COBBLESTONE, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.COBBLED_DEEPSLATE, Items.TUFF};
    public static double more(String race, int level) { return (BIG.contains(race) ? MUCH : MORE)[Math.max(0, Math.min(5, level))]; }
    private static final Map<UUID, Long> last = new HashMap<>(), rites = new HashMap<>(), raids = new HashMap<>();
    private static final Map<UUID, Double> owed = new HashMap<>();

    private Workers() {}

    public static void clear() { last.clear(); rites.clear(); raids.clear(); owed.clear(); }

    public static boolean on() { return Match.settings().on(WorldOption.WORKER_STEPS); }

    /** 0 to 5. The computer's builders learn with their army's tier. */
    public static int level(UUID owner, int side) {
        if (!on()) return Extra.STEPS;
        if (owner == null) return Math.max(0, Math.min(Extra.STEPS, gg.dowcraft.apoc.ai.Commander.tier(side) - 1));
        return Extra.level(Tech.of(owner), Extra.WORK);
    }

    private static String race(int side) { return side < 0 ? "" : Sheets.FACTIONS.get(side).id(); }

    /** How much faster they walk, build and work. */
    public static double pace(UUID owner, int side) {
        if (!on()) return 1;
        String race = race(side);
        double n = FASTER[level(owner, side) + (race.equals("space_marines") ? 1 : 0)] * Trees.worker(owner, side, Trees.Effect.WORK);
        n *= Feats.pace(owner, side, race, level(owner, side));
        return race.equals("dark_eldar") && level(owner, side) > 0 && Match.server().getOverworld().isNight() ? n * 1.5 : n;
    }


    /** Wood from the start, stone with the first step, coal and iron with the second. */
    public static int need(int gather) { return gather <= 1 ? 0 : gather == 2 ? 2 : gather == 3 ? 3 : 1; }

    /** The step a plan needs. */
    public static int step(String kind, String race) {
        return switch (kind) {
            case "QUARRY" -> 1;
            case "FLATTEN", "ROAD", "FARM", "WOOD" -> 2;
            case "FILL", "SMELT", "CANE" -> 4;
            case "MELON", "CANES" -> 5;
            default -> 3;
        };
    }

    public static boolean suits(String kind, String race) {
        return switch (kind) {
            case "CANE", "CANES", "MELON" -> !Set.of("necrons", "orks", "tyranids", "daemons", "dark_eldar").contains(race);
            case "SMELT" -> !Set.of("tyranids", "daemons").contains(race);
            case "SORT" -> !Set.of("tyranids", "daemons").contains(race);
            case "FARM", "WOOD", "HOUSES", "PASTURE" -> !Set.of("tyranids", "daemons").contains(race);
            default -> true;
        };
    }

    // ---- what a load is worth

    /** A worker puts down his load: the plain stuff, and with every step some better things among it. */
    public static void bring(MinecraftServer s, WorkerEntity w, UUID owner, Item item, int n) {
        int l = level(owner, w.faction());
        String race = race(w.faction());
        var r = w.getRandom();
        double k = n * (on() ? more(race, l) * Trees.get(race, Trees.WORKER, Trees.Effect.CARRY, l) : 1);
        n = (int) k + (r.nextDouble() < k - (int) k ? 1 : 0);
        if (!on() || owner == null) { DowWorld.store(s, owner, item, n); return; }
        int roll = r.nextInt(100);
        boolean tyr = race.equals("tyranids"), dae = race.equals("daemons"), ork = race.equals("orks"), nec = race.equals("necrons");
        if (item == Items.COBBLESTONE && roll >= 40) item = STONES[r.nextInt(l >= 2 ? STONES.length : 5)];
        if (item == Items.IRON_INGOT) {
            if (l >= 5 && roll < 8) { item = Items.DIAMOND; n = 1; }
            else if (l >= 5 && roll < 12 && !tyr && !dae) { item = Items.EMERALD; n = 1 + r.nextInt(2); }
            else if ((l >= 4 && !dae || l >= 5 || nec && l >= 3) && roll < 24) item = Items.GOLD_INGOT;
            else if ((l >= 4 && !dae || l >= 5) && roll < 36) { item = Items.REDSTONE; n *= 4; }
            else if (l >= 4 && roll < 42 && !tyr && !dae && !ork) { item = Items.LAPIS_LAZULI; n *= 3; }
            else if (l >= 3 && roll < 50) { item = Items.COPPER_INGOT; n *= 2; }
        } else if (item == Items.COBBLESTONE || java.util.Arrays.asList(STONES).contains(item)) {
            if (nec && l >= 4 && roll < (l >= 5 ? 40 : 20)) { item = r.nextInt(4) == 0 ? Items.GOLD_INGOT : r.nextInt(3) == 0 ? Items.COAL : Items.IRON_INGOT; n = Math.max(1, n / 3); }
            else if (l >= 5 && roll < 10) { item = Items.OBSIDIAN; n = 2; }
            else if (l >= 3 && roll < 22) { item = Items.CLAY_BALL; n *= 2; }
            else if (l >= 2 && roll < 36) item = r.nextBoolean() ? Items.SAND : Items.GRAVEL;
        }
        DowWorld.store(s, owner, item, Math.max(1, n));
        land(s, w, owner);
        if (l > 0 && !Set.of(Items.IRON_INGOT, Items.COBBLESTONE, Items.COAL).contains(item) && !java.util.Arrays.asList(STONES).contains(item) && !Registries.ITEM.getId(item).getPath().contains("log") && s.getPlayerManager().getPlayer(owner) instanceof ServerPlayerEntity p) p.sendMessage(Text.literal("Your workers found " + n + " " + item.getName().getString() + ".").formatted(Formatting.GREEN), true);
    }

    /** With every load, perhaps something of the biome the Headquarters stands in. */
    private static void land(MinecraftServer s, WorkerEntity w, UUID owner) {
        if (!Match.settings().on(WorldOption.BIOME_GATHER)) return;
        DowState.Choice c = DowWorld.state(s).choices.get(owner);
        if (c == null || c.hq == null || !(w.getWorld() instanceof ServerWorld sw)) return;
        String biome = sw.getBiome(c.hq).getKey().map(k -> k.getValue().getPath()).orElse("");
        for (Trees.Biome b : Trees.land(biome)) if (w.getRandom().nextInt(100) < b.chance()) DowWorld.store(s, owner, b.item(), b.n());
    }

    // ---- once a second

    static void tick(MinecraftServer s, ServerWorld w, DowState st) {
        if (!on()) return;
        long now = w.getTime();
        Map<UUID, List<WorkerEntity>> crews = new HashMap<>();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WORKER && r.owner != null && r.live instanceof WorkerEntity k && k.isAlive() && k.getWorld() == w) crews.computeIfAbsent(r.owner, x -> new ArrayList<>()).add(k);
        for (var e : crews.entrySet()) {
            UUID o = e.getKey();
            DowState.Choice c = st.choices.get(o);
            if (c == null || c.hq == null) continue;
            int l = level(o, c.faction);
            if (l <= 0) continue;
            String race = race(c.faction);
            List<WorkerEntity> crew = e.getValue();
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(o);
            boolean beat = now - last.getOrDefault(o, -9999L) >= 100 || now < last.getOrDefault(o, 0L);
            if (beat) last.put(o, now);
            if (beat && (!race.equals("tyranids") && !race.equals("daemons") || l >= 3)) sweep(w, c, crew, race, l);
            if (!beat) continue;
            if (l >= 2 && (race.equals("eldar") || l >= 5) && !Set.of("necrons", "orks", "tyranids", "daemons").contains(race)) for (WorkerEntity k : crew) grow(w, k, race.equals("eldar") ? 6 + l * 2 : 8);
            if (race.equals("eldar") && l >= 4) for (WorkerEntity k : crew) step(w, k);
            if (race.equals("sisters")) Elements.dismantle(w, crew, c);
            double tick = 5 / 60.0; // minutes since the last beat
            switch (race) {
                case "tyranids" -> { if (!Biomass.has(s, o)) pay(c, o, crew.size() * (l >= 5 ? 24 : l >= 2 ? 12 : 6) * tick, false); for (WorkerEntity k : crew) if (w.random.nextInt(3) == 0 && turn(w, k, false)) Biomass.feed(s, o, Biomass.GRASS); }
                case "daemons" -> {
                    if (l >= 2) { pay(c, o, crew.size() * (l >= 5 ? 24 : 6) * tick, true); for (WorkerEntity k : crew) if (w.random.nextInt(3) == 0) turn(w, k, true); }
                    if (p != null && now / 100 % (l >= 3 ? 12 : 24) == 0) Stock.gift(p, Math.max(1, crew.size() / 2));
                    if (l >= 4 && p != null && now - rites.getOrDefault(o, now - 6000) >= (l >= 5 ? 6000 : 12000)) { rites.put(o, now); rite(p, c); }
                }
                case "dark_eldar" -> {
                    if (l >= 3 && p != null && now / 100 % (l >= 5 ? 12 : 24) == 0) Stock.gift(p, (int) Math.max(1, Math.round(crew.size() / 2.0 * Trees.get(race, Trees.WORKER, Trees.Effect.SOULS, l))));
                    if (l >= 4) raid(s, w, st, c, o, p, l >= 5, now);
                    if (l >= 4) Deeds.orbs(w, crew, o);
                }
                case "orks" -> {
                    if (l >= 3) raid(s, w, st, c, o, p, l >= 5, now);
                    if (l >= 4 && now / 100 % 24 == 0) put(w, c, new ItemStack(Items.COOKED_PORKCHOP, Math.min(16, 1 + crew.size())));
                }
                default -> {}
            }
        }
        if (now % 400 < 20) sort(w);
    }

    private static void pay(DowState.Choice c, UUID o, double n, boolean power) {
        double k = owed.merge(o, n * (Income.slow(DowWorld.state(Match.server())) ? 0.4 : 1), Double::sum);
        int whole = (int) k;
        owed.put(o, k - whole);
        if (power) c.bankPow += whole; else c.bankReq += whole;
    }

    /** Things on the ground go into the chests near the Headquarters; a free worker fetches them. */
    private static void sweep(ServerWorld w, DowState.Choice c, List<WorkerEntity> crew, String race, int l) {
        if (chests(w, c.hq).isEmpty()) return;
        List<ItemEntity> lie = new ArrayList<>();
        int far = (int) Math.max(24, Trees.get(race, Trees.WORKER, Trees.Effect.LOOT, l));
        for (WorkerEntity k : crew) for (ItemEntity i : w.getEntitiesByClass(ItemEntity.class, k.getBoundingBox().expand(far, 8, far), x -> x.isAlive() && x.age > 300 && !lie.contains(x))) lie.add(i);
        java.util.Set<WorkerEntity> sent = new java.util.HashSet<>();
        int n = 0;
        for (ItemEntity i : lie) {
            WorkerEntity k = crew.stream().filter(x -> !sent.contains(x)).min(Comparator.comparingDouble(x -> x.squaredDistanceTo(i))).orElse(null);
            if (k == null || n++ > 12) return;
            if (k.squaredDistanceTo(i) < 9 || race.equals("eldar") && k.squaredDistanceTo(i) < 400) {
                ItemStack rest = put(w, c, i.getStack());
                w.spawnParticles(ParticleTypes.POOF, i.getX(), i.getY() + 0.2, i.getZ(), 4, 0.1, 0.1, 0.1, 0.01);
                if (rest.isEmpty()) i.discard(); else i.setStack(rest);
            } else if (k.getNavigation().isIdle()) { sent.add(k); k.getNavigation().startMovingTo(i.getX(), i.getY(), i.getZ(), 1.1); }
        }
    }

    private static List<Inventory> chests(ServerWorld w, BlockPos at) { return Provisions.chests(w, at, 24); }

    /** What doesn't fit comes back. */
    private static ItemStack put(ServerWorld w, DowState.Choice c, ItemStack s) {
        ItemStack left = s.copy();
        List<Inventory> l = chests(w, c.hq);
        // first where the same thing lies already
        for (int round = 0; round < 2 && !left.isEmpty(); round++) for (Inventory i : l) {
            boolean same = false;
            for (int k = 0; k < i.size(); k++) same |= i.getStack(k).isOf(left.getItem());
            if (round == 0 && !same) continue;
            left = into(i, left);
            if (left.isEmpty()) break;
        }
        return left;
    }

    static ItemStack into(Inventory i, ItemStack s) {
        for (int round = 0; round < 2; round++) for (int k = 0; k < i.size() && !s.isEmpty(); k++) {
            ItemStack h = i.getStack(k);
            if (round == 0 ? h.isEmpty() || !ItemStack.areItemsAndComponentsEqual(h, s) : !h.isEmpty()) continue;
            if (!i.isValid(k, s)) continue;
            int room = Math.min(i.getMaxCountPerStack(), s.getMaxCount()) - h.getCount(), n = Math.min(room, s.getCount());
            if (n <= 0) continue;
            if (h.isEmpty()) i.setStack(k, s.split(n)); else { h.increment(n); s.decrement(n); }
            i.markDirty();
        }
        return s;
    }

    /** Tidy storage: in marked areas every kind of thing goes to the chest that has most of it, and stacks are filled up. */
    private static void sort(ServerWorld w) {
        if (Plans.get() == null) return;
        for (Plan p : Plans.get().all()) {
            if (p.kind != Plan.Kind.SORT || p.paused) continue;
            BlockPos lo = p.from, hi = p.to;
            if (!w.isChunkLoaded(lo) || !w.isChunkLoaded(hi)) continue;
            List<Inventory> l = new ArrayList<>();
            for (BlockPos q : BlockPos.iterate(lo.getX(), lo.getY() - 3, lo.getZ(), hi.getX(), hi.getY() + 8, hi.getZ())) {
                var b = w.getBlockEntity(q);
                if (b instanceof net.minecraft.block.entity.ChestBlockEntity || b instanceof net.minecraft.block.entity.BarrelBlockEntity) l.add((Inventory) b);
            }
            if (l.size() < 2) continue;
            // nobody moves things while somebody looks into the chest
            if (w.getPlayers().stream().anyMatch(x -> x.currentScreenHandler != x.playerScreenHandler && x.squaredDistanceTo(p.middle().toCenterPos()) < 40 * 40)) continue;
            Map<Item, int[]> have = new HashMap<>();
            for (int i = 0; i < l.size(); i++) for (int k = 0; k < l.get(i).size(); k++) { ItemStack s = l.get(i).getStack(k); if (!s.isEmpty()) have.computeIfAbsent(s.getItem(), x -> new int[l.size()])[i] += s.getCount(); }
            int moved = 0;
            for (int i = 0; i < l.size() && moved < 12; i++) for (int k = 0; k < l.get(i).size() && moved < 12; k++) {
                ItemStack s = l.get(i).getStack(k);
                if (s.isEmpty()) continue;
                int[] n = have.get(s.getItem());
                int best = i;
                for (int j = 0; j < n.length; j++) if (n[j] > n[best]) best = j;
                if (best == i) continue;
                int was = s.getCount();
                ItemStack rest = into(l.get(best), s.copy());
                if (rest.getCount() == was) continue;
                n[i] -= was - rest.getCount(); n[best] += was - rest.getCount();
                l.get(i).setStack(k, rest);
                l.get(i).markDirty();
                moved++;
            }
        }
    }

    /** Crops and saplings near him grow a little. */
    private static void grow(ServerWorld w, WorkerEntity k, int tries) {
        for (int i = 0; i < tries; i++) {
            int x = k.getBlockX() + w.random.nextInt(25) - 12, z = k.getBlockZ() + w.random.nextInt(25) - 12;
            for (int y = k.getBlockY() + 3; y > k.getBlockY() - 4; y--) {
                BlockPos p = new BlockPos(x, y, z);
                BlockState s = w.getBlockState(p);
                if (!(s.getBlock() instanceof CropBlock || s.getBlock() instanceof SaplingBlock || s.getBlock() instanceof net.minecraft.block.StemBlock) || !(s.getBlock() instanceof Fertilizable f) || !f.isFertilizable(w, p, s)) continue;
                f.grow(w, w.random, p, s);
                w.spawnParticles(ParticleTypes.HAPPY_VILLAGER, x + 0.5, y + 0.6, z + 0.5, 3, 0.3, 0.2, 0.3, 0);
                break;
            }
        }
    }

    /** Eldar: a long way is one step. */
    private static void step(ServerWorld w, WorkerEntity k) {
        var to = k.getNavigation().getTargetPos();
        if (k.getNavigation().isIdle() || to == null || to.getSquaredDistance(k.getPos()) < 24 * 24 || !w.isChunkLoaded(to)) return;
        w.spawnParticles(ParticleTypes.END_ROD, k.getX(), k.getY() + 1, k.getZ(), 12, 0.3, 0.6, 0.3, 0.02);
        BlockPos at = DowWorld.surface(w, to.getX(), to.getZ());
        if (Math.abs(at.getY() - to.getY()) > 6) return;
        k.requestTeleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        w.spawnParticles(ParticleTypes.END_ROD, k.getX(), k.getY() + 1, k.getZ(), 12, 0.3, 0.6, 0.3, 0.02);
    }

    /** Tyranids eat the grass, Daemons corrupt it. Only bare natural ground, never what somebody built. */
    private static boolean turn(ServerWorld w, WorkerEntity k, boolean warp) {
        int x = k.getBlockX() + w.random.nextInt(13) - 6, z = k.getBlockZ() + w.random.nextInt(13) - 6;
        BlockPos p = w.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z)).down();
        BlockState s = w.getBlockState(p);
        if (!s.isOf(Blocks.GRASS_BLOCK) && !(warp && (s.isOf(Blocks.DIRT) || s.isOf(Blocks.COARSE_DIRT)))) return false;
        w.setBlockState(p, warp ? (w.random.nextInt(8) == 0 ? Blocks.SOUL_SOIL : w.random.nextInt(3) == 0 ? Blocks.CRIMSON_NYLIUM : Blocks.NETHERRACK).getDefaultState() : (w.random.nextInt(3) == 0 ? Blocks.MYCELIUM : Blocks.COARSE_DIRT).getDefaultState());
        BlockState up = w.getBlockState(p.up());
        if (up.isIn(BlockTags.FLOWERS) || up.isOf(Blocks.SHORT_GRASS) || up.isOf(Blocks.TALL_GRASS)) w.breakBlock(p.up(), false);
        return true;
    }

    private static final Item[] POOR = {Items.IRON_INGOT, Items.COAL, Items.BREAD, Items.OAK_LOG, Items.COPPER_INGOT, Items.ARROW, Items.LEATHER, Items.GOLD_NUGGET}, RICH = {Items.DIAMOND, Items.GOLD_INGOT, Items.IRON_BLOCK, Items.EMERALD, Items.REDSTONE_BLOCK, Items.GOLDEN_APPLE, Items.ENDER_PEARL, Items.LAPIS_BLOCK};

    /** Somebody slips into the nearest enemy base and comes back with full hands. */
    private static void raid(MinecraftServer s, ServerWorld w, DowState st, DowState.Choice c, UUID o, ServerPlayerEntity p, boolean rich, long now) {
        if (p == null || now - raids.getOrDefault(o, now - 2400) < 4800) return;
        DowState.Base from = st.bases.stream().filter(b -> !b.defeated && b.faction != c.faction && !Teams.allied(b.faction, c.faction)).min(Comparator.comparingDouble(b -> b.pos.getSquaredDistance(c.hq))).orElse(null);
        if (from == null) return;
        raids.put(o, now);
        Item[] l = rich && w.random.nextInt(3) > 0 ? RICH : POOR;
        Item i = l[w.random.nextInt(l.length)];
        int n = rich && l == RICH ? 1 + w.random.nextInt(3) : 2 + w.random.nextInt(5), req = rich ? 80 : 30;
        put(w, c, new ItemStack(i, n));
        c.bankReq += req;
        p.sendMessage(Text.literal("One of your workers came back from the " + DowWorld.armyLabel(from.faction, from.army) + " with " + n + " " + i.getName().getString() + " and " + req + " Requisition.").formatted(Formatting.GOLD), false);
    }

    /** Lesser daemons step out at the Headquarters. */
    private static void rite(ServerPlayerEntity p, DowState.Choice c) {
        if (Match.squadsUsed(c.faction) >= Match.squadCap(c.faction, false)) return;
        List<Sheets.RoleRow> l = Sheets.ROLES.stream().filter(r -> r.faction().equals("daemons") && r.id().matches(".*(horror|bloodletter|daemonette|plaguebearer|nurgling|fury|furies).*")).toList();
        if (l.isEmpty()) return;
        Sheets.RoleRow r = l.get(p.getRandom().nextInt(l.size()));
        DowWorld.spawnSquad(p, c, c.faction, r, c.hq.add(10, 0, 6));
        p.sendMessage(Text.literal("The rite is done: daemons step out at your Headquarters.").formatted(Formatting.GOLD), false);
    }

    /** Somebody died or something was wrecked near the land of Orks or Tyranids. */
    public static void fell(net.minecraft.entity.LivingEntity dead) {
        if (!on() || Match.server() == null || dead.getWorld() != Match.server().getOverworld()) return;
        boolean wreck = dead instanceof StructureEntity || dead instanceof gg.dowcraft.entity.VehicleEntity, man = dead instanceof gg.dowcraft.entity.WarriorEntity;
        if (!wreck && !man) return;
        for (var e : DowWorld.state(Match.server()).choices.entrySet()) {
            DowState.Choice c = e.getValue();
            String race = race(c.faction);
            int l = race.equals("orks") || race.equals("tyranids") ? level(e.getKey(), c.faction) : 0;
            if (l == 0 || !Zone.has(Match.server(), e.getKey(), dead.getBlockPos())) continue;
            int n = race.equals("orks") ? wreck ? l >= 2 ? 40 : 10 : Bodies.on() ? 0 : 3 : l >= 4 ? wreck ? 25 : 5 : 0;
            c.bankReq += n;
        }
    }
}
