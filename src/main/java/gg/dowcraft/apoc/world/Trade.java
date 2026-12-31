package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.kit.Delivery;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Swapping Requisition, Power and Minecraft items with armies you have a truce with, and with friends who play. */
public final class Trade {
    /** What one piece is worth in Requisition. */
    private static final Map<Item, Double> WORTH = new LinkedHashMap<>();
    /** What each race has to spare, richest first: item, how many a tier. */
    private static final Map<String, Object[]> GOODS = new HashMap<>();

    static {
        Object[] w = {Items.COAL, .25, Items.CHARCOAL, .2, Items.COPPER_INGOT, .2, Items.RAW_COPPER, .15, Items.IRON_INGOT, 1.0, Items.RAW_IRON, .8, Items.GOLD_INGOT, 2.0, Items.RAW_GOLD, 1.6, Items.REDSTONE, .25, Items.LAPIS_LAZULI, .3, Items.QUARTZ, .4,
            Items.EMERALD, 3.0, Items.DIAMOND, 12.0, Items.NETHERITE_SCRAP, 25.0, Items.NETHERITE_INGOT, 110.0, Items.OBSIDIAN, 1.0, Items.CRYING_OBSIDIAN, 1.5, Items.GUNPOWDER, .8, Items.TNT, 5.0, Items.ENDER_PEARL, 4.0, Items.BLAZE_ROD, 4.0, Items.BLAZE_POWDER, 2.0,
            Items.GHAST_TEAR, 8.0, Items.GLOWSTONE, 1.0, Items.GLOWSTONE_DUST, .25, Items.SLIME_BALL, 1.0, Items.AMETHYST_SHARD, .4, Items.LEATHER, .8, Items.STRING, .2, Items.BONE, .2, Items.ROTTEN_FLESH, .1, Items.SPIDER_EYE, .3, Items.BREAD, .5, Items.COOKED_BEEF, .8,
            Items.COOKED_PORKCHOP, .8, Items.COOKED_CHICKEN, .5, Items.COOKED_MUTTON, .6, Items.BEEF, .4, Items.PORKCHOP, .4, Items.CHICKEN, .3, Items.MUTTON, .3, Items.WHEAT, .15, Items.POTATO, .12, Items.BAKED_POTATO, .3, Items.CARROT, .12, Items.APPLE, .4, Items.GOLDEN_CARROT, 2.5,
            Items.GOLDEN_APPLE, 16.0, Items.ENCHANTED_GOLDEN_APPLE, 150.0, Items.TOTEM_OF_UNDYING, 60.0, Items.EXPERIENCE_BOTTLE, 4.0, Items.BOOK, 1.0, Items.PAPER, .15, Items.OAK_LOG, .2, Items.SPRUCE_LOG, .2, Items.BIRCH_LOG, .2, Items.DARK_OAK_LOG, .2, Items.ACACIA_LOG, .2,
            Items.JUNGLE_LOG, .2, Items.STONE, .06, Items.COBBLESTONE, .04, Items.DEEPSLATE, .06, Items.COBBLED_DEEPSLATE, .05, Items.STONE_BRICKS, .08, Items.BRICKS, .4, Items.GLASS, .1, Items.SAND, .05, Items.IRON_BLOCK, 9.0, Items.GOLD_BLOCK, 18.0, Items.DIAMOND_BLOCK, 108.0,
            Items.EMERALD_BLOCK, 27.0, Items.COAL_BLOCK, 2.2, Items.REDSTONE_BLOCK, 2.2, Items.HONEY_BOTTLE, .8, Items.NETHER_WART, .5, Items.MAGMA_CREAM, 1.5, Items.WITHER_SKELETON_SKULL, 30.0, Items.NETHER_STAR, 300.0, Items.SHULKER_SHELL, 25.0, Items.ELYTRA, 250.0, Items.SADDLE, 6.0,
            Items.NAME_TAG, 6.0, Items.LADDER, .1, Items.TORCH, .08, Items.ARROW, .2, Items.SPECTRAL_ARROW, .5, Items.PRISMARINE_SHARD, .4, Items.PRISMARINE_CRYSTALS, .6, Items.HEART_OF_THE_SEA, 40.0, Items.NAUTILUS_SHELL, 4.0, Items.ECHO_SHARD, 12.0, Items.CHEST, .3, Items.BUCKET, 3.0, Items.LAVA_BUCKET, 4.0};
        for (int i = 0; i < w.length; i += 2) WORTH.put((Item) w[i], (Double) w[i + 1]);
        GOODS.put("space_marines", new Object[] {Items.IRON_INGOT, 48, Items.STONE_BRICKS, 128, Items.GOLDEN_APPLE, 1, Items.EXPERIENCE_BOTTLE, 6, Items.DIAMOND, 2, Items.NETHERITE_SCRAP, 1});
        GOODS.put("chaos", new Object[] {Items.OBSIDIAN, 12, Items.BLAZE_ROD, 4, Items.GOLD_INGOT, 16, Items.NETHER_WART, 12, Items.CRYING_OBSIDIAN, 6, Items.WITHER_SKELETON_SKULL, 1});
        GOODS.put("orks", new Object[] {Items.COPPER_INGOT, 64, Items.GUNPOWDER, 24, Items.IRON_INGOT, 24, Items.TNT, 6, Items.COOKED_PORKCHOP, 24, Items.LEATHER, 16});
        GOODS.put("eldar", new Object[] {Items.AMETHYST_SHARD, 48, Items.ENDER_PEARL, 4, Items.EMERALD, 8, Items.QUARTZ, 48, Items.GOLDEN_CARROT, 12, Items.EXPERIENCE_BOTTLE, 8});
        GOODS.put("guard", new Object[] {Items.IRON_INGOT, 40, Items.COAL, 96, Items.BREAD, 48, Items.OAK_LOG, 96, Items.TNT, 6, Items.BUCKET, 2});
        GOODS.put("necrons", new Object[] {Items.QUARTZ, 64, Items.REDSTONE, 64, Items.GOLD_INGOT, 24, Items.EMERALD, 8, Items.DIAMOND, 3, Items.ECHO_SHARD, 1});
        GOODS.put("tau", new Object[] {Items.REDSTONE, 96, Items.IRON_INGOT, 40, Items.GLOWSTONE, 16, Items.EMERALD, 10, Items.BREAD, 32, Items.DIAMOND, 3, Items.ELYTRA, 1});
        GOODS.put("sisters", new Object[] {Items.GOLD_INGOT, 24, Items.BLAZE_POWDER, 10, Items.GOLDEN_APPLE, 2, Items.BOOK, 16, Items.IRON_INGOT, 32, Items.TOTEM_OF_UNDYING, 1});
        GOODS.put("dark_eldar", new Object[] {Items.ENDER_PEARL, 6, Items.EMERALD, 12, Items.GHAST_TEAR, 2, Items.SPIDER_EYE, 16, Items.DIAMOND, 3, Items.SHULKER_SHELL, 1});
        GOODS.put("inquisition", new Object[] {Items.BOOK, 24, Items.GOLD_INGOT, 24, Items.IRON_INGOT, 32, Items.EXPERIENCE_BOTTLE, 12, Items.DIAMOND, 3, Items.TOTEM_OF_UNDYING, 1});
        GOODS.put("daemons", new Object[] {Items.BLAZE_ROD, 6, Items.GHAST_TEAR, 3, Items.OBSIDIAN, 16, Items.GLOWSTONE, 16, Items.NETHERITE_SCRAP, 1});
        GOODS.put("tyranids", new Object[] {Items.BONE, 64, Items.ROTTEN_FLESH, 64, Items.SLIME_BALL, 24, Items.LEATHER, 24, Items.STRING, 48, Items.HONEY_BOTTLE, 8});
    }

    /** Sold out for a while: race index and item, how many are missing. */
    private static final Map<Integer, Map<Item, Integer>> sold = new HashMap<>();
    private record Offer(UUID from, UUID to, int giveReq, int givePow, int wantReq, int wantPow, List<ItemStack> goods) {}
    private static final Map<Integer, Offer> offers = new HashMap<>();
    private static int number;

    private Trade() {}

    public static double worth(Item i) { return WORTH.getOrDefault(i, 0.0); }
    public static final double POWER = 1.5;

    public static void clear() { sold.clear(); offers.clear(); }

    /** Every minute their shelves fill up again. */
    public static void restock() { for (Map<Item, Integer> m : sold.values()) { m.replaceAll((i, n) -> n - Math.max(1, (int) (4 / Math.max(.2, worth(i))))); m.values().removeIf(n -> n <= 0); } }

    private static Map<Item, Integer> goods(int f) {
        Map<Item, Integer> m = new LinkedHashMap<>();
        Object[] g = GOODS.getOrDefault(Stock.race(f), GOODS.get("guard"));
        int tier = (int) Commander.purse(f)[2];
        for (int i = 0; i < g.length; i += 2) {
            // the finest things only from an army that has come far
            if (i / 2 >= tier + 2) break;
            int n = (Integer) g[i + 1] * (i / 2 >= 4 ? Math.max(1, tier - 2) : tier) - sold.getOrDefault(f, Map.of()).getOrDefault(g[i], 0);
            if (n > 0) m.put((Item) g[i], n);
        }
        return m;
    }

    /** What a thing is worth to THIS army right now: more when it needs it, less when it has plenty itself (T39). */
    public static double wish(int f, Item i) {
        java.util.Set<String> mood = Commander.mood(f);
        double k = 1;
        if (mood.contains("hungry") && i.getComponents().contains(net.minecraft.component.DataComponentTypes.FOOD)) k *= 1.6;
        if (mood.contains("vehicles") && gg.dowcraft.apoc.world.Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.FUEL) && (i == Items.COAL || i == Items.CHARCOAL || i == Items.BLAZE_ROD || i == Items.COAL_BLOCK)) k *= 1.5;
        if (mood.contains("saving") && (i == Items.IRON_BLOCK || i == Items.GOLD_BLOCK || i == Items.IRON_INGOT || i == Items.GOLD_INGOT)) k *= 1.4;
        if (mood.contains("attack") && (i == Items.TNT || i == Items.GUNPOWDER)) k *= 1.5;
        Object[] g = GOODS.getOrDefault(Stock.race(f), GOODS.get("guard"));
        for (int j = 0; j < g.length; j += 2) if (g[j] == i) k *= 0.6;
        return k;
    }

    private static double wished(int f, List<ItemStack> l) { double d = 0; for (ItemStack s : l) d += worth(s.getItem()) * wish(f, s.getItem()) * s.getCount(); return d; }

    /** The three things they want most now, and what they have plenty of. */
    public static String wants(int f) {
        List<Item> up = new ArrayList<>(), down = new ArrayList<>();
        for (Item i : WORTH.keySet()) { double k = wish(f, i); if (k > 1.2) up.add(i); else if (k < 0.9) down.add(i); }
        up.sort((a, b) -> Double.compare(wish(f, b), wish(f, a)));
        String a = up.stream().limit(3).map(i -> i.getName().getString().toLowerCase()).collect(java.util.stream.Collectors.joining(", ")), b = down.stream().limit(3).map(i -> i.getName().getString().toLowerCase()).collect(java.util.stream.Collectors.joining(", "));
        return (a.isEmpty() ? "" : "They want: " + a + ". ") + (b.isEmpty() ? "" : "They have plenty of: " + b + ".");
    }

    /** How much they want back for one Requisition's worth. */
    /** From 1.35 for an empty purse to 0.7 for a full one. */
    private static double need(double has) { return Math.max(0.7, Math.min(1.35, 1.35 - has / 4500)); }

    private static double greed(int f) { return switch (Stock.race(f)) { case "tau" -> 1.0; case "dark_eldar" -> 1.4; case "orks", "chaos", "daemons" -> 1.25; default -> 1.12; }; }

    public static void tell(ServerPlayerEntity p, int pick, String said) {
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice me = st.choices.get(p.getUuid());
        NbtCompound n = new NbtCompound();
        n.putString("t", "trade");
        n.putString("said", said);
        if (me != null) {
            n.putInt("req", me.bankReq);
            n.putInt("pow", me.bankPow);
            NbtList l = new NbtList();
            for (int f = 0; f < gg.dowcraft.Sheets.FACTIONS.size(); f++) {
                double[] d = Commander.purse(f);
                if (d == null || !Commander.allies(me.faction, f)) continue;
                NbtCompound a = new NbtCompound();
                a.putInt("f", f);
                a.putString("name", DowData.faction(f).name());
                a.putInt("req", (int) d[0]);
                a.putInt("pow", (int) d[1]);
                a.putDouble("greed", greed(f));
                a.put("goods", list(goods(f)));
                a.putString("wants", wants(f));
                l.add(a);
            }
            for (ServerPlayerEntity o : p.getServer().getPlayerManager().getPlayerList()) {
                DowState.Choice c = st.choices.get(o.getUuid());
                if (o == p || c == null || c.faction != me.faction && !Commander.allies(me.faction, c.faction)) continue;
                NbtCompound a = new NbtCompound();
                a.putInt("f", 100 + p.getServer().getPlayerManager().getPlayerList().indexOf(o));
                a.putUuid("who", o.getUuid());
                a.putString("name", o.getName().getString());
                a.putInt("req", c.bankReq);
                a.putInt("pow", c.bankPow);
                a.put("goods", new NbtList());
                l.add(a);
            }
            n.put("allies", l);
            Map<Item, Integer> mine = new LinkedHashMap<>();
            for (ItemStack s : p.getInventory().main) if (worth(s.getItem()) > 0 && plain(s)) mine.merge(s.getItem(), s.getCount(), Integer::sum);
            n.put("mine", list(mine));
        }
        PlanNet.send(p, n);
    }

    private static boolean plain(ItemStack s) { return s.getComponentChanges().isEmpty(); }

    private static NbtList list(Map<Item, Integer> m) {
        NbtList l = new NbtList();
        m.forEach((i, k) -> { NbtCompound c = new NbtCompound(); c.putString("i", Registries.ITEM.getId(i).toString()); c.putInt("n", k); c.putDouble("w", worth(i)); l.add(c); });
        return l;
    }

    private static List<ItemStack> read(NbtList l) {
        List<ItemStack> r = new ArrayList<>();
        for (NbtElement e : l) {
            NbtCompound c = (NbtCompound) e;
            Identifier id = Identifier.tryParse(c.getString("i"));
            if (id == null || r.size() > 40) continue;
            Item i = Registries.ITEM.get(id);
            for (int n = Math.min(2304, c.getInt("n")); n > 0 && worth(i) > 0; n -= i.getMaxCount()) r.add(new ItemStack(i, Math.min(n, i.getMaxCount())));
        }
        return r;
    }

    private static double sum(List<ItemStack> l) { double d = 0; for (ItemStack s : l) d += worth(s.getItem()) * s.getCount(); return d; }

    private static boolean has(ServerPlayerEntity p, List<ItemStack> l) {
        Map<Item, Integer> m = new HashMap<>();
        for (ItemStack s : l) m.merge(s.getItem(), s.getCount(), Integer::sum);
        for (var e : m.entrySet()) { int k = 0; for (ItemStack s : p.getInventory().main) if (s.isOf(e.getKey()) && plain(s)) k += s.getCount(); if (k < e.getValue()) return false; }
        return true;
    }

    private static void take(ServerPlayerEntity p, List<ItemStack> l) { for (ItemStack s : l) p.getInventory().remove(x -> x.isOf(s.getItem()) && plain(x), s.getCount(), p.playerScreenHandler.getCraftingInput()); p.playerScreenHandler.sendContentUpdates(); }

    /** Into the pockets if he is there, otherwise on the ground at his Headquarters, where it stays. */
    private static void drop(ServerWorld w, BlockPos at, UUID who, List<ItemStack> l) {
        ServerPlayerEntity p = w.getServer().getPlayerManager().getPlayer(who);
        boolean near = p != null && p.getWorld() == w && p.getBlockPos().isWithinDistance(at, 80);
        for (ItemStack s : l) {
            if (near) { p.getInventory().insertStack(s); if (s.isEmpty()) continue; }
            w.getChunk(at);
            BlockPos q = DowWorld.surface(w, at.getX() + 5, at.getZ() + 5);
            ItemEntity e = new ItemEntity(w, q.getX() + 0.5, q.getY() + 0.5, q.getZ() + 0.5, s);
            e.setNeverDespawn();
            w.spawnEntity(e);
        }
        if (p != null && !l.isEmpty()) p.sendMessage(Text.literal(near ? "The goods are in your pockets." : "The goods wait at your Headquarters.").formatted(Formatting.GREEN), false);
    }

    private static String words(int req, int pow, List<ItemStack> l) {
        List<String> w = new ArrayList<>();
        if (req > 0) w.add(req + " Requisition");
        if (pow > 0) w.add(pow + " Power");
        Map<Item, Integer> m = new LinkedHashMap<>();
        for (ItemStack s : l) m.merge(s.getItem(), s.getCount(), Integer::sum);
        m.forEach((i, n) -> w.add(n + " " + i.getName().getString()));
        return w.isEmpty() ? "nothing" : String.join(", ", w);
    }

    public static void act(ServerPlayerEntity p, NbtCompound n) {
        if (!n.contains("f")) { tell(p, -1, ""); return; }
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice me = st.choices.get(p.getUuid());
        if (me == null) return;
        int gr = Math.max(0, n.getInt("gr")), gp = Math.max(0, n.getInt("gp")), wr = Math.max(0, n.getInt("wr")), wp = Math.max(0, n.getInt("wp"));
        List<ItemStack> give = read(n.getList("give", NbtElement.COMPOUND_TYPE)), want = read(n.getList("want", NbtElement.COMPOUND_TYPE));
        tell(p, n.getInt("f"), deal(p, st, me, n, gr, gp, wr, wp, give, want));
    }

    private static String deal(ServerPlayerEntity p, DowState st, DowState.Choice me, NbtCompound n, int gr, int gp, int wr, int wp, List<ItemStack> give, List<ItemStack> want) {
        if (me.bankReq < gr || me.bankPow < gp) return "You don't have that much.";
        if (!has(p, give)) return "You don't have those items.";
        if (gr + gp + wr + wp == 0 && give.isEmpty() && want.isEmpty()) return "Put something on the table first.";
        if (me.hq == null) return "You need a Headquarters, so the goods can land somewhere.";
        ServerWorld w = p.getServer().getOverworld();
        if (n.containsUuid("who")) {
            ServerPlayerEntity o = p.getServer().getPlayerManager().getPlayer(n.getUuid("who"));
            DowState.Choice c = o == null ? null : st.choices.get(o.getUuid());
            if (c == null || c.faction != me.faction && !Commander.allies(me.faction, c.faction)) return "They are not your ally.";
            if (!want.isEmpty()) return "Ask a player for Requisition or Power here. For items, let them make the offer.";
            int id = ++number;
            offers.put(id, new Offer(p.getUuid(), o.getUuid(), gr, gp, wr, wp, give));
            o.sendMessage(Text.literal(p.getName().getString() + " offers " + words(gr, gp, give) + " for " + words(wr, wp, want) + ". ").formatted(Formatting.GOLD).append(Text.literal("[Accept]").styled(s -> s.withColor(Formatting.GREEN).withBold(true).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/trade accept " + id)))), false);
            return o.getName().getString() + " has your offer in chat.";
        }
        int f = n.getInt("f");
        double[] d = Commander.purse(f);
        if (d == null || !Commander.allies(me.faction, f)) return "There is no truce with them any more.";
        BlockPos seat = Commander.seat(st, f);
        if (seat == null) return "They have no base to trade from.";
        if (Delivery.busy(f) || Delivery.busy(me.faction)) return "Aircraft are still on the way. Wait for the last trade to land.";
        if (d[0] < wr || d[1] < wp) return "They don't have that much themselves.";
        Map<Item, Integer> there = goods(f), ask = new LinkedHashMap<>();
        for (ItemStack s : want) ask.merge(s.getItem(), s.getCount(), Integer::sum);
        for (var e : ask.entrySet()) if (there.getOrDefault(e.getKey(), 0) < e.getValue()) return "They don't have that many " + e.getKey().getName().getString() + ".";
        // early in the war no deal is bigger than half of what the richer side owns (T38)
        if (d[2] <= 3 && me.tier <= 3) {
            double cap = Math.max(me.bankReq + me.bankPow, d[0] + d[1]) / 2, size = Math.max(gr + gp * POWER + 20 * sum(give), wr + wp * POWER + 20 * sum(want));
            if (size > Math.max(100, cap)) return "Too big a deal this early: about " + (int) Math.max(100, cap) + " Requisition's worth at most.";
        }
        // what they lack is worth more to them, what they have plenty of less
        double kr = need(d[0]), kp = need(d[1]);
        double in = (gr * kr + gp * POWER * kp) / 20 + wished(f, give) * Math.min(1, need(d[0] + d[1])), out = (wr * kr + wp * POWER * kp) / 20 + sum(want);
        if (in + 0.01 < out * greed(f)) return "They want about " + (int) Math.ceil((out * greed(f) - in) * 20 / kr) + " Requisition more." + (kp > kr * 1.2 ? " Power would please them most." : kr > kp * 1.2 ? " They are short of Requisition." : "");
        String mine = words(gr, gp, give), theirs = words(wr, wp, want), name = DowData.faction(f).name();
        me.bankReq -= gr;
        me.bankPow -= gp;
        take(p, give);
        Commander.purse(f, -wr, -wp);
        ask.forEach((i, k) -> sold.computeIfAbsent(f, q -> new HashMap<>()).merge(i, k, Integer::sum));
        st.markDirty();
        UUID who = p.getUuid();
        BlockPos hq = me.hq;
        int sec = 0;
        if (gr + gp > 0 || !give.isEmpty()) sec = Delivery.trade(me.faction, f, hq, seat, () -> Commander.purse(f, gr + 20 * sum(give), gp), name, true, give);
        if (wr + wp > 0 || !want.isEmpty()) sec = Math.max(sec, Delivery.trade(f, me.faction, seat, hq, () -> { me.bankReq += wr; me.bankPow += wp; st.markDirty(); drop(w, hq, who, want); }, "you", false, want));
        return "Deal: " + mine + " for " + theirs + (sec <= 0 ? "." : ". It is on the way for about " + sec + " seconds.");
    }

    public static void accept(ServerPlayerEntity p, int id) {
        Offer o = offers.get(id);
        if (o == null || !o.to.equals(p.getUuid())) { p.sendMessage(Text.literal("That offer is gone.").formatted(Formatting.RED), false); return; }
        DowState st = DowWorld.state(p.getServer());
        ServerPlayerEntity from = p.getServer().getPlayerManager().getPlayer(o.from);
        DowState.Choice a = st.choices.get(o.from), b = st.choices.get(o.to);
        if (from == null || a == null || b == null || a.hq == null || b.hq == null) return;
        if (b.bankReq < o.wantReq || b.bankPow < o.wantPow) { p.sendMessage(Text.literal("You don't have that much.").formatted(Formatting.RED), false); return; }
        if (a.bankReq < o.giveReq || a.bankPow < o.givePow || !has(from, o.goods)) { p.sendMessage(Text.literal("They don't have it any more.").formatted(Formatting.RED), false); return; }
        offers.remove(id);
        ServerWorld w = p.getServer().getOverworld();
        a.bankReq -= o.giveReq; a.bankPow -= o.givePow; b.bankReq -= o.wantReq; b.bankPow -= o.wantPow;
        take(from, o.goods);
        st.markDirty();
        Delivery.send(a.faction, a.hq, b.hq, () -> { b.bankReq += o.giveReq; b.bankPow += o.givePow; st.markDirty(); drop(w, b.hq, o.to, o.goods); }, p.getName().getString(), true);
        if (o.wantReq + o.wantPow > 0) Delivery.send(b.faction, b.hq, a.hq, () -> { a.bankReq += o.wantReq; a.bankPow += o.wantPow; st.markDirty(); }, from.getName().getString(), true);
        p.sendMessage(Text.literal("Deal. The goods are in the air.").formatted(Formatting.GREEN), false);
        from.sendMessage(Text.literal(p.getName().getString() + " accepted your offer.").formatted(Formatting.GREEN), false);
    }
}
