package gg.dowcraft.apoc.tech;

import gg.dowcraft.Sheets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Our own research at the Headquarters: five steps for the workers, one for each tier, and the link that commands the base from afar. */
public final class Extra {
    public static final String WORK = "extra/work_", LINK = "extra/link_", PILLAGE = "extra/pillage_";
    public static final int STEPS = 5, LINKS = 4;
    /** Blocks around the first Headquarters the link reaches; the last has no limit. */
    public static final int[] REACH = {0, 100, 250, 600, 1 << 28};

    private Extra() {}

    private static final String[] BUILD = {
        "Stone and loot|Workers also cut stone, and dig quarries where you mark one (B). They pick up what lies around in your control area and put it in the chests near your Headquarters.",
        "Iron, coal and land|Workers mine coal and iron and bring some sand and gravel. New plans (B): flat ground, roads, farms and woodland that they replant by themselves. They walk and work 10% faster.",
        "Storage and buildings|Iron workers also bring copper, stone workers clay. New plans: houses, pastures, lights, paved ground, trenches, walls, your own blueprints, and Tidy storage: they keep the chests in an area sorted. Another 10% faster.",
        "Redstone and machines|Iron workers also bring gold, redstone and lapis. New plans: filling an area with a blueprint, a smelter that feeds itself and a sugar cane farm that harvests itself. You supply the blocks. A quarter more of everything they gather, another 10% faster.",
        "Masters of the land|Iron workers also bring diamonds and emeralds, stone workers obsidian. New plans: a melon farm that harvests itself and a big double sugar cane farm. Half as much again of everything, crops and trees on your land grow faster, and another 15% faster."};

    private static final Map<String, String[]> OWN = Map.of(
        "eldar", new String[] {
            "Stone and wind-borne things|Bonesingers also shape stone. What lies around in your control area drifts to the chests near your Headquarters.",
            "Song of growth|They sing coal and iron out of the ground. Crops and trees near them grow by themselves. New plans (B): flat ground, roads, farms, woodland. They walk and work 10% faster.",
            "Song of shaping|Iron workers also bring copper. New plans: houses, pastures, lights, paved ground, walls, your own blueprints, and Tidy storage. Another 10% faster.",
            "Paths of the Webway|Iron workers also bring gold, redstone and lapis. Bonesingers step through the Webway to work that is far away. New plans: filling an area with a blueprint, a smelter and a sugar cane farm that run by themselves. A quarter more of everything, another 10% faster.",
            "Masters of wraithbone|Iron workers also bring diamonds and emeralds. New plans: a melon farm and a big double sugar cane farm that harvest themselves. Half as much again of everything, everything on your land grows fast, and another 15% faster."},
        "dark_eldar", new String[] {
            "Stone and spoils|Slaves also break stone and drag in what lies around in your control area. At night all slaves work half as fast again.",
            "Coal, iron and the whip|Slaves mine coal and iron. New plans (B): flat ground, roads, quarries, woodland. They walk and work 10% faster.",
            "Harvest of pain|Iron workers also bring copper. Each slave brings you a little soul energy. New plans: houses, lights, paved ground, trenches, walls, your own blueprints and Tidy storage. Another 10% faster.",
            "Raiders' tools|Iron workers also bring gold, redstone and lapis. Every few minutes a slave comes back with something from the nearest enemy base. New plans: filling an area with a blueprint, a smelter. A quarter more of everything, another 10% faster.",
            "Lords of the slave pits|Iron workers also bring diamonds and emeralds, and the raids bring far better things. More soul energy. Half as much again of everything, and another 15% faster."},
        "necrons", new String[] {
            "Stone|Scarabs also eat stone, dig quarries where you mark one (B) and clear away what lies around in your control area into your chests.",
            "Tunnellers|They go down for coal and iron without looking for a cave, and level ground, lay roads and pave where you mark it. They walk and work 10% faster.",
            "Living metal|Iron workers also bring copper and gold. New plans: walls, trenches, lights, your own blueprints and Tidy storage. Another 10% faster.",
            "Transmutation|A fifth of the stone they dig turns into ore. Iron workers also bring redstone and lapis. New plans: filling an area with a blueprint, a smelter. A quarter more of everything, another 10% faster.",
            "Deep harvest|Iron workers also bring diamonds and emeralds, and two fifths of the stone turns into ore. Half as much again of everything, and another 15% faster."},
        "orks", new String[] {
            "Lootin'|Gretchin also grab stone and everything that lies around, from twice as far as others. Whatever dies near your land leaves scrap: a little Requisition.",
            "Scrap|They find coal and iron. Every wrecked tank or building near your land brings scrap in Requisition. New plans (B): flat ground, roads, woodland. They walk and work 10% faster.",
            "Sneaky gits|Every few minutes one of them comes back with something from the nearest enemy base. Iron workers also bring copper. New plans: huts, lights, trenches, walls, your own blueprints and Tidy storage. Another 10% faster.",
            "Squig farmin'|Your base makes squig meat by itself, more with more Gretchin. Iron workers also bring gold and redstone. New plans: filling an area with a blueprint, a smelter. A quarter more of everything, another 10% faster.",
            "Da best looters|What they steal is worth far more, diamonds too. Half as much again of everything, and another 15% faster."},
        "tyranids", new String[] {
            "Consume the land|Rippers also eat stone. Each one brings a little Requisition from the grass around your hive, which turns bare.",
            "Digestion|They swallow coal and iron and level ground where you mark it (B). Twice as much Requisition from the land. They walk and work 10% faster.",
            "Capillary growth|What lies around goes into your chests. Iron workers also bring copper. New plans: trenches, walls, paved ground, your own blueprints. Another 10% faster.",
            "Reclamation|The dead near your land feed the swarm: Requisition for each. Iron workers also bring gold and redstone. A quarter more of everything, another 10% faster.",
            "Strip the world|Four times as much Requisition from the land, and iron workers also bring diamonds. Half as much again of everything, and another 15% faster."},
        "daemons", new String[] {
            "Whispers|Lost souls gather nothing well, but each now brings you a little soul energy. They also carry stone.",
            "Corruption|The land around your buildings turns to the stuff of the Warp, and gives a little Power. Coal and iron too. Plans (B): flat ground, trenches. They walk and work 10% faster.",
            "Tormented hands|Twice as much soul energy. What lies around goes into your chests. New plans: walls, lights, paved ground, your own blueprints. Another 10% faster.",
            "Rites of summoning|Every ten minutes a pack of lesser daemons steps out at your Headquarters, if your army has room. A quarter more of everything, another 10% faster.",
            "Gates of the Warp|The packs come twice as often, and the corrupted land gives four times the Power. Iron workers bring gold, redstone and diamonds. Another 15% faster."});

    private static final String[] PILLAGED = {
        "Pillage I|When the last villager of a village dies by your hand, everything its people were trading is yours. (Every dead villager gives 2 emeralds anyway.)",
        "Pillage II|Every villager you kill gives up half of his trade goods at once; the rest comes with the last of the village.",
        "Pillage III|Every villager you kill gives up all of his trade goods at once."};

    private static final String[] LINKED = {
        "Command link|A device that commands your base from anywhere in the Overworld: hire troops and builders, order buildings and place them on the map, and send your squads. It works within 100 blocks of where you started.",
        "Command link: relay|The link reaches 250 blocks from where you started.",
        "Command link: network|The link reaches 600 blocks from where you started, and your listening posts can be upgraded through it.",
        "Command link: orbital|No limit any more: wherever you have land charted, you can build."};

    /** Orks: the population at which UA lets them research Power step N, where other races need tier N. */
    static int orkStep(int i) {
        byte[] b = gg.dowcraft.apoc.files.UaFiles.read("attrib/research/races/orks/ua_ork_power_research_" + i + ".rgd");
        int n = b == null ? 0 : find(gg.dowcraft.dow.Rgd.parse(b).root, gg.dowcraft.dow.Rgd.hash("population_required"));
        return n > 0 ? n : 40 * i;
    }

    private static int find(Object o, int key) {
        if (!(o instanceof Map<?, ?> m)) return 0;
        if (m.get(key) instanceof Number n && n.intValue() > 0) return n.intValue();
        for (Object v : m.values()) { int n = find(v, key); if (n > 0) return n; }
        return 0;
    }

    private static int cost(Sheets.TierRow t, String what) { return t == null ? 0 : t.cost().getOrDefault("dowcraft:" + what, 0); }

    public static void add(List<Sheets.FactionRow> races, List<Sheets.PartRow> parts, List<Sheets.TierRow> tiers) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Sheets.FactionRow f : races) {
            if (!seen.add(f.id())) continue;
            List<String> hq = new ArrayList<>();
            for (Sheets.PartRow p : parts) if (p.faction().equals(f.id()) && p.kind().equals("hq")) hq.add(p.id());
            if (hq.isEmpty()) continue;
            boolean orks = tiers.stream().noneMatch(t -> t.faction().equals(f.id()));
            String[] say = OWN.getOrDefault(f.id(), BUILD);
            int[][] plain = {{250, 100}, {600, 300}, {1000, 600}, {1600, 1000}, {2600, 1700}};
            for (int i = 1; i <= STEPS; i++) {
                int n = i;
                // as dear as the next tier; the last as dear as the last tier
                // it comes with the tier and costs what that tier cost; Orks have no tiers, so they pay what the Marines' tier costs
                String like = orks ? "space_marines" : f.id();
                Sheets.TierRow t = tiers.stream().filter(r -> r.faction().equals(like) && r.tier() == n + 1).findFirst().orElse(null);
                int req = cost(t, "requisition"), pow = cost(t, "power");
                if (req <= 0 && pow <= 0) { req = plain[i - 1][0]; pow = plain[i - 1][1]; }
                item(f.id(), WORK + i, hq, say[i - 1], req, pow, 40 + 25 * i, orks ? "pop:" + orkStep(i) : "tier:" + (i + 1), i == 1 ? null : WORK + (i - 1), i + 1);
            }
            // Daemons: Pillage, three steps, each half the price of that tier (Yuval, 30 Dec)
            if (f.id().equals("daemons")) for (int i = 1; i <= 3; i++) {
                int n = i;
                Sheets.TierRow t = tiers.stream().filter(r -> r.faction().equals("daemons") && r.tier() == n + 1).findFirst().orElse(null);
                int req = cost(t, "requisition") / 2, pow = cost(t, "power") / 2;
                if (req <= 0 && pow <= 0) { req = plain[i - 1][0] / 2; pow = plain[i - 1][1] / 2; }
                item(f.id(), PILLAGE + i, hq, PILLAGED[i - 1], req, pow, 30 + 15 * i, "tier:" + (i + 1), i == 1 ? null : PILLAGE + (i - 1), i + 1);
            }
            for (int i = 1; i <= LINKS; i++) item(f.id(), LINK + i, hq, LINKED[i - 1], new int[] {400, 500, 900, 1500}[i - 1], new int[] {250, 350, 600, 1000}[i - 1], 60 + 20 * i, orks ? "pop:" + (40 + 20 * Math.min(3, i)) : "tier:" + Math.min(6, 3 + i), i == 1 ? null : LINK + (i - 1), Math.min(6, 3 + i));
        }
    }

    private static final String[] TOOLS = {"wood", "stone", "iron", "diamond", "netherite", "better than netherite"};
    private static void item(String race, String id, List<String> hq, String text, int req, int pow, float seconds, String need, String after, int tier) {
        String[] s = text.split("\\|");
        if (id.startsWith(WORK)) {
            int i = id.charAt(id.length() - 1) - '0';
            // the numbers are the same for everyone now and are said once, at the end
            s[1] = s[1].replaceAll("(?i)(,? ?and )?(they walk and work|another|and another) \\d+% faster\\.?", "").replaceAll("(?i)(a quarter more|half as much again) of everything( they gather)?[,.]?", "").replaceAll("\\s+", " ").replaceAll(" ,", ",").replaceAll(",\\s*$", ".").trim();
            if (!s[1].endsWith(".")) s[1] += ".";
            s[1] = java.util.regex.Pattern.compile("\\. ([a-z])").matcher(s[1]).replaceAll(m -> ". " + m.group(1).toUpperCase());
            if (i == 2) s[1] = s[1].replaceAll("(?i)coal and iron", "coal");
            if (i == 3) s[1] = "They learn to bring iron. " + s[1];
            int big = (int) Math.round((gg.dowcraft.apoc.world.Workers.more(race, i) - 1) * 100);
            s[1] += " They walk and work like with " + TOOLS[Math.min(5, i - 1 + (race.equals("space_marines") ? 1 : 0))] + " tools" + (big > 0 ? ", and carry " + big + "% more." : ".");
        }
        if (id.startsWith(WORK)) {
            int i = id.charAt(id.length() - 1) - '0';
            String tree = gg.dowcraft.apoc.world.Trees.words(race, gg.dowcraft.apoc.world.Trees.WORKER, i);
            if (!tree.isEmpty()) s[1] += " Your workers: " + tree + ".";
            if (gg.dowcraft.apoc.world.Trees.unfinished(race, gg.dowcraft.apoc.world.Trees.WORKER)) s[0] += " (unfinished)";
        }
        if (race.equals("necrons")) { pow += req; req = 0; }
        List<String> needs = new ArrayList<>(List.of(need));
        if (after != null) needs.add("tech:" + race + "/" + after);
        Tech.add(new Tech.Item(race + "/" + id, race, false, List.copyOf(hq), s[0], List.of(s[1]), "-", req, pow, seconds, needs, List.of(), List.of(), tier));
    }

    public static boolean is(String id) { return id.contains("/extra/"); }

    /** How many steps of this kind an army's player has. */
    public static int level(java.util.Collection<String> have, String kind) { int n = 0; for (String s : have) if (s.contains("/" + kind)) n = Math.max(n, s.charAt(s.length() - 1) - '0'); return n; }
}
