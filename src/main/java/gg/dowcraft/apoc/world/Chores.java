package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BrewingStandBlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.CatEntity;
import net.minecraft.entity.passive.SheepEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.passive.WolfEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potions;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.SingleStackRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.village.TradeOffer;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.WorldChunk;

/**
 * The jobs themselves (worker rework, section 2). Each is one method asked once a second for a worker on that job (see Jobs).
 * They work around the first Headquarters, out of and into the chests and barrels within 24 blocks of it.
 */
final class Chores {
    private static final Map<String, Long> due = new HashMap<>();
    private static final Map<UUID, BlockPos> goal = new HashMap<>();
    private static final Map<UUID, List<ItemStack>> load = new HashMap<>();
    private static final Map<BlockPos, Integer> ring = new HashMap<>(), sites = new HashMap<>();

    private Chores() {}

    static void register(Map<String, Jobs.Doer> m) {
        m.put("light", Chores::light); m.put("storage", Chores::storage); m.put("cook", Chores::cook); m.put("breed", Chores::breed); m.put("guide", Chores::guide);
        m.put("moat", Chores::moat); m.put("carry", Chores::carry); m.put("caves", Chores::caves); m.put("mend", Chores::mend); m.put("trade", Chores::trade); m.put("brew", Chores::brew); m.put("bodies", Chores::bodies);
    }

    static void clear() { due.clear(); goal.clear(); load.clear(); ring.clear(); sites.clear(); }
    static void forget(UUID id) { goal.remove(id); List<ItemStack> l = load.remove(id); }

    // ---- shared

    /** True once every so many ticks for this worker and this thing; faster with better tools. */
    private static boolean every(ServerWorld w, WorkerEntity k, String what, int ticks) {
        String key = k.getUuid() + what;
        long now = w.getTime(), at = due.getOrDefault(key, -1L);
        if (at < 0 || at > now + 100000) { due.put(key, now + Math.round(ticks / Jobs.pace(k))); return false; }
        if (now < at) return false;
        due.put(key, now + Math.round(ticks / Jobs.pace(k)));
        return true;
    }

    /** Walks there; true when he stands within reach. */
    private static boolean go(WorkerEntity k, BlockPos to, double reach) {
        if (k.squaredDistanceTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5) <= reach * reach) { k.getNavigation().stop(); k.getLookControl().lookAt(to.getX() + 0.5, to.getY() + 0.5, to.getZ() + 0.5); return true; }
        if (k.getNavigation().isIdle()) k.getNavigation().startMovingTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 1);
        return false;
    }

    private static <T extends BlockEntity> List<T> blocks(ServerWorld w, BlockPos at, int r, Class<T> kind) {
        List<T> l = new ArrayList<>();
        Box b = new Box(at).expand(r, 12, r);
        for (int x = at.getX() - r >> 4; x <= at.getX() + r >> 4; x++) for (int z = at.getZ() - r >> 4; z <= at.getZ() + r >> 4; z++) {
            WorldChunk c = w.getChunkManager().getWorldChunk(x, z);
            if (c == null) continue;
            for (BlockEntity e : List.copyOf(c.getBlockEntities().values())) if (kind.isInstance(e) && b.contains(e.getPos().toCenterPos())) l.add(kind.cast(e));
        }
        return l;
    }

    /** Chests and barrels near a place. */
    static List<Inventory> chests(ServerWorld w, BlockPos at, int r) {
        List<Inventory> l = new ArrayList<>();
        for (BlockEntity e : blocks(w, at, r, BlockEntity.class)) if (e instanceof ChestBlockEntity || e instanceof BarrelBlockEntity) l.add((Inventory) e);
        return l;
    }

    private static int count(List<Inventory> l, Predicate<ItemStack> what) { int n = 0; for (Inventory i : l) for (int k = 0; k < i.size(); k++) if (what.test(i.getStack(k))) n += i.getStack(k).getCount(); return n; }

    /** Takes up to n of the first kind of thing that fits; empty when there is none. */
    private static ItemStack take(List<Inventory> l, Predicate<ItemStack> what, int n) {
        ItemStack got = ItemStack.EMPTY;
        for (Inventory i : l) for (int k = 0; k < i.size() && got.getCount() < n; k++) {
            ItemStack s = i.getStack(k);
            if (s.isEmpty() || !what.test(s) || !got.isEmpty() && !ItemStack.areItemsAndComponentsEqual(s, got)) continue;
            int m = Math.min(n - got.getCount(), s.getCount());
            if (got.isEmpty()) got = s.split(m); else { got.increment(m); s.decrement(m); }
            i.markDirty();
        }
        return got;
    }

    /** Into the chests; what finds no room drops at his feet. */
    private static void give(ServerWorld w, WorkerEntity k, List<Inventory> l, ItemStack s) {
        for (Inventory i : l) { if (s.isEmpty()) return; s = Workers.into(i, s); }
        if (!s.isEmpty()) k.dropStack(s);
    }

    private static String race(WorkerEntity k) { return k.faction() < 0 ? "" : Sheets.FACTIONS.get(k.faction()).id(); }

    // ---- light up areas

    /** A torch where it is dark within 28 blocks of the Headquarters. The torches come out of your chests (or 1 coal and 1 stick make 4). */
    private static String light(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        BlockPos to = goal.get(k.getUuid());
        if (to == null) {
            if (!every(w, k, "look", 60)) return "looking for dark places";
            for (int i = 0; i < 24 && to == null; i++) {
                BlockPos p = w.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, c.hq.add(w.random.nextInt(57) - 28, 0, w.random.nextInt(57) - 28));
                if (w.getBlockState(p).isAir() && w.getBlockState(p.down()).isSideSolidFullSquare(w, p.down(), net.minecraft.util.math.Direction.UP) && w.getLightLevel(LightType.BLOCK, p) < 4 && w.getFluidState(p).isEmpty()) to = p;
            }
            if (to == null) return "everything is lit";
            goal.put(k.getUuid(), to);
        }
        if (!go(k, to, 3)) return "lighting up the land";
        goal.remove(k.getUuid());
        // a computer army's workers bring their own
        if (Jobs.computer(k.owner())) { if (w.getBlockState(to).isAir()) { w.setBlockState(to, Blocks.TORCH.getDefaultState()); k.swingHand(Hand.MAIN_HAND); } return "lighting up the land"; }
        List<Inventory> l = chests(w, c.hq, 24);
        ItemStack torch = take(l, s -> s.isOf(Items.TORCH), 1);
        if (torch.isEmpty() && count(l, s -> s.isOf(Items.STICK)) > 0) {
            ItemStack coal = take(l, s -> s.isOf(Items.COAL) || s.isOf(Items.CHARCOAL), 1);
            if (!coal.isEmpty()) { take(l, s -> s.isOf(Items.STICK), 1); give(w, k, l, new ItemStack(Items.TORCH, 3)); torch = new ItemStack(Items.TORCH); }
        }
        if (torch.isEmpty()) return "out of torches (put torches, or coal and sticks, into your chests)";
        if (w.getBlockState(to).isAir()) { w.setBlockState(to, Blocks.TORCH.getDefaultState()); k.swingHand(Hand.MAIN_HAND); } else give(w, k, l, torch);
        return "lighting up the land";
    }

    // ---- organize storage

    private static String storage(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        List<Inventory> l = chests(w, c.hq, 24);
        if (l.size() < 2) return "needs two chests near the Headquarters";
        BlockPos at = ((BlockEntity) l.get((int) (w.getTime() / 200 % l.size()))).getPos();
        if (!go(k, at, 4)) return "tidying the chests";
        if (!every(w, k, "tidy", 100)) return "tidying the chests";
        if (w.getPlayers().stream().anyMatch(x -> x.currentScreenHandler != x.playerScreenHandler && x.squaredDistanceTo(at.toCenterPos()) < 40 * 40)) return "waiting until you close the chest";
        Map<Item, int[]> have = new HashMap<>();
        for (int i = 0; i < l.size(); i++) for (int j = 0; j < l.get(i).size(); j++) { ItemStack s = l.get(i).getStack(j); if (!s.isEmpty()) have.computeIfAbsent(s.getItem(), x -> new int[l.size()])[i] += s.getCount(); }
        int moved = 0;
        for (int i = 0; i < l.size() && moved < 8; i++) for (int j = 0; j < l.get(i).size() && moved < 8; j++) {
            ItemStack s = l.get(i).getStack(j);
            if (s.isEmpty()) continue;
            int[] n = have.get(s.getItem());
            int best = i;
            for (int q = 0; q < n.length; q++) if (n[q] > n[best]) best = q;
            if (best == i) continue;
            int was = s.getCount();
            ItemStack rest = Workers.into(l.get(best), s.copy());
            if (rest.getCount() == was) continue;
            n[i] -= was - rest.getCount(); n[best] += was - rest.getCount();
            l.get(i).setStack(j, rest); l.get(i).markDirty();
            moved++;
        }
        if (moved > 0) k.swingHand(Hand.MAIN_HAND);
        return "tidying the chests";
    }

    // ---- cook and smelt

    private static boolean smelts(ServerWorld w, AbstractFurnaceBlockEntity f, ItemStack s) {
        // only food and raw ore: nobody wants his logs, sand or old tools in the furnace
        String id = Registries.ITEM.getId(s.getItem()).getPath();
        if (s.isEmpty() || !s.contains(DataComponentTypes.FOOD) && !id.startsWith("raw_") && !id.endsWith("_ore")) return false;
        RecipeType<? extends net.minecraft.recipe.AbstractCookingRecipe> t = f instanceof net.minecraft.block.entity.SmokerBlockEntity ? RecipeType.SMOKING : f instanceof net.minecraft.block.entity.BlastFurnaceBlockEntity ? RecipeType.BLASTING : RecipeType.SMELTING;
        return w.getRecipeManager().getFirstMatch(t, new SingleStackRecipeInput(s), w).isPresent();
    }

    private static String cook(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        List<AbstractFurnaceBlockEntity> fs = blocks(w, c.hq, 24, AbstractFurnaceBlockEntity.class);
        if (fs.isEmpty()) return "needs a furnace near the Headquarters";
        AbstractFurnaceBlockEntity f = fs.get((int) (w.getTime() / 160 % fs.size()));
        if (!go(k, f.getPos(), 4)) return "tending the furnaces";
        if (!every(w, k, "cook", 60)) return "tending the furnaces";
        List<Inventory> l = chests(w, c.hq, 24);
        if (!f.getStack(2).isEmpty()) { give(w, k, l, f.removeStack(2)); k.swingHand(Hand.MAIN_HAND); }
        if (f.getStack(0).isEmpty()) { ItemStack in = take(l, s -> smelts(w, f, s), 16); if (!in.isEmpty()) { f.setStack(0, in); k.swingHand(Hand.MAIN_HAND); } }
        if (f.getStack(1).isEmpty() && !f.getStack(0).isEmpty()) { ItemStack fuel = take(l, s -> s.isOf(Items.COAL) || s.isOf(Items.CHARCOAL), 4); if (fuel.isEmpty()) fuel = take(l, s -> s.isIn(ItemTags.LOGS) || s.isIn(ItemTags.PLANKS), 8); if (!fuel.isEmpty()) f.setStack(1, fuel); else return "out of fuel (coal or wood in your chests)"; }
        f.markDirty();
        return "tending the furnaces";
    }

    // ---- animals

    private static String breed(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        if (!every(w, k, "herd", 100)) return "looking after the animals";
        List<AnimalEntity> all = w.getEntitiesByClass(AnimalEntity.class, new Box(c.hq).expand(32, 12, 32), x -> x.isAlive());
        if (all.isEmpty()) return "no animals near the Headquarters";
        List<Inventory> l = chests(w, c.hq, 24);
        for (AnimalEntity a : all) {
            if (a instanceof SheepEntity s && s.isShearable()) { if (!go(k, a.getBlockPos(), 4)) return "going to shear"; s.sheared(SoundCategory.NEUTRAL); k.swingHand(Hand.MAIN_HAND); return "shearing"; }
            if (a instanceof TameableEntity t && !t.isTamed() && (a instanceof WolfEntity || a instanceof CatEntity) && w.getServer().getPlayerManager().getPlayer(k.owner()) != null) {
                boolean wolf = a instanceof WolfEntity;
                if (count(l, s -> wolf ? s.isOf(Items.BONE) : s.isOf(Items.COD) || s.isOf(Items.SALMON)) == 0) continue;
                if (!go(k, a.getBlockPos(), 4)) return "going to tame";
                take(l, s -> wolf ? s.isOf(Items.BONE) : s.isOf(Items.COD) || s.isOf(Items.SALMON), 1);
                if (w.random.nextInt(3) == 0) { t.setOwner(w.getServer().getPlayerManager().getPlayer(k.owner())); w.sendEntityStatus(t, (byte) 7); }
                return "taming";
            }
        }
        for (AnimalEntity a : all) {
            if (a.isBaby() || a.getBreedingAge() != 0 || a.isInLove() || a instanceof TameableEntity) continue;
            long kin = all.stream().filter(x -> x.getType() == a.getType()).count();
            if (kin >= 12) continue;
            AnimalEntity mate = all.stream().filter(x -> x != a && x.getType() == a.getType() && !x.isBaby() && x.getBreedingAge() == 0 && !x.isInLove() && x.squaredDistanceTo(a) < 100).findFirst().orElse(null);
            if (mate == null || count(l, a::isBreedingItem) < 2) continue;
            if (!go(k, a.getBlockPos(), 5)) return "going to feed";
            take(l, a::isBreedingItem, 2);
            a.lovePlayer(null); mate.lovePlayer(null);
            k.swingHand(Hand.MAIN_HAND);
            return "breeding";
        }
        return "looking after the animals";
    }

    /** Strays 24 to 72 blocks out are led to the Headquarters. */
    private static String guide(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        AnimalEntity a = w.getEntitiesByClass(AnimalEntity.class, new Box(c.hq).expand(72, 16, 72), x -> x.isAlive() && !(x instanceof TameableEntity t && t.isTamed()) && !x.isLeashed() && !c.hq.isWithinDistance(x.getBlockPos(), 24)).stream().min(Comparator.comparingDouble(x -> x.squaredDistanceTo(k))).orElse(null);
        if (a == null) return "no strays";
        if (k.squaredDistanceTo(a) > 36) { if (k.getNavigation().isIdle() || w.getTime() % 60 < 20) k.getNavigation().startMovingTo(a, 1.1); return "going after a stray"; }
        a.getNavigation().startMovingTo(c.hq.getX() + 6.5, c.hq.getY(), c.hq.getZ() + 6.5, 1.25);
        if (k.getNavigation().isIdle()) k.getNavigation().startMovingTo(c.hq.getX() + 6.5, c.hq.getY(), c.hq.getZ() + 6.5, 1);
        return "leading a stray home";
    }

    // ---- moat: a ditch two deep in a ring 24 blocks around the Headquarters, with a bridge left on each side

    private static String moat(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        int i = ring.getOrDefault(c.hq, 0), n = 152;
        for (int tries = 0; tries < n; tries++, i++) {
            double a = (i % n) * 2 * Math.PI / n;
            int x = c.hq.getX() + (int) Math.round(Math.cos(a) * 24), z = c.hq.getZ() + (int) Math.round(Math.sin(a) * 24);
            if (Math.abs(x - c.hq.getX()) <= 1 || Math.abs(z - c.hq.getZ()) <= 1) continue;
            BlockPos top = w.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z)).down();
            BlockPos dig = null;
            int depth = i / n % 2;
            if (depth == 0 && earth(w, top) && w.getBlockState(top.north()).isOpaque() == w.getBlockState(top.south()).isOpaque() && !lower(w, top)) dig = top;
            if (depth == 1 && lower(w, top) && earth(w, top)) dig = top;
            if (dig == null) continue;
            ring.put(c.hq, i);
            if (!go(k, dig.up(), 4.5)) return "digging the moat";
            if (!every(w, k, "dig", 30)) return "digging the moat";
            BlockState s = w.getBlockState(dig);
            Item drop = s.getBlock().asItem();
            w.breakBlock(dig, false);
            if (drop != Items.AIR && !Jobs.computer(k.owner())) DowWorld.store(w.getServer(), k.owner(), s.isOf(Blocks.GRASS_BLOCK) ? Items.DIRT : s.isOf(Blocks.STONE) ? Items.COBBLESTONE : drop, 1);
            k.swingHand(Hand.MAIN_HAND);
            return "digging the moat";
        }
        if (i < 2 * n) { ring.put(c.hq, n); return "digging the moat"; }
        return "the moat is done";
    }

    private static boolean earth(ServerWorld w, BlockPos p) { BlockState s = w.getBlockState(p); return !s.isAir() && s.getFluidState().isEmpty() && s.getHardness(w, p) >= 0 && s.getHardness(w, p) <= 3 && w.getBlockEntity(p) == null && gg.dowcraft.apoc.plan.Design.allowed(s); }
    /** Already one deep here: the ground lies below both its neighbours across the ring. */
    private static boolean lower(ServerWorld w, BlockPos top) {
        int around = 0, n = 0;
        for (int dx = -3; dx <= 3; dx += 3) for (int dz = -3; dz <= 3; dz += 3) if (dx != 0 || dz != 0) { around += w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, top.getX() + dx, top.getZ() + dz) - 1; n++; }
        return top.getY() < Math.round(around / (float) n) - 0.5 && top.getY() >= Math.round(around / (float) n) - 2;
    }

    // ---- carry: from the chests at your other Headquarters to the chests at the first

    private static String carry(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        List<ItemStack> hold = load.get(k.getUuid());
        if (hold != null && !hold.isEmpty()) {
            if (!go(k, c.hq.add(3, 0, 3), 6)) return "carrying things home";
            List<Inventory> l = chests(w, c.hq, 24);
            for (ItemStack s : hold) give(w, k, l, s);
            load.remove(k.getUuid());
            return "unloading";
        }
        for (BlockPos b : c.bases) {
            if (b.equals(c.hq) || b.isWithinDistance(c.hq, 48)) continue;
            List<Inventory> l = chests(w, b, 16);
            if (count(l, s -> !s.isEmpty()) == 0) continue;
            if (!go(k, b.add(3, 0, 3), 6)) return "going to the far chests";
            List<ItemStack> got = new ArrayList<>();
            for (int i = 0; i < 4 + step; i++) { ItemStack s = take(l, x -> !x.isEmpty(), 64); if (!s.isEmpty()) got.add(s); }
            load.put(k.getUuid(), got);
            return "loading";
        }
        return "nothing to carry (it brings what lies in chests at your other Headquarters)";
    }

    // ---- cave bases: a chest, a crafting table, a furnace and a torch in a cave under your land

    private static String caves(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        if (sites.getOrDefault(c.hq, 0) >= 3) return "three cave bases stand";
        BlockPos to = goal.get(k.getUuid());
        if (to == null) {
            if (!every(w, k, "cave", 100)) return "looking for a cave";
            for (int i = 0; i < 40 && to == null; i++) {
                int x = c.hq.getX() + w.random.nextInt(81) - 40, z = c.hq.getZ() + w.random.nextInt(81) - 40, top = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                for (int y = top - 8; y > Math.max(w.getBottomY() + 4, top - 50) && to == null; y--) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (w.getBlockState(p).isAir() && w.getBlockState(p.up()).isAir() && w.getBlockState(p.down()).isOpaque() && w.getLightLevel(LightType.SKY, p) == 0 && room(w, p) && blocks(w, p, 12, ChestBlockEntity.class).isEmpty()) to = p;
                }
            }
            if (to == null) return "found no cave yet";
            goal.put(k.getUuid(), to);
            due.put(k.getUuid() + "way", w.getTime() + 900);
        }
        // caves are hard to walk into: after 45 seconds he has found his way
        boolean there = k.squaredDistanceTo(to.toCenterPos()) < 36;
        if (!there && w.getTime() < due.getOrDefault(k.getUuid() + "way", 0L)) { if (k.getNavigation().isIdle()) k.getNavigation().startMovingTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 1); return "on the way to a cave"; }
        goal.remove(k.getUuid());
        List<Inventory> l = chests(w, c.hq, 24);
        if (count(l, s -> s.isIn(ItemTags.LOGS)) < 4 || count(l, s -> s.isIn(ItemTags.STONE_CRAFTING_MATERIALS)) < 8) return "needs 4 logs and 8 cobblestone in your chests";
        take(l, s -> s.isIn(ItemTags.LOGS), 4); take(l, s -> s.isIn(ItemTags.STONE_CRAFTING_MATERIALS), 8);
        if (!there) k.requestTeleport(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
        BlockPos[] at = {to.east(), to.west(), to.south(), to.north()};
        BlockState[] what = {Blocks.CHEST.getDefaultState(), Blocks.CRAFTING_TABLE.getDefaultState(), Blocks.FURNACE.getDefaultState(), Blocks.TORCH.getDefaultState()};
        int put = 0;
        for (BlockPos p : at) if (put < 4 && w.getBlockState(p).isAir() && w.getBlockState(p.down()).isOpaque()) w.setBlockState(p, what[put++]);
        sites.merge(c.hq, 1, Integer::sum);
        if (w.getServer().getPlayerManager().getPlayer(k.owner()) != null) w.getServer().getPlayerManager().getPlayer(k.owner()).sendMessage(net.minecraft.text.Text.literal("Your workers fitted out a cave at " + to.toShortString() + ".").formatted(net.minecraft.util.Formatting.GREEN), false);
        return "fitting out a cave";
    }

    private static boolean room(ServerWorld w, BlockPos p) { int n = 0; for (BlockPos q : new BlockPos[] {p.east(), p.west(), p.south(), p.north()}) if (w.getBlockState(q).isAir() && w.getBlockState(q.down()).isOpaque()) n++; return n == 4; }

    // ---- repair your items: what lies damaged in your chests gets 5% of its life back every 10 seconds

    private static String mend(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        List<Inventory> l = chests(w, c.hq, 24);
        for (Inventory i : l) for (int j = 0; j < i.size(); j++) {
            ItemStack s = i.getStack(j);
            if (s.isEmpty() || !s.isDamageable() || !s.isDamaged()) continue;
            if (!go(k, ((BlockEntity) i).getPos(), 4)) return "going to mend your things";
            if (!every(w, k, "mend", 200)) return "mending " + s.getName().getString();
            s.setDamage(Math.max(0, s.getDamage() - Math.max(1, s.getMaxDamage() / 20)));
            i.markDirty(); k.swingHand(Hand.MAIN_HAND);
            return "mending " + s.getName().getString();
        }
        return "nothing to mend (put damaged tools or armour into your chests)";
    }

    // ---- trade with villages: sells what your chests hold to the nearest villagers, by their own offers

    private static String trade(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        List<Inventory> l = chests(w, c.hq, 24);
        double cheaper = Trees.get(race(k), Trees.WORKER, Trees.Effect.TRADE, step);
        for (VillagerEntity v : w.getEntitiesByClass(VillagerEntity.class, new Box(c.hq).expand(96, 24, 96), x -> x.isAlive() && !x.isBaby())) for (TradeOffer o : v.getOffers()) {
            if (o.isDisabled() || o.getSecondBuyItem().isPresent()) continue;
            ItemStack want = o.getDisplayedFirstBuyItem();
            // they sell their goods for emeralds; emeralds are not spent by themselves
            if (want.isOf(Items.EMERALD)) continue;
            int n = Math.max(1, (int) Math.ceil(want.getCount() * cheaper));
            if (count(l, s -> s.isOf(want.getItem())) < n + 16) continue;
            if (!go(k, v.getBlockPos(), 4)) return "going to the village";
            if (!every(w, k, "deal", 200)) return "trading with a villager";
            take(l, s -> s.isOf(want.getItem()), n);
            load.computeIfAbsent(k.getUuid(), x -> new ArrayList<>()).add(o.getSellItem().copy());
            o.use();
            v.setExperience(v.getExperience() + o.getMerchantExperience());
            k.swingHand(Hand.MAIN_HAND);
            return "trading with a villager";
        }
        List<ItemStack> hold = load.get(k.getUuid());
        if (hold != null && !hold.isEmpty()) {
            if (!go(k, c.hq.add(3, 0, 3), 6)) return "bringing the takings home";
            for (ItemStack s : hold) give(w, k, l, s);
            load.remove(k.getUuid());
            return "unloading";
        }
        return "nothing to sell (it sells what your chests hold more than 16 of, to villagers within 96 blocks)";
    }

    // ---- bodies: the fallen within 64 blocks of the Headquarters are cleared away; each leaves a little bone meal

    private static String bodies(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        if (!Bodies.on()) return "the rule for bodies is off";
        Bodies.Body b = Bodies.nearest(k.getBlockPos(), 64);
        if (b == null || !b.at.isWithinDistance(c.hq, 96)) return "no bodies near";
        if (!go(k, b.at, 3)) return "going to a body";
        if (!every(w, k, "bury", 60)) return "clearing a body away";
        Bodies.remove(b);
        if (!Jobs.computer(k.owner())) DowWorld.store(w.getServer(), k.owner(), Items.BONE_MEAL, 2);
        k.swingHand(Hand.MAIN_HAND);
        return "clearing a body away";
    }

    // ---- brew: water bottles, then nether wart, then one ingredient from your chests; finished potions go back

    private static final Item[] INGREDIENTS = {Items.SUGAR, Items.GLISTERING_MELON_SLICE, Items.MAGMA_CREAM, Items.GOLDEN_CARROT, Items.BLAZE_POWDER, Items.GHAST_TEAR, Items.SPIDER_EYE, Items.RABBIT_FOOT, Items.PUFFERFISH, Items.PHANTOM_MEMBRANE, Items.TURTLE_HELMET};

    private static String brew(ServerWorld w, WorkerEntity k, DowState.Choice c, int step) {
        List<BrewingStandBlockEntity> bs = blocks(w, c.hq, 24, BrewingStandBlockEntity.class);
        if (bs.isEmpty()) return "needs a brewing stand near the Headquarters";
        BrewingStandBlockEntity b = bs.get((int) (w.getTime() / 200 % bs.size()));
        if (!go(k, b.getPos(), 4)) return "going to the brewing stand";
        if (!every(w, k, "brew", 80)) return "brewing";
        List<Inventory> l = chests(w, c.hq, 24);
        var reg = w.getBrewingRecipeRegistry();
        if (b.getStack(4).isEmpty()) { ItemStack fuel = take(l, s -> s.isOf(Items.BLAZE_POWDER), 1); if (!fuel.isEmpty()) b.setStack(4, fuel); }
        if (!b.getStack(3).isEmpty()) return "brewing";
        ItemStack first = ItemStack.EMPTY;
        for (int i = 0; i < 3; i++) if (!b.getStack(i).isEmpty()) first = b.getStack(i);
        if (first.isEmpty()) {
            for (int i = 0; i < 3; i++) { ItemStack water = take(l, s -> s.isOf(Items.POTION) && s.getOrDefault(DataComponentTypes.POTION_CONTENTS, net.minecraft.component.type.PotionContentsComponent.DEFAULT).matches(Potions.WATER), 1); if (!water.isEmpty()) b.setStack(i, water); }
            b.markDirty();
            return b.getStack(0).isEmpty() && b.getStack(1).isEmpty() && b.getStack(2).isEmpty() ? "needs water bottles in your chests" : "brewing";
        }
        var is = first.getOrDefault(DataComponentTypes.POTION_CONTENTS, net.minecraft.component.type.PotionContentsComponent.DEFAULT);
        ItemStack held = first;
        ItemStack next = ItemStack.EMPTY;
        if (is.matches(Potions.WATER)) next = take(l, s -> s.isOf(Items.NETHER_WART), 1);
        else if (is.matches(Potions.AWKWARD)) { for (Item i : INGREDIENTS) if (next.isEmpty() && reg.hasRecipe(held, new ItemStack(i))) next = take(l, s -> s.isOf(i), 1); }
        else if (first.isOf(Items.POTION) && reg.hasRecipe(held, new ItemStack(Items.GUNPOWDER))) next = take(l, s -> s.isOf(Items.GUNPOWDER), 1);
        if (!next.isEmpty()) { b.setStack(3, next); b.markDirty(); k.swingHand(Hand.MAIN_HAND); return "brewing"; }
        if (is.matches(Potions.WATER)) return "needs nether wart in your chests";
        if (is.matches(Potions.AWKWARD)) return "needs an ingredient in your chests (sugar, spider eye, magma cream...)";
        for (int i = 0; i < 3; i++) if (!b.getStack(i).isEmpty()) give(w, k, l, b.removeStack(i));
        b.markDirty();
        return "storing the potions";
    }
}
