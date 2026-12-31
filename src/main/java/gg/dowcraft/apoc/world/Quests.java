package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import gg.dowcraft.world.Missions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.Monster;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Missions that move on. One story mission at a time leads through a war from the first squad to the End. Beside it stand three offers that
 * change every day; each kind you finish comes back twice as big and pays more.
 */
public final class Quests {
    private record Kind(String id, String name, String text, String kind, int count, int levels, int minutes, int req, int power) {}
    private record Step(String id, String name, String text, String kind, int count, int req, int power) {}

    private static final Kind[] KINDS = {
        new Kind("take", "Take ground", "Capture %d strategic points.", "capture", 2, 5, 0, 40, 10),
        new Kind("purge", "Purge", "Kill %d enemy soldiers.", "slay", 15, 6, 0, 45, 15),
        new Kind("rear", "Strike the rear", "Destroy %d enemy buildings.", "destroy", 2, 5, 0, 75, 30),
        new Kind("decapitation", "Decapitation", "Kill %d enemy commanders.", "commander", 1, 4, 0, 100, 40),
        new Kind("muster", "Reinforcements", "Train %d squads or vehicles.", "train", 3, 5, 0, 40, 10),
        new Kind("works", "Great works", "Finish %d buildings.", "build", 2, 4, 0, 45, 20),
        new Kind("lore", "Forbidden knowledge", "Finish %d researches.", "research", 2, 5, 0, 30, 40),
        new Kind("chart", "Chart the land", "Put %d new chunks on your war map.", "scout", 60, 5, 0, 35, 10),
        new Kind("night", "Hold the night", "Kill %d monsters of this world.", "monsters", 20, 5, 0, 30, 10),
        new Kind("giant", "Giant slayer", "Beat %d roaming champions.", "boss", 1, 3, 0, 120, 60)
    };
    private static final Step[] STORY = {
        new Step("s1", "Story: First orders", "Train a squad at your Headquarters.", "train", 1, 15, 5),
        new Step("s2", "Story: Claim the field", "Send troops to a strategic point and hold it until it is yours. Points pay Requisition.", "capture", 1, 20, 5),
        new Step("s3", "Story: Foundations", "Have your builders finish a building.", "build", 1, 25, 10),
        new Step("s4", "Story: The first lesson", "Finish a research. Press K to see them all.", "research", 1, 20, 15),
        new Step("s5", "Story: Eyes open", "Put 80 chunks on your war map. Press N to look at it.", "scout", 80, 25, 10),
        new Step("s6", "Story: A greater force", "Reach the next tier at your Headquarters.", "tier", 1, 50, 25),
        new Step("s7", "Story: First blood", "Destroy an enemy building.", "destroy", 1, 60, 30),
        new Step("s8", "Story: Head of the snake", "Kill an enemy commander.", "commander", 1, 100, 50),
        new Step("s9", "Story: Through the fire", "Take a point in the Nether.", "nether", 1, 150, 90),
        new Step("s10", "Story: Break them", "Destroy an enemy Headquarters.", "hq", 1, 250, 150),
        new Step("s11", "Story: The webway", "Take a point in the End.", "end", 1, 400, 300)
    };

    private static final class Book { final int[] level = new int[KINDS.length]; int step; long day = -1; final List<Integer> offers = new ArrayList<>(); }

    private static final Map<UUID, Book> books = new HashMap<>();
    /** Row number to { kind, level }, or { -1, step }. */
    private static final Map<Integer, int[]> meaning = new HashMap<>();
    /** Row numbers on offer, for the menu. Null = no news yet. */
    public static volatile Set<Integer> mine;

    private Quests() {}

    /** Puts every mission into the mod's own table, so its screens and saves work as they are. */
    public static List<Sheets.MissionRow> rows(List<Sheets.MissionRow> old) {
        List<Sheets.MissionRow> l = new ArrayList<>(old);
        for (int i = 0; i < STORY.length; i++) {
            Step s = STORY[i];
            meaning.put(l.size(), new int[] {-1, i});
            l.add(new Sheets.MissionRow(l.size(), "apoc_" + s.id, s.name, s.text, s.kind, s.count, 0, s.req, s.power, "all"));
        }
        for (int k = 0; k < KINDS.length; k++) for (int v = 0; v < KINDS[k].levels; v++) {
            Kind q = KINDS[k];
            int n = q.count << v;
            meaning.put(l.size(), new int[] {k, v});
            // twice the work pays a little less than twice as much
            double pay = Math.pow(1.8, v);
            l.add(new Sheets.MissionRow(l.size(), "apoc_" + q.id + v, q.name + (v == 0 ? "" : " " + "II III IV V VI".split(" ")[v - 1]), n == 1 ? q.text.replace("%d", "1").replaceAll("s\\.$", ".") : String.format(q.text, n), q.kind, n, q.minutes, (int) Math.round(q.req * pay), (int) Math.round(q.power * pay), "all"));
        }
        return l;
    }

    private static int row(int kind, int level) { for (var e : meaning.entrySet()) if (e.getValue()[0] == kind && e.getValue()[1] == level) return e.getKey(); return -1; }

    private static Book book(ServerPlayerEntity p) {
        Book b = books.computeIfAbsent(p.getUuid(), k -> new Book());
        long day = p.getServer().getOverworld().getTime() / 24000;
        if (b.day != day) {
            b.day = day;
            b.offers.clear();
            Random r = new Random(p.getUuid().getLeastSignificantBits() ^ day * 31337);
            for (int tries = 0; b.offers.size() < 3 && tries < 60; tries++) {
                int k = r.nextInt(KINDS.length), q = row(k, Math.min(KINDS[k].levels - 1, b.level[k]));
                if (!b.offers.contains(q)) b.offers.add(q);
            }
        }
        return b;
    }

    /** What this player can take now: the next story mission, then today's offers. */
    public static List<Integer> offers(ServerPlayerEntity p) {
        Book b = book(p);
        List<Integer> l = new ArrayList<>();
        if (b.step < STORY.length) l.add(row(-1, b.step));
        l.addAll(b.offers);
        return l;
    }

    public static void finished(ServerPlayerEntity p, Sheets.MissionRow r) {
        int[] m = meaning.get(r.index());
        if (m == null) return;
        Book b = book(p);
        if (m[0] < 0) {
            b.step = Math.max(b.step, m[1] + 1);
            if (b.step < STORY.length) p.sendMessage(Text.literal("Next at your Headquarters: " + STORY[b.step].name.substring(7)).formatted(Formatting.YELLOW), false);
        } else {
            b.level[m[0]] = Math.min(KINDS[m[0]].levels - 1, m[1] + 1);
            b.offers.remove((Integer) r.index());
            // bigger jobs also pay in what your race treasures
            if (m[1] > 0) Stock.gift(p, 40 * m[1]);
        }
        Stock.tell(p);
    }

    /** News from anywhere in the game: a building done, a research done, land charted. */
    public static void did(ServerPlayerEntity p, String kind, int n) { if (p != null && n > 0) Missions.progress(p, kind, n); }

    public static void did(MinecraftServer s, UUID who, String kind, int n) { if (s != null && who != null) did(s.getPlayerManager().getPlayer(who), kind, n); }

    public static void died(LivingEntity e, DamageSource src) {
        if (!e.getWorld().isClient) gg.dowcraft.apoc.ai.Commander.died(e, src.getAttacker());
        if (!(e instanceof Monster) || e.getWorld().isClient || src.getAttacker() == null) return;
        did(owner(e.getServer(), src.getAttacker()), "monsters", 1);
    }

    public static ServerPlayerEntity owner(MinecraftServer s, net.minecraft.entity.Entity by) {
        if (by instanceof ServerPlayerEntity p) return p;
        Census.Rec r = by == null ? null : Census.get(by.getUuid());
        return r == null || r.owner == null || s == null ? null : s.getPlayerManager().getPlayer(r.owner);
    }

    private static final Map<UUID, Integer> tiers = new HashMap<>();
    private static final Map<UUID, Integer> charted = new HashMap<>();
    private static final Map<UUID, Set<UUID>> standing = new HashMap<>();
    private static int fallen = -1;
    private static final int[] beyond = {-1, -1};

    /** Once a second: things nothing else reports. */
    public static void tick(MinecraftServer s) {
        DowState st = DowWorld.state(s);
        int down = 0;
        for (DowState.Base b : st.bases) if (b.defeated) down++;
        int[] now = {Outer.held(true), Outer.held(false)};
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            DowState.Choice c = st.choices.get(p.getUuid());
            if (c == null) continue;
            Integer t = tiers.put(p.getUuid(), c.tier);
            // a mission taken after the fact counts what you already have
            if (t != null && c.tier > t) did(p, "tier", 1);
            int land = Mapped.count(c.faction);
            Integer before = charted.put(p.getUuid(), land);
            if (before != null && land > before) did(p, "scout", land - before);
            Set<UUID> up = new java.util.HashSet<>();
            for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.built && p.getUuid().equals(r.owner)) up.add(r.id);
            Set<UUID> had = standing.put(p.getUuid(), up);
            if (had != null) { int k = 0; for (UUID u : up) if (!had.contains(u)) k++; did(p, "build", k); }
            if (fallen >= 0 && down > fallen) did(p, "hq", down - fallen);
            if (beyond[0] >= 0 && now[0] > beyond[0]) did(p, "nether", 1);
            if (beyond[1] >= 0 && now[1] > beyond[1]) did(p, "end", 1);
        }
        fallen = down;
        beyond[0] = now[0];
        beyond[1] = now[1];
    }

    // ---- champions

    /** On top of what the mod gives (a relic, diamonds, scrap): more hearts for a tougher one, and one prize that is different every time. */
    public static void champion(gg.dowcraft.entity.WarriorEntity boss, DamageSource src) {
        if (!(boss.getWorld() instanceof net.minecraft.server.world.ServerWorld w)) return;
        ServerPlayerEntity p = owner(w.getServer(), src.getAttacker());
        if (p == null) return;
        int might = boss.getMaxHealth() >= 700 ? 3 : boss.getMaxHealth() >= 400 ? 2 : 1;
        // the rule BOSS_PRIZE: 0 an Honour (as always), 1 an Honour and three times the resources, 2 resources only (four times), 3 relics instead of the Honour
        int prize = (int) Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BOSS_PRIZE), rich = prize == 1 ? 3 : prize == 2 ? 4 : 1;
        boss.dropStack(new net.minecraft.item.ItemStack(DowCraft.RELIC, might));
        DowWorld.gain(p, DowCraft.REQUISITION, 60 * might * rich);
        DowWorld.gain(p, DowCraft.POWER, 40 * might * rich);
        Stock.gift(p, 100 * might * (prize == 3 ? 4 : 1));
        String what;
        // every champion is worth a level; a C'tan in the End is worth two
        if (prize <= 1) gg.dowcraft.apoc.tech.Gear.honour(p, boss.getCommandTags().contains(Keeps.LORD) ? 2 : 1);
        switch (w.random.nextInt(5)) {
            case 0 -> {
                var it = new net.minecraft.item.ItemStack(might > 1 ? net.minecraft.item.Items.NETHERITE_SWORD : net.minecraft.item.Items.DIAMOND_SWORD);
                what = wargear(w, it, might, "blade");
                boss.dropStack(it);
            }
            case 1 -> {
                net.minecraft.item.Item[] d = {net.minecraft.item.Items.DIAMOND_CHESTPLATE, net.minecraft.item.Items.DIAMOND_HELMET, net.minecraft.item.Items.DIAMOND_LEGGINGS, net.minecraft.item.Items.DIAMOND_BOOTS}, n = {net.minecraft.item.Items.NETHERITE_CHESTPLATE, net.minecraft.item.Items.NETHERITE_HELMET, net.minecraft.item.Items.NETHERITE_LEGGINGS, net.minecraft.item.Items.NETHERITE_BOOTS};
                var it = new net.minecraft.item.ItemStack((might > 2 ? n : d)[w.random.nextInt(4)]);
                what = wargear(w, it, might, "armour");
                boss.dropStack(it);
            }
            case 2 -> {
                boss.dropStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.ENCHANTED_GOLDEN_APPLE, might));
                boss.dropStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.TOTEM_OF_UNDYING));
                what = "a totem and an enchanted apple";
            }
            case 3 -> {
                int f = DowWorld.playerFaction(p);
                DowState.Choice c = DowWorld.state(w.getServer()).choices.get(p.getUuid());
                List<Sheets.RoleRow> l = new ArrayList<>();
                for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(Stock.race(f)) && r.squadStart() > 1 && gg.dowcraft.apoc.files.UaUnits.tierOf.getOrDefault(gg.dowcraft.apoc.files.Blueprints.base(r.ebps()), 1) <= 1 + might) l.add(r);
                if (c == null || l.isEmpty()) { DowWorld.gain(p, DowCraft.REQUISITION, 80 * might); what = "a hoard of Requisition"; break; }
                DowWorld.spawnSquad(p, c, f, l.get(w.random.nextInt(l.size())), DowWorld.surface(w, p.getBlockX() + 2, p.getBlockZ() + 2));
                what = "a squad that wants to serve a winner";
            }
            default -> {
                boss.dropStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.NETHERITE_INGOT, might));
                boss.dropStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.EXPERIENCE_BOTTLE, 16 * might));
                what = "netherite and experience";
            }
        }
        p.sendMessage(Text.literal("Champion's prize: " + what + ", " + might + (might == 1 ? " extra relic" : " extra relics")).formatted(Formatting.GOLD), false);
        did(p, "boss", 1);
    }

    private static String wargear(net.minecraft.server.world.ServerWorld w, net.minecraft.item.ItemStack it, int might, String what) {
        var reg = w.getRegistryManager().get(net.minecraft.registry.RegistryKeys.ENCHANTMENT);
        net.minecraft.enchantment.EnchantmentHelper.enchant(w.random, it, 18 + might * 10, reg.streamEntries().filter(e -> e.isIn(net.minecraft.registry.tag.EnchantmentTags.ON_RANDOM_LOOT)).map(e -> (net.minecraft.registry.entry.RegistryEntry<net.minecraft.enchantment.Enchantment>) e));
        return "a champion's " + what;
    }

    // ---- saving

    public static void clear() { books.clear(); tiers.clear(); charted.clear(); standing.clear(); fallen = beyond[0] = beyond[1] = -1; }

    public static NbtCompound write() {
        NbtCompound n = new NbtCompound();
        books.forEach((u, b) -> {
            NbtCompound o = new NbtCompound();
            o.putIntArray("level", b.level);
            o.putInt("step", b.step);
            o.putLong("day", b.day);
            o.putIntArray("offers", b.offers.stream().mapToInt(i -> i).toArray());
            n.put(u.toString(), o);
        });
        return n;
    }

    public static void read(NbtCompound n) {
        books.clear();
        for (String k : n.getKeys()) {
            NbtCompound o = n.getCompound(k);
            Book b = new Book();
            int[] l = o.getIntArray("level");
            System.arraycopy(l, 0, b.level, 0, Math.min(l.length, b.level.length));
            b.step = o.getInt("step");
            b.day = o.getLong("day");
            for (int i : o.getIntArray("offers")) if (meaning.containsKey(i)) b.offers.add(i);
            books.put(UUID.fromString(k), b);
        }
    }
}
