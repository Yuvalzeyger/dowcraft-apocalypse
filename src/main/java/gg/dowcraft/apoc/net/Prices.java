package gg.dowcraft.apoc.net;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Materials;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/**
 * Block prices somebody set himself in the Block Cost Editor (launcher/src/apoc/CostEditor.java).
 * config/dowcraft-apocalypse-costs.json holds only what he changed; dowcraft-apocalypse-costs-list.json is written by us, so the editor knows everything there is.
 */
public final class Prices {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
    private static volatile Map<String, Map<String, Integer>> own = Map.of();
    /** Squads and vehicles whose blocks were only swapped or multiplied: they pay only when the rule includes them. */
    private static volatile java.util.Set<String> follow = java.util.Set.of();
    public static volatile java.util.Set<String> clientFollow = java.util.Set.of();
    /** Requisition and Power he set himself. */
    private static volatile Map<String, int[]> money = Map.of();
    public static volatile Map<String, int[]> clientMoney = Map.of();
    private static final ThreadLocal<Boolean> listing = ThreadLocal.withInitial(() -> false);
    /** On the player's game: what the server uses. */
    public static volatile Map<String, Map<String, Integer>> client = Map.of();
    private static long seen = -1;

    private Prices() {}

    private static Path file(String n) { return FabricLoader.getInstance().getConfigDir().resolve("dowcraft-apocalypse-costs" + n + ".json"); }

    public static String tier(String race, int shown) { return race + ".tier" + shown; }

    /** His own price at 1x, or null for ours. Empty: no blocks at all. */
    static Map<String, Integer> of(String id, double scale) {
        Map<String, Integer> m = (Thread.currentThread() == Costs.clientThread ? client : own).get(id);
        if (m == null || scale == 1) return m;
        Map<String, Integer> l = new LinkedHashMap<>(m);
        l.replaceAll((k, n) -> (int) Math.max(1, Math.round(n * scale)));
        return l;
    }

    /** A price with his own Requisition and Power in it, for people and computer armies alike. */
    public static Map<String, Integer> withMoney(String id, Map<String, Integer> cost) {
        int[] m = listing.get() ? null : (Thread.currentThread() == Costs.clientThread ? clientMoney : money).get(id);
        if (m == null) return cost;
        Map<String, Integer> l = new LinkedHashMap<>(cost);
        l.remove("dowcraft:requisition"); l.remove("dowcraft:power");
        if (m[0] > 0) l.put("dowcraft:requisition", m[0]);
        if (m[1] > 0) l.put("dowcraft:power", m[1]);
        return l;
    }

    static boolean follows(String id) { return (Thread.currentThread() == Costs.clientThread ? clientFollow : follow).contains(id); }

    /** When the world opens, and every two seconds: did the editor save something new? */
    public static void watch(MinecraftServer s, boolean first) {
        long at = 0;
        try { if (Files.isRegularFile(file(""))) at = Files.getLastModifiedTime(file("")).toMillis(); } catch (Exception e) { return; }
        if (first) { seen = -1; list(); }
        if (at == seen) return;
        Map<String, Map<String, Integer>> m = new LinkedHashMap<>();
        java.util.Set<String> fo = new java.util.HashSet<>();
        Map<String, int[]> coin = new LinkedHashMap<>();
        if (at != 0) try {
            JsonObject o = JsonParser.parseString(Files.readString(file(""))).getAsJsonObject();
            if (o.has("follow")) for (JsonElement e : o.getAsJsonArray("follow")) fo.add(e.getAsString());
            if (o.has("money")) for (var e : o.getAsJsonObject("money").entrySet()) { JsonArray a = e.getValue().getAsJsonArray(); coin.put(e.getKey(), new int[] {Math.max(0, Math.min(1000000, a.get(0).getAsInt())), Math.max(0, Math.min(1000000, a.get(1).getAsInt()))}); }
            for (var e : o.getAsJsonObject("costs").entrySet()) {
                Map<String, Integer> l = new LinkedHashMap<>();
                for (var b : e.getValue().getAsJsonObject().entrySet()) {
                    Identifier id = Identifier.tryParse(b.getKey());
                    int n = b.getValue().getAsInt();
                    // a block that isn't in the game any more can't be paid
                    if (id == null || !Registries.ITEM.containsId(id) || Registries.ITEM.get(id) == Items.AIR) { Apocalypse.LOG.warn("Block prices: {} wants {}, which is not in the game", e.getKey(), b.getKey()); continue; }
                    if (n > 0) l.put(id.toString(), Math.min(100000, n));
                }
                m.put(e.getKey(), l);
            }
        } catch (Exception e) { Apocalypse.LOG.warn("Could not read the block prices, the old ones stay: {}", e.toString()); seen = at; return; }
        seen = at;
        follow = fo;
        money = coin;
        Tech.reprice(coin);
        own = m;
        Apocalypse.LOG.info("Block prices of your own: {}, Requisition and Power: {}", m.size(), coin.size());
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) { tell(p); Tech.tell(p); }
    }

    public static void tell(ServerPlayerEntity p) {
        NbtCompound n = new NbtCompound(), all = new NbtCompound();
        n.putString("t", "prices");
        own.forEach((id, m) -> { NbtCompound c = new NbtCompound(); m.forEach(c::putInt); all.put(id, c); });
        n.put("all", all);
        NbtCompound fo = new NbtCompound(); follow.forEach(id -> fo.putBoolean(id, true)); n.put("follow", fo);
        NbtCompound mo = new NbtCompound(); money.forEach(mo::putIntArray); n.put("money", mo);
        PlanNet.send(p, n);
    }

    public static void hear(NbtCompound n) {
        NbtCompound all = n.getCompound("all");
        Map<String, Map<String, Integer>> m = new LinkedHashMap<>();
        for (String id : all.getKeys()) { Map<String, Integer> l = new LinkedHashMap<>(); NbtCompound c = all.getCompound(id); for (String k : c.getKeys()) l.put(k, c.getInt(k)); m.put(id, l); }
        Map<String, int[]> coin = new LinkedHashMap<>();
        for (String id : n.getCompound("money").getKeys()) { int[] a = n.getCompound("money").getIntArray(id); if (a.length == 2) coin.put(id, a); }
        clientMoney = coin;
        Tech.reprice(coin);
        clientFollow = java.util.Set.copyOf(n.getCompound("follow").getKeys());
        client = m;
        if (Boolean.getBoolean("apoc.shots")) for (Sheets.PartRow r : Sheets.PARTS) if (m.containsKey(r.id())) Apocalypse.LOG.info("[shot] price here {} {} on {}", r.id(), r.cost(), Thread.currentThread().getName());
    }

    // ---- what the editor shows

    private static void add(JsonArray l, String id, String race, String kind, String name, double req, double pow, Map<String, Integer> blocks) {
        JsonObject o = new JsonObject(), b = new JsonObject();
        o.addProperty("id", id); o.addProperty("race", race); o.addProperty("kind", kind); o.addProperty("name", name);
        o.addProperty("req", Math.round(req)); o.addProperty("pow", Math.round(pow));
        blocks.forEach((k, n) -> { if (!k.startsWith("dowcraft:")) b.addProperty(k, n); });
        o.add("blocks", b);
        l.add(o);
    }

    private static Map<String, Integer> both(Map<String, Integer> cost, Map<String, Integer> ours) { Map<String, Integer> m = new LinkedHashMap<>(cost); ours.forEach((k, n) -> m.merge(k, n, Math::max)); return m; }

    private static String name(String race, String id, String ebps) {
        String n = UaUnits.nameOf(ebps);
        DowData.Part p = n.isBlank() ? DowData.faction(race).part(id) : null;
        return !n.isBlank() ? n : p != null ? p.name() : id.substring(id.indexOf('.') + 1).replace('_', ' ');
    }

    private static void list() {
        listing.set(true);
        try {
            JsonArray races = new JsonArray(), items = new JsonArray(), blocks = new JsonArray();
            Function<Map<String, Integer>, double[]> money = m -> new double[] {m.getOrDefault("dowcraft:requisition", 0), m.getOrDefault("dowcraft:power", 0)};
            java.util.Set<String> done = new java.util.HashSet<>();
            for (Sheets.FactionRow f : Sheets.FACTIONS) {
                String race = f.id();
                if (!done.add(race) || DowData.tierRow(race, 2) == null && Sheets.PARTS.stream().noneMatch(r -> r.faction().equals(race))) continue;
                JsonObject o = new JsonObject();
                o.addProperty("id", race); o.addProperty("name", DowData.faction(race).name());
                races.add(o);
                for (int k = 2; k <= 6; k++) { var r = DowData.tierRow(race, k); if (r == null) continue; double[] c = money.apply(r.cost()); add(items, tier(race, k - 1), race, "tier", r.name(), c[0], c[1], both(r.cost(), Blocks4Cost.tier(race, k - 1, 1))); }
                for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(race) && !r.kind().equals("hq")) { double[] c = money.apply(r.cost()); add(items, r.id(), race, "building", name(race, r.id(), r.ebps()), c[0], c[1], both(r.cost(), Blocks4Cost.of(r.id(), r.ebps(), 3, 1))); }
                for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(race) && r.kind().equals("hq")) { double[] c = money.apply(r.cost()); add(items, r.id(), race, "building", name(race, r.id(), r.ebps()), c[0], c[1], both(r.cost(), Blocks4Cost.of(r.id(), r.ebps(), 3, 1))); }
                for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(race)) { double[] c = money.apply(r.cost()); add(items, r.id(), race, "squad", name(race, r.id(), r.ebps()), c[0], c[1], both(r.cost(), Blocks4Cost.of(r.id(), r.ebps(), 3, 1))); }
                for (Sheets.VehicleRow r : Sheets.VEHICLES) if (r.faction().equals(race)) { double[] c = money.apply(r.cost()); add(items, r.id(), race, "vehicle", name(race, r.id(), r.ebps()), c[0], c[1], both(r.cost(), Blocks4Cost.of(r.id(), r.ebps(), 3, 1))); }
                for (Tech.Item i : Tech.everything()) if (i.race().equals(race) && (i.at().get(0).startsWith("unit:") || gg.dowcraft.apoc.world.Outposts.is(i))) add(items, i.id(), race, i.at().get(0).startsWith("unit:") ? "wargear" : "post", i.name(), i.req(), i.power(), Map.of());
                for (Tech.Item x : Tech.of(race)) { Tech.Item i = Tech.original(x.id()); add(items, i.id(), race, "research", i.name(), i.req(), i.power(), Blocks4Cost.research(race, i.req() + i.power(), 1)); }
            }
            for (Item i : Registries.ITEM) {
                Identifier id = Registries.ITEM.getId(i);
                if (i == Items.AIR || i instanceof SpawnEggItem || id.getNamespace().startsWith("dowcraft")) continue;
                JsonObject o = new JsonObject();
                o.addProperty("id", id.toString()); o.addProperty("name", new ItemStack(i).getName().getString());
                String g = Materials.groupName(i);
                if (g != null) o.addProperty("group", g);
                blocks.add(o);
            }
            JsonObject o = new JsonObject();
            o.add("races", races); o.add("items", items); o.add("blocks", blocks);
            Path to = file("-list"), part = to.resolveSibling(to.getFileName() + ".part");
            Files.write(part, GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
            Files.move(part, to, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) { Apocalypse.LOG.warn("Could not write the list for the Cost Editor", e); } finally { listing.set(false); }
    }
}
