package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** What each race can make of a village it holds. A Village Post is needed first; some choices last until another army takes the place. */
final class Folk {
    /**
     * minutes between steps, whether a step costs a villager, how few are left alone, goodwill per step, what it is worth to an enemy commander in
     * UA requisition, price in Requisition, whether it can be changed later, whether it ends the village at once.
     */
    record Way(String id, String race, String name, String tip, String start, double minutes, boolean takes, int least, double love, double worth, int price, boolean last, boolean ends, ParticleEffect dust) {}

    private static Way way(String id, String race, String name, double minutes, boolean takes, int least, double love, double worth, int price, ParticleEffect dust, String tip, String start) { return new Way(id, race, name, tip, start, minutes, takes, least, love, worth, price, false, false, dust); }
    private static Way colony(String id, String name, double minutes, boolean takes, int least, double love, double worth, int price, String tip, String start) { return new Way(id, "guard", name, tip + " Stays until another army takes the village.", start, minutes, takes, least, love, worth, price, true, false, ParticleTypes.CRIT); }
    private static Way end(String id, String race, String name, double minutes, double worth, int price, ParticleEffect dust, String tip, String start) { return new Way(id, race, name, tip + " There is no way back.", start, minutes, false, 0, 0, worth, price, true, true, dust); }

    private static final List<Way> ALL = List.of(
        way("preach", "chaos", "Preach to them", 4, true, 4, -1, 120, 20, ParticleTypes.SOUL_FIRE_FLAME, "Every 4 minutes a villager takes the mark and joins you. A Cultist at first; from tier 2 the gods make a Chaos Marine of him, from tier 4 a Berzerker or one of the Possessed. Each level brings one more, and tougher.", "Whispers spread from door to door."),
        way("souls", "dark_eldar", "Soul farm", 2, false, 1, -3, 100, 20, ParticleTypes.SOUL, "Every villager in chains gives a soul every 2 minutes, and more with your tier and the level of the farm.", "The cages are full. The harvest can begin."),
        way("urban", "inquisition", "Urban Territory", 2, false, 1, 0.3, 140, 30, ParticleTypes.END_ROD, "UA's Urban Territory: Requisition and Power for every villager, every 2 minutes, half as much again as any other race gets. Every upgrade gives half more here too.", "Order, records and curfew. The village works for the Ordo now."),
        way("altar", "daemons", "Sacrifice", 3, true, 3, -6, 160, 20, ParticleTypes.FLAME, "Every 3 minutes a villager dies on the altar. It takes 90 seconds off your research, or gives 40 relics when you research nothing. More with your tier and level.", "The altar is lit."),
        way("good", "tau", "The Greater Good", 4, false, 3, 1.5, 130, 20, ParticleTypes.HAPPY_VILLAGER, "Humans who believe: every 4 minutes a Gue'vesa takes up a lasgun and guards the village, up to eight for every level. Villagers work a quarter faster, pay you, and trade at better prices.", "They listen, and they like what they hear."),
        way("serfs", "space_marines", "Chapter Serfs", 2, false, 1, 0.5, 110, 25, ParticleTypes.END_ROD, "The village serves the Chapter with its hands: Requisition from every villager every 2 minutes, and every ten minutes a crate from the armoury with iron, gold and golden apples. Nobody becomes a soldier.", "Bless this work, for it is done for the Chapter."),
        way("oath", "space_marines", "Sworn Protection", 3, false, 1, 2, 110, 25, ParticleTypes.END_ROD, "The Chapter swears to keep these people safe. Every 3 minutes their thanks bring 20 relics, and your troops within 120 blocks heal and hit harder.", "While one of us stands, no harm comes to this place."),
        way("scrap", "orks", "Put 'em to work", 2, false, 1, -2, 240, 10, ParticleTypes.CLOUD, "They dig up scrap for da boyz every 2 minutes, and Orks grow faster. They like you less every time.", "Oi! Dig!"),
        end("loot", "orks", "Loot da lot!", 0, 1500, 0, ParticleTypes.FLAME, "Smash it all, now. You get Requisition, Power, iron, emeralds and food for everything that was there, and some lads of your tier or lower turn up for da fight.", "WAAAGH! Take everyfing!"),
        way("gate", "eldar", "Hide a webway gate", 2, false, 1, 0.5, 150, 30, ParticleTypes.ENCHANT, "Every 2 minutes 10 Power and more for each villager, and 8 relics. Every other time a Guardian steps through, later Dire Avengers. Enemies within 160 blocks are marked, and you can travel here from your bases.", "The gate opens under the old well. Nobody saw it."),
        colony("hive", "Hive Colony", 2, false, 1, -0.5, 170, 40, "People stacked on people: twice the room, half more work from each of them, all paid in Requisition.", "Foundations for ten thousand. They will come."),
        colony("penal", "Penal Colony", 2.5, true, 3, -2, 140, 30, "Every two and a half minutes a prisoner earns his pardon in a Penal Squad: a Conscript with a third more health and nothing to lose. Two at level 2, three at level 3.", "The gates close. The Commissar smiles."),
        colony("agri", "Agri Colony", 3, false, 1, 1.5, 90, 25, "Fields as far as you can see. Every 3 minutes bread, meat and carrots for you, children come twice as fast, and your troops near the village heal.", "Seed and harvest, for the Emperor's table."),
        colony("forge", "Forge Colony", 2, false, 1, 0, 150, 40, "The Mechanicus moves in: Power from every villager, iron for you, and vehicles near the village are repaired.", "The first furnace is lit. The machine spirit approves."),
        colony("fortress", "Fortress Colony", 5, false, 3, 0.5, 120, 40, "Every 5 minutes a Guardsman joins the garrison, up to six for every level, and a turret goes up with each level.", "Every window a firing slit."),
        way("harvest", "necrons", "Harvest", 4, true, 3, -8, 200, 20, ParticleTypes.ELECTRIC_SPARK, "Every 4 minutes one villager is taken apart for the tomb: 25 Power, more with tier and level, and your troops near the village are repaired.", "Something moves under the fields."),
        end("dynasty", "necrons", "Wake the dynasty", 3, 500, 40, ParticleTypes.ELECTRIC_SPARK, "The village falls and a tomb rises from under it. No people are needed: Power every 3 minutes, and a Necron climbs out each time, better ones with your tier.", "The ground splits. They have waited sixty million years."),
        way("shrine", "sisters", "Raise a shrine", 2, false, 1, 1, 100, 20, ParticleTypes.END_ROD, "The faithful pray: every 2 minutes one Faith for every two villagers, more with tier and level. Your troops near the village heal. The village grows fond of you.", "A bell, a candle, a hymn."),
        end("devour", "tyranids", "Devour everything", 0, 1800, 0, ParticleTypes.SPORE_BLOSSOM_AIR, "The swarm eats the village in one night. Requisition, Power and food for each of them, and biomass for good: your whole army gets 2% more health for every five eaten.", "They come at night."),
        way("cult", "tyranids", "Genestealer Cult", 2, false, 1, 0.2, 90, 25, ParticleTypes.SPORE_BLOSSOM_AIR, "Nothing seems to change. They work a little slower and pay you every 2 minutes. But when an enemy comes near, or takes the village, every villager turns out to be a Genestealer.", "They smile. All of them. In the same way."));

    private Folk() {}

    static List<Way> of(int faction) { String r = Stock.race(faction); return ALL.stream().filter(w -> w.race.equals(r)).toList(); }
    static Way get(int faction, String id) { return of(faction).stream().filter(w -> w.id.equals(id)).findFirst().orElse(null); }

    static Sheets.RoleRow role(String race, String... ends) {
        for (String e : ends) for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(race) && r.id().endsWith(e)) return r;
        return Sheets.ROLES.stream().filter(x -> x.faction().equals(race) && x.tier().equals("line")).findFirst().orElse(null);
    }

    static WarriorEntity join(ServerWorld w, DowState.Choice c, UUID owner, Sheets.RoleRow r, BlockPos at, boolean stays, double tough, String name) {
        WarriorEntity s = r == null ? null : gg.dowcraft.DowCraft.WARRIOR.create(w);
        if (s == null) return null;
        BlockPos g = Math.abs(DowWorld.surface(w, at.getX(), at.getZ()).getY() - at.getY()) > 5 || at.getY() == 64 ? DowWorld.surface(w, at.getX(), at.getZ()) : at;
        s.refreshPositionAndAngles(g.getX() + 0.5, g.getY(), g.getZ() + 0.5, 0, 0);
        s.setup(c.faction, c.army, DowData.localSlot(r), owner);
        s.setHome(g);
        if (tough > 1) {
            var a = s.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
            if (a != null) a.addPersistentModifier(new net.minecraft.entity.attribute.EntityAttributeModifier(net.minecraft.util.Identifier.of("dowcraft_apocalypse", "village"), tough - 1, net.minecraft.entity.attribute.EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            s.setHealth(s.getMaxHealth());
        }
        if (name != null) s.setCustomName(Text.literal(name));
        if (stays) s.addCommandTag("apoc_militia"); else s.order(g, null);
        return w.spawnEntity(s) ? s : null;
    }

    private static void heal(ServerWorld w, int faction, BlockPos at, double r, float share, boolean cars) {
        for (Census.Rec x : Census.all()) if (x.faction == faction && x.live != null && x.live.getWorld() == w && x.kind != Census.Kind.BUILDING && (!cars || x.kind == Census.Kind.VEHICLE) && Math.hypot(x.x - at.getX(), x.z - at.getZ()) < r) x.live.heal(x.live.getMaxHealth() * share);
    }

    private static long militia(ServerWorld w, int f, BlockPos at) { return w.getEntitiesByClass(WarriorEntity.class, new Box(at).expand(80, 100, 80), s -> s.faction() == f && s.getCommandTags().contains("apoc_militia")).size(); }

    /** Goods for the owner: into his pockets if he is near, else into a chest-less heap at the post. */
    private static String goods(ServerWorld w, ServerPlayerEntity p, BlockPos at, boolean awake, Object... l) {
        List<String> say = new ArrayList<>();
        boolean near = p != null && p.getWorld() == w && Math.hypot(p.getX() - at.getX(), p.getZ() - at.getZ()) < 140;
        if (!near && !awake) return "";
        BlockPos g = near ? null : DowWorld.surface(w, at.getX() + 3, at.getZ() + 3);
        for (int i = 0; i < l.length; i += 2) for (int n = Math.max(0, (int) (double) (Double) l[i + 1]), all = n; n > 0; n -= 64) {
            ItemStack s = new ItemStack((Item) l[i], Math.min(64, n));
            if (all == n) say.add(all + " " + ((Item) l[i]).getName().getString());
            if (near) p.getInventory().offerOrDrop(s);
            else { var e = new net.minecraft.entity.ItemEntity(w, g.getX() + 0.5, g.getY() + 0.5, g.getZ() + 0.5, s); e.setNeverDespawn(); w.spawnEntity(e); }
        }
        return say.isEmpty() ? "" : " and " + String.join(", ", say) + (near ? "" : ", waiting at the post");
    }

    private static final String[] MARKED = {"chaos_cultist", "chaos_cultist", "chaos_marine_tactical", "chaos_marine_tactical", "khorne_berserker", "possessed_marine"};

    /** More with every level of the village and every tier of its owner. */
    static double scale(Villages.Village v, DowState.Choice c) { return (1 + (v.level - 1) * (v.path.equals("urban") ? 0.75 : 0.5)) * (1 + 0.15 * (c.tier - 1)); }

    /** One step done for a player's village. Says what came of it, or null. */
    static String pay(ServerWorld w, ServerPlayerEntity p, UUID owner, DowState.Choice c, Way y, Villages.Village v, BlockPos at, boolean awake) {
        double k = scale(v, c);
        int folk = v.folk;
        v.steps++;
        switch (y.id) {
            case "preach" -> {
                if (!awake) { int r = (int) (6 * k); c.bankReq += 20 * (r); return "Your followers in the village send " + 20 * (r) + " Requisition."; }
                String e = MARKED[Math.min(5, Math.max(0, c.tier - 1))];
                Sheets.RoleRow r = role("chaos", e, e.contains("berserker") ? "berzerker" : e.contains("possessed") ? "possessed" : e.contains("tactical") ? "chaos_marine" : "cultist");
                int n = 0;
                for (int i = 0; i < v.level; i++) if (join(w, c, owner, r, at, false, 1 + 0.2 * (v.level - 1) + 0.05 * (c.tier - 1), null) != null) n++;
                return n == 0 ? null : (n == 1 ? "A villager takes" : n + " followers take") + " the mark of Chaos: " + DowData.faction(c.faction).role(DowData.localSlot(r)).name() + ".";
            }
            case "souls" -> {
                int n = Math.max(1, (int) Math.round(folk * k));
                if (p != null) Stock.gift(p, n);
                if (awake) for (var x : w.getEntitiesByClass(VillagerEntity.class, new Box(at).expand(80, 100, 80), LivingEntity::isAlive)) { x.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 2600, 1, true, false)); w.spawnParticles(ParticleTypes.SOUL, x.getX(), x.getY() + 1, x.getZ(), 4, 0.3, 0.6, 0.3, 0.02); }
                if (w.random.nextInt(10) == 0 && folk > 1) Villages.lose(w, v, 1, y);
                return "The soul farm yields " + n + " souls.";
            }
            case "urban" -> { int r = Math.max(2, (int) Math.round(folk * 0.75 * k)), e = Math.max(1, (int) Math.round(folk * 0.375 * k)); c.bankReq += 20 * (r); c.bankPow += 20 * (e); return "Urban Territory: " + 20 * (r) + " Requisition and " + 20 * (e) + " Power."; }
            case "altar" -> {
                int s = (int) (90 * k), n = (int) (40 * k);
                if (Tech.hurry(owner, s)) return "A sacrifice. Your research jumps ahead by " + s + " seconds.";
                if (p != null) Stock.gift(p, n);
                return "A sacrifice. The warp gives " + n + " relics.";
            }
            case "good" -> {
                int r = Math.max(1, (int) Math.round(folk * 0.4 * k));
                c.bankReq += 20 * (r);
                if (!awake) return null;
                if (p != null && Math.hypot(p.getX() - at.getX(), p.getZ() - at.getZ()) < 120) p.addStatusEffect(new StatusEffectInstance(StatusEffects.HERO_OF_THE_VILLAGE, 6200, v.level, true, false));
                boolean more = militia(w, c.faction, v.at) < 8L * v.level && join(w, c, owner, role("tau", ".guevesa", "tau_fire_warrior"), at.add(w.random.nextInt(8) - 4, 0, w.random.nextInt(8) - 4), true, 1 + 0.25 * (v.level - 1) + 0.1 * (c.tier - 1), "Gue'vesa") != null;
                return more ? "A Gue'vesa stands guard, and the village pays " + 20 * (r) + " Requisition." : "The village pays " + 20 * (r) + " Requisition.";
            }
            case "serfs" -> {
                int r = Math.max(1, (int) Math.round(folk * 0.6 * k));
                c.bankReq += 20 * (r);
                return "The serfs bring " + 20 * (r) + " Requisition" + (v.steps % 5 == 0 ? goods(w, p, v.at, awake, Items.IRON_INGOT, 6 * k, Items.GOLD_INGOT, 2 * k, Items.GOLDEN_APPLE, (double) v.level, Items.EXPERIENCE_BOTTLE, 2 * k) : "") + ".";
            }
            case "oath" -> {
                int n = (int) (20 * k);
                if (p != null) Stock.gift(p, n);
                for (Census.Rec x : Census.all()) if (x.faction == c.faction && x.live != null && x.kind != Census.Kind.BUILDING && Math.hypot(x.x - at.getX(), x.z - at.getZ()) < 120) { x.live.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 3700, 0, true, false)); if (v.level > 1) x.live.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, 3700, v.level - 2, true, false)); }
                return "The people remember your oath: " + n + " relics.";
            }
            case "scrap" -> { int r = (int) (12 * k); c.bankReq += 20 * (r); if (p != null) Stock.gift(p, 5 * v.level); return "Da humies dug up " + 20 * (r) + " Requisition of scrap."; }
            case "gate" -> {
                int e = (int) Math.round((10 + folk * 0.5) * k), n = 0;
                c.bankPow += 20 * (e);
                if (p != null) Stock.gift(p, (int) (8 * k));
                for (Census.Rec x : Census.all()) if (x.owner == null && x.faction != c.faction && x.live != null && x.kind != Census.Kind.BUILDING && !Teams.allied(x.faction, c.faction) && Math.hypot(x.x - at.getX(), x.z - at.getZ()) < 160) { x.live.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 2400, 0, true, false)); n++; }
                boolean came = awake && v.steps % 2 == 0;
                if (came) { Sheets.RoleRow r = c.tier >= 3 ? role("eldar", "dire_avenger", "eldar_guardian") : role("eldar", "eldar_guardian"); for (int i = 0; i < v.level; i++) join(w, c, owner, r, v.at, false, 1, null); w.spawnParticles(ParticleTypes.ENCHANT, v.at.getX() + 0.5, DowWorld.surface(w, v.at.getX(), v.at.getZ()).getY() + 1.5, v.at.getZ() + 0.5, 120, 1, 1.5, 1, 1); }
                return "The gate gives " + 20 * (e) + " Power" + (came ? ", and warriors step through" : "") + (n > 0 ? ". " + n + " enemies are near it" : "") + ".";
            }
            case "hive" -> { int r = Math.max(2, (int) Math.round(folk * 0.9 * k)); c.bankReq += 20 * (r); return "The hive works: " + 20 * (r) + " Requisition."; }
            case "penal" -> {
                if (!awake) return "The colony fills up.";
                int n = 0;
                for (int i = 0; i < v.level; i++) if (join(w, c, owner, role("guard", "guardsmen_conscript"), at, false, 1.33 + 0.1 * (c.tier - 1), "Penal Legionnaire") != null) n++;
                return n + (n == 1 ? " prisoner earns" : " prisoners earn") + " a pardon in your ranks.";
            }
            case "agri" -> { c.bankReq += 20 * ((int) Math.max(1, folk * 0.25 * k)); heal(w, c.faction, at, 100, 0.25f, false); return "The fields give" + goods(w, p, v.at, awake, Items.BREAD, folk * 0.6 * k, Items.COOKED_BEEF, folk * 0.25 * k, Items.GOLDEN_CARROT, 1.0 * v.level).replaceFirst("^ and", "") + "."; }
            case "forge" -> {
                int e = Math.max(1, (int) Math.round(folk * 0.55 * k));
                c.bankPow += 20 * (e);
                heal(w, c.faction, at, 100, 0.3f, true);
                return "The forge gives " + 20 * (e) + " Power" + goods(w, p, v.at, awake, Items.IRON_INGOT, folk * 0.3 * k) + ".";
            }
            case "fortress" -> {
                if (!awake) return null;
                int guns = (int) Census.all().stream().filter(x -> x.faction == c.faction && x.kind == Census.Kind.BUILDING && x.ebp.contains("turret") && Math.hypot(x.x - v.at.getX(), x.z - v.at.getZ()) < 60).count();
                if (guns < v.level) build(w, c, owner, "turret", v.at, 16 + 4 * guns, guns * 2.1);
                return militia(w, c.faction, v.at) < 6L * v.level && join(w, c, owner, role("guard", "guard_infantry_guardsmen", "guardsmen"), at, true, 1 + 0.1 * (c.tier - 1), null) != null ? "One more Guardsman on the walls." : null;
            }
            case "harvest" -> { int e = (int) (25 * k); c.bankPow += 20 * (e); heal(w, c.faction, at, 100, 0.3f, false); return "Harvested: " + 20 * (e) + " Power for the tomb."; }
            case "dynasty" -> {
                int e = (int) (18 * k);
                c.bankPow += 20 * (e);
                if (!awake) return null;
                Sheets.RoleRow r = c.tier >= 5 ? role("necrons", "lychguard", "necron_pariah", "necron_immortal") : c.tier >= 3 ? role("necrons", "necron_immortal") : role("necrons", "necron_basic_warrior");
                double a = w.random.nextDouble() * 6.28;
                BlockPos q = DowWorld.surface(w, v.at.getX() + (int) (Math.cos(a) * 9), v.at.getZ() + (int) (Math.sin(a) * 9));
                for (int i = 0; i < v.level; i++) join(w, c, owner, r, q.add(i, 0, 0), false, 1, null);
                w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, q.getX() + 0.5, q.getY() + 1, q.getZ() + 0.5, 60, 0.6, 1.2, 0.6, 0.1);
                return "The tomb gives " + 20 * (e) + " Power, and another of the old legion rises.";
            }
            case "shrine" -> { if (p != null) Stock.gift(p, Math.max(1, (int) Math.round(folk / 2.0 * k))); heal(w, c.faction, at, 100, 0.2f, false); return null; }
            case "cult" -> { int r = Math.max(1, (int) Math.round(folk * 0.35 * k)); c.bankReq += 20 * (r); c.bankPow += 20 * (r / 3); return "The family provides: " + 20 * (r) + " Requisition."; }
            default -> { return null; }
        }
    }

    private static boolean build(ServerWorld w, DowState.Choice c, UUID owner, String kind, BlockPos mid, double far, double turn) {
        for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(Stock.race(c.faction)) && r.kind().equals(kind)) {
            BlockPos q = DowWorld.surface(w, mid.getX() + (int) (Math.cos(turn) * far), mid.getZ() + (int) (Math.sin(turn) * far));
            DowWorld.spawnStructure(w, c.faction, c.army, r.id(), q, 0, 0.05f, owner, -1);
            return true;
        }
        return false;
    }

    /** The three ways to be done with a village for good. Says what came of it. */
    static String ruin(ServerWorld w, ServerPlayerEntity p, UUID owner, DowState.Choice c, Way y, Villages.Village v) {
        int folk = Math.max(4, v.folk);
        double k = 1 + 0.2 * (c.tier - 1);
        String say = "";
        switch (y.id) {
            case "loot" -> {
                int r = (int) (12 * folk * k), e = (int) (4 * folk * k);
                c.bankReq += 20 * (r);
                c.bankPow += 20 * (e);
                List<Sheets.RoleRow> l = Sheets.ROLES.stream().filter(x -> x.faction().equals("orks") && !x.tier().matches("support|boss|commander") && gg.dowcraft.apoc.tech.Stock.cost(x.ebps(), 1, c.faction)[Stock.POP] < 12 && Tier.of(x) <= c.tier).toList();
                int n = 3 + w.random.nextInt(4) + c.tier / 2;
                for (int i = 0; i < n && !l.isEmpty(); i++) join(w, c, owner, l.get(w.random.nextInt(l.size())), v.at.add(w.random.nextInt(12) - 6, 0, w.random.nextInt(12) - 6), false, 1, null);
                say = "Looted! " + 20 * (r) + " Requisition, " + 20 * (e) + " Power" + goods(w, p, v.at, true, Items.IRON_INGOT, 2.0 * folk * k, Items.EMERALD, 1.0 * folk * k, Items.BREAD, 2.0 * folk, Items.COPPER_INGOT, 4.0 * folk, Items.GUNPOWDER, 1.0 * folk) + ". " + n + " lads join da fight.";
            }
            case "devour" -> {
                int r = (int) (25 * folk * k), e = (int) (12 * folk * k);
                c.bankReq += 20 * (r);
                c.bankPow += 20 * (e);
                double more = 0.02 * folk / 5;
                Villages.eaten.merge(c.faction, more, Double::sum);
                Villages.again();
                say = "Eaten: " + 20 * (r) + " Requisition, " + 20 * (e) + " Power" + goods(w, p, v.at, true, Items.COOKED_BEEF, 2.0 * folk, Items.COOKED_PORKCHOP, 1.0 * folk, Items.BONE, 2.0 * folk, Items.LEATHER, 1.0 * folk) + ". The swarm grows " + Math.round(more * 100) + "% tougher.";
            }
            case "dynasty" -> {
                build(w, c, owner, "turret", v.at, 15, 0.6);
                build(w, c, owner, "turret", v.at, 15, 3.7);
                build(w, c, owner, "generator", v.at, 13, 2.1);
                say = "The dynasty wakes. The dead of this place serve you now.";
            }
            default -> {}
        }
        return say;
    }

    /** Genestealers, all along. */
    static int reveal(ServerWorld w, DowState st, Villages.Village v, int side) {
        var e = st.choices.entrySet().stream().filter(x -> x.getValue().faction == side).findFirst().orElse(null);
        int n = 0;
        DowState.Choice c = e == null ? null : e.getValue();
        for (VillagerEntity x : w.getEntitiesByClass(VillagerEntity.class, new Box(v.at).expand(80, 200, 80), LivingEntity::isAlive)) {
            if (x.isBaby() || x.getCommandTags().contains(Governor.TAG)) continue;
            Sheets.RoleRow r = role("tyranids", "tyranids_genestealer");
            WarriorEntity s = gg.dowcraft.DowCraft.WARRIOR.create(w);
            if (s == null || r == null) continue;
            s.refreshPositionAndAngles(x.getX(), x.getY(), x.getZ(), x.getYaw(), 0);
            s.setup(side, c == null ? 0 : c.army, DowData.localSlot(r), e == null ? null : e.getKey());
            s.setHome(x.getBlockPos());
            s.addCommandTag("apoc_militia");
            w.spawnParticles(ParticleTypes.POOF, x.getX(), x.getY() + 1, x.getZ(), 12, 0.3, 0.6, 0.3, 0.02);
            x.discard();
            w.spawnEntity(s);
            n++;
        }
        w.playSound(null, v.at.withY((int) w.getEntitiesByClass(WarriorEntity.class, new Box(v.at).expand(80, 200, 80), s -> true).stream().mapToDouble(LivingEntity::getY).average().orElse(70)), net.minecraft.sound.SoundEvents.ENTITY_RAVAGER_ROAR, net.minecraft.sound.SoundCategory.HOSTILE, 3, 1.4f);
        return n;
    }

    /** From which of our tiers UA lets a unit out. */
    private static final class Tier {
        static int of(Sheets.RoleRow r) { var u = gg.dowcraft.apoc.files.Blueprints.squadOf(gg.dowcraft.apoc.files.Blueprints.base(r.ebps())); int t = gg.dowcraft.apoc.ai.Apex.tierOf(u, r.faction()); return t <= 0 ? r.tier().equals("line") ? 1 : 4 : t; }
    }
}
