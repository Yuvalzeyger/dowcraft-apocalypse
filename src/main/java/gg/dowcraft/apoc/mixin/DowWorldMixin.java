package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.net.Costs;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Materials;
import gg.dowcraft.apoc.world.Raids;
import gg.dowcraft.apoc.world.Training;
import gg.dowcraft.apoc.world.WorldMaker;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DowWorld.class, remap = false)
public abstract class DowWorldMixin {
    @Inject(method = "setupWorld", at = @At("HEAD"), cancellable = true)
    private static void apoc$setup(ServerPlayerEntity p, DowState st, int enemies, int picked, CallbackInfo ci) {
        WorldMaker.setup(p, st, enemies, picked, Match.settings());
        ci.cancel();
    }

    @Inject(method = "raid", at = @At("HEAD"), cancellable = true)
    private static void apoc$raid(ServerWorld w, DowState st, CallbackInfo ci) {
        st.raidTimer = Raids.raid(w, st, Match.settings());
        ci.cancel();
    }

    /** Points in the Nether and the End pay too. */
    @ModifyExpressionValue(method = "income", at = @At(value = "FIELD", target = "Lgg/dowcraft/world/DowState;points:Ljava/util/List;"))
    private static List<DowState.Point> apoc$outer(List<DowState.Point> own) {
        List<DowState.Point> l = new ArrayList<>(own);
        l.addAll(gg.dowcraft.apoc.world.Outer.points());
        return l;
    }

    @Inject(method = "onStructureDestroyed", at = @At("HEAD"))
    private static void apoc$citadel(StructureEntity s, net.minecraft.entity.damage.DamageSource d, CallbackInfo ci) {
        gg.dowcraft.apoc.kit.Garrison.fall(s);
        if (s.owner() == null && s.part().equals("hq")) gg.dowcraft.apoc.world.Outer.falling(s.base());
    }

    /** With the commander on, armies build what they can pay for instead of growing by the clock. */
    @Inject(method = "growth", at = @At("HEAD"), cancellable = true)
    private static void apoc$commander(ServerWorld w, DowState st, CallbackInfo ci) {
        if (gg.dowcraft.apoc.ai.Commander.on(st)) ci.cancel();
    }

    /** You keep your weapons in every kind of match, not only in the mod's Survival. */
    @ModifyExpressionValue(method = "keepSoldierKit", at = @At(value = "INVOKE", target = "Lgg/dowcraft/world/DowWorld;isSurvival(Lnet/minecraft/server/MinecraftServer;)Z", remap = true))
    private static boolean apoc$kit(boolean was) { return gg.dowcraft.apoc.world.Kept.kit(); }

    /** Workers gather in every kind of match, not only in the mod's Survival. */
    @ModifyExpressionValue(method = "hqAction", at = @At(value = "INVOKE", target = "Lgg/dowcraft/world/DowWorld;isSurvival(Lnet/minecraft/server/MinecraftServer;)Z", ordinal = 0, remap = true))
    private static boolean apoc$gather(boolean was) { return true; }

    /** The mod triples prices in its Survival mode and builds slower. UA has one price; the rules have sliders for the rest. */
    @Inject(method = "costMult", at = @At("HEAD"), cancellable = true)
    private static void apoc$price(net.minecraft.server.MinecraftServer s, CallbackInfoReturnable<Float> cir) { cir.setReturnValue((float) Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.PRICES)); }

    @Inject(method = "buildTimeMult", at = @At("HEAD"), cancellable = true)
    private static void apoc$quick(net.minecraft.server.MinecraftServer s, CallbackInfoReturnable<Float> cir) { cir.setReturnValue(1f); }

    /** Points and generators pay by UA's numbers, see Income. */
    @Inject(method = "income", at = @At("HEAD"), cancellable = true)
    private static void apoc$own(CallbackInfo ci) { ci.cancel(); }

    @Redirect(method = "income", at = @At(value = "INVOKE", target = "Lgg/dowcraft/world/DowWorld;gain"))
    private static void apoc$income(ServerPlayerEntity p, Item item, int n) {
        int f = DowWorld.playerFaction(p);
        double v = n * Match.incomeMul(f, item == gg.dowcraft.DowCraft.POWER);
        int whole = (int) Math.floor(v);
        if (p.getRandom().nextDouble() < v - whole) whole++;
        DowWorld.gain(p, item, whole);
    }

    // ---- money: the bank counts UA's own numbers, a coin in your hand is worth twenty

    private static boolean apoc$money(Item i) { return i == gg.dowcraft.DowCraft.REQUISITION || i == gg.dowcraft.DowCraft.POWER; }

    @Inject(method = "gain", at = @At("HEAD"), cancellable = true)
    private static void apoc$gain(ServerPlayerEntity p, Item item, int n, CallbackInfo ci) {
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice c = st.choices.get(p.getUuid());
        if (c == null || n <= 0 || !apoc$money(item)) return;
        boolean necron = Sheets.FACTIONS.get(c.faction).id().equals("necrons");
        if (item == gg.dowcraft.DowCraft.POWER) c.bankPow += n * 20; else if (necron) c.bankPow += n * 15; else c.bankReq += n * 20;
        st.markDirty();
        ci.cancel();
    }

    @Inject(method = "take", at = @At("HEAD"), cancellable = true)
    private static void apoc$take(ServerPlayerEntity p, Item item, int n, CallbackInfoReturnable<Boolean> cir) {
        if (!apoc$money(item)) return;
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        // Necrons have no Requisition: whatever asks for it gets Power
        if (c != null && item == gg.dowcraft.DowCraft.REQUISITION && Sheets.FACTIONS.get(c.faction).id().equals("necrons")) item = gg.dowcraft.DowCraft.POWER;
        long have = p.getInventory().count(item) * 20L + (c == null ? 0 : item == gg.dowcraft.DowCraft.POWER ? c.bankPow : c.bankReq);
        if (have >= n) gg.dowcraft.apoc.world.Materials.take(p, c, item, n);
        cir.setReturnValue(have >= n);
    }

    @Inject(method = "bank", at = @At("HEAD"), cancellable = true)
    private static void apoc$bank(ServerPlayerEntity p, int what, CallbackInfo ci) {
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice c = st.choices.get(p.getUuid());
        ci.cancel();
        if (c == null) return;
        if (what == 0) {
            int r = p.getInventory().remove(s -> s.isOf(gg.dowcraft.DowCraft.REQUISITION), Integer.MAX_VALUE, p.getInventory()), w = p.getInventory().remove(s -> s.isOf(gg.dowcraft.DowCraft.POWER), Integer.MAX_VALUE, p.getInventory());
            c.bankReq += r * 20; c.bankPow += w * 20;
            p.sendMessage(Text.literal(r + w == 0 ? "You aren't carrying any Requisition or Power." : "Put " + r * 20 + " Requisition and " + w * 20 + " Power in the bank.").formatted(Formatting.AQUA), true);
        } else {
            boolean req = what <= 2;
            int want = what % 2 == 1 ? 16 : 64, n = Math.min(want, (req ? c.bankReq : c.bankPow) / 20);
            if (n > 0) { if (req) c.bankReq -= n * 20; else c.bankPow -= n * 20; p.getInventory().offerOrDrop(new net.minecraft.item.ItemStack(req ? gg.dowcraft.DowCraft.REQUISITION : gg.dowcraft.DowCraft.POWER, n)); }
            p.sendMessage(Text.literal(n == 0 ? "Not enough in the bank." : "Took " + n + " coins worth " + n * 20 + (req ? " Requisition." : " Power.")).formatted(Formatting.AQUA), true);
        }
        st.markDirty();
    }

    /** Necrons begin with Power in their pockets. */
    @ModifyExpressionValue(method = "applyLoadout", at = @At(value = "FIELD", target = "Lgg/dowcraft/DowCraft;REQUISITION:Lnet/minecraft/item/Item;", remap = true))
    private static Item apoc$purse(Item i, @Local(argsOnly = true) DowState.Choice c) { return Sheets.FACTIONS.get(c.faction).id().equals("necrons") ? gg.dowcraft.DowCraft.POWER : i; }

    private static final ThreadLocal<Boolean> apoc$known = new ThreadLocal<>();

    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "choose", at = @At("HEAD"), ordinal = 2, argsOnly = true)
    private static int apoc$starter(int slot, ServerPlayerEntity p, int faction, int army, int slot2, int enemies, int picked) {
        apoc$known.set(DowWorld.state(p.getServer()).choices.containsKey(p.getUuid()));
        // nobody begins as something on the ban list
        gg.dowcraft.DowData.Faction f = gg.dowcraft.DowData.faction(faction);
        if (f == null || Boolean.getBoolean("apoc.test") || Boolean.getBoolean("apoc.shots") || slot >= 0 && slot < f.roles().size() && gg.dowcraft.apoc.files.Starters.ok(f, slot)) return Boolean.getBoolean("apoc.test") && !Boolean.getBoolean("apoc.sergeant") ? slot : gg.dowcraft.apoc.files.Starters.sergeant(f, slot);
        var k = gg.dowcraft.apoc.files.Starters.kinds(f.row().id());
        var l = gg.dowcraft.apoc.files.Starters.slots(f, k.isEmpty() ? "" : k.get(0).id(), false);
        return l.isEmpty() ? slot : gg.dowcraft.apoc.files.Starters.sergeant(f, l.get(0));
    }

    /** Whom UA gives no weapon for close combat gets none: he strikes with the butt of his gun. */
    @ModifyExpressionValue(method = "applyLoadout", at = @At(value = "INVOKE", target = "Lgg/dowcraft/world/DowWorld;has(Lnet/minecraft/server/network/ServerPlayerEntity;Lnet/minecraft/item/Item;)Z", ordinal = 1, remap = true))
    private static boolean apoc$gunOnly(boolean has, @Local(argsOnly = true) DowState.Choice c) { return has || gg.dowcraft.apoc.kit.Guns.only(gg.dowcraft.DowData.faction(c.faction).role(c.slot).row()); }

    @Inject(method = "choose", at = @At("RETURN"))
    private static void apoc$purse(ServerPlayerEntity p, int faction, int army, int slot, int enemies, int picked, CallbackInfo ci) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null || Boolean.TRUE.equals(apoc$known.get())) return;
        int[] m = gg.dowcraft.apoc.files.UaUnits.raceMoney(Sheets.FACTIONS.get(c.faction).id());
        c.bankReq += m[0]; c.bankPow += m[1];
    }

    // ---- the Headquarters screen: prices, limits and what the rules forbid

    @Inject(method = "placeSite", at = @At("HEAD"), cancellable = true)
    private static void apoc$zone(ServerPlayerEntity p, Sheets.PartRow row, BlockPos at, float yaw, CallbackInfoReturnable<Boolean> cir) {
        String no = row == null ? null : gg.dowcraft.apoc.kit.Builders.forward(p, row.kind(), row.id(), at) && !gg.dowcraft.apoc.world.Outer.barred(p.getServerWorld(), at) ? null : gg.dowcraft.apoc.world.Zone.refuse(p, row.kind(), at);
        if (no == null && row != null && gg.dowcraft.apoc.world.Income.onSlag(row.ebps()) && !p.isCreative() && !gg.dowcraft.apoc.world.Income.slagNear(DowWorld.state(p.getServer()), DowWorld.playerFaction(p), at)) no = "This generator has to stand on a slag deposit you hold.";
        if (no == null && row != null) no = gg.dowcraft.apoc.world.Limits.building(p.getUuid(), DowWorld.playerFaction(p), row);
        if (no == null && row != null && Match.crowded(p.getServerWorld(), at, row.size())) no = "Another building stands here.";
        if (no == null) return;
        p.sendMessage(Text.literal(no).formatted(Formatting.RED), true);
        cir.setReturnValue(false);
    }

    /** The point's own flag and platform are not in its way. */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "placeSite", at = @At(value = "INVOKE", target = "Lgg/dowcraft/entity/Placement;problem(Lnet/minecraft/world/World;ILnet/minecraft/util/math/BlockPos;)Ljava/lang/String;", remap = true))
    private static String apoc$point(String s, @Local(argsOnly = true) ServerPlayerEntity p, @Local(argsOnly = true) Sheets.PartRow row, @Local(argsOnly = true) BlockPos at) {
        return s != null && row != null && row.kind().equals("listening_post") && gg.dowcraft.apoc.world.Zone.flag(p.getServerWorld(), at) ? null : s;
    }

    /** A listening post goes on the point itself, wherever near it you aimed. */
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "placeSite", at = @At("HEAD"), argsOnly = true)
    private static BlockPos apoc$snap(BlockPos at, @Local(argsOnly = true) ServerPlayerEntity p, @Local(argsOnly = true) Sheets.PartRow row) {
        if (row == null || !row.kind().equals("listening_post")) return at;
        for (DowState.Point q : gg.dowcraft.apoc.world.Outer.of(p.getServerWorld())) if (!gg.dowcraft.apoc.world.WorldMaker.planned(q.pos) && q.pos.isWithinDistance(at, 14)) return q.pos;
        return at;
    }

    /** The mod never looks below the sea, but the End has no sea and lies lower. */
    @Inject(method = "surface", at = @At("HEAD"), cancellable = true)
    private static void apoc$end(ServerWorld w, int x, int z, CallbackInfoReturnable<BlockPos> cir) {
        if (w.getRegistryKey() == net.minecraft.world.World.END) cir.setReturnValue(new BlockPos(x, w.getChunk(x >> 4, z >> 4).sampleHeightmap(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1, z));
    }

    @Inject(method = "placeSite", at = @At("RETURN"))
    private static void apoc$rift(ServerPlayerEntity p, Sheets.PartRow row, BlockPos at, float yaw, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue() && row != null && row.kind().equals("hq")) gg.dowcraft.apoc.world.Keeps.rift(p, at);
    }

    @Inject(method = "hqAction", at = @At("HEAD"), cancellable = true)
    private static void apoc$check(ServerPlayerEntity p, int entity, int action, int arg, CallbackInfo ci) {
        Costs.serve(DowWorld.playerFaction(p));
        Entity e = p.getServerWorld().getEntityById(entity);
        if (!(e instanceof StructureEntity s) || !DowWorld.sameBase(p, s.owner())) return;
        String no = Match.refuse(p, s.row(), action, arg);
        if (no == null && action == 2) no = gg.dowcraft.apoc.kit.Fortress.refuse(p, s, arg);
        if (no == null && gg.dowcraft.apoc.world.Research.later(p, s, action, arg)) { Costs.done(); ci.cancel(); return; }
        if (no == null) return;
        p.sendMessage(Text.literal(no).formatted(Formatting.RED), true);
        Costs.done();
        ci.cancel();
    }

    /** The mod only listens within 24 blocks. The command link and a walking Monolith carry the order further. */
    @ModifyExpressionValue(method = "hqAction", at = @At(value = "INVOKE", target = "Lgg/dowcraft/entity/StructureEntity;squaredDistanceTo(Lnet/minecraft/entity/Entity;)D", remap = true))
    private static double apoc$afar(double d, @Local(argsOnly = true) ServerPlayerEntity p, @Local StructureEntity s) { return d > 576 && DowWorld.sameBase(p, s.owner()) && (gg.dowcraft.apoc.world.Remote.covers(p, s) || gg.dowcraft.apoc.kit.Fortress.close(p, s)) ? 0 : d; }

    @Inject(method = "hqAction", at = @At("RETURN"))
    private static void apoc$checked(ServerPlayerEntity p, int entity, int action, int arg, CallbackInfo ci) {
        Costs.done();
    }

    @Redirect(method = "hqAction", at = @At(value = "INVOKE", target = "Lgg/dowcraft/world/DowWorld;spawnSquad"))
    private static void apoc$train(ServerPlayerEntity p, DowState.Choice c, int faction, Sheets.RoleRow row, BlockPos at, @Local StructureEntity building) {
        double[] special = gg.dowcraft.apoc.tech.Stock.cost(row.ebps(), row.squadStart(), faction);
        gg.dowcraft.apoc.tech.Stock.take(p, special);
        Training.paid(p, row.cost(), special);
        if (!Match.settings().on(WorldOption.TRAIN_TIME)) { DowWorld.spawnSquad(p, c, faction, row, gg.dowcraft.apoc.kit.Fortress.door(p.getServerWorld(), at, building.owner(), building.row().ebps())); return; }
        DowData.Faction f = DowData.faction(faction);
        DowData.Role r = f == null ? null : f.role(DowData.localSlot(row));
        Training.squad(p, faction, row, at, building.row().ebps(), r == null ? "Squad" : r.name());
    }

    /** Vehicles are made inside hqAction itself, so we catch them on their way into the world. */
    @Redirect(method = "hqAction", at = @At(value = "INVOKE", target = "Lgg/dowcraft/entity/VehicleEntity;setup"))
    private static void apoc$vehicle(VehicleEntity v, int row, int army, int mode, java.util.UUID owner, @Local StructureEntity building, @Local(argsOnly = true) ServerPlayerEntity p) {
        v.setup(row, army, mode, owner);
        double[] special = gg.dowcraft.apoc.tech.Stock.cost(Sheets.VEHICLES.get(row).ebps(), 1, v.faction());
        gg.dowcraft.apoc.tech.Stock.take(p, special);
        Training.paid(p, Sheets.VEHICLES.get(row).cost(), special);
        if (!Match.settings().on(WorldOption.TRAIN_TIME)) return;
        Training.vehicle(p, v.faction(), Sheets.VEHICLES.get(row), v.getBlockPos(), building.row().ebps(), v.getName().getString());
        v.addCommandTag("apoc_waiting");
    }

    @Redirect(method = "hqAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ServerWorld;spawnEntity(Lnet/minecraft/entity/Entity;)Z", remap = true))
    private static boolean apoc$vehicleLater(ServerWorld w, Entity e) {
        if (e.getCommandTags().contains("apoc_waiting")) return false;
        return e instanceof VehicleEntity v && gg.dowcraft.apoc.kit.Fortress.is(v) ? gg.dowcraft.apoc.kit.Fortress.rise(w, v, v.getBlockPos()) : w.spawnEntity(e);
    }

    @Inject(method = "openHq", at = @At("HEAD"))
    private static void apoc$open(ServerPlayerEntity p, StructureEntity s, CallbackInfo ci) {
        Costs.serve(DowWorld.playerFaction(p));
        gg.dowcraft.apoc.world.Remote.again(p);
    }

    /** Any stone for stone, any planks for planks, and so on. */
    @Inject(method = "payExact(Lnet/minecraft/server/network/ServerPlayerEntity;Ljava/util/Map;)Z", at = @At("HEAD"), cancellable = true, remap = true)
    private static void apoc$pay(ServerPlayerEntity p, Map<String, Integer> cost, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(Materials.pay(p, cost));
    }

    // ---- enemy armies

    @Inject(method = "slotFor", at = @At("RETURN"), cancellable = true)
    private static void apoc$slot(int faction, String kind, net.minecraft.util.math.random.Random r, CallbackInfoReturnable<Integer> cir) {
        DowData.Faction f = DowData.faction(faction);
        if (f == null || Mods.bans(faction).isEmpty()) return;
        DowData.Role now = f.role(cir.getReturnValue());
        if (now == null || Match.allowedUnit(faction, now.row().ebps())) return;
        List<Integer> ok = new ArrayList<>();
        for (int i = 0; i < f.roles().size(); i++) {
            Sheets.RoleRow x = f.roles().get(i).row();
            if (x.tier().equals("line") && Match.allowedUnit(faction, x.ebps())) ok.add(i);
        }
        if (!ok.isEmpty()) cir.setReturnValue(ok.get(r.nextInt(ok.size())));
    }

    @Redirect(method = "startBuilding", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private static boolean apoc$enemyBuilding(List<Object> l, Object o, @Local(argsOnly = true) DowState.Base b) {
        return o instanceof Sheets.PartRow p && !Match.allowed(b.faction, "building", p.ebps()) ? false : l.add(o);
    }

    @ModifyExpressionValue(method = "bases", at = @At(value = "INVOKE", target = "Lgg/dowcraft/DowData$Faction;vehicles()Ljava/util/List;"))
    private static List<DowData.Vehicle> apoc$enemyVehicles(List<DowData.Vehicle> all, @Local DowState.Base b) {
        if (Mods.bans(b.faction).isEmpty()) return all;
        List<DowData.Vehicle> ok = new ArrayList<>();
        for (DowData.Vehicle v : all) if (Match.allowedUnit(b.faction, v.row().ebps())) ok.add(v);
        return ok;
    }

    @ModifyExpressionValue(method = "bases", at = @At(value = "CONSTANT", args = "intValue=6"))
    private static int apoc$enemyTroops(int n, @Local DowState.Base b) {
        return (int) Math.max(1, Math.round(n * Mods.mul(b.faction, "squad_cap_player_modifier"))) - Math.max(0, gg.dowcraft.apoc.kit.Garrison.men(b.faction, b.pos));
    }

    @ModifyExpressionValue(method = "growth", at = @At(value = "CONSTANT", args = "intValue=9"))
    private static int apoc$largest(int n) {
        return (int) Match.settings().get(WorldOption.ENEMY_BUILDINGS);
    }

    @Inject(method = "missing", at = @At("HEAD"))
    private static void apoc$whoAsks(ServerPlayerEntity p, String race, List<String> needs, CallbackInfoReturnable<List<String>> cir) { gg.dowcraft.apoc.tech.Tech.ask(gg.dowcraft.apoc.tech.Tech.of(p.getUuid())); gg.dowcraft.apoc.tech.Tech.ask(p); }

    /** A squad carries only as many special weapons as UA lets it. */
    @Inject(method = "assign", at = @At("HEAD"), cancellable = true)
    private static void apoc$assign(ServerPlayerEntity p, int key, int target, int building, CallbackInfo ci) {
        if (target < 0 || !(p.getServerWorld().getEntityById(target) instanceof gg.dowcraft.entity.WarriorEntity w) || !p.getUuid().equals(w.owner()) || w.baseRole() == null || gg.dowcraft.apoc.kit.Squads.room(w)) return;
        p.sendMessage(Text.literal(gg.dowcraft.apoc.kit.Squads.full(w)).formatted(Formatting.RED), true);
        ci.cancel();
    }

    /** The worker trees can make workers cheaper (Dark Eldar slaves from the third upgrade). */
    @ModifyExpressionValue(method = "hqAction", at = @At(value = "INVOKE", target = "Lgg/dowcraft/Sheets$WorkerRow;cost()I"))
    private static int apoc$slaves(int cost, ServerPlayerEntity p, int a, int b, int c) { return (int) Math.round(cost * gg.dowcraft.apoc.world.Trees.worker(p.getUuid(), DowWorld.playerFaction(p), gg.dowcraft.apoc.world.Trees.Effect.PRICE)); }

    // ---- so many workers for each Headquarters

    @org.spongepowered.asm.mixin.Unique private static java.util.UUID apoc$asked;

    @Inject(method = "workers", at = @At("HEAD"))
    private static void apoc$who(ServerWorld w, java.util.UUID owner, CallbackInfoReturnable<Integer> cir) { apoc$asked = owner; }

    @Inject(method = "maxWorkers", at = @At("RETURN"), cancellable = true)
    private static void apoc$crew(int faction, CallbackInfoReturnable<Integer> cir) {
        int each = Match.server() == null ? 0 : (int) Match.settings().get(WorldOption.WORKERS_PER_HQ);
        java.util.UUID o = apoc$asked;
        if (each <= 0 || o == null) return;
        int n = 0;
        for (gg.dowcraft.apoc.world.Census.Rec r : gg.dowcraft.apoc.world.Census.all()) if (r.kind == gg.dowcraft.apoc.world.Census.Kind.BUILDING && o.equals(r.owner) && r.built && r.live instanceof StructureEntity h && h.part().equals("hq")) n++;
        cir.setReturnValue(each * Math.max(1, n));
    }

    // ---- who captures

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "capture", at = @At(value = "INVOKE", target = "Lgg/dowcraft/world/DowWorld;playerFaction(Lnet/minecraft/server/network/ServerPlayerEntity;)I", remap = true))
    private static int apoc$capturer(ServerPlayerEntity p, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> was) {
        int f = was.call(p);
        return f >= 0 && !gg.dowcraft.apoc.world.Points.may(p) ? -1 : f;
    }

    @ModifyExpressionValue(method = "capture", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ServerWorld;getEntitiesByClass(Ljava/lang/Class;Lnet/minecraft/util/math/Box;Ljava/util/function/Predicate;)Ljava/util/List;", remap = true))
    private static List<?> apoc$capturers(List<?> l) {
        if (l.isEmpty() || !(l.get(0) instanceof gg.dowcraft.entity.WarriorEntity)) return l;
        @SuppressWarnings("unchecked") List<gg.dowcraft.entity.WarriorEntity> ws = (List<gg.dowcraft.entity.WarriorEntity>) l;
        return gg.dowcraft.apoc.world.Points.only(ws);
    }
}
