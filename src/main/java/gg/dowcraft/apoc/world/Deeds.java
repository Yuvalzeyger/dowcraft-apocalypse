package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.projectile.thrown.PotionEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.EnchantmentTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Race powers on the Minecraft side (worker rework, the new mechanics): the experience bank and enchanting by workers,
 * the Dark Eldar's Minecraft soul powers, the Daemons' economy (raids, kills into experience, experience into things, Possession),
 * potions that count for soldiers, and the potion dropper. One list ("deeds") per player, shown from the Worker Remote.
 * All ours, not UA's; each part has its rule.
 */
public final class Deeds {
    public record Deed(String id, String title, String help, boolean on) {}

    private static final Set<String> BANKERS = Set.of("eldar", "inquisition", "sisters", "space_marines", "chaos", "daemons");
    private static final Map<String, Long> ready = new HashMap<>();
    /** When a Daemon player bought which thing: prices rise with every one of the same kind within the hour. */
    private static final Map<String, List<Long>> bought = new HashMap<>();
    /** What dead villagers were trading, kept until their village is empty. */
    private static final Map<UUID, List<ItemStack>> piles = new HashMap<>();
    private static final Map<UUID, Long> dropped = new HashMap<>();

    private Deeds() {}

    public static void clear() { ready.clear(); bought.clear(); piles.clear(); dropped.clear(); }

    private static boolean on(WorldOption o) { return Match.server() != null && Match.settings().on(o); }
    private static String race(int f) { return f < 0 ? "" : Sheets.FACTIONS.get(f).id(); }
    private static DowState.Choice choice(ServerPlayerEntity p) { return DowWorld.state(p.getServer()).choices.get(p.getUuid()); }

    // ---- the experience bank

    /** Minecraft's own sum: the points it takes to reach a level from nothing. */
    public static int points(int level) { return level <= 16 ? level * level + 6 * level : level <= 31 ? (int) (2.5 * level * level - 40.5 * level + 360) : (int) (4.5 * level * level - 162.5 * level + 2220); }
    public static int carried(ServerPlayerEntity p) { return points(p.experienceLevel) + Math.round(p.experienceProgress * p.getNextLevelExperience()); }
    private static void carry(ServerPlayerEntity p, int points) { p.setExperienceLevel(0); p.setExperiencePoints(0); if (points > 0) p.addExperience(points); }

    private static NbtCompound vault(MinecraftServer s) { return ApocState.get(s).tech.getCompound("xp"); }
    public static int banked(MinecraftServer s, UUID who) { return vault(s).getInt(who.toString()); }
    public static void bank(MinecraftServer s, UUID who, int more) {
        NbtCompound v = vault(s);
        v.putInt(who.toString(), Math.max(0, v.getInt(who.toString()) + more));
        ApocState.get(s).tech.put("xp", v);
        ApocState.get(s).markDirty();
    }

    /** Whose Headquarters keep experience: five races from the start, Dark Eldar from the fourth worker upgrade, Daemons for what they kill. */
    public static boolean banks(String race, int step) { return on(WorldOption.XP_BANK) && (BANKERS.contains(race) || race.equals("dark_eldar") && step >= 4); }

    private static boolean home(ServerPlayerEntity p, DowState.Choice c) {
        if (c == null || c.hq == null) return false;
        if (c.hq.isWithinDistance(p.getBlockPos(), 32)) return true;
        for (BlockPos b : c.bases) if (b.isWithinDistance(p.getBlockPos(), 32)) return true;
        return false;
    }

    private static boolean workerNear(ServerPlayerEntity p) {
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WORKER && p.getUuid().equals(r.owner) && r.live != null && r.live.getWorld() == p.getWorld() && r.live.squaredDistanceTo(p) < 16 * 16) return true;
        return false;
    }

    /** Dark Eldar slaves (from the fourth worker upgrade) pick up experience orbs and carry them to the bank. */
    static void orbs(ServerWorld w, List<WorkerEntity> crew, UUID owner) {
        if (!on(WorldOption.XP_BANK)) return;
        int n = 0;
        for (WorkerEntity k : crew) for (var o : w.getEntitiesByClass(net.minecraft.entity.ExperienceOrbEntity.class, k.getBoundingBox().expand(8, 4, 8), x -> x.isAlive())) { n += o.getExperienceAmount(); o.discard(); }
        if (n > 0) bank(w.getServer(), owner, n);
    }

    // ---- the list

    private record Power(String id, int tier, int souls, String title, String help) {}
    private static final Power[] POWERS = {
        new Power("soul_feast", 1, 40, "Feast of pain", "Your side within 24 blocks of where you look: Speed II and Strength for 30 seconds."),
        new Power("soul_shroud", 2, 60, "Shroud of night", "Enemies within 24 blocks of where you look: Blindness, Slowness II and Weakness for 15 seconds."),
        new Power("soul_leech", 3, 90, "Soul leech", "Within 24 blocks of where you look: enemies wither for 12 seconds, your side regenerates."),
        new Power("soul_reap", 4, 80, "Reaping", "Every monster within 32 blocks of where you look dies, and its soul is yours."),
        new Power("soul_kiss", 5, 200, "Kiss of the Archon", "Within 20 blocks of where you look: enemies lose a third of their health and are poisoned; your side gets Strength II, Speed II and Resistance for 45 seconds.")};

    private record Ware(String id, Item item, int n, int price) {}
    private static final Ware[] WARES = {
        new Ware("netherrack", Items.NETHERRACK, 16, 5), new Ware("soul_sand", Items.SOUL_SAND, 8, 10), new Ware("coal", Items.COAL, 8, 10), new Ware("quartz", Items.QUARTZ, 8, 15),
        new Ware("iron", Items.IRON_INGOT, 4, 20), new Ware("redstone", Items.REDSTONE, 8, 20), new Ware("gold", Items.GOLD_INGOT, 4, 30), new Ware("obsidian", Items.OBSIDIAN, 4, 40),
        new Ware("blaze_rod", Items.BLAZE_ROD, 2, 40), new Ware("ender_pearl", Items.ENDER_PEARL, 1, 50), new Ware("diamond", Items.DIAMOND, 1, 120), new Ware("netherite_scrap", Items.NETHERITE_SCRAP, 1, 400)};

    /** Each one of the same kind bought within the hour makes the next half as dear again: a mob farm does not print diamonds. */
    private static int price(UUID who, Ware w, long now) {
        List<Long> l = bought.get(who + w.id);
        int n = 0;
        if (l != null) { l.removeIf(t -> now - t > 72000 || t > now); n = l.size(); }
        return (int) Math.round(w.price * Math.pow(1.5, n));
    }

    private static boolean cool(ServerPlayerEntity p, String id) { return p.getWorld().getTime() >= ready.getOrDefault(p.getUuid() + id, 0L) || p.getWorld().getTime() + 100000 < ready.getOrDefault(p.getUuid() + id, 0L); }
    private static void rest(ServerPlayerEntity p, String id, int ticks) { ready.put(p.getUuid() + id, p.getWorld().getTime() + ticks); }

    // ---- the buttons of the worker trees

    private static List<LivingEntity> mine(ServerPlayerEntity p, double far, java.util.function.Predicate<Census.Rec> who) {
        List<LivingEntity> l = new ArrayList<>();
        for (Census.Rec r : Census.all()) if (p.getUuid().equals(r.owner) && r.live != null && r.live.isAlive() && r.live.getWorld() == p.getWorld() && r.live.squaredDistanceTo(p) <= far * far && who.test(r)) l.add(r.live);
        l.sort(java.util.Comparator.comparingDouble(e -> e.squaredDistanceTo(p)));
        return l;
    }

    private static List<LivingEntity> burrowers(ServerPlayerEntity p) { return mine(p, 16, r -> r.ebp.matches(".*(ravener|trygon|mawloc).*")); }
    private static boolean almoness(ServerPlayerEntity p) { DowData.Role role = DowWorld.playerRole(p); return role != null && role.row().ebps().contains("almoness") || !mine(p, 4000, r -> r.ebp.contains("almoness")).isEmpty(); }
    private static LivingEntity almonessAt(ServerPlayerEntity p) { DowData.Role role = DowWorld.playerRole(p); if (role != null && role.row().ebps().contains("almoness")) return p; List<LivingEntity> l = mine(p, 4000, r -> r.ebp.contains("almoness")); return l.isEmpty() ? p : l.get(0); }

    private record Blessing(String id, int step, int faith, String title, String help) {}
    private static final Blessing[] BLESSINGS = {
        new Blessing("alm_growth", 1, 10, "Blessing of growth", "Crops and saplings within 16 blocks of your Almoness grow."),
        new Blessing("alm_labour", 2, 15, "Blessing of labour", "Your workers within 24 blocks of her are swift for a minute."),
        new Blessing("alm_battle", 3, 30, "Blessing of battle", "Your soldiers within 24 blocks of her: Strength and Resistance for 45 seconds."),
        new Blessing("alm_spring", 4, 25, "Healing spring", "Everything of yours within 16 blocks of her regenerates for 20 seconds."),
        new Blessing("alm_light", 5, 5, "Guiding light", "She tells you where the nearest point lies that nobody holds.")};

    private static void feats(List<Deed> l, ServerPlayerEntity p, String race, int step, DowState.Choice c) {
        switch (race) {
            case "chaos" -> {
                if (step >= 4) l.add(new Deed("feat_engine", "Daemon engine", "A daemon of yours within 16 blocks that is below 40% health is bound into a daemon engine: he is gone, a Defiler or its like stands there. Every 5 minutes.", cool(p, "feat_engine") && !mine(p, 16, r -> r.kind == Census.Kind.WARRIOR && r.ebp.matches(".*(daemon|bloodletter|horror|plaguebearer|bloodthirster|flesh_hound).*") && r.live.getHealth() < r.live.getMaxHealth() * 0.4f).isEmpty()));
                if (step >= 5) l.add(new Deed("feat_sacrifice", "Sacrifice", "The Heretic nearest to you (within 16 blocks) dies, and everything of yours deals a fifth more damage for 90 seconds. Every 3 minutes.", cool(p, "feat_sacrifice") && !mine(p, 16, r -> r.kind == Census.Kind.WORKER).isEmpty()));
            }
            case "sisters" -> { if (almoness(p)) for (Blessing b : BLESSINGS) l.add(new Deed(b.id, b.title, step < b.step ? "Comes with worker upgrade " + b.step + ". " + b.help : b.help + " Costs " + b.faith + " Faith. Once a minute.", step >= b.step && Stock.faith(p) >= b.faith && cool(p, b.id))); }
            case "necrons" -> { if (step >= 5) l.add(new Deed("feat_break", "Break into Power", "Your Scarabs break the things in your hand into Power: 10 for each Requisition they are worth.", gg.dowcraft.apoc.world.Trade.worth(p.getMainHandStack().getItem()) > 0)); }
            case "orks" -> {
                if (step >= 3) l.add(new Deed("feat_mine", "Lay a mine", "The Gretchin nearest to you (within 24 blocks) buries TNT under a pressure plate where he stands. 30 Requisition.", c != null && c.bankReq >= 30 && !mine(p, 24, r -> r.kind == Census.Kind.WORKER).isEmpty()));
                if (step >= 4) l.add(new Deed("feat_kannon", "Shoot a Gretchin", "The Gretchin nearest to you (within 12 blocks) is shot out of a kannon to where you look, up to 64 blocks. He lands with half his health. Every 20 seconds.", cool(p, "feat_kannon") && !mine(p, 12, r -> r.kind == Census.Kind.WORKER).isEmpty()));
            }
            case "tau" -> {
                if (step >= 3) l.add(new Deed("feat_turret", "Instant turret", "A turret of yours that is still being built within 24 blocks of your XV30 commander (or of you) stands at once, at half health. Every 90 seconds.", cool(p, "feat_turret") && frame(p, 24, true) != null));
                if (step >= 3) l.add(new Deed("feat_lift", "Drone lift", "Drones carry the soldiers of yours nearest to you (within 8 blocks; " + (step >= 5 ? "two squads, 12 soldiers" : "one squad, 6 soldiers") + ") to where you look, up to 64 blocks. Every 30 seconds.", cool(p, "feat_lift")));
                if (step >= 4) l.add(new Deed("feat_platform", "Anti-grav platform", "A 5 by 5 platform that hangs where you look, 12 blocks ahead when you look into the air. Build on it. 20 Requisition.", c != null && c.bankReq >= 20));
                if (step >= 4) l.add(new Deed("feat_wall", "Wall section", "A wall 7 wide and 3 high where you look, across your line of sight. 15 Requisition.", c != null && c.bankReq >= 15));
                if (step >= 5) l.add(new Deed("feat_shield", "Shield", "Everything of yours within 12 blocks of you takes 40% less damage for 20 seconds. Every 90 seconds.", cool(p, "feat_shield")));
                if (step >= 5) l.add(new Deed("feat_prefab", "Prefab drop", "The building of yours nearest to you that is still being built (within 48 blocks) is dropped in finished. Costs a tenth of its price again. Every 2 minutes.", cool(p, "feat_prefab") && frame(p, 48, false) != null));
            }
            case "eldar" -> { if (step >= 5) l.add(new Deed("feat_webway", "Through the Webway", marks.containsKey(p.getUuid()) ? "Sets down the blocks you marked where you look. Every 2 minutes." : "Look at a build and use this to mark the 7 by 7 by 7 blocks around that spot. Use it again somewhere else and the Bonesinger moves them there through the Webway. Chests and the like stay.", cool(p, "feat_webway"))); }
            default -> {}
        }
    }

    /** Bonesinger: the cube a player marked to carry through the Webway. */
    private static final Map<UUID, BlockPos> marks = new HashMap<>();

    /** The nearest frame of his that is not finished. */
    private static gg.dowcraft.entity.StructureEntity frame(ServerPlayerEntity p, double far, boolean turret) {
        gg.dowcraft.entity.StructureEntity best = null;
        for (gg.dowcraft.entity.StructureEntity x : p.getServerWorld().getEntitiesByClass(gg.dowcraft.entity.StructureEntity.class, p.getBoundingBox().expand(far, 16, far), x -> x.isAlive() && !x.built() && p.getUuid().equals(x.owner()) && (!turret || x.part().equals("turret")))) if (best == null || x.squaredDistanceTo(p) < best.squaredDistanceTo(p)) best = x;
        return best;
    }

    private static String feat(ServerPlayerEntity p, ServerWorld w, String id) {
        MinecraftServer s = p.getServer();
        DowState.Choice c = choice(p);
        long until = w.getTime() + 1800;
        switch (id) {
            case "feat_sacrifice" -> {
                LivingEntity k = mine(p, 16, r -> r.kind == Census.Kind.WORKER).get(0);
                w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, k.getX(), k.getY() + 1, k.getZ(), 40, 0.3, 0.8, 0.3, 0.05);
                k.damage(w.getDamageSources().magic(), 99999);
                int n = 0;
                for (Census.Rec r : Census.all()) if (p.getUuid().equals(r.owner) && r.kind != Census.Kind.BUILDING) { gg.dowcraft.apoc.kit.Buffs.put(r.id, "sacrifice", "max_damage_weapon_modifier", 1, 1.2, until); gg.dowcraft.apoc.kit.Buffs.put(r.id, "sacrifice", "min_damage_weapon_modifier", 1, 1.2, until); n++; }
                rest(p, id, 3600);
                return "The Gods are pleased: " + n + " of yours fight harder for 90 seconds.";
            }
            case "feat_engine" -> {
                LivingEntity d = mine(p, 16, r -> r.kind == Census.Kind.WARRIOR && r.ebp.matches(".*(daemon|bloodletter|horror|plaguebearer|bloodthirster|flesh_hound).*") && r.live.getHealth() < r.live.getMaxHealth() * 0.4f).get(0);
                Sheets.VehicleRow row = Sheets.VEHICLES.stream().filter(v -> v.faction().equals("chaos") && v.id().matches(".*(defiler|decimator|hellbrute|soul_grinder|slaughterer|brass_scorpion).*") && !Heavy.titan(v.ebps())).findFirst().orElse(null);
                if (row == null) return "No daemon engine is known to your army.";
                gg.dowcraft.entity.VehicleEntity v = DowCraft.VEHICLE.create(w);
                v.setup(row.index(), 0, gg.dowcraft.entity.VehicleEntity.AUTO, p.getUuid());
                v.refreshPositionAndAngles(d.getX(), d.getY(), d.getZ(), d.getYaw(), 0);
                d.discard();
                w.spawnEntity(v);
                rest(p, id, 6000);
                return "The daemon is bound into a " + v.getName().getString() + ".";
            }
            case "feat_break", "bio_digest" -> {
                net.minecraft.item.ItemStack st = p.getMainHandStack();
                double worth = gg.dowcraft.apoc.world.Trade.worth(st.getItem()) * st.getCount();
                if (worth <= 0) return "That is worth nothing.";
                p.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, net.minecraft.item.ItemStack.EMPTY);
                if (id.equals("feat_break")) { c.bankPow += (int) Math.round(worth * 10); return "Broken into " + (int) Math.round(worth * 10) + " Power."; }
                Biomass.feed(s, p.getUuid(), worth * Biomass.DIGEST);
                return "Digested: " + (int) Math.round(worth * Biomass.DIGEST) + " biomass.";
            }
            case "feat_mine" -> {
                LivingEntity k = mine(p, 24, r -> r.kind == Census.Kind.WORKER).get(0);
                BlockPos at = k.getBlockPos();
                if (!w.getBlockState(at).isAir() || !w.getBlockState(at.down()).isOpaque() || w.getBlockEntity(at.down()) != null) return "He can't dig there.";
                c.bankReq -= 30;
                w.setBlockState(at.down(), net.minecraft.block.Blocks.TNT.getDefaultState());
                w.setBlockState(at, net.minecraft.block.Blocks.STONE_PRESSURE_PLATE.getDefaultState());
                k.requestTeleport(k.getX() + 1.5, k.getY(), k.getZ());
                return "A mine lies at " + at.toShortString() + ". Don't step on it.";
            }
            case "feat_kannon" -> {
                LivingEntity k = mine(p, 12, r -> r.kind == Census.Kind.WORKER).get(0);
                Vec3d at = aim(p);
                w.playSound(null, k.getBlockPos(), SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 0.8f, 1.4f);
                w.spawnParticles(ParticleTypes.CLOUD, k.getX(), k.getY() + 1, k.getZ(), 20, 0.3, 0.3, 0.3, 0.1);
                k.requestTeleport(at.x, at.y + 1, at.z);
                k.setHealth(Math.max(1, k.getHealth() / 2));
                rest(p, id, 400);
                return "Waaagh! He landed.";
            }
            case "feat_lift" -> {
                Vec3d to = aim(p);
                int most = Workers.level(p.getUuid(), DowWorld.playerFaction(p)) >= 5 ? 12 : 6, n = 0;
                List<LivingEntity> near = mine(p, 8, r -> r.kind == Census.Kind.WARRIOR);
                for (LivingEntity e : near) {
                    if (n >= most) break;
                    w.spawnParticles(ParticleTypes.END_ROD, e.getX(), e.getY() + 2.2, e.getZ(), 6, 0.3, 0.1, 0.3, 0.01);
                    e.teleport(w, to.x + (n % 4) - 1.5, to.y + 1, to.z + (n / 4) - 1, java.util.Set.of(), e.getYaw(), e.getPitch());
                    e.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 60, 0, true, false));
                    if (e instanceof WarriorEntity k) { k.setHome(BlockPos.ofFloored(to)); k.setObjective(BlockPos.ofFloored(to)); }
                    n++;
                }
                if (n == 0) return "No soldiers of yours stand near you.";
                rest(p, id, 600);
                return "Drones set down " + n + " of yours.";
            }
            case "feat_platform", "feat_wall" -> {
                boolean wall = id.equals("feat_wall");
                int fee = wall ? 15 : 20;
                if (c.bankReq < fee) return "That costs " + fee + " Requisition.";
                HitResult h = p.raycast(24, 0, false);
                BlockPos at = h.getType() == HitResult.Type.BLOCK ? ((BlockHitResult) h).getBlockPos().up() : BlockPos.ofFloored(p.getEyePos().add(p.getRotationVec(0).multiply(12)));
                boolean alongX = Math.abs(p.getRotationVec(0).z) > Math.abs(p.getRotationVec(0).x);
                int n = 0;
                for (int i = -(wall ? 3 : 2); i <= (wall ? 3 : 2); i++) for (int j = wall ? 0 : -2; j <= 2; j++) {
                    BlockPos q = wall ? (alongX ? at.add(i, j, 0) : at.add(0, j, i)) : at.add(i, 0, j);
                    if (!w.getBlockState(q).isReplaceable() || !gg.dowcraft.apoc.world.Zone.has(s, p.getUuid(), q) && wall) continue;
                    w.setBlockState(q, (wall ? net.minecraft.block.Blocks.WHITE_CONCRETE : net.minecraft.block.Blocks.SMOOTH_QUARTZ).getDefaultState());
                    n++;
                }
                if (n == 0) return wall ? "A wall only stands on free ground inside your own area." : "There is no room there.";
                c.bankReq -= fee;
                DowWorld.state(s).markDirty();
                return wall ? "The wall stands." : "The platform hangs.";
            }
            case "feat_shield" -> {
                int n = 0;
                for (LivingEntity e : mine(p, 12, r -> true)) { e.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 400, 1, true, true)); n++; }
                p.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 400, 1, true, true));
                w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1, p.getZ(), 80, 6, 1, 6, 0.02);
                rest(p, id, 1800);
                return "Shielded: you and " + n + " of yours.";
            }
            case "feat_webway" -> {
                HitResult h = p.raycast(32, 0, false);
                if (h.getType() != HitResult.Type.BLOCK) return "Look at a block within 32 blocks.";
                BlockPos at = ((BlockHitResult) h).getBlockPos();
                BlockPos from = marks.get(p.getUuid());
                if (from == null) { marks.put(p.getUuid(), at); return "Marked: the 7 by 7 by 7 blocks around " + at.getX() + ", " + at.getY() + ", " + at.getZ() + ". Now look where they should stand and use this again."; }
                marks.remove(p.getUuid());
                if (!from.isWithinDistance(at, 400)) return "That is too far: 400 blocks at most. The mark is gone.";
                BlockPos to = at.up(4);
                Map<BlockPos, net.minecraft.block.BlockState> got = new HashMap<>();
                for (BlockPos q : BlockPos.iterate(from.add(-3, -3, -3), from.add(3, 3, 3))) {
                    net.minecraft.block.BlockState b = w.getBlockState(q);
                    if (b.isAir() || w.getBlockEntity(q) != null || b.getHardness(w, q) < 0 || !gg.dowcraft.apoc.world.Zone.has(s, p.getUuid(), q)) continue;
                    got.put(q.subtract(from).toImmutable(), b);
                }
                if (got.isEmpty()) return "Nothing there is yours to move. It has to stand inside your own area.";
                for (BlockPos d : got.keySet()) w.setBlockState(from.add(d), net.minecraft.block.Blocks.AIR.getDefaultState(), 2);
                int n = 0;
                for (var e : got.entrySet()) { BlockPos q = to.add(e.getKey()); if (w.getBlockState(q).isReplaceable()) { w.setBlockState(q, e.getValue(), 2); n++; } else net.minecraft.block.Block.dropStacks(e.getValue(), w, q); }
                w.spawnParticles(ParticleTypes.PORTAL, to.getX(), to.getY(), to.getZ(), 200, 3, 3, 3, 0.2);
                w.spawnParticles(ParticleTypes.PORTAL, from.getX(), from.getY(), from.getZ(), 200, 3, 3, 3, 0.2);
                rest(p, id, 2400);
                return "The Bonesinger sang " + n + " blocks through the Webway.";
            }
            case "feat_turret", "feat_prefab" -> {
                boolean turret = id.equals("feat_turret");
                gg.dowcraft.entity.StructureEntity x = frame(p, turret ? 24 : 48, turret);
                if (x == null) return "Nothing of yours is being built near.";
                if (!turret) {
                    int fee = x.row() == null ? 0 : (int) Math.round(x.row().cost().getOrDefault("dowcraft:requisition", 0) * 0.1);
                    if (c.bankReq < fee) return "The drop costs " + fee + " Requisition.";
                    c.bankReq -= fee;
                }
                x.build(1f);
                if (turret) x.setHealth(x.getMaxHealth() * 0.5f);
                w.spawnParticles(ParticleTypes.CLOUD, x.getX(), x.getY() + 2, x.getZ(), 60, 2, 2, 2, 0.05);
                rest(p, id, turret ? 1800 : 2400);
                return turret ? "The turret stands, at half health." : "Dropped in, finished.";
            }
            case "bio_req", "bio_pow" -> {
                if (!Biomass.spend(s, p.getUuid(), Biomass.SURGE_COST)) return "Not enough biomass.";
                if (id.equals("bio_req")) c.bankReq += (int) Biomass.SURGE_REQ; else c.bankPow += (int) Biomass.SURGE_POW;
                return "The swarm gives up " + (int) Biomass.SURGE_COST + " biomass.";
            }
            case "bio_tunnel", "bio_burrow" -> {
                boolean brood = id.equals("bio_burrow");
                BlockPos from = p.getBlockPos(), to = BlockPos.ofFloored(aim(p, brood ? 40 : 120)).up();
                double far = Math.sqrt(from.getSquaredDistance(to));
                if (far < 6) return "Look at a place further away.";
                if (far > (brood ? 40 : 120)) return "Too far: " + (brood ? 40 : 120) + " blocks at most.";
                if (brood) {
                    List<LivingEntity> l = burrowers(p);
                    Tunnels.start(w, p.getUuid(), l.get(0).getBlockPos(), to, 2, 4, null);
                    for (LivingEntity e : l) if (e instanceof WarriorEntity x) x.order(to, null);
                    return l.size() + " of the brood burrow there.";
                }
                if (!Biomass.spend(s, p.getUuid(), far * Biomass.TUNNEL)) return "That tunnel needs " + (int) (far * Biomass.TUNNEL) + " biomass.";
                Tunnels.start(w, p.getUuid(), from, to, 3, 2, () -> { if (s.getPlayerManager().getPlayer(p.getUuid()) != null) p.sendMessage(net.minecraft.text.Text.literal("The tunnel is dug.").formatted(net.minecraft.util.Formatting.GREEN), false); });
                return "The Rippers dig: " + (int) far + " blocks, about " + (int) (far / 2) + " seconds.";
            }
            default -> {}
        }
        for (Blessing b : BLESSINGS) if (b.id.equals(id)) {
            LivingEntity a = almonessAt(p);
            Stock.pray(p, b.faith);
            rest(p, id, 1200);
            Vec3d at = a.getPos();
            w.spawnParticles(ParticleTypes.END_ROD, at.x, at.y + 1, at.z, 60, 4, 1, 4, 0.02);
            switch (id) {
                case "alm_growth" -> { int n = 0; for (BlockPos q : BlockPos.iterate(a.getBlockPos().add(-16, -3, -16), a.getBlockPos().add(16, 3, 16))) { net.minecraft.block.BlockState st = w.getBlockState(q); if ((st.getBlock() instanceof net.minecraft.block.CropBlock || st.getBlock() instanceof net.minecraft.block.SaplingBlock) && st.getBlock() instanceof net.minecraft.block.Fertilizable f && f.isFertilizable(w, q, st) && n < 60) { f.grow(w, w.random, q, st); n++; } } return b.title + ": " + n + " plants grew."; }
                case "alm_labour" -> { List<LivingEntity> l = around(p, w, at, 24, 1); l.removeIf(e -> !(e instanceof WorkerEntity)); give(l, StatusEffects.SPEED, 60, 2); give(l, StatusEffects.HASTE, 60, 2); return b.title + ": " + l.size() + " workers."; }
                case "alm_battle" -> { List<LivingEntity> l = around(p, w, at, 24, 1); give(l, StatusEffects.STRENGTH, 45, 1); give(l, StatusEffects.RESISTANCE, 45, 1); return b.title + ": " + l.size() + " touched."; }
                case "alm_spring" -> { List<LivingEntity> l = around(p, w, at, 16, 1); give(l, StatusEffects.REGENERATION, 20, 2); return b.title + ": " + l.size() + " touched."; }
                default -> {
                    DowState st = DowWorld.state(s);
                    DowState.Point best = null;
                    for (DowState.Point q : st.points) if (q.owner != c.faction && (best == null || q.pos.getSquaredDistance(p.getBlockPos()) < best.pos.getSquaredDistance(p.getBlockPos()))) best = q;
                    if (best == null) return "Every point is yours.";
                    w.spawnParticles(ParticleTypes.END_ROD, best.pos.getX() + 0.5, best.pos.getY() + 2, best.pos.getZ() + 0.5, 200, 0.2, 12, 0.2, 0.01);
                    return "The light points to " + best.pos.getX() + ", " + best.pos.getZ() + ": " + (int) Math.sqrt(best.pos.getSquaredDistance(p.getBlockPos())) + " blocks away.";
                }
            }
        }
        return "";
    }

    public static String head(ServerPlayerEntity p) {
        int f = DowWorld.playerFaction(p);
        String race = race(f);
        int step = Workers.level(p.getUuid(), f);
        List<String> l = new ArrayList<>();
        if (banks(race, step)) l.add("Experience bank: " + banked(p.getServer(), p.getUuid()) + " points (you carry " + carried(p) + ")");
        if (race.equals("dark_eldar") && on(WorldOption.SOUL_POWERS)) l.add("Souls: " + (int) Stock.souls(p));
        if (race.equals("sisters") && Feats.on()) l.add("Faith: " + (int) Stock.faith(p));
        if (Biomass.has(p.getServer(), p.getUuid())) l.add(Biomass.line(p.getServer(), p.getUuid()));
        return String.join(". ", l);
    }

    public static List<Deed> list(ServerPlayerEntity p) {
        List<Deed> l = new ArrayList<>();
        int f = DowWorld.playerFaction(p);
        if (f < 0) return l;
        String race = race(f);
        DowState.Choice c = choice(p);
        int step = Workers.level(p.getUuid(), f), tier = c == null ? 0 : c.tier - 1;
        MinecraftServer s = p.getServer();
        if (banks(race, step)) {
            boolean home = home(p, c);
            int have = banked(s, p.getUuid()), mine = carried(p);
            String where = home ? "" : " Only within 32 blocks of your Headquarters.";
            l.add(new Deed("bank_in5", "Store 5 levels", "Puts up to 5 of your levels into the bank of your Headquarters." + where, home && mine > 0));
            l.add(new Deed("bank_in", "Store all levels", "Puts all your experience into the bank." + where, home && mine > 0));
            l.add(new Deed("bank_out5", "Take 5 levels", "Takes the experience for 5 levels (55 points) out of the bank." + where, home && have > 0));
            l.add(new Deed("bank_out", "Take everything", "Takes all banked experience." + where, home && have > 0));
            Jobs.Job j = Jobs.get("enchant");
            if (j != null && j.needs(race) <= step) for (int g = 1; g <= 3; g++) {
                boolean can = workerNear(p) && have >= points(5 * g) && p.getInventory().count(Items.LAPIS_LAZULI) >= g && fit(p.getMainHandStack());
                l.add(new Deed("enchant" + g, "Enchant, grade " + g, "A worker within 16 blocks enchants what you hold, as an enchanting table would at level " + 10 * g + ". Costs " + points(5 * g) + " points from the bank and " + g + " lapis.", can));
            }
        }
        if (race.equals("dark_eldar") && banks(race, step)) l.add(new Deed("soul_xp", "Souls into experience", "50 souls become 20 points of experience in the bank. A poor trade, on purpose.", Stock.souls(p) >= 50));
        if (race.equals("dark_eldar") && on(WorldOption.SOUL_POWERS)) for (Power w : POWERS) {
            if (tier < w.tier) { l.add(new Deed(w.id, w.title, "Comes with tier " + w.tier + ". " + w.help, false)); continue; }
            l.add(new Deed(w.id, w.title, w.help + " Costs " + w.souls + " souls. Once a minute.", Stock.souls(p) >= w.souls && cool(p, w.id)));
        }
        if (Feats.on()) feats(l, p, race, step, c);
        if (Biomass.has(s, p.getUuid())) {
            double bio = Biomass.get(s, p.getUuid());
            if (step >= 2) l.add(new Deed("bio_tunnel", "Dig a tunnel", "Your Rippers dig a real tunnel from where you stand to where you look, up to 120 blocks: three wide, down under the ground and up again, 2 blocks a second. Only through natural ground. Costs " + Biomass.TUNNEL + " biomass a block. Two at a time.", Tunnels.running(p.getUuid()) < 2 && bio >= 20));
            else l.add(new Deed("bio_tunnel", "Dig a tunnel", "Comes with the second worker upgrade.", false));
            l.add(new Deed("bio_burrow", "Burrow", "Your Raveners, Trygons and Mawlocs within 16 blocks dig their own way to where you look, up to 40 blocks, 4 blocks a second, and go there.", !burrowers(p).isEmpty()));
            if (step >= 5) {
                l.add(new Deed("bio_digest", "Digest what you hold", "The digestion pool turns the things in your hand into biomass: " + (int) Biomass.DIGEST + " for each Requisition they are worth.", gg.dowcraft.apoc.world.Trade.worth(p.getMainHandStack().getItem()) > 0));
                l.add(new Deed("bio_req", "Requisition surge", (int) Biomass.SURGE_COST + " biomass become " + (int) Biomass.SURGE_REQ + " Requisition.", bio >= Biomass.SURGE_COST));
                l.add(new Deed("bio_pow", "Power surge", (int) Biomass.SURGE_COST + " biomass become " + (int) Biomass.SURGE_POW + " Power.", bio >= Biomass.SURGE_COST));
            }
        }
        if (race.equals("daemons") && on(WorldOption.DAEMON_ECONOMY)) {
            int have = banked(s, p.getUuid());
            int price = step >= 5 ? 75 : 150;
            if (step >= 3) l.add(new Deed("possess", "Possession", "A Lost Soul of yours takes the body of a weak enemy soldier or worker within 10 blocks of it. The Lost Soul is gone; the body changes sides and keeps all it can do: an enemy worker gathers and works for you. Not Tyranids, Necrons or Daemons, no leaders. Costs " + price + " points (half from the fifth worker upgrade). Every 2 minutes, every minute from the fourth.", have >= price && cool(p, "possess")));
            else l.add(new Deed("possess", "Possession", "Comes with the third worker upgrade.", false));
            for (Ware w : WARES) { int cost = price(p.getUuid(), w, p.getWorld().getTime()); l.add(new Deed("buy_" + w.id, w.n + " " + w.item.getName().getString(), "Turns " + cost + " points of experience into " + w.n + " " + w.item.getName().getString() + ", put into your Headquarters' store. Each one within the hour makes the next half as dear again.", have >= cost)); }
        }
        return l;
    }

    private static boolean fit(ItemStack s) { return !s.isEmpty() && (s.isOf(Items.BOOK) || s.isEnchantable()); }

    public static void open(ServerPlayerEntity p, String said) {
        NbtCompound n = new NbtCompound();
        n.putString("t", "deeds");
        n.putString("said", said);
        n.putString("head", head(p));
        NbtList l = new NbtList();
        for (Deed d : list(p)) { NbtCompound o = new NbtCompound(); o.putString("id", d.id); o.putString("title", d.title); o.putString("help", d.help); o.putBoolean("on", d.on); l.add(o); }
        n.put("list", l);
        PlanNet.send(p, n);
    }

    public static int count(ServerPlayerEntity p) { return list(p).size(); }

    // ---- doing one

    public static String act(ServerPlayerEntity p, String id) {
        if (id.isEmpty()) return "";
        Deed d = list(p).stream().filter(x -> x.id.equals(id)).findFirst().orElse(null);
        if (d == null) return "";
        if (!d.on) return "Not now: " + d.help;
        MinecraftServer s = p.getServer();
        ServerWorld w = p.getServerWorld();
        UUID me = p.getUuid();
        int have = banked(s, me), mine = carried(p);
        if (id.startsWith("bank_in")) {
            int n = id.equals("bank_in") ? mine : Math.min(mine, mine - points(Math.max(0, p.experienceLevel - 5)));
            carry(p, mine - n); bank(s, me, n);
            return n + " points stored.";
        }
        if (id.startsWith("bank_out")) {
            int n = id.equals("bank_out") ? have : Math.min(have, points(5));
            bank(s, me, -n); p.addExperience(n);
            return n + " points taken.";
        }
        if (id.startsWith("enchant")) {
            int g = id.charAt(7) - '0';
            ItemStack held = p.getMainHandStack();
            var table = w.getRegistryManager().get(RegistryKeys.ENCHANTMENT).getEntryList(EnchantmentTags.IN_ENCHANTING_TABLE);
            ItemStack done = EnchantmentHelper.enchant(w.random, held.copyWithCount(1), 10 * g, w.getRegistryManager(), table);
            if (!done.hasEnchantments() && !done.isOf(Items.ENCHANTED_BOOK)) return "Nothing fits this thing.";
            bank(s, me, -points(5 * g));
            p.getInventory().remove(x -> x.isOf(Items.LAPIS_LAZULI), g, p.playerScreenHandler.getCraftingInput());
            held.decrement(1);
            if (held.isEmpty()) p.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, done); else p.getInventory().offerOrDrop(done);
            w.playSound(null, p.getBlockPos(), SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, SoundCategory.PLAYERS, 1, 1);
            return "Your worker enchanted it.";
        }
        if (id.equals("soul_xp")) { Stock.spend(p, 50); bank(s, me, 20); return "50 souls became 20 points."; }
        if (id.startsWith("soul_")) {
            Power pw = null;
            for (Power x : POWERS) if (x.id.equals(id)) pw = x;
            Vec3d at = aim(p);
            Stock.spend(p, pw.souls);
            rest(p, id, 1200);
            int n = soul(p, w, id, at);
            w.spawnParticles(ParticleTypes.SCULK_SOUL, at.x, at.y + 1, at.z, 120, 8, 2, 8, 0.02);
            w.playSound(null, BlockPos.ofFloored(at), SoundEvents.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.PLAYERS, 0.6f, 0.6f);
            return pw.title + ": " + n + " touched.";
        }
        if (id.startsWith("feat_") || id.startsWith("alm_") || id.startsWith("bio_")) return feat(p, w, id);
        if (id.equals("possess")) return possess(p, w);
        if (id.startsWith("buy_")) for (Ware x : WARES) if (id.equals("buy_" + x.id)) {
            int cost = price(me, x, w.getTime());
            bank(s, me, -cost);
            bought.computeIfAbsent(me + x.id, k -> new ArrayList<>()).add(w.getTime());
            DowWorld.store(s, me, x.item, x.n);
            return "Bought: " + x.n + " " + x.item.getName().getString() + ", now in your Headquarters' store.";
        }
        return "";
    }

    /** Where he looks, up to 64 blocks; else where he stands. */
    private static Vec3d aim(ServerPlayerEntity p) { return aim(p, 64); }

    private static Vec3d aim(ServerPlayerEntity p, double far) {
        HitResult h = p.raycast(far, 0, false);
        return h instanceof BlockHitResult b && h.getType() == HitResult.Type.BLOCK ? Vec3d.ofCenter(b.getBlockPos()) : p.getPos();
    }

    // ---- friend and foe around a place

    /** 1 friend, -1 foe, 0 neither. */
    private static int side(LivingEntity e, ServerPlayerEntity p, int f) {
        if (e == p) return 1;
        if (e instanceof StructureEntity || e.isSpectator()) return 0;
        if (e instanceof ServerPlayerEntity q) { int g = DowWorld.playerFaction(q); return g < 0 || q.isCreative() ? 0 : g == f || Teams.allied(g, f) ? 1 : -1; }
        Census.Rec r = Census.get(e.getUuid());
        if (r != null) return r.faction == f || Teams.allied(r.faction, f) ? 1 : -1;
        return e instanceof HostileEntity ? -1 : 0;
    }

    private static List<LivingEntity> around(ServerWorld w, int f, Vec3d at, double far, int which) {
        return w.getEntitiesByClass(LivingEntity.class, new Box(at, at).expand(far, 12, far), e -> e.isAlive() && e.squaredDistanceTo(at) <= far * far + 144 && side(e, null, f) == which);
    }

    private static List<LivingEntity> around(ServerPlayerEntity p, ServerWorld w, Vec3d at, double far, int which) {
        int f = DowWorld.playerFaction(p);
        return w.getEntitiesByClass(LivingEntity.class, new Box(at, at).expand(far, 12, far), e -> e.isAlive() && e.squaredDistanceTo(at) <= far * far + 144 && side(e, p, f) == which);
    }

    private static void give(List<LivingEntity> l, RegistryEntry<StatusEffect> what, int seconds, int level) { for (LivingEntity e : l) e.addStatusEffect(new StatusEffectInstance(what, seconds * 20, level - 1)); }

    private static int soul(ServerPlayerEntity p, ServerWorld w, String id, Vec3d at) {
        switch (id) {
            case "soul_feast" -> { List<LivingEntity> l = around(p, w, at, 24, 1); give(l, StatusEffects.SPEED, 30, 2); give(l, StatusEffects.STRENGTH, 30, 1); return l.size(); }
            case "soul_shroud" -> { List<LivingEntity> l = around(p, w, at, 24, -1); give(l, StatusEffects.BLINDNESS, 15, 1); give(l, StatusEffects.SLOWNESS, 15, 2); give(l, StatusEffects.WEAKNESS, 15, 1); return l.size(); }
            case "soul_leech" -> { List<LivingEntity> foe = around(p, w, at, 24, -1), own = around(p, w, at, 24, 1); give(foe, StatusEffects.WITHER, 12, 2); give(own, StatusEffects.REGENERATION, 12, 2); return foe.size() + own.size(); }
            case "soul_reap" -> {
                int n = 0;
                for (LivingEntity e : around(p, w, at, 32, -1)) if (e instanceof HostileEntity && Census.get(e.getUuid()) == null && !e.hasCustomName() && e.getMaxHealth() <= 100) { e.damage(w.getDamageSources().magic(), 10000); Stock.gift(p, 4); n++; }
                return n;
            }
            default -> {
                List<LivingEntity> foe = around(p, w, at, 20, -1), own = around(p, w, at, 20, 1);
                for (LivingEntity e : foe) e.damage(w.getDamageSources().magic(), Math.max(4, e.getMaxHealth() * 0.3f));
                give(foe, StatusEffects.POISON, 10, 2);
                give(own, StatusEffects.STRENGTH, 45, 2); give(own, StatusEffects.SPEED, 45, 2); give(own, StatusEffects.RESISTANCE, 45, 1);
                return foe.size() + own.size();
            }
        }
    }

    // ---- potions count for soldiers

    /** Strength and Weakness change what a soldier's weapon does (Minecraft only knows them for a player's fist and sword). */
    public static float brew(LivingEntity by, boolean ranged) {
        if (by instanceof ServerPlayerEntity && !ranged || by.getStatusEffects().isEmpty()) return 1;
        float n = 1;
        StatusEffectInstance s = by.getStatusEffect(StatusEffects.STRENGTH), k = by.getStatusEffect(StatusEffects.WEAKNESS);
        if (s != null) n *= 1 + 0.3f * (s.getAmplifier() + 1);
        if (k != null) n *= Math.max(0.1f, 1 - 0.3f * (k.getAmplifier() + 1));
        return n;
    }

    /** Once a second: a support vehicle with splash potions in its chests throws one every 8 seconds, harm at foes, the rest at friends who need it. */
    public static void drop(MinecraftServer s) {
        if (!on(WorldOption.POTION_DROPPER)) return;
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (r.kind != Census.Kind.VEHICLE || !(r.live instanceof VehicleEntity v) || r.owner == null && !v.getCommandTags().contains(gg.dowcraft.apoc.ai.Larder.SUPPLY) || !v.isAlive() || !(v.getWorld() instanceof ServerWorld w)) continue;
            var cargo = ((gg.dowcraft.apoc.kit.Hold.Bay) v).apoc$cargo();
            int drops = r.owner == null ? 1 : gg.dowcraft.apoc.kit.Titans.droppers(v);
            if (drops < 1 || cargo == null || cargo.size() == 0 || w.getTime() - dropped.getOrDefault(r.id, -999L) < 160 / drops) continue;
            for (int i = 0; i < cargo.size(); i++) {
                ItemStack st = cargo.getStack(i);
                if (!st.isOf(Items.SPLASH_POTION) && !st.isOf(Items.LINGERING_POTION)) continue;
                var c = st.get(DataComponentTypes.POTION_CONTENTS);
                if (c == null) continue;
                boolean harm = false, any = false;
                for (StatusEffectInstance e : c.getEffects()) { any = true; harm |= !e.getEffectType().value().isBeneficial(); }
                if (!any) continue;
                boolean bad = harm;
                LivingEntity to = null;
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, v.getBoundingBox().expand(12, 6, 12), x -> x.isAlive() && x != v && !(x instanceof StructureEntity))) {
                    Census.Rec t = Census.get(e.getUuid());
                    int g = t != null ? t.faction : e instanceof ServerPlayerEntity q ? DowWorld.playerFaction(q) : -1;
                    boolean friend = g >= 0 && (g == r.faction || Teams.allied(g, r.faction)), foe = g >= 0 ? !friend : e instanceof HostileEntity;
                    if (bad ? !foe : !friend || e instanceof VehicleEntity || e.getHealth() >= e.getMaxHealth() && e.getAttacker() == null) continue;
                    if (to == null || e.squaredDistanceTo(v) < to.squaredDistanceTo(v)) to = e;
                }
                if (to == null) continue;
                PotionEntity pot = new PotionEntity(w, v.getX(), v.getY() + v.getHeight() + 0.5, v.getZ());
                pot.setItem(st.copyWithCount(1));
                double dx = to.getX() - v.getX(), dz = to.getZ() - v.getZ(), far = Math.sqrt(dx * dx + dz * dz);
                pot.setVelocity(dx, far * 0.25 + (to.getY() - v.getY()) , dz, (float) Math.min(1.1, 0.35 + far * 0.06), 2);
                w.spawnEntity(pot);
                st.decrement(1); cargo.markDirty();
                dropped.put(r.id, w.getTime());
                break;
            }
        }
    }

    // ---- Daemons: kills into experience, villages into loot, Possession

    private static UUID daemon(MinecraftServer s, DamageSource src) {
        var by = src.getAttacker();
        if (by == null) return null;
        if (by instanceof ServerPlayerEntity p) return race(DowWorld.playerFaction(p)).equals("daemons") ? p.getUuid() : null;
        Census.Rec r = Census.get(by.getUuid());
        return r != null && r.owner != null && race(r.faction).equals("daemons") ? r.owner : null;
    }

    public static void died(LivingEntity e, DamageSource src) {
        if (e.getWorld().isClient || e.getServer() == null || !on(WorldOption.DAEMON_ECONOMY)) return;
        MinecraftServer s = e.getServer();
        UUID who = daemon(s, src);
        if (who == null) return;
        int worth = e instanceof VehicleEntity ? 20 : e instanceof WarriorEntity || e instanceof WorkerEntity || e instanceof ServerPlayerEntity ? 10 : e instanceof VillagerEntity ? 8 : e instanceof HostileEntity ? 5 : e instanceof AnimalEntity ? 1 : e instanceof StructureEntity ? 0 : 2;
        if (worth > 0 && on(WorldOption.XP_BANK)) bank(s, who, worth);
        if (!(e instanceof VillagerEntity v)) return;
        DowWorld.store(s, who, Items.EMERALD, 2);
        // Pillage, the Daemons' research: 1 the last villager releases all, 2 each gives half at once, 3 each gives all at once
        int pillage = gg.dowcraft.apoc.tech.Extra.level(gg.dowcraft.apoc.tech.Tech.of(who), gg.dowcraft.apoc.tech.Extra.PILLAGE);
        if (pillage <= 0) return;
        List<ItemStack> pile = piles.computeIfAbsent(who, k -> new ArrayList<>());
        int now = 0;
        for (var o : v.getOffers()) {
            if (o.isDisabled()) continue;
            ItemStack st = o.getSellItem().copy();
            int take = pillage >= 3 ? st.getCount() : pillage == 2 ? (st.getCount() + 1) / 2 : 0;
            if (take > 0) { DowWorld.store(s, who, st.getItem(), take); now += take; st.decrement(take); }
            if (!st.isEmpty() && pile.size() < 400) pile.add(st);
        }
        boolean last = e.getWorld().getEntitiesByClass(VillagerEntity.class, e.getBoundingBox().expand(64, 48, 64), x -> x.isAlive() && x != e).isEmpty();
        int n = 0;
        if (last) { for (ItemStack st : pile) { DowWorld.store(s, who, st.getItem(), st.getCount()); n += st.getCount(); } pile.clear(); }
        if (s.getPlayerManager().getPlayer(who) instanceof ServerPlayerEntity p) {
            if (last && n > 0) p.sendMessage(net.minecraft.text.Text.literal("The village is no more. All its people were trading is yours: " + (n + now) + " things lie in your Headquarters' store.").formatted(net.minecraft.util.Formatting.GOLD), false);
            else if (now > 0) p.sendMessage(net.minecraft.text.Text.literal("Pillaged: " + now + " trade goods.").formatted(net.minecraft.util.Formatting.GOLD), true);
        }
    }

    /** A village the mod only counts (nobody near) falls to Daemons: two emeralds for each of its people. */
    public static void sacked(ServerPlayerEntity p, int folk) {
        if (!on(WorldOption.DAEMON_ECONOMY) || folk <= 0 || !race(DowWorld.playerFaction(p)).equals("daemons")) return;
        DowWorld.store(p.getServer(), p.getUuid(), Items.EMERALD, 2 * folk);
        if (on(WorldOption.XP_BANK)) bank(p.getServer(), p.getUuid(), 8 * folk);
    }

    /** A Lost Soul takes a body: the unit keeps what it is and can do, and is yours from now on. Soldiers and workers. */
    private static String possess(ServerPlayerEntity p, ServerWorld w) {
        DowState.Choice c = choice(p);
        WorkerEntity soul = null;
        LivingEntity body = null;
        for (Census.Rec r : Census.all()) {
            if (r.kind != Census.Kind.WORKER || !p.getUuid().equals(r.owner) || !(r.live instanceof WorkerEntity k) || !k.isAlive() || k.getWorld() != w || Teams.turned(k) >= 0) continue;
            for (LivingEntity x : w.getEntitiesByClass(LivingEntity.class, k.getBoundingBox().expand(10, 5, 10), x -> x.isAlive() && weak(x, c.faction))) if (body == null || x.squaredDistanceTo(k) < body.squaredDistanceTo(soul)) { body = x; soul = k; }
        }
        if (body == null) return "No weak enemy soldier or worker stands within 10 blocks of one of your Lost Souls.";
        int lvl = Workers.level(p.getUuid(), c.faction);
        bank(p.getServer(), p.getUuid(), lvl >= 5 ? -75 : -150);
        rest(p, "possess", lvl >= 4 ? 1200 : 2400);
        w.spawnParticles(ParticleTypes.SOUL, body.getX(), body.getY() + 1, body.getZ(), 40, 0.4, 0.8, 0.4, 0.03);
        w.playSound(null, body.getBlockPos(), SoundEvents.ENTITY_VEX_CHARGE, SoundCategory.HOSTILE, 1, 0.5f);
        soul.discard();
        float hp = body.getHealth();
        String was;
        if (body instanceof WarriorEntity x) {
            was = x.role() == null ? "soldier" : x.role().name();
            x.setup(x.faction(), c.army, x.slot(), p.getUuid());
            x.setSquad(c.nextSquad++);
            x.setTarget(null);
            x.setHome(x.getBlockPos());
        } else {
            WorkerEntity k = (WorkerEntity) body;
            was = "worker";
            k.setup(k.faction(), c.army, p.getUuid(), 0, c.hq);
            k.setGather(0);
        }
        body.setHealth(Math.min(body.getMaxHealth(), hp));
        Teams.turn(body, c.faction);
        Census.refresh();
        return "Your Lost Soul took the " + was + ". It is yours now, with all it can do.";
    }

    /** Once a second: a computer Dark Eldar army uses the soul powers of its tier where its real troops fight, one a minute. */
    public static void archons(MinecraftServer s) {
        if (!on(WorldOption.SOUL_POWERS) || !gg.dowcraft.apoc.ai.Ways.on()) return;
        java.util.Set<Integer> done = new java.util.HashSet<>();
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (r.kind != Census.Kind.WARRIOR || !(r.live instanceof WarriorEntity x) || !x.isAlive() || !(x.getWorld() instanceof ServerWorld w) || !race(r.faction).equals("dark_eldar") || !Jobs.computer(r.owner) || !done.add(r.faction)) continue;
            LivingEntity foe = x.getTarget();
            if (foe == null || !foe.isAlive() || w.getTime() < ready.getOrDefault("archon" + r.faction, 0L)) { done.remove(r.faction); continue; }
            int tier = Workers.level(null, r.faction) + 1;
            if (tier < 1) continue;
            ready.put("archon" + r.faction, w.getTime() + 1200);
            Vec3d at = foe.getPos();
            List<LivingEntity> own = around(w, r.faction, at, 24, 1), foes = around(w, r.faction, at, 24, -1);
            String name;
            // the strongest it has that fits: weaken many foes, else strengthen its own
            if (tier >= 5 && foes.size() >= 4) { name = "Kiss of the Archon"; for (LivingEntity e : foes) e.damage(w.getDamageSources().magic(), Math.max(4, e.getMaxHealth() * 0.3f)); give(foes, StatusEffects.POISON, 10, 2); give(own, StatusEffects.STRENGTH, 45, 2); give(own, StatusEffects.SPEED, 45, 2); }
            else if (tier >= 3 && foes.size() >= 3) { name = "Soul leech"; give(foes, StatusEffects.WITHER, 12, 2); give(own, StatusEffects.REGENERATION, 12, 2); }
            else if (tier >= 2 && foes.size() >= 2) { name = "Shroud of night"; give(foes, StatusEffects.BLINDNESS, 15, 1); give(foes, StatusEffects.SLOWNESS, 15, 2); give(foes, StatusEffects.WEAKNESS, 15, 1); }
            else { name = "Feast of pain"; give(own, StatusEffects.SPEED, 30, 2); give(own, StatusEffects.STRENGTH, 30, 1); }
            w.spawnParticles(ParticleTypes.SCULK_SOUL, at.x, at.y + 1, at.z, 120, 8, 2, 8, 0.02);
            w.playSound(null, BlockPos.ofFloored(at), SoundEvents.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 0.6f, 0.6f);
            for (LivingEntity e : foes) if (e instanceof ServerPlayerEntity p) p.sendMessage(net.minecraft.text.Text.literal("The Dark Eldar spend souls: " + name + ".").formatted(net.minecraft.util.Formatting.DARK_PURPLE), true);
        }
    }

    /** Once a second: a computer Daemon army's Lost Souls possess too, from its third tier, one body every two minutes. */
    public static void armies(MinecraftServer s) {
        if (!on(WorldOption.DAEMON_ECONOMY) || !gg.dowcraft.apoc.ai.Ways.on()) return;
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (r.kind != Census.Kind.WORKER || r.owner != null || !(r.live instanceof WorkerEntity k) || !k.isAlive() || Teams.turned(k) >= 0 || !race(k.faction()).equals("daemons") || !(k.getWorld() instanceof ServerWorld w)) continue;
            int f = k.faction();
            if (Workers.level(null, f) < 3 || w.getTime() < ready.getOrDefault("army" + f, 0L)) continue;
            LivingEntity body = null;
            for (LivingEntity x : w.getEntitiesByClass(LivingEntity.class, k.getBoundingBox().expand(10, 5, 10), x -> x.isAlive() && weak(x, f))) if (body == null || x.squaredDistanceTo(k) < body.squaredDistanceTo(k)) body = x;
            if (body == null) continue;
            ready.put("army" + f, w.getTime() + 2400);
            w.spawnParticles(ParticleTypes.SOUL, body.getX(), body.getY() + 1, body.getZ(), 40, 0.4, 0.8, 0.4, 0.03);
            w.playSound(null, body.getBlockPos(), SoundEvents.ENTITY_VEX_CHARGE, SoundCategory.HOSTILE, 1, 0.5f);
            UUID was = body instanceof WarriorEntity x ? x.owner() : ((WorkerEntity) body).owner();
            float hp = body.getHealth();
            if (body instanceof WarriorEntity x) { x.setup(x.faction(), k.army(), x.slot(), null); x.setTarget(null); x.setHome(k.getBlockPos()); }
            else { WorkerEntity y = (WorkerEntity) body; y.setup(y.faction(), k.army(), null, 0, k.getBlockPos()); y.setGather(0); }
            body.setHealth(Math.min(body.getMaxHealth(), hp));
            Teams.turn(body, f);
            k.discard();
            if (was != null && s.getPlayerManager().getPlayer(was) instanceof ServerPlayerEntity p) p.sendMessage(net.minecraft.text.Text.literal("A Lost Soul has taken one of yours. It fights for the Daemons now.").formatted(net.minecraft.util.Formatting.RED), false);
        }
    }

    private static boolean weak(LivingEntity e, int mine) {
        if (Teams.turned(e) >= 0) return false;
        int f = e instanceof WarriorEntity x ? x.faction() : e instanceof WorkerEntity k ? k.faction() : -1;
        if (f < 0 || f == mine || Teams.allied(f, mine) || Set.of("tyranids", "necrons", "daemons").contains(race(f))) return false;
        if (e instanceof WorkerEntity) return true;
        WarriorEntity x = (WarriorEntity) e;
        if (x.boss() || x.leader() || x.role() == null) return false;
        String tier = x.role().row().tier();
        return tier.equals("line") || tier.equals("support");
    }
}
