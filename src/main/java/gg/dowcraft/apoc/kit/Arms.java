package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.Monster;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/**
 * A squad's weapons as one thing you can hold, enchant and give back. Everybody keeps his own kind of weapon; the enchantments work on whatever
 * each of them hits with. Some enchantments belong to one race, so every race has an item of its own.
 */
public final class Arms {
    private static final String[] RACES = {"space_marines", "chaos", "orks", "eldar", "guard", "necrons", "tau", "sisters", "dark_eldar", "tyranids", "daemons", "inquisition"};
    private static final Map<String, Item> ITEMS = new LinkedHashMap<>();
    /** Owner and squad, to the enchantments its weapons carry. */
    private static final Map<String, Map<String, Integer>> all = new HashMap<>();
    /** Squads whose weapons somebody holds, and the number written on the item that counts. */
    private static final Map<String, Integer> out = new HashMap<>();
    private static int serial;

    private Arms() {}

    public static void clear() { all.clear(); out.clear(); serial = 0; }

    public static NbtCompound write() {
        NbtCompound n = new NbtCompound(), a = new NbtCompound(), o = new NbtCompound();
        all.forEach((k, m) -> { NbtCompound e = new NbtCompound(); m.forEach(e::putInt); a.put(k, e); });
        out.forEach(o::putInt);
        n.put("all", a);
        n.put("out", o);
        n.putInt("serial", serial);
        return n;
    }

    public static void read(NbtCompound n) {
        clear();
        NbtCompound a = n.getCompound("all"), o = n.getCompound("out");
        for (String k : a.getKeys()) { Map<String, Integer> m = new LinkedHashMap<>(); NbtCompound e = a.getCompound(k); for (String x : e.getKeys()) m.put(x, e.getInt(x)); all.put(k, m); }
        for (String k : o.getKeys()) out.put(k, o.getInt(k));
        serial = n.getInt("serial");
    }

    private static String key(WarriorEntity w) { return w.owner() == null ? null : w.owner() + (w.squad() > 0 ? "s" + w.squad() : w.getUuidAsString()); }

    public static boolean has(WarriorEntity w) { String k = key(w); return k != null && all.containsKey(k) && !out.containsKey(k); }
    public static int level(WarriorEntity w, String what) { String k = key(w); return k == null || out.containsKey(k) ? 0 : all.getOrDefault(k, Map.of()).getOrDefault(what, 0); }

    // ---- taking and giving back

    private static ItemStack item(ServerPlayerEntity p, String race, String key, String name) {
        ItemStack s = new ItemStack(ITEMS.getOrDefault(race, ITEMS.get("space_marines")));
        NbtCompound n = new NbtCompound();
        n.putString("squad", key);
        n.putInt("serial", ++serial);
        s.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(n));
        s.set(DataComponentTypes.ITEM_NAME, Text.literal("Weapons of " + name).formatted(Formatting.GOLD));
        s.set(DataComponentTypes.LORE, new LoreComponent(List.of(Text.literal("Enchant them, then right-click the squad.").formatted(Formatting.GRAY), Text.literal("Until then they fight with their fists.").formatted(Formatting.GRAY))));
        ItemEnchantmentsComponent.Builder b = new ItemEnchantmentsComponent.Builder(ItemEnchantmentsComponent.DEFAULT);
        var reg = p.getServerWorld().getRegistryManager().get(RegistryKeys.ENCHANTMENT);
        all.getOrDefault(key, Map.of()).forEach((e, l) -> reg.getEntry(Identifier.of(e)).ifPresent(x -> b.set(x, l)));
        s.set(DataComponentTypes.ENCHANTMENTS, b.build());
        out.put(key, serial);
        return s;
    }

    /** The army panel's button: one item for each picked squad nearby. */
    public static String take(ServerPlayerEntity p, List<List<Census.Rec>> squads) {
        int n = 0, far = 0, paid = 0;
        for (List<Census.Rec> q : squads) {
            WarriorEntity w = null;
            for (Census.Rec r : q) if (w == null && r.live instanceof WarriorEntity x) w = x;
            if (q.get(0).kind != Census.Kind.WARRIOR) continue;
            if (w == null || w.squaredDistanceTo(p) > 40 * 40) { far++; continue; }
            String k = key(w);
            if (k == null) continue;
            if (out.containsKey(k)) {
                int have = out.get(k);
                boolean held = false;
                for (int i = 0; i < p.getInventory().size(); i++) { NbtComponent d = p.getInventory().getStack(i).get(DataComponentTypes.CUSTOM_DATA); if (d != null && d.copyNbt().getInt("serial") == have && d.copyNbt().getString("squad").equals(k)) held = true; }
                if (held) return "You are holding their weapons. Right-click the squad to give them back.";
                // lost in lava or left in a chest somewhere: new ones for a price, and the old item is worth nothing
                DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
                int price = (int) Math.round(200 * DowWorld.costMult(p.getServer()));
                if (!p.isCreative()) { if (c == null || c.bankReq < price) return "Their weapons are gone. New ones cost " + price + " Requisition."; c.bankReq -= price; }
                out.remove(k);
                paid++;
                continue;
            }
            p.getInventory().offerOrDrop(item(p, Stock.race(w.faction()), k, w.role() == null ? "your squad" : w.role().name()));
            n++;
        }
        if (paid > 0) return "The squad has new weapons, with the same enchantments.";
        return n > 0 ? "You took the weapons of " + (n == 1 ? "a squad" : n + " squads") + ". Enchant them and give them back." : far > 0 ? "Stand closer to them, within 40 blocks." : "Vehicles keep their guns. Pick a squad on foot.";
    }

    private static Map<String, Integer> read(ItemStack s, boolean book) {
        Map<String, Integer> m = new LinkedHashMap<>();
        ItemEnchantmentsComponent c = s.getOrDefault(book ? DataComponentTypes.STORED_ENCHANTMENTS : DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        for (RegistryEntry<Enchantment> e : c.getEnchantments()) e.getKey().ifPresent(k -> m.put(k.getValue().toString(), c.getLevel(e)));
        return m;
    }

    private static final java.util.Set<String> USEFUL = java.util.Set.of("sharpness", "smite", "bane_of_arthropods", "knockback", "fire_aspect", "looting", "sweeping_edge", "power", "punch", "flame", "infinity");
    /** What a race's own enchantments need. */
    private static final Map<String, String> ONLY = Map.of("sanctified", "space_marines|guard|sisters|inquisition", "blood_tithe", "chaos|daemons", "more_dakka", "orks", "gauss_flaying", "necrons", "fateful_strike", "eldar", "agony", "dark_eldar", "markerlight", "tau", "bio_toxin", "tyranids");

    private static ActionResult give(ServerPlayerEntity p, WarriorEntity w, ItemStack s) {
        String k = key(w);
        if (k == null || !p.getUuid().equals(w.owner())) return ActionResult.PASS;
        boolean book = s.isOf(Items.ENCHANTED_BOOK);
        if (book) {
            Map<String, Integer> add = read(s, true);
            String race = Stock.race(w.faction());
            add.keySet().removeIf(e -> { Identifier i = Identifier.of(e); return i.getNamespace().equals("minecraft") ? !USEFUL.contains(i.getPath()) : ONLY.containsKey(i.getPath()) && !race.matches(ONLY.get(i.getPath())); });
            if (add.isEmpty()) { p.sendMessage(Text.literal("That book does nothing for them.").formatted(Formatting.RED), true); return ActionResult.FAIL; }
            if (out.containsKey(k)) { p.sendMessage(Text.literal("Give them their weapons back first.").formatted(Formatting.RED), true); return ActionResult.FAIL; }
            Map<String, Integer> m = all.computeIfAbsent(k, x -> new LinkedHashMap<>());
            add.forEach((e, l) -> m.merge(e, l, (a, b) -> a.equals(b) ? Math.min(5, a + 1) : Math.max(a, b)));
        } else {
            NbtCompound d = s.getOrDefault(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT).copyNbt();
            if (!d.getString("squad").equals(k)) { p.sendMessage(Text.literal("These belong to another squad.").formatted(Formatting.RED), true); return ActionResult.FAIL; }
            if (!Integer.valueOf(d.getInt("serial")).equals(out.get(k))) { s.setCount(0); p.sendMessage(Text.literal("They have new weapons already. These are scrap.").formatted(Formatting.YELLOW), true); return ActionResult.SUCCESS; }
            Map<String, Integer> m = read(s, false);
            if (m.isEmpty()) all.remove(k); else all.put(k, m);
            out.remove(k);
        }
        s.decrement(1);
        ServerWorld sw = p.getServerWorld();
        sw.playSound(null, w.getBlockPos(), SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, SoundCategory.PLAYERS, 1, 1);
        for (Census.Rec r : Census.all()) if (r.live instanceof WarriorEntity x && k.equals(key(x))) sw.spawnParticles(net.minecraft.particle.ParticleTypes.ENCHANT, x.getX(), x.getY() + 1.4, x.getZ(), 25, 0.4, 0.6, 0.4, 0.4);
        p.sendMessage(Text.literal(all.containsKey(k) ? "The squad carries: " + tell(sw, k) : "The squad has its weapons back.").formatted(Formatting.GREEN), false);
        return ActionResult.SUCCESS;
    }

    private static String tell(ServerWorld w, String k) {
        var reg = w.getRegistryManager().get(RegistryKeys.ENCHANTMENT);
        StringBuilder b = new StringBuilder();
        all.getOrDefault(k, Map.of()).forEach((e, l) -> reg.getEntry(Identifier.of(e)).ifPresent(x -> b.append(b.isEmpty() ? "" : ", ").append(Enchantment.getName(x, l).getString())));
        return b.toString();
    }

    public static void register() {
        for (String r : RACES) ITEMS.put(r, Registry.register(Registries.ITEM, Identifier.of(Apocalypse.ID, "arms_" + r), new Item(new Item.Settings().maxCount(1).maxDamage(250).fireproof()) { @Override public int getEnchantability() { return 16; } }));
        UseEntityCallback.EVENT.register((p, w, hand, e, hit) -> {
            ItemStack s = p.getStackInHand(hand);
            if (!(e instanceof WarriorEntity u) || !s.isOf(Items.ENCHANTED_BOOK) && !ITEMS.containsValue(s.getItem())) return ActionResult.PASS;
            if (w.isClient) return ActionResult.SUCCESS;
            return give((ServerPlayerEntity) p, u, s);
        });
    }

    // ---- in battle

    /** How much harder this soldier hits because of his weapons, or hardly at all while you hold them. */
    public static float hit(WarriorEntity w, LivingEntity victim, float n, boolean ranged) {
        String k = key(w);
        if (k == null) return n;
        if (out.containsKey(k)) return ranged ? 0 : n * 0.2f;
        Map<String, Integer> m = all.get(k);
        if (m == null || m.isEmpty() || n <= 0) return n;
        double x = 1 + 0.06 * m.getOrDefault("dowcraft_apocalypse:master_crafted", 0);
        if (ranged) x += 0.08 * m.getOrDefault("minecraft:power", 0) + 0.1 * m.getOrDefault("minecraft:infinity", 0);
        else x += 0.08 * m.getOrDefault("minecraft:sharpness", 0) + 0.05 * m.getOrDefault("minecraft:sweeping_edge", 0);
        if (victim.getType().isIn(net.minecraft.registry.tag.EntityTypeTags.SENSITIVE_TO_SMITE)) x += 0.15 * m.getOrDefault("minecraft:smite", 0);
        if (victim.getType().isIn(net.minecraft.registry.tag.EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS)) x += 0.15 * m.getOrDefault("minecraft:bane_of_arthropods", 0);
        Census.Rec v = Census.get(victim.getUuid());
        String foe = v == null ? "" : Stock.race(v.faction);
        boolean hard = victim instanceof VehicleEntity || victim instanceof StructureEntity;
        if (foe.matches("chaos|daemons|necrons") || victim.getType().isIn(net.minecraft.registry.tag.EntityTypeTags.UNDEAD)) x += 0.12 * own(m, "sanctified");
        if (hard) x += 0.12 * own(m, "gauss_flaying");
        var rnd = w.getRandom();
        if (rnd.nextFloat() < 0.1f * own(m, "more_dakka")) x *= 2;
        if (rnd.nextFloat() < 0.05f * own(m, "fateful_strike")) x *= 3;
        n *= (float) x;
        int l;
        if ((l = own(m, "blood_tithe")) > 0) w.heal(n * 0.08f * l);
        if ((l = own(m, "markerlight")) > 0) {
            victim.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 100, 0, false, false));
            Buffs.put(victim.getUuid(), "markerlight", "health_rangedamage_received_1_modifier", 1, 1 + 0.08 * l, w.getServer().getOverworld().getTime() + 100);
        }
        if (!hard) {
            if ((l = own(m, "agony")) > 0) { victim.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 40, 1)); victim.addStatusEffect(new StatusEffectInstance(StatusEffects.WITHER, 40 * l, 0)); }
            if ((l = own(m, "bio_toxin")) > 0) victim.addStatusEffect(new StatusEffectInstance(StatusEffects.POISON, 60 * l, l > 2 ? 1 : 0));
            if ((l = own(m, "suppressing_fire")) > 0 && victim instanceof WarriorEntity u) gg.dowcraft.apoc.world.Morale.hit(u, n * 0.6f * l, false);
            if ((l = m.getOrDefault(ranged ? "minecraft:flame" : "minecraft:fire_aspect", 0)) > 0) victim.setOnFireFor(4 * l);
            if ((l = m.getOrDefault(ranged ? "minecraft:punch" : "minecraft:knockback", 0)) > 0) victim.takeKnockback(0.35 * l, w.getX() - victim.getX(), w.getZ() - victim.getZ());
        }
        return n;
    }

    private static int own(Map<String, Integer> m, String id) { return m.getOrDefault("dowcraft_apocalypse:" + id, 0); }

    /** Looting: now and then a monster drops its loot twice. */
    public static void killed(LivingEntity e, Entity by) {
        if (!(e instanceof Monster) || !(by instanceof WarriorEntity w) || !(e.getWorld() instanceof ServerWorld sw)) return;
        int l = level(w, "minecraft:looting");
        if (l == 0 || w.getRandom().nextFloat() > 0.25f * l) return;
        var t = sw.getServer().getReloadableRegistries().getLootTable(e.getLootTable());
        var c = new net.minecraft.loot.context.LootContextParameterSet.Builder(sw).add(net.minecraft.loot.context.LootContextParameters.THIS_ENTITY, e).add(net.minecraft.loot.context.LootContextParameters.ORIGIN, e.getPos()).add(net.minecraft.loot.context.LootContextParameters.DAMAGE_SOURCE, sw.getDamageSources().generic()).build(net.minecraft.loot.context.LootContextTypes.ENTITY);
        t.generateLoot(c, e::dropStack);
    }
}
