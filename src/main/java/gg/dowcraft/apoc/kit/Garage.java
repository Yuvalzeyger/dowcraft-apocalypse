package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.apoc.world.Teams;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.world.DowWorld;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.ItemScatterer;

/** What vehicles do besides fighting: carry chests, and for support vehicles be a camp on wheels. */
public final class Garage {
    /** Players who come back at a support vehicle when they fall. */
    private static final Map<UUID, UUID> camps = new HashMap<>();
    private static final Map<String, Boolean> kinds = new HashMap<>();

    private Garage() {}

    public static void clear() { camps.clear(); Works.clear(); }

    private static Hold.Bay bay(VehicleEntity v) { return (Hold.Bay) v; }

    /** Vehicles that heal, resupply or scan in UA: Taurox, Damocles and their like. */
    public static boolean support(VehicleEntity v) {
        return v.row() != null && kinds.computeIfAbsent(v.row().ebps(), k -> k.matches(".*(taurox|damocles|ghost_ark|command|medic|supply|convoy|devilfish|wave_serpent|raider|chimera_kronus).*")
            || Ability.of(k).stream().anyMatch(a -> a.passive() && a.radius() > 1 && a.changes().stream().anyMatch(c -> c.type().contains("regeneration") || c.type().contains("reload") || c.type().contains("repair"))));
    }

    /** Every vehicle of yours has a menu: at the least you can drive it from there. */
    public static boolean useful(VehicleEntity v) { return v.row() != null; }

    public static void tell(ServerPlayerEntity p, VehicleEntity v) {
        NbtCompound n = new NbtCompound();
        n.putString("t", "garage");
        n.putUuid("id", v.getUuid());
        n.putString("name", v.getName().getString());
        n.putInt("all", Hold.room(v.row().ebps()));
        n.putInt("used", Hold.used(v));
        n.putInt("chests", bay(v).apoc$chests());
        n.putBoolean("support", support(v));
        boolean big = gg.dowcraft.apoc.world.Heavy.superheavy(v.row().ebps());
        int step = Titans.step(v), most = gg.dowcraft.apoc.world.Scale.steps(v.row().ebps());
        n.putInt("guns", step); n.putInt("gunsMost", most);
        if (step < most) { double[] c = gg.dowcraft.apoc.world.Scale.upgradePrice(v.row().ebps(), step + 1); n.putInt("gunsReq", (int) c[0]); n.putInt("gunsPow", (int) c[1]); StringBuilder nx = new StringBuilder(); for (var a : gg.dowcraft.apoc.world.Scale.armsAt(v.row().ebps(), step + 1)) nx.append(nx.length() > 0 ? ", " : "").append(a.name().replace('_', ' ')); n.putString("gunsNext", nx.toString()); }
        n.putBoolean("camp", v.getUuid().equals(camps.get(p.getUuid())));
        n.putBoolean("dozer", gg.dowcraft.apoc.world.Heavy.dozer(v.row()) && gg.dowcraft.apoc.world.Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.DOZER));
        n.putBoolean("dozing", v.getCommandTags().contains(gg.dowcraft.apoc.world.Heavy.DOZER));
        n.putInt("droppers", Titans.droppers(v));
        n.putInt("haveDrop", p.isCreative() ? 99 : p.getInventory().count(Items.DROPPER));
        n.putInt("have", p.isCreative() ? 99 : p.getInventory().count(Items.CHEST));
        PlanNet.send(p, n);
    }

    public static void act(ServerPlayerEntity p, NbtCompound n) {
        if (!(p.getServerWorld().getEntity(n.getUuid("id")) instanceof VehicleEntity v) || !p.getUuid().equals(v.owner()) || v.squaredDistanceTo(p) > 24 * 24) return;
        int chests = bay(v).apoc$chests();
        switch (n.getString("what")) {
            case "chest" -> {
                if (Hold.used(v) + 1 > Hold.room(v)) { say(p, "Let a squad out first: there is no free space.", false); break; }
                if (!p.isCreative()) { if (p.getInventory().count(Items.CHEST) < 1) { say(p, "You need a chest in your pockets.", false); break; } p.getInventory().remove(s -> s.isOf(Items.CHEST), 1, p.getInventory()); }
                bay(v).apoc$cargo(chests + 1);
                say(p, "One squad space is a chest now.", true);
            }
            case "unchest" -> {
                SimpleInventory c = bay(v).apoc$cargo();
                for (int i = c.size() - 27; i >= 0 && i < c.size(); i++) if (!c.getStack(i).isEmpty()) { say(p, "Empty the last chest first.", false); tell(p, v); return; }
                if (chests < 1) break;
                bay(v).apoc$cargo(chests - 1);
                if (!p.isCreative()) p.getInventory().offerOrDrop(new ItemStack(Items.CHEST));
                say(p, "The space is free for a squad again.", true);
            }
            case "dozer" -> {
                if (!gg.dowcraft.apoc.world.Heavy.dozer(v.row())) break;
                boolean on = v.getCommandTags().contains(gg.dowcraft.apoc.world.Heavy.DOZER);
                if (on) v.removeCommandTag(gg.dowcraft.apoc.world.Heavy.DOZER); else v.addCommandTag(gg.dowcraft.apoc.world.Heavy.DOZER);
                say(p, on ? "Dozer blade up." : "Dozer blade down: it levels what it drives through.", true);
            }
            case "dropper" -> {
                if (Hold.used(v) + 1 > Hold.room(v)) { say(p, "Let a squad out first: there is no free space.", false); break; }
                if (!p.isCreative()) { if (p.getInventory().count(Items.DROPPER) < 1) { say(p, "You need a dropper in your pockets.", false); break; } p.getInventory().remove(s -> s.isOf(Items.DROPPER), 1, p.getInventory()); }
                Titans.droppers(v, Titans.droppers(v) + 1);
                say(p, "One squad space is a dropper now. Put splash potions in its chests.", true);
            }
            case "undropper" -> {
                int d = Titans.droppers(v);
                if (d < 1) break;
                Titans.droppers(v, d - 1);
                if (!p.isCreative()) p.getInventory().offerOrDrop(new ItemStack(Items.DROPPER));
                say(p, "The space is free for a squad again.", true);
            }
            case "open" -> { open(p, v, n.getInt("page")); return; }
            case "drive" -> { if (v.hasPassengers()) say(p, "Somebody is driving it.", false); else { p.startRiding(v, true); p.sendMessage(Text.literal("W and S drive, A and D turn, look to aim, click to fire. G or sneak to get out.").formatted(Formatting.GREEN), false); } p.closeHandledScreen(); return; }
            case "arm" -> { String s = Titans.upgrade(p, v); p.sendMessage(Text.literal(s).formatted(s.startsWith("Upgrade") ? Formatting.GREEN : Formatting.YELLOW), false); }
            case "out" -> { int k = Hold.unload(v, 1); say(p, k == 0 ? "Nobody is aboard." : k + " out.", k > 0); }
            case "bench" -> {
                if (!support(v)) return;
                p.openHandledScreen(new SimpleNamedScreenHandlerFactory((id, inv, who) -> new CraftingScreenHandler(id, inv, ScreenHandlerContext.create(who.getWorld(), who.getBlockPos())) { @Override public boolean canUse(PlayerEntity x) { return v.isAlive() && x.squaredDistanceTo(v) < 144; } }, Text.literal("Workbench")));
                return;
            }
            case "camp" -> {
                if (!support(v)) return;
                if (camps.remove(p.getUuid(), v.getUuid())) say(p, "You come back at your Headquarters again.", true);
                else { camps.put(p.getUuid(), v.getUuid()); say(p, "If you fall, you come back here, as long as this vehicle stands.", true); }
            }
            case "wall", "cover", "fort" -> { if (!support(v)) return; String no = Works.build(p, v, n.getString("what")); say(p, no.isEmpty() ? "Going up." : no, no.isEmpty()); if (no.isEmpty()) return; }
            default -> {}
        }
        tell(p, v);
    }

    private static void say(ServerPlayerEntity p, String s, boolean good) { p.sendMessage(Text.literal(s).formatted(good ? Formatting.GREEN : Formatting.RED), true); }

    /** Two chests at a time, like a double chest. */
    private static void open(ServerPlayerEntity p, VehicleEntity v, int page) {
        SimpleInventory all = bay(v).apoc$cargo();
        int from = page * 54, size = Math.min(54, all.size() - from);
        if (size <= 0) return;
        Inventory part = new Inventory() {
            @Override public int size() { return size; }
            @Override public boolean isEmpty() { for (int i = 0; i < size; i++) if (!getStack(i).isEmpty()) return false; return true; }
            @Override public ItemStack getStack(int i) { return all.getStack(from + i); }
            @Override public ItemStack removeStack(int i, int n) { return all.removeStack(from + i, n); }
            @Override public ItemStack removeStack(int i) { return all.removeStack(from + i); }
            @Override public void setStack(int i, ItemStack s) { all.setStack(from + i, s); }
            @Override public void markDirty() { all.markDirty(); }
            @Override public boolean canPlayerUse(PlayerEntity x) { return v.isAlive() && bay(v).apoc$cargo() == all && x.squaredDistanceTo(v) < 144; }
            @Override public void clear() {}
        };
        p.openHandledScreen(new SimpleNamedScreenHandlerFactory((id, inv, who) -> new GenericContainerScreenHandler(size == 27 ? ScreenHandlerType.GENERIC_9X3 : ScreenHandlerType.GENERIC_9X6, id, inv, part, size / 9), Text.literal("Cargo " + (all.size() > 54 ? page + 1 + " of " + (all.size() + 53) / 54 : ""))));
    }

    /** A wreck leaves what it carried. */
    public static void spill(VehicleEntity v) { if (!v.getWorld().isClient && bay(v).apoc$cargo().size() > 0) { ItemScatterer.spawn(v.getWorld(), v.getBlockPos(), bay(v).apoc$cargo()); bay(v).apoc$cargo(0); } }

    private static ItemStack stow(SimpleInventory c, ItemStack s) { return c.size() == 0 ? s : c.addStack(s); }

    /** Once a second: support vehicles feed, mend and pick up what lies around. */
    public static void tick(MinecraftServer s) {
        for (Census.Rec r : Census.all()) {
            if (!(r.live instanceof VehicleEntity v) || r.owner == null || !v.isAlive()) continue;
            if (!support(v) || (v.age / 20 + r.id.hashCode()) % 3 != 0) continue;
            ServerWorld w = (ServerWorld) v.getWorld();
            if (bay(v).apoc$chests() > 0) for (ItemEntity i : w.getEntitiesByClass(ItemEntity.class, v.getBoundingBox().expand(8), i -> i.isAlive() && !i.cannotPickup())) {
                ItemStack left = stow(bay(v).apoc$cargo(), i.getStack().copy());
                if (left.isEmpty()) i.discard(); else i.setStack(left);
            }
            for (ServerPlayerEntity p : w.getPlayers(p -> p.isAlive() && p.squaredDistanceTo(v) < 14 * 14)) {
                int f = DowWorld.playerFaction(p);
                if (f != r.faction && !Teams.allied(f, r.faction)) continue;
                if (p.getHungerManager().getFoodLevel() < 20) p.getHungerManager().add(1, 0.6f);
                if (p.getHealth() < p.getMaxHealth()) p.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 60, 0, true, false));
                for (ItemStack t : new ItemStack[] {p.getMainHandStack(), p.getOffHandStack(), p.getInventory().getArmorStack(0), p.getInventory().getArmorStack(1), p.getInventory().getArmorStack(2), p.getInventory().getArmorStack(3)}) if (t.isDamaged()) t.setDamage(Math.max(0, t.getDamage() - 3));
            }
        }
    }

    /** Back at the camp instead of the Headquarters. */
    public static void back(ServerPlayerEntity p) {
        UUID id = camps.get(p.getUuid());
        Census.Rec r = id == null ? null : Census.get(id);
        if (r == null) { camps.remove(p.getUuid()); return; }
        ServerWorld w = p.getServer().getOverworld();
        w.getChunk(r.pos());
        var at = DowWorld.surface(w, (int) r.x + 3, (int) r.z + 3);
        p.teleport(w, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYaw(), 0);
        // patched up in a hurry, not at home: half the health, and ten seconds to find your feet
        p.setHealth(Math.max(1, p.getMaxHealth() / 2));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 200, 1, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 200, 1, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.MINING_FATIGUE, 200, 1, false, true));
        p.sendMessage(Text.literal("The medics got you up again. You need ten seconds.").formatted(Formatting.YELLOW), true);
    }

    public static void register() { net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(s -> Delivery.landAll()); net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((old, now, alive) -> { if (!alive) now.getServer().execute(() -> back(now)); }); }
}
