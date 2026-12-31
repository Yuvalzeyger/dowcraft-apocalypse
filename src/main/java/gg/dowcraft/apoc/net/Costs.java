package gg.dowcraft.apoc.net;

import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.world.Match;
import java.util.HashMap;
import java.util.Map;

/** Prices with the rules' changes. The mod asks its tables for a price; we change the answer for whoever is looking. */
public final class Costs {
    /** On the server: the race of the player being served right now. */
    private static final ThreadLocal<Integer> viewer = new ThreadLocal<>();
    /** On the player's game: changes the server told us about, by row id. */
    public static volatile Map<String, double[]> client = Map.of();
    public static volatile Thread clientThread;

    private Costs() {}

    public static void serve(int faction) { if (faction < 0) viewer.remove(); else viewer.set(faction); }
    public static void done() { viewer.remove(); }
    /** Somebody looks at prices or pays: not while the tables are read or an enemy army counts its money. */
    public static boolean serving() { return Thread.currentThread() == clientThread ? client.containsKey("#blocks") : viewer.get() != null; }

    /** {Requisition times, Power times, Requisition plus, Power plus, blocks times}. In UA a second Headquarters or generator costs more than the first. */
    public static double[] lines(int faction, String ebps) {
        String b = Blueprints.base(ebps);
        double[] r = Match.line(faction, "cost_requisition_modifier", b), p = Match.line(faction, "cost_power_modifier", b);
        boolean bones = gg.dowcraft.apoc.tech.Stock.race(faction).equals("necrons");
        // the free Necron generators: each one also asks a quarter more blocks
        double more = bones && p[1] > 0 && b.contains("generator") ? 1 + 0.25 * gg.dowcraft.apoc.tech.Tech.standing(faction, b) : 1;
        if (Thread.currentThread() != clientThread && Match.server() != null && b.endsWith("_hq")) {
            double rise = Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.HQ_RISE) / 100;
            if (rise > 0) { double k = Math.pow(1 + rise, gg.dowcraft.apoc.tech.Tech.standing(faction, b)); return new double[] {k, k, 0, 0, k}; }
        }
        return new double[] {r[0], p[0], r[1], p[1], more};
    }

    /** The rules about blocks: how much of them, and times what. On either side. */
    private static double[] rule() {
        if (Thread.currentThread() == clientThread) { double[] b = client.get("#blocks"); return b == null ? new double[] {0, 1} : b; }
        return new double[] {Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BLOCK_COST), Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BLOCK_SCALE)};
    }

    /** Blocks for the tier with this row number (UA's tier + 1). */
    public static Map<String, Integer> tier(String race, int row) { double[] r = rule(); if (r[0] <= 0) return Map.of(); Map<String, Integer> own = Prices.of(Prices.tier(race, row - 1), r[1]); return own != null ? own : Blocks4Cost.tier(race, row - 1, r[1]); }

    public static Map<String, Integer> research(gg.dowcraft.apoc.tech.Tech.Item i) { double[] r = rule(); if (r[0] <= 0) return Map.of(); Map<String, Integer> own = Prices.of(i.id(), r[1]); return own != null ? own : Blocks4Cost.research(i.race(), worth(i), r[1]); }

    /** How many blocks it takes depends on UA's price, not on one somebody typed in. */
    private static double worth(gg.dowcraft.apoc.tech.Tech.Item i) { var o = gg.dowcraft.apoc.tech.Tech.original(i.id()); return o == null ? i.req() + i.power() : o.req() + o.power(); }

    /** Wargear and what is added to a listening post: blocks only if somebody set them. */
    public static Map<String, Integer> extra(gg.dowcraft.apoc.tech.Tech.Item i) { double[] r = rule(); Map<String, Integer> own = r[0] <= 0 ? null : Prices.of(i.id(), r[1]); return own == null ? Map.of() : own; }

    /** "8 any metal block, 2 Gold Block" */
    public static String words(Map<String, Integer> m) {
        return m.entrySet().stream().map(e -> { var item = net.minecraft.registry.Registries.ITEM.get(net.minecraft.util.Identifier.of(e.getKey())); String g = gg.dowcraft.apoc.world.Materials.groupName(item); return e.getValue() + " " + (g != null ? g : new net.minecraft.item.ItemStack(item).getName().getString()); }).collect(java.util.stream.Collectors.joining(", "));
    }

    public static Map<String, Integer> of(Map<String, Integer> cost, String id, String ebps) {
        cost = Prices.withMoney(id, cost);
        double r, p;
        double[] c;
        int blocks;
        double scale;
        if (Thread.currentThread() == clientThread) {
            c = client.get(id);
            double[] b = client.get("#blocks");
            blocks = b == null ? 0 : (int) b[0];
            scale = b == null ? 1 : b[1];
            if (c == null && blocks == 0) return cost;
            r = c == null ? 1 : c[0];
            p = c == null ? 1 : c[1];
        } else {
            Integer f = viewer.get();
            if (f == null) return cost;
            c = lines(f, ebps);
            r = c[0];
            p = c[1];
            blocks = (int) Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BLOCK_COST);
            scale = Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BLOCK_SCALE);
        }
        if (Math.abs(r - 1) < 1e-6 && Math.abs(p - 1) < 1e-6 && blocks == 0 && (c == null || c[2] == 0 && c[3] == 0)) return cost;
        Map<String, Integer> out = new HashMap<>(cost);
        double rp = c == null ? 0 : c[2], pp = c == null ? 0 : c[3], more = c == null || c.length < 5 ? 1 : c[4];
        if (rp > 0) out.putIfAbsent("dowcraft:requisition", 0);
        if (pp > 0) out.putIfAbsent("dowcraft:power", 0);
        out.replaceAll((k, v) -> k.equals("dowcraft:power") ? (int) Math.max(0, Math.round(v * p + pp)) : k.equals("dowcraft:requisition") ? (int) Math.max(0, Math.round(v * r + rp)) : v);
        Map<String, Integer> own = blocks > 0 ? Prices.of(id, scale) : null;
        if (own != null && Prices.follows(id) && Blocks4Cost.of(id, ebps, blocks, 1).isEmpty()) own = null;
        if (own != null) { out.keySet().removeIf(k -> !k.startsWith("dowcraft:")); own.forEach((k, n) -> out.put(k, (int) Math.round(n * more))); return out; }
        // the mod may already ask for materials of its own in Survival: then those stay and ours fill up what is missing
        Blocks4Cost.of(id, ebps, blocks, scale).forEach((k, n) -> out.merge(k, (int) Math.round(n * more), Math::max));
        return out;
    }
}
