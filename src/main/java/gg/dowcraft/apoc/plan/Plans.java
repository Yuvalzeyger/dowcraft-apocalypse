package gg.dowcraft.apoc.plan;

import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Materials;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundCategory;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.PersistentState;
import net.minecraft.world.chunk.WorldChunk;

/** Everything players have asked their builders to make. Saved with the world. */
public final class Plans extends PersistentState {
    private static final Type<Plans> TYPE = new Type<>(Plans::new, Plans::read, null);
    private static final int MOST = 40;
    private static MinecraftServer server;
    private static Plans now;
    public final List<Plan> list = new ArrayList<>();
    private int next = 1;
    private final Map<Integer, LongArrayList> news = new HashMap<>();
    private final Map<UUID, Plan> drawing = new HashMap<>();

    private static Plans read(NbtCompound n, RegistryWrapper.WrapperLookup l) {
        Plans p = new Plans();
        p.next = Math.max(1, n.getInt("next"));
        for (NbtElement e : n.getList("plans", NbtElement.COMPOUND_TYPE)) p.list.add(Plan.read((NbtCompound) e));
        return p;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound n, RegistryWrapper.WrapperLookup l) {
        n.putInt("next", next);
        NbtList a = new NbtList();
        for (Plan p : list) a.add(p.write());
        n.put("plans", a);
        return n;
    }

    public static Plans get() { return now; }
    public List<Plan> all() { return list; }
    /** Have your builders learned this yet? Says what is missing. */
    private static boolean knows(ServerPlayerEntity q, String kind) {
        int f = DowWorld.playerFaction(q), need = gg.dowcraft.apoc.world.Workers.step(kind, gg.dowcraft.Sheets.FACTIONS.get(f).id());
        if (q.isCreative() || gg.dowcraft.apoc.world.Workers.level(q.getUuid(), f) >= need) return true;
        say(q, "Your builders don't know how yet. Worker upgrade " + need + " at your Headquarters (K) teaches them.", Formatting.RED);
        return false;
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            now = s.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "dowcraft_apocalypse_plans");
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { server = null; now = null; });
        ServerTickEvents.END_SERVER_TICK.register(s -> { if (now != null && s == server) now.tick(); });
        ServerPlayConnectionEvents.JOIN.register((h, sender, s) -> { if (now != null) s.execute(() -> now.sendAll(h.player)); });
        PlanNet.register();
    }

    private ServerWorld world() { return server.getOverworld(); }

    // ---- every tick

    private void tick() {
        long t = server.getTicks();
        ServerWorld w = world();
        if (t % 5 == 0 && !news.isEmpty()) {
            news.forEach((id, l) -> {
                Plan p = find(id);
                if (p == null) return;
                NbtCompound n = new NbtCompound();
                n.putString("t", "done");
                n.putInt("id", id);
                n.putLongArray("pos", l.toLongArray());
                toViewers(p, n);
            });
            news.clear();
            markDirty();
        }
        if (t % 20 == 11) for (Plan p : new ArrayList<>(list)) {
            if (p.kind.goesOn) {
                if (!p.paused && (t / 20 + p.id) % 8 == 0 && p.cells.size() < 4000 && loaded(w, p)) {
                    p.changed = false;
                    Zones.grow(w, p);
                    if (p.changed) { p.changed = false; send(p); markDirty(); }
                }
            } else if (p.cells.isEmpty()) finish(w, p);
        }
        if (t % 40 == 17) for (ServerPlayerEntity q : server.getPlayerManager().getPlayerList()) sendList(q);
    }

    private static boolean loaded(ServerWorld w, Plan p) {
        for (int x = p.from.getX() >> 4; x <= p.to.getX() >> 4; x++) for (int z = p.from.getZ() >> 4; z <= p.to.getZ() >> 4; z++) if (!w.isChunkLoaded(x, z)) return false;
        return true;
    }

    private void finish(ServerWorld w, Plan p) {
        for (int pass = 0; pass < 2; pass++) for (long l : p.placed) {
            BlockPos at = BlockPos.fromLong(l);
            if (!w.isChunkLoaded(at)) continue;
            BlockState s = w.getBlockState(at), join = Block.postProcessState(s, w, at);
            if (join != s && !join.isAir()) w.setBlockState(at, join, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        }
        list.remove(p);
        gone(p);
        markDirty();
        ServerPlayerEntity o = server.getPlayerManager().getPlayer(p.owner);
        if (o != null) {
            o.sendMessage(Text.literal("Your builders finished: " + p.name).formatted(Formatting.GREEN));
            o.playSoundToPlayer(net.minecraft.sound.SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 0.5f, 1);
        }
    }

    // ---- what builders ask

    public Plan find(int id) {
        for (Plan p : list) if (p.id == id) return p;
        return null;
    }

    /** The nearest plan with something this builder can do now. */
    Plan workFor(WorkerEntity e) {
        if (e.owner() == null) return null;
        Plan best = null;
        double near = 160 * 160;
        for (Plan p : list) {
            if (p.paused || p.cells.isEmpty() || p.faction != e.faction() || !DowWorld.sameBase(server, p.owner, e.owner())) continue;
            BlockPos m = p.middle();
            double x = Math.max(0, Math.max(p.from.getX() - e.getX(), e.getX() - p.to.getX())), z = Math.max(0, Math.max(p.from.getZ() - e.getZ(), e.getZ() - p.to.getZ())), d = x * x + z * z;
            if (d < near && w(m) && pick(p, e) != null) { near = d; best = p; }
        }
        return best;
    }

    private boolean w(BlockPos p) { return world().isChunkLoaded(p); }

    /** The next block: lowest first, nearest to the builder, and only if there is material for it. */

    BlockPos pick(Plan p, WorkerEntity e) {
        ServerWorld w = world();
        long t = w.getTime();
        long[] o = p.order();
        BlockPos best = null;
        double near = Double.MAX_VALUE;
        int level = Integer.MIN_VALUE, found = 0, looked = 0;
        boolean digs = false;
        Map<Item, Boolean> have = new HashMap<>();
        Item lack = null;
        for (long l : o) {
            if (looked > 900 || found >= 48) break;
            BlockState s = p.cells.get(l);
            if (s == null) continue;
            looked++;
            BlockPos at = BlockPos.fromLong(l);
            if (found > 0 && (at.getY() != level || s.isAir() != digs)) break;
            if (p.claimed.contains(l) || p.later.getOrDefault(l, 0L) > t || !w.isChunkLoaded(at)) continue;
            if (!s.isAir() && !w.getBlockState(at).equals(s)) {
                ItemStack c = cost(p, s);
                if (!c.isEmpty() && !have.computeIfAbsent(c.getItem(), i -> grab(p, i, c.getCount(), false))) { lack = c.getItem(); continue; }
            }
            found++;
            level = at.getY();
            digs = s.isAir();
            double d = e.squaredDistanceTo(at.getX() + 0.5, e.getY(), at.getZ() + 0.5);
            if (d < near) { near = d; best = at; }
        }
        p.waiting = best != null || lack == null ? "" : new ItemStack(lack).getName().getString();
        return best;
    }

    /** What one block costs. Doors, beds and double slabs count once or twice as they should; work on the land itself is free. */
    static ItemStack cost(Plan p, BlockState s) {
        if (s.isAir() || Match.settings().get(WorldOption.PLAN_COST) == 1) return ItemStack.EMPTY;
        if (p.kind == Plan.Kind.FARM || p.kind == Plan.Kind.WOOD || s.isOf(Blocks.DIRT_PATH) || s.isOf(Blocks.FARMLAND)) return ItemStack.EMPTY;
        if (s.contains(Properties.DOUBLE_BLOCK_HALF) && s.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER || s.contains(Properties.BED_PART) && s.get(Properties.BED_PART) == BedPart.HEAD) return ItemStack.EMPTY;
        Item i = s.isOf(Blocks.GRASS_BLOCK) || s.isOf(Blocks.MYCELIUM) || s.isOf(Blocks.PODZOL) ? Items.DIRT : s.getBlock().asItem();
        if (i == Items.AIR) return ItemStack.EMPTY;
        return new ItemStack(i, s.contains(Properties.SLAB_TYPE) && s.get(Properties.SLAB_TYPE) == SlabType.DOUBLE ? 2 : 1);
    }

    /** Looks for material in the base's store, in chests by the site, and in the owner's pockets if they are close. */
    private boolean grab(Plan p, Item item, int n, boolean take) {
        ServerPlayerEntity o = server.getPlayerManager().getPlayer(p.owner);
        if (o != null && o.isCreative()) return true;
        Predicate<ItemStack> m = p.kind == Plan.Kind.HOUSES || p.kind == Plan.Kind.ROAD ? Materials.match(item) : s -> s.isOf(item);
        int left = n;
        DowState.Choice c = DowWorld.state(server).choices.get(p.owner);
        if (c != null) for (var it = c.store.entrySet().iterator(); it.hasNext() && left > 0; ) {
            var e = it.next();
            if (!m.test(new ItemStack(Registries.ITEM.get(Identifier.of(e.getKey()))))) continue;
            int k = Math.min(left, e.getValue());
            left -= k;
            if (take) { if (e.getValue() - k <= 0) it.remove(); else e.setValue(e.getValue() - k); DowWorld.state(server).markDirty(); }
        }
        if (left > 0) for (Inventory v : chests(p)) for (int i = 0; i < v.size() && left > 0; i++) {
            ItemStack s = v.getStack(i);
            if (s.isEmpty() || !m.test(s)) continue;
            int k = Math.min(left, s.getCount());
            left -= k;
            if (take) { s.decrement(k); v.markDirty(); }
        }
        if (left > 0 && o != null && o.getWorld() == world() && o.getBlockPos().getSquaredDistance(p.middle()) < 96 * 96) for (int i = 0; i < o.getInventory().size() && left > 0; i++) {
            ItemStack s = o.getInventory().getStack(i);
            if (s.isEmpty() || !m.test(s)) continue;
            int k = Math.min(left, s.getCount());
            left -= k;
            if (take) s.decrement(k);
        }
        return left <= 0;
    }

    private List<Inventory> chests(Plan p) {
        List<Inventory> l = new ArrayList<>();
        ServerWorld w = world();
        BlockPos a = p.from.add(-6, -8, -6), b = p.to.add(6, 40, 6);
        for (int x = a.getX() >> 4; x <= b.getX() >> 4; x++) for (int z = a.getZ() >> 4; z <= b.getZ() >> 4; z++) {
            if (!w.isChunkLoaded(x, z)) continue;
            WorldChunk c = w.getChunk(x, z);
            for (BlockEntity e : c.getBlockEntities().values()) if (e instanceof LootableContainerBlockEntity v && v.getLootTable() == null) {
                BlockPos q = e.getPos();
                if (q.getX() >= a.getX() && q.getX() <= b.getX() && q.getZ() >= a.getZ() && q.getZ() <= b.getZ() && Math.abs(q.getY() - p.middle().getY()) < 48) l.add(v);
            }
        }
        return l;
    }

    /** What builders dig up or harvest goes in a chest by the zone, otherwise into the base's store. */
    private void keep(Plan p, List<ItemStack> drops) {
        List<Inventory> near = p.kind.goesOn ? chests(p) : List.of();
        for (ItemStack s : drops) {
            for (Inventory v : near) for (int i = 0; i < v.size() && !s.isEmpty(); i++) {
                ItemStack h = v.getStack(i);
                if (h.isEmpty()) { v.setStack(i, s.copy()); s.setCount(0); }
                else if (ItemStack.areItemsAndComponentsEqual(h, s) && h.getCount() < h.getMaxCount()) {
                    int k = Math.min(s.getCount(), h.getMaxCount() - h.getCount());
                    h.increment(k);
                    s.decrement(k);
                    v.markDirty();
                }
            }
            if (!s.isEmpty()) DowWorld.store(server, p.owner, s.getItem(), s.getCount());
        }
    }

    /** Seconds of work for this block, before the builder's own speed. */
    float effort(Plan p, BlockPos at) {
        BlockState want = p.cells.get(at.asLong()), is = world().getBlockState(at);
        if (want == null || is.equals(want)) return 0.05f;
        float dig = is.isAir() || !is.getFluidState().isEmpty() || is.isReplaceable() ? 0 : 0.35f + Math.min(6, Math.max(0, is.getHardness(world(), at))) * 0.35f;
        return dig + (want.isAir() ? 0 : 1);
    }

    /** The builder does one block. False = not possible now, try another first. */
    boolean work(Plan p, BlockPos at, WorkerEntity e) {
        ServerWorld w = world();
        long l = at.asLong();
        BlockState want = p.cells.get(l);
        if (want == null) return true;
        BlockState is = w.getBlockState(at);
        if (!is.equals(want)) {
            if (is.getHardness(w, at) < 0 || is.hasBlockEntity() && w.getBlockEntity(at) != null) { drop(p, l); return true; }
            if (!want.isAir()) {
                if (!want.getCollisionShape(w, at).isEmpty()) for (LivingEntity x : w.getEntitiesByClass(LivingEntity.class, new Box(at), x -> !(x instanceof StructureEntity) && x.isAlive())) {
                    if (x instanceof PlayerEntity || !w.isSpaceEmpty(x, x.getBoundingBox().offset(0, at.getY() + 1.01 - x.getY(), 0))) { p.later.put(l, w.getTime() + 40); return false; }
                    x.requestTeleport(x.getX(), at.getY() + 1.01, x.getZ());
                }
                if (!want.canPlaceAt(w, at) && p.cells.size() > 1 && p.later.getOrDefault(l, 0L) >= 0 && ++p.looks < 200) { p.later.put(l, w.getTime() + 100); return false; }
                ItemStack c = cost(p, want);
                if (!c.isEmpty() && !grab(p, c.getItem(), c.getCount(), true)) return false;
            }
            p.looks = 0;
            if (!is.isAir() && is.getFluidState().isEmpty()) {
                boolean harvest = p.kind == Plan.Kind.FARM && want.isAir();
                List<ItemStack> drops = Block.getDroppedStacks(is, w, at, null, e, new ItemStack(Items.IRON_PICKAXE));
                if (want.isAir()) w.breakBlock(at, false, e);
                if (!(p.kind == Plan.Kind.FARM && !harvest)) keep(p, new ArrayList<>(drops));
            }
            if (!want.isAir()) {
                w.setBlockState(at, want, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                if (want.getFluidState().isEmpty()) {
                    BlockSoundGroup g = want.getSoundGroup();
                    w.playSound(null, at, g.getPlaceSound(), SoundCategory.BLOCKS, 0.7f, g.getPitch() * 0.8f);
                } else w.scheduleFluidTick(at, want.getFluidState().getFluid(), 1);
                p.placed.add(l);
            } else w.updateNeighbors(at, is.getBlock());
        }
        drop(p, l);
        return true;
    }

    private void drop(Plan p, long l) {
        if (p.cells.remove(l) == null) return;
        p.claimed.remove(l);
        p.later.remove(l);
        p.done++;
        news.computeIfAbsent(p.id, k -> new LongArrayList()).add(l);
    }

    // ---- what players ask

    private static void say(ServerPlayerEntity p, String s, Formatting f) { p.sendMessage(Text.literal(s).formatted(f)); }

    private Plan fresh(ServerPlayerEntity q, Plan.Kind k, String name) {
        Plan p = new Plan();
        p.id = next++;
        p.faction = DowWorld.playerFaction(q);
        p.owner = q.getUuid();
        p.kind = k;
        p.name = name;
        return p;
    }

    private void add(ServerPlayerEntity q, Plan p) {
        if (p.cells.isEmpty() && !p.kind.goesOn) { say(q, "There is nothing to do there.", Formatting.YELLOW); return; }
        if (p.kind == Plan.Kind.BUILD) {
            int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (long l : p.cells.keySet()) {
                int[] c = {BlockPos.unpackLongX(l), BlockPos.unpackLongY(l), BlockPos.unpackLongZ(l)};
                for (int i = 0; i < 3; i++) { b[i] = Math.min(b[i], c[i]); b[i + 3] = Math.max(b[i + 3], c[i]); }
            }
            p.from = new BlockPos(b[0], b[1], b[2]);
            p.to = new BlockPos(b[3], b[4], b[5]);
        }
        list.add(p);
        p.changed = false;
        markDirty();
        send(p);
        sendList(q);
        int n = DowWorld.workers(world(), q.getUuid());
        say(q, p.name + ": " + (p.kind.goesOn ? "marked." : p.cells.size() + " blocks to do.") + (n == 0 ? " You have no builders yet. Recruit some at your Headquarters." : " Your builders are on it."), n == 0 ? Formatting.YELLOW : Formatting.GREEN);
    }

    void act(ServerPlayerEntity q, NbtCompound n) {
        String a = n.getString("a");
        if (a.equals("open")) { open(q, false); return; }
        if (a.equals("stops")) { stops(q); return; }
        if (a.equals("kit_use")) { gg.dowcraft.apoc.kit.Cast.press(q, n.getInt("n")); return; }
        if (a.equals("garage")) { gg.dowcraft.apoc.kit.Garage.act(q, n); return; }
        if (a.equals("favour")) { String r = gg.dowcraft.apoc.ai.Commander.favour(q, n.getInt("f"), n.getBoolean("attack")); say(q, r, r.contains("coming") || r.contains("march") ? Formatting.GREEN : Formatting.YELLOW); return; }
        if (a.equals("sides")) {
            if (n.contains("f")) {
                if (!q.hasPermissionLevel(2) && !q.getServer().isHost(q.getGameProfile())) { say(q, "Only the host changes alliances.", Formatting.RED); return; }
                gg.dowcraft.apoc.ai.Commander.team(n.getInt("f"), n.getInt("team"));
            }
            PlanNet.send(q, gg.dowcraft.apoc.ai.Commander.sides(DowWorld.state(q.getServer()), DowWorld.playerFaction(q)));
            return;
        }
        if (a.equals("gear")) { gg.dowcraft.apoc.tech.Gear.act(q, n); return; }
        if (a.equals("trade")) { gg.dowcraft.apoc.world.Trade.act(q, n); return; }
        if (a.equals("workers")) { gg.dowcraft.apoc.world.Crew.act(q, n); return; }
        if (a.equals("army")) { gg.dowcraft.apoc.world.Muster.tell(q); return; }
        if (a.equals("queue")) {
            if (n.contains("cancel")) { String r = gg.dowcraft.apoc.world.Training.cancel(q, n.getInt("cancel")); say(q, r, r.startsWith("Cancelled") ? Formatting.GREEN : Formatting.YELLOW); }
            NbtCompound o = new NbtCompound();
            o.putString("t", "queue");
            o.putBoolean("open", n.getBoolean("open"));
            o.put("l", gg.dowcraft.apoc.world.Training.mine(q));
            PlanNet.send(q, o);
            return;
        }
        if (a.equals("hero")) { gg.dowcraft.apoc.kit.Squads.hero(q, n); return; }
        if (a.equals("squad")) { gg.dowcraft.apoc.kit.Squads.act(q, n); return; }
        if (a.equals("look")) { gg.dowcraft.apoc.world.Morale.look(q, n.getInt("id")); return; }
        if (a.equals("army_do")) { gg.dowcraft.apoc.world.Muster.act(q, n); return; }
        if (a.equals("village_do")) { gg.dowcraft.apoc.world.Villages.act(q, n.getInt("number"), n.getString("what")); return; }
        if (a.equals("post_buy")) { gg.dowcraft.apoc.world.Outposts.buy(q, n.getInt("id"), n.getString("item")); return; }
        if (a.startsWith("link_")) { gg.dowcraft.apoc.world.Remote.act(q, a.substring(5), n); return; }
        if (a.equals("tech_news")) { gg.dowcraft.apoc.tech.Tech.tell(q); return; }
        if (a.equals("become")) { gg.dowcraft.apoc.kit.Become.ask(q); return; }
        if (a.equals("tech_start")) { gg.dowcraft.apoc.tech.Tech.order(q, n.getString("item")); return; }
        if (a.equals("map")) { PlanNet.send(q, gg.dowcraft.apoc.world.Mapped.tell(q)); return; }
        if (a.equals("mapdo")) { String no = gg.dowcraft.apoc.world.Mapped.act(q, n); if (no != null) say(q, no, no.startsWith("On the way") || no.startsWith("Marked") || no.startsWith("That point is not") ? Formatting.GREEN : Formatting.RED); PlanNet.send(q, gg.dowcraft.apoc.world.Mapped.tell(q)); return; }
        if (a.equals("travel")) { String no = gg.dowcraft.apoc.world.Travel.go(q, BlockPos.fromLong(n.getLong("to"))); if (no != null) say(q, no, Formatting.RED); return; }
        if (DowWorld.playerFaction(q) < 0) { say(q, "Choose your army first.", Formatting.RED); return; }
        if (q.getWorld() != world()) { say(q, "Builders only work in the Overworld.", Formatting.RED); return; }
        if (a.equals("pause") || a.equals("cancel")) {
            Plan p = find(n.getInt("id"));
            if (p == null || !DowWorld.sameBase(server, p.owner, q.getUuid())) return;
            if (a.equals("pause")) { p.paused = !p.paused; p.later.clear(); }
            else { list.remove(p); gone(p); }
            markDirty();
            sendList(q);
            return;
        }
        if (a.equals("load")) {
            Design d = design(q, n.getString("file"));
            if (d == null) { say(q, "That blueprint can't be read, or it is bigger than " + Design.MAX + " blocks.", Formatting.RED); return; }
            NbtCompound o = d.write();
            o.putString("t", "design");
            o.putString("file", n.getString("file"));
            PlanNet.send(q, o);
            return;
        }
        if (list.stream().filter(p -> p.owner.equals(q.getUuid())).count() >= MOST) { say(q, "That's " + MOST + " plans already. Finish or cancel some first.", Formatting.RED); return; }
        if ((a.equals("draw") || a.equals("place")) && !knows(q, "BUILD")) return;
        if (a.equals("draw")) { draw(q, n); return; }
        BlockPos u = BlockPos.fromLong(n.getLong("from")), v = BlockPos.fromLong(n.getLong("to"));
        if (u.getSquaredDistance(q.getPos()) > 200 * 200 || !w(u) || !a.equals("place") && (v.getSquaredDistance(q.getPos()) > 200 * 200 || !w(v))) { say(q, "That is too far away.", Formatting.RED); return; }
        if (a.equals("place")) {
            Design d = design(q, n.getString("file"));
            if (d == null) return;
            Plan p = fresh(q, Plan.Kind.BUILD, d.name());
            if (n.getString("file").isEmpty()) p.kind = Plan.Kind.HOUSES;
            p.from = p.to = u;
            Zones.place(world(), p, d.turned(n.getInt("turn")), u, true);
            if (p.kind == Plan.Kind.HOUSES) { p.from = u.add(-4, 0, -4); p.to = u.add(4, 6, 4); }
            add(q, p);
            return;
        }
        if (Zones.side(u, v) > Zones.MAX_SIDE) { say(q, "That area is too big. The longest side can be " + Zones.MAX_SIDE + " blocks.", Formatting.RED); return; }
        BlockPos lo = new BlockPos(Math.min(u.getX(), v.getX()), u.getY(), Math.min(u.getZ(), v.getZ())), hi = new BlockPos(Math.max(u.getX(), v.getX()), u.getY(), Math.max(u.getZ(), v.getZ()));
        switch (a) {
            case "zone" -> {
                Plan.Kind k;
                try { k = Plan.Kind.valueOf(n.getString("kind")); } catch (IllegalArgumentException e) { return; }
                if (!knows(q, k.name())) return;
                if (k == Plan.Kind.SMELT || k == Plan.Kind.CANE || k == Plan.Kind.CANES || k == Plan.Kind.MELON) { int[] m = Zones.least(k); if (hi.getX() - lo.getX() + 1 < m[0] || hi.getZ() - lo.getZ() + 1 < m[1]) { say(q, "It needs an area of at least " + m[0] + " by " + m[1] + " blocks (east to west, north to south).", Formatting.RED); return; } }
                if (k == Plan.Kind.HOUSES && (hi.getX() - lo.getX() < 6 || hi.getZ() - lo.getZ() < 6)) { say(q, "A house needs an area of at least 7 by 7 blocks.", Formatting.RED); return; }
                if (k == Plan.Kind.QUARRY && (hi.getX() - lo.getX() < 3 || hi.getZ() - lo.getZ() < 3)) { say(q, "A quarry needs at least 4 by 4 blocks.", Formatting.RED); return; }
                if (!Plan.Kind.suits(k.name(), gg.dowcraft.Sheets.FACTIONS.get(DowWorld.playerFaction(q)).id())) { say(q, "Your race doesn't do that.", Formatting.RED); return; }
                if (k.goesOn && !(gg.dowcraft.apoc.world.Zone.has(server, q.getUuid(), lo) && gg.dowcraft.apoc.world.Zone.has(server, q.getUuid(), hi))) { say(q, "Builders only gather inside your control area. Build a listening post or another Headquarters closer.", Formatting.RED); return; }
                Plan p = fresh(q, k, k.title);
                p.from = lo;
                p.to = hi;
                if (!loaded(world(), p)) { say(q, "Part of that area isn't loaded. Go closer.", Formatting.RED); return; }
                if (k == Plan.Kind.FILL) {
                    Design d;
                    try { d = n.getString("file").isEmpty() ? Houses.of(p.faction) : DesignFiles.load(n.getString("file")); } catch (Exception e) { say(q, "That blueprint can't be read.", Formatting.RED); return; }
                    if (Zones.fill(world(), p, d) == 0) { say(q, "The area is smaller than the blueprint.", Formatting.RED); return; }
                } else Zones.lay(world(), p);
                add(q, p);
            }
            case "wall" -> { if (knows(q, "WALL")) say(q, Siege.ring(q, lo, hi), Formatting.YELLOW); }
            case "copy" -> {
                List<Design.Cell> l = Zones.copy(world(), u, n.getBoolean("fromTop"), v, n.getBoolean("toTop"));
                if (l.isEmpty() || l.size() > Design.MAX) { say(q, l.isEmpty() ? "There is no building between those corners." : "That building has more than " + Design.MAX + " blocks.", Formatting.RED); return; }
                try {
                    String f = DesignFiles.save(n.getString("name"), l);
                    say(q, "Saved blueprint " + f + " with " + l.size() + " blocks.", Formatting.GREEN);
                    open(q, false);
                } catch (IOException e) {
                    Apocalypse.LOG.warn("Can't save a blueprint", e);
                    say(q, "The blueprint couldn't be saved.", Formatting.RED);
                }
            }
            default -> {}
        }
    }

    /** "" is the army's own small house. */
    private Design design(ServerPlayerEntity q, String file) { return file.isEmpty() ? Houses.of(DowWorld.playerFaction(q)) : DesignFiles.load(file); }

    /** A building drawn by hand comes in pieces, because one message can't hold a big one. */
    private void draw(ServerPlayerEntity q, NbtCompound n) {
        Plan p = drawing.computeIfAbsent(q.getUuid(), k -> fresh(q, Plan.Kind.BUILD, "Hand-drawn building"));
        long[] pos = n.getLongArray("pos");
        int[] ids = n.getIntArray("ids");
        for (int i = 0; i < Math.min(pos.length, ids.length) && p.cells.size() < Design.MAX; i++) {
            BlockPos at = BlockPos.fromLong(pos[i]);
            BlockState s = Block.getStateFromRawId(ids[i]);
            if (s == null || !Design.allowed(s) || world().isOutOfHeightLimit(at) || at.getSquaredDistance(q.getPos()) > 200 * 200) continue;
            p.put(at, s);
        }
        if (!n.getBoolean("last")) return;
        drawing.remove(q.getUuid());
        add(q, p);
    }

    // ---- telling players

    private void toViewers(Plan p, NbtCompound n) {
        for (ServerPlayerEntity q : server.getPlayerManager().getPlayerList()) if (DowWorld.sameBase(server, p.owner, q.getUuid())) PlanNet.send(q, n);
    }

    private void send(Plan p) { toViewers(p, full(p)); }

    private static NbtCompound full(Plan p) {
        NbtCompound n = p.write();
        n.putString("t", "plan");
        return n;
    }

    private void gone(Plan p) {
        NbtCompound n = new NbtCompound();
        n.putString("t", "gone");
        n.putInt("id", p.id);
        toViewers(p, n);
    }

    private void sendAll(ServerPlayerEntity q) {
        for (Plan p : list) if (DowWorld.sameBase(server, p.owner, q.getUuid())) PlanNet.send(q, full(p));
        sendList(q);
    }

    private NbtCompound listFor(ServerPlayerEntity q) {
        NbtCompound n = new NbtCompound();
        n.putString("t", "list");
        NbtList l = new NbtList();
        for (Plan p : list) if (DowWorld.sameBase(server, p.owner, q.getUuid())) {
            NbtCompound o = new NbtCompound();
            o.putInt("id", p.id);
            o.putString("name", p.name);
            o.putInt("total", p.total);
            o.putInt("left", p.cells.size());
            o.putBoolean("on", p.kind.goesOn);
            o.putBoolean("paused", p.paused);
            o.putString("waiting", p.cells.isEmpty() ? "" : p.waiting);
            l.add(o);
        }
        n.put("plans", l);
        n.putInt("workers", DowWorld.workers(world(), q.getUuid()));
        n.putInt("steps", q.isCreative() ? 5 : gg.dowcraft.apoc.world.Workers.level(q.getUuid(), DowWorld.playerFaction(q)));
        long[] at = new long[0];
        int[] wide = new int[0];
        if (gg.dowcraft.apoc.world.Zone.on()) {
            var b = gg.dowcraft.apoc.world.Zone.of(server, q.getUuid());
            at = b.stream().mapToLong(x -> x.at().asLong()).toArray();
            wide = b.stream().mapToInt(x -> (int) x.radius()).toArray();
        }
        n.putLongArray("bubbles", at);
        n.putIntArray("wide", wide);
        return n;
    }

    private void sendList(ServerPlayerEntity q) { PlanNet.send(q, listFor(q)); }

    public void stops(ServerPlayerEntity q) {
        NbtCompound n = new NbtCompound();
        n.putString("t", "stops");
        n.putLongArray("pos", gg.dowcraft.apoc.world.Travel.stops(q).stream().mapToLong(BlockPos::asLong).toArray());
        n.putLongArray("gates", gg.dowcraft.apoc.world.Outer.webway(DowWorld.playerFaction(q)).stream().mapToLong(BlockPos::asLong).toArray());
        PlanNet.send(q, n);
    }

    public void open(ServerPlayerEntity q, boolean show) {
        NbtCompound n = listFor(q);
        NbtList f = new NbtList();
        for (String s : DesignFiles.list()) f.add(net.minecraft.nbt.NbtString.of(s));
        n.put("files", f);
        n.putBoolean("open", show);
        PlanNet.send(q, n);
    }
}
