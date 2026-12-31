package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.kit.Garage;
import gg.dowcraft.apoc.kit.Hold;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.chunk.WorldChunk;

/** What an army needs besides Requisition, if the players want that: food for squads, fuel for vehicles, redstone for generators. All of it comes out of chests by itself. */
public final class Provisions {
    /** When a squad or vehicle last got what it needs, in ticks of the server's world. */
    private static final Map<String, Long> last = new HashMap<>();
    private static final Set<UUID> hungry = new HashSet<>(), dry = new HashSet<>();
    private static final Map<UUID, Long> fed = new HashMap<>(), told = new HashMap<>();
    private static final Set<Item> SPOILED = Set.of(Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.POISONOUS_POTATO, Items.PUFFERFISH);
    private static final Set<Item> DEAR = Set.of(Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.SUSPICIOUS_STEW, Items.CHORUS_FRUIT);

    private Provisions() {}

    public static void clear() { last.clear(); hungry.clear(); dry.clear(); fed.clear(); told.clear(); }

    /** Hungry soldiers hit a fifth weaker. */
    public static float might(Entity e) { return e != null && hungry.contains(e.getUuid()) ? 0.8f : 1; }

    /** Hungry soldiers are slower, a vehicle without fuel crawls. */
    public static double pace(UUID id) { Census.Rec r = Census.get(id); if (r != null && r.owner == null && r.kind == Census.Kind.WARRIOR && gg.dowcraft.apoc.ai.Commander.starves(r.faction)) return 0.8; return hungry.contains(id) ? 0.8 : dry.contains(id) ? 0.35 : 1; }

    /** A generator with redstone at hand. */
    public static boolean fed(UUID generator, long now) { return fed.getOrDefault(generator, 0L) > now; }

    /** Once a second. */
    static void tick(MinecraftServer s) {
        int food = (int) Match.settings().get(WorldOption.FOOD), red = (int) Match.settings().get(WorldOption.REDSTONE);
        boolean fuel = Match.settings().on(WorldOption.FUEL);
        if (food == 0) hungry.clear();
        if (!fuel) dry.clear();
        if (food == 0 && !fuel && red == 0) return;
        long now = s.getOverworld().getTime();
        Map<String, List<WarriorEntity>> squads = new HashMap<>();
        Map<UUID, int[]> lacking = new HashMap<>();
        for (Census.Rec r : Census.all()) {
            if (r.live == null || r.owner == null || !r.live.isAlive()) continue;
            if (food > 0 && r.live instanceof WarriorEntity w && eats(w)) squads.computeIfAbsent(w.squad() > 0 ? r.owner + "/" + w.squad() : r.id.toString(), k -> new ArrayList<>()).add(w);
            if (fuel && r.live instanceof VehicleEntity v && v.row() != null) drink(s, r, v, now, lacking);
            if (red > 0 && r.live instanceof StructureEntity g && g.part().equals("generator") && g.built() && !fed(r.id, now) && (now / 20 + r.id.hashCode()) % 5 == 0) glow(g, now);
        }
        if (food > 0) {
            long wait = (food == 1 ? 20 : food == 2 ? 10 : 5) * 1200L;
            for (var e : squads.entrySet()) {
                long from = last.computeIfAbsent(e.getKey(), k -> now - (long) (Math.abs(k.hashCode() % 1000) / 1000.0 * wait * 0.5));
                WarriorEntity first = e.getValue().get(0);
                if (now - from < wait || (now / 20 + first.getId()) % 5 != 0) continue;
                boolean any = Stock.race(first.faction()).matches("tyranids|orks") || Blueprints.base(first.baseRole().row().ebps()).contains("kroot");
                int need = 2 * e.getValue().size();
                if (draw(first, need, i -> meal(i, any), Items.AIR)) {
                    last.put(e.getKey(), now);
                    for (WarriorEntity w : e.getValue()) {
                        hungry.remove(w.getUuid());
                        w.heal(4);
                        ((ServerWorld) w.getWorld()).spawnParticles(ParticleTypes.HAPPY_VILLAGER, w.getX(), w.getY() + 1.6, w.getZ(), 3, 0.2, 0.2, 0.2, 0);
                    }
                    first.getWorld().playSound(null, first.getBlockPos(), SoundEvents.ENTITY_GENERIC_EAT, SoundCategory.NEUTRAL, 0.7f, 0.9f);
                } else {
                    for (WarriorEntity w : e.getValue()) hungry.add(w.getUuid());
                    Morale.hungry(first);
                    lacking.computeIfAbsent(first.owner(), k -> new int[2])[0]++;
                }
            }
        }
        if (now % 1200 < 20) { hungry.removeIf(u -> Census.get(u) == null); dry.removeIf(u -> Census.get(u) == null); }
        lacking.forEach((u, n) -> {
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(u);
            if (p == null || now - told.getOrDefault(u, -99999L) < 3000) return;
            told.put(u, now);
            String a = n[0] == 0 ? "" : n[0] + (n[0] == 1 ? " squad is hungry" : " squads are hungry"), b = n[1] == 0 ? "" : n[1] + (n[1] == 1 ? " vehicle is out of fuel" : " vehicles are out of fuel");
            p.sendMessage(Text.literal(a + (n[0] > 0 && n[1] > 0 ? " and " : "") + b + ". " + (n[0] > 0 ? "Food has to be with them: a chest within 16 blocks or a support vehicle within 48." : "Fill a chest by your Headquarters, or one on a support vehicle near them.")).formatted(Formatting.GOLD), false);
        });
    }

    private static boolean eats(WarriorEntity w) { return w.baseRole() != null && !Stock.race(w.faction()).matches("necrons|daemons") && !Blueprints.base(w.baseRole().row().ebps()).matches(".*(servitor|daemon|avatar|wraith|drone|dreadnought).*"); }

    private static int meal(ItemStack i, boolean any) {
        var f = i.get(DataComponentTypes.FOOD);
        return f == null || DEAR.contains(i.getItem()) || SPOILED.contains(i.getItem()) && !any ? 0 : f.nutrition();
    }

    /** Ten minutes on one load, whether it moves or not: a coal for a buggy, sixteen for a titan. Only counts while it drives. */
    private static void drink(MinecraftServer s, Census.Rec r, VehicleEntity v, long now, Map<UUID, int[]> lack) {
        String k = "v" + r.id;
        long left = last.getOrDefault(k, 6000L);
        if (left > 0) { if (v.getVelocity().horizontalLengthSquared() > 1e-4) last.put(k, left - 20); return; }
        if ((now / 20 + v.getId()) % 5 != 0) return;
        String e = v.row().ebps();
        int coal = Heavy.titan(e) ? 16 : Heavy.superheavy(e) ? 8 : v.getMaxHealth() > 250 ? 3 : 1;
        var burn = AbstractFurnaceBlockEntity.createFuelTimeMap();
        // logs and tools burn too, but nobody wants his chest of planks in the tank
        if (draw(v, coal * 1600, i -> i.isOf(Items.COAL) || i.isOf(Items.CHARCOAL) || i.isOf(Items.COAL_BLOCK) || i.isOf(Items.LAVA_BUCKET) || i.isOf(Items.BLAZE_ROD) || i.isOf(Items.DRIED_KELP_BLOCK) ? burn.getOrDefault(i.getItem(), 0) : 0, Items.LAVA_BUCKET)) {
            last.put(k, 12000L);
            dry.remove(r.id);
            v.getWorld().playSound(null, v.getBlockPos(), SoundEvents.ITEM_BUCKET_EMPTY_LAVA, SoundCategory.NEUTRAL, 0.6f, 1);
        } else { dry.add(r.id); lack.computeIfAbsent(r.owner, u -> new int[2])[1]++; }
    }

    /** Redstone from a chest, barrel or hopper that touches the generator's plot: one dust a minute. */
    private static void glow(StructureEntity g, long now) {
        ServerWorld w = (ServerWorld) g.getWorld();
        int r = (int) Math.ceil(g.footprint() / 2) + 3;
        for (Inventory i : chests(w, g.getBlockPos(), r)) for (int k = 0; k < i.size(); k++) {
            ItemStack s = i.getStack(k);
            int n = s.isOf(Items.REDSTONE) ? 1 : s.isOf(Items.REDSTONE_BLOCK) ? 9 : 0;
            if (n == 0) continue;
            s.decrement(1);
            i.markDirty();
            fed.put(g.getUuid(), now + 1200L * n);
            w.spawnParticles(DustParticleEffect.DEFAULT, g.getX(), g.getY() + 2.5, g.getZ(), 40, 1.5, 1.5, 1.5, 0);
            return;
        }
    }

    // ---- what workers may gather

    /** The rule "What workers can gather" alone, without a word to anybody. */
    public static boolean allowed(java.util.UUID who, int faction, int what) {
        int how = (int) Match.settings().get(WorldOption.MINING);
        if (how == 0 || what <= 1) return true;
        DowState.Choice c = DowWorld.state(Match.server()).choices.get(who);
        int tier = c == null ? 1 : c.tier, need = what == 2 ? 2 : what == 3 ? 3 : 1;
        return how == 1 ? tier >= need : how == 2 && what != 2 && what != 3;
    }

    /** 1 wood, 2 coal, 3 iron, anything else stone. */
    public static boolean may(gg.dowcraft.entity.WorkerEntity k) {
        int how = (int) Match.settings().get(WorldOption.MINING), what = k.gather();
        if (Workers.on() && k.owner() != null && Workers.level(k.owner(), k.faction()) < Workers.need(what)) {
            ServerPlayerEntity p = k.getServer().getPlayerManager().getPlayer(k.owner());
            long now = k.getServer().getOverworld().getTime();
            if (p != null && now - last.getOrDefault("w" + p.getUuid(), -9999L) > 600) {
                last.put("w" + p.getUuid(), now);
                p.sendMessage(Text.literal("Your workers only know wood" + (Workers.level(k.owner(), k.faction()) > 0 ? " and stone" : "") + " so far. Worker upgrade " + Workers.need(what) + " at your Headquarters (K) teaches them more.").formatted(net.minecraft.util.Formatting.YELLOW), false);
            }
            return false;
        }
        if (how == 0 || what <= 1) return true;
        DowState.Choice c = DowWorld.state(k.getServer()).choices.get(k.owner());
        int tier = c == null ? 1 : c.tier, need = what == 2 ? 2 : what == 3 ? 3 : 1;
        if (how == 1 ? tier >= need : how == 2 && what != 2 && what != 3) return true;
        ServerPlayerEntity p = k.getServer().getPlayerManager().getPlayer(k.owner());
        long now = k.getServer().getOverworld().getTime();
        if (p != null && now - last.getOrDefault("w" + p.getUuid(), -9999L) > 1200) {
            last.put("w" + p.getUuid(), now);
            String n = what == 2 ? "coal" : what == 3 ? "iron" : "stone";
            p.sendMessage(Text.literal(how == 1 ? "Your workers can gather " + n + " from tier " + (need - 1) + " on." : "Your workers don't gather " + n + " in this match. Mine it yourself.").formatted(Formatting.RED), true);
        }
        return false;
    }

    // ---- where it comes from

    private static boolean portal(Census.Rec r) { return r.kind == Census.Kind.BUILDING && r.ebp.matches("eldar_webway_(gate|sail)|dark_eldar_(portal|corruptedgate)"); }

    /** The gate this Eldar squad stands by. */
    private static StructureEntity gate(WarriorEntity m, ServerWorld w, StructureEntity none) {
        if (!Stock.race(m.faction()).matches("eldar|dark_eldar")) return none;
        for (Census.Rec r : Census.all()) if (portal(r) && m.owner() != null && m.owner().equals(r.owner) && r.live instanceof StructureEntity s && s.isAlive() && s.built() && s.squaredDistanceTo(m) < 32 * 32) return s;
        return none;
    }

    /** Somebody fell: Tyranids and Kroot close by have eaten. */
    static void feast(net.minecraft.entity.LivingEntity dead) {
        if (Match.settings().get(WorldOption.FOOD) <= 0 || !(dead.getWorld() instanceof ServerWorld w) || dead instanceof VehicleEntity || dead instanceof StructureEntity) return;
        for (WarriorEntity m : w.getEntitiesByClass(WarriorEntity.class, dead.getBoundingBox().expand(10), m -> m != dead && m.isAlive() && m.owner() != null && m.baseRole() != null && (Stock.race(m.faction()).equals("tyranids") || Blueprints.base(m.baseRole().row().ebps()).contains("kroot")))) {
            if (hungry.remove(m.getUuid())) m.heal(4);
            last.put(m.squad() > 0 ? m.owner() + "/" + m.squad() : m.getUuid().toString(), w.getTime());
        }
    }

    /** Hungry men have no stomach for a fight. */
    static double heart(WarriorEntity m) { return m != null && (hungry.contains(m.getUuid()) || m.owner() == null && gg.dowcraft.apoc.ai.Commander.starves(m.faction())) ? 0.5 : 1; }

    /** Takes at least this much worth out of the nearest stores, or nothing at all. */
    private static boolean draw(Entity who, int need, ToIntFunction<ItemStack> worth, Item bucket) {
        ServerWorld w = (ServerWorld) who.getWorld();
        List<Inventory> from = new ArrayList<>();
        int f = who instanceof WarriorEntity a ? a.faction() : ((VehicleEntity) who).faction();
        UUID owner = who instanceof WarriorEntity a ? a.owner() : Census.get(who.getUuid()).owner;
        for (Census.Rec r : Census.all()) if (r.live instanceof VehicleEntity v && v.getWorld() == w && r.owner != null && (r.faction == f || Teams.allied(r.faction, f)) && v.squaredDistanceTo(who) < 48 * 48 && Garage.support(v) && ((Hold.Bay) v).apoc$chests() > 0) from.add(((Hold.Bay) v).apoc$cargo());
        if (who instanceof WarriorEntity m) {
            // food has to be where they are: a chest beside them, or for Eldar and Dark Eldar one beside any of their gates
            from.addAll(chests(w, who.getBlockPos(), 16));
            if (gate(m, w, null) != null) for (Census.Rec r : Census.all()) if (r.live instanceof StructureEntity s && s.isAlive() && s.built() && portal(r) && owner != null && owner.equals(r.owner) && s.squaredDistanceTo(who) > 16 * 16) from.addAll(chests(w, s.getBlockPos(), 8));
        }
        DowState.Choice c = who instanceof WarriorEntity ? null : DowWorld.state(w.getServer()).choices.get(owner);
        if (c != null && w.getRegistryKey() == net.minecraft.world.World.OVERWORLD) for (BlockPos b : c.bases) if (b.isWithinDistance(who.getBlockPos(), 80)) from.addAll(chests(w, b, 24));
        int have = 0;
        for (Inventory i : from) for (int k = 0; k < i.size(); k++) have += worth.applyAsInt(i.getStack(k)) * i.getStack(k).getCount();
        if (have < need) return false;
        for (Inventory i : from) for (int k = 0; k < i.size() && need > 0; k++) {
            ItemStack s = i.getStack(k);
            int v = worth.applyAsInt(s);
            if (v <= 0) continue;
            int n = Math.min(s.getCount(), (need + v - 1) / v);
            need -= n * v;
            if (s.isOf(bucket) && bucket == Items.LAVA_BUCKET) i.setStack(k, new ItemStack(Items.BUCKET)); else s.decrement(n);
            i.markDirty();
        }
        return true;
    }

    static List<Inventory> chests(ServerWorld w, BlockPos at, int r) {
        List<Inventory> l = new ArrayList<>();
        Box b = new Box(at).expand(r, 12, r);
        for (int x = at.getX() - r >> 4; x <= at.getX() + r >> 4; x++) for (int z = at.getZ() - r >> 4; z <= at.getZ() + r >> 4; z++) {
            WorldChunk c = w.getChunkManager().getWorldChunk(x, z);
            if (c == null) continue;
            for (BlockEntity e : List.copyOf(c.getBlockEntities().values())) if (e instanceof Inventory i && !(e instanceof AbstractFurnaceBlockEntity) && b.contains(e.getPos().toCenterPos())) l.add(i);
        }
        return l;
    }
}
