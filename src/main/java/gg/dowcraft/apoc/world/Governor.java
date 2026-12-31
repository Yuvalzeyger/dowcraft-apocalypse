package gg.dowcraft.apoc.world;

import com.google.common.collect.ImmutableSet;
import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.ai.Apex;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradeOfferList;
import net.minecraft.village.TradedItem;
import net.minecraft.village.VillagerProfession;

/** Every village with a post has one: he changes emeralds into Requisition and Power, and sells writs for troops and buildings nobody else sells. */
public final class Governor {
    static final String TAG = "apoc_governor";
    public static VillagerProfession JOB;

    private Governor() {}

    public static void register() {
        JOB = Registry.register(Registries.VILLAGER_PROFESSION, Identifier.of("dowcraft_apocalypse", "governor"), new VillagerProfession("governor", e -> false, e -> false, ImmutableSet.of(), ImmutableSet.of(), SoundEvents.ENTITY_VILLAGER_WORK_CARTOGRAPHER));
        UseItemCallback.EVENT.register((p, w, hand) -> {
            ItemStack s = p.getStackInHand(hand);
            NbtComponent d = s.get(DataComponentTypes.CUSTOM_DATA);
            if (d == null || !d.contains("apoc_writ")) return TypedActionResult.pass(s);
            if (p instanceof ServerPlayerEntity q) { String say = cash(q, d.copyNbt().getString("apoc_writ")); if (say == null) { if (!q.isCreative()) s.decrement(1); } else q.sendMessage(Text.literal(say).formatted(Formatting.RED), true); }
            return TypedActionResult.success(s, w.isClient);
        });
    }

    /** The writ is honoured where you stand or look. Null when it worked. */
    private static String cash(ServerPlayerEntity p, String what) {
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice c = st.choices.get(p.getUuid());
        if (c == null) return "Choose your army first.";
        ServerWorld w = p.getServerWorld();
        if (w != p.getServer().getOverworld()) return "Only in the Overworld.";
        var hit = p.raycast(24, 1, false).getPos();
        BlockPos at = DowWorld.surface(w, (int) Math.floor(hit.x), (int) Math.floor(hit.z));
        String id = what.substring(2);
        if (what.startsWith("u:")) {
            Sheets.RoleRow r = Sheets.ROLES.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
            if (r == null || !r.faction().equals(Stock.race(c.faction))) return "These troops don't fight for your race.";
            DowWorld.spawnSquad(p, c, 0, r, at);
        } else if (what.startsWith("v:")) {
            Sheets.VehicleRow r = Sheets.VEHICLES.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
            if (r == null || !r.faction().equals(Stock.race(c.faction))) return "Your race doesn't use this.";
            var v = DowCraft.VEHICLE.create(w);
            if (v == null) return "That didn't work.";
            v.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYaw(), 0);
            v.setup(r.index(), gg.dowcraft.apoc.files.Twins.paint(c.faction, c.army), 0, p.getUuid());
            w.spawnEntity(v);
        } else {
            Sheets.PartRow r = Sheets.PARTS.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
            if (r == null || !r.faction().equals(Stock.race(c.faction))) return "Your race doesn't build this.";
            DowWorld.spawnStructure(w, c.faction, c.army, r.id(), at, p.getYaw() + 180, 0.05f, p.getUuid(), -1);
        }
        w.playSound(null, at, SoundEvents.GOAT_HORN_SOUNDS.get(1).value(), net.minecraft.sound.SoundCategory.PLAYERS, 1, 1);
        return null;
    }

    private static ItemStack writ(String what, String name, String line) {
        ItemStack s = new ItemStack(Items.PAPER);
        NbtCompound n = new NbtCompound();
        n.putString("apoc_writ", what);
        s.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(n));
        s.set(DataComponentTypes.ITEM_NAME, Text.literal(name).formatted(Formatting.GOLD));
        s.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        s.set(DataComponentTypes.LORE, new LoreComponent(List.of(Text.literal(line).formatted(Formatting.GRAY))));
        return s;
    }

    private static TradeOffer offer(Item a, int n, Item b, int m, ItemStack get, int uses) { return new TradeOffer(new TradedItem(a, n), b == null ? Optional.empty() : Optional.of(new TradedItem(b, m)), get, uses, 2, 0.02f); }

    private static int emeralds(double req, double pow, double part) { return (int) Math.max(4, Math.min(60, Math.round((req + pow * 1.5) / 20 / part))); }

    static TradeOfferList offers(int side, int tier, int level, Random r) {
        TradeOfferList l = new TradeOfferList();
        boolean good = Stock.race(side).equals("inquisition");
        l.add(offer(Items.EMERALD, 1, null, 0, new ItemStack(DowCraft.REQUISITION, good ? 4 : 3), 9999));
        l.add(offer(Items.EMERALD, 1, null, 0, new ItemStack(DowCraft.POWER, 2), 9999));
        l.add(offer(DowCraft.REQUISITION, 4, null, 0, new ItemStack(Items.EMERALD), 9999));
        l.add(offer(DowCraft.POWER, 3, null, 0, new ItemStack(Items.EMERALD), 9999));
        String race = Stock.race(side);
        for (String k : new String[] {"turret", "generator"}) for (Sheets.PartRow p : Sheets.PARTS) if (p.faction().equals(race) && p.kind().equals(k)) {
            String name = name(p.ebps(), k.equals("turret") ? "Turret" : "Generator");
            l.add(offer(Items.EMERALD, k.equals("turret") ? 12 : 16, DowCraft.REQUISITION, 4, writ("b:" + p.id(), "Building writ: " + name, "Use it on the ground. It builds itself."), 2 + level));
            break;
        }
        List<Apex.Row> all = new ArrayList<>(Apex.programme(Sheets.FACTIONS.get(side).race()).units());
        Collections.shuffle(all, r);
        int men = 0, cars = 0;
        for (Apex.Row q : all) {
            if (q.tier() > tier) continue;
            Blueprints.Unit u = Blueprints.unit(q.name(), side);
            if (u == null || !u.exact()) continue;
            if (u.role() != null && men < 1 + level && !u.role().tier().matches("boss|commander|support") && Stock.cost(u.role().ebps(), 1, side)[Stock.POP] < 100) {
                Apex.Price c = Apex.price(u.role().ebps(), Math.max(1, u.role().squadStart()));
                l.add(offer(Items.EMERALD, emeralds(c.req(), c.power(), 1), DowCraft.REQUISITION, Math.max(2, q.tier() * 3), writ("u:" + u.role().id(), "Muster writ: " + DowData.faction(side).role(DowData.localSlot(u.role())).name(), "Use it and the squad reports where you look."), 1 + level));
                men++;
            } else if (u.vehicle() != null && tier >= 3 && cars < level - 1 && Stock.cost(u.vehicle().ebps(), 1, side)[Stock.POP] < 100) {
                Apex.Price c = Apex.price(u.vehicle().ebps(), 1);
                l.add(offer(Items.EMERALD, emeralds(c.req(), c.power(), 1), DowCraft.POWER, Math.max(3, q.tier() * 3), writ("v:" + u.vehicle().id(), "Motor pool writ: " + name(u.vehicle().ebps(), u.vehicle().id()), "Use it and the vehicle arrives where you look."), 1));
                cars++;
            }
        }
        return l;
    }

    private static String name(String ebps, String other) { String n = gg.dowcraft.apoc.files.UaUnits.nameOf(ebps); return n == null || n.isBlank() ? other : n; }

    /** Now and then: a village with a post has its governor, and a new day brings him new writs. */
    static void tick(ServerWorld w, DowState st, Villages.Village v, BlockPos post) {
        List<VillagerEntity> l = w.getEntitiesByClass(VillagerEntity.class, new Box(v.at).expand(90, 200, 90), x -> x.isAlive() && x.getCommandTags().contains(TAG));
        DowState.Choice c = st.choices.values().stream().filter(x -> x.faction == v.side).findFirst().orElse(null);
        if (c == null || v.ruin || !v.post) { l.forEach(VillagerEntity::discard); return; }
        String mark = "apoc_gov_" + v.side + "_" + v.level + "_" + c.tier + "_" + w.getTimeOfDay() / 24000;
        VillagerEntity g;
        if (l.isEmpty()) {
            g = EntityType.VILLAGER.create(w);
            if (g == null) return;
            BlockPos at = DowWorld.surface(w, post.getX() + 4, post.getZ() - 4);
            g.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 180, 0);
            g.addCommandTag(TAG);
            g.setPersistent();
            
            g.setCustomNameVisible(true);
            w.spawnEntity(g);
        } else g = l.get(0);
        if (g.getCommandTags().contains(mark) || g.getCustomer() != null) return;
        // the Imperium sends a man with a cap
        g.setCustomName(Text.literal(Stock.race(v.side).matches("guard|space_marines|sisters|inquisition") ? "Imperial Governor" : "Governor").formatted(Formatting.GOLD));
        g.getCommandTags().removeIf(t -> t.startsWith("apoc_gov_"));
        g.addCommandTag(mark);
        g.setVillagerData(g.getVillagerData().withProfession(JOB).withLevel(5));
        g.setExperience(250);
        g.setOffers(offers(v.side, c.tier, v.level, new Random(w.getTimeOfDay() / 24000 * 31 + v.number)));
        if (g.squaredDistanceTo(post.toCenterPos()) > 30 * 30) { BlockPos at = DowWorld.surface(w, post.getX() + 4, post.getZ() - 4); g.requestTeleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5); }
    }
}
