package gg.dowcraft.apoc.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Hud;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Talking to enemy commanders: a truce for Requisition, a bribe to go for somebody else, a threat. The prices and the odds are worked out here, so nobody can sweet-talk an army out of its senses.
 * A language model only finds the words, and may haggle within limits. Without one they answer in the lines written for their race.
 */
public final class Talks {
    /** kind: truce, or hire = attack somebody else (and leave you alone meanwhile). */
    private static final class Offer { int army, side, req, minutes, target = -1, until; String kind = "truce"; }

    private static final Map<Long, Integer> truces = new HashMap<>();
    private static final Map<Integer, Integer> angry = new HashMap<>(), asked = new HashMap<>();
    private static final Map<UUID, Offer> offers = new HashMap<>();
    private static final Map<Long, ArrayDeque<String>> said = new HashMap<>();
    private static final Random rnd = new Random();

    private Talks() {}

    static void clear() { truces.clear(); angry.clear(); asked.clear(); offers.clear(); said.clear(); }

    private static long key(int a, int b) { return (long) Math.min(a, b) << 32 | Math.max(a, b); }
    static void truceTest(int a, int b) { truces.put(key(a, b), Commander.clock() + 3600); }
    static boolean truce(int a, int b) { return !truces.isEmpty() && a >= 0 && b >= 0 && truces.getOrDefault(key(a, b), -1) > Commander.clock(); }

    // ---- who can be talked to

    /** Nothing in the Hive Mind listens. */
    private static boolean deaf(Commander.Army a) { return Commander.race(a).equals("tyranids"); }
    private static Commander.Army army(int f) { for (Commander.Army a : Commander.armies()) if (a.f == f) return a; return null; }
    private static String line(Commander.Army a, String key) { JsonObject l = Avatar.lore(Commander.race(a)); return l == null || !l.has(key) ? "" : l.get(key).getAsString(); }
    private static String who(Commander.Army a) { return Avatar.name(a); }

    /** The army somebody means by "@Orks", "@Warboss", "@Gutrippa". Without a word that fits: whoever fights him, or the strongest. */
    private static Commander.Army named(DowState st, int me, String word) {
        String w = word.toLowerCase(Locale.ROOT);
        Commander.Army best = null;
        double most = -1;
        for (Commander.Army a : Commander.armies()) {
            if (a.f == me) continue;
            String names = (DowWorld.armyLabel(a.f, a.look) + " " + Commander.race(a).replace('_', ' ') + " " + line(a, "title") + " " + who(a)).toLowerCase(Locale.ROOT);
            if (w.length() > 2) for (String n : names.split("[^\\p{L}']+")) if (n.startsWith(w) || n.length() > 3 && w.startsWith(n)) return a;
            double v = Commander.army(st, a.f) * (a.focus == me ? 3 : 1);
            if (v > most) { most = v; best = a; }
        }
        return w.isEmpty() ? best : null;
    }

    // ---- prices and odds

    private static double strength(DowState st, int f) { return Commander.army(st, f) + 0.5 * Commander.defence(f) + 100; }

    /** What ten minutes of peace are worth to them, in Requisition. */
    /** What a player of that side could pay without ruin: half his bank and five minutes of income. Nobody asks for more than there is. */
    public static double reach(DowState st, int side) {
        double most = -1;
        for (var e : st.choices.entrySet()) if (e.getValue().faction == side) { int[] r = gg.dowcraft.apoc.world.Income.rate.get(e.getKey()); most = Math.max(most, 0.5 * e.getValue().bankReq + 5 * (r == null ? 0 : r[0])); }
        return most < 0 ? 8000 : Math.max(50, most);
    }

    public static int fair(DowState st, Commander.Army a, int side) {
        double odds = Math.max(0.35, Math.min(3, strength(st, a.f) / strength(st, side)));
        double v = (30 + 25 * a.tier) * odds * (0.7 + 0.3 * a.genes.greedy()) * (angry.getOrDefault(a.f, -1) > Commander.clock() ? 1.6 : 1);
        // who is short of money lets himself be bought sooner, who swims in it laughs
        double[] d = Commander.purse(a.f);
        if (d != null) v *= d[0] < 400 ? 0.75 : d[0] > 3000 ? 1.35 : 1;
        return (int) Math.max(50, Math.min(Math.min(8000, reach(st, side)), Math.round(v * 20 / 50) * 50));
    }

    // ---- what a player does

    /** A chat line that begins with @. */
    public static void hear(ServerPlayerEntity p, String text) {
        DowState st = DowWorld.state(p.getServer());
        int me = DowWorld.playerFaction(p);
        if (me < 0 || !text.startsWith("@")) return;
        String[] s = text.substring(1).strip().split("\\s+", 2);
        Commander.Army a = named(st, me, s[0]);
        String rest = s.length > 1 ? s[1] : "";
        if (a == null) { a = named(st, me, ""); rest = text.substring(1).strip(); }
        if (a == null) { p.sendMessage(Text.literal("There is no enemy commander to talk to.").formatted(Formatting.GRAY)); return; }
        String low = rest.toLowerCase(Locale.ROOT);
        remember(a.f, me, "Player: " + rest);
        if (deaf(a)) { say(p, a, line(a, "no")); return; }
        if (low.matches("(deal|yes|ok|okay|agreed|accept)[.! ]*")) { act(p, "deal", a.f, -1); return; }
        if (low.matches("(no|nope|refuse)[.! ]*")) { act(p, "refuse", a.f, -1); return; }
        if (rest.isBlank()) { act(p, "talk", a.f, -1); return; }
        Commander.Army x = a;
        if (Oracle.talk(p.getServerWorld(), st, a, me, rest, prompt(st, a, me), o -> answered(p, x, o))) { p.sendMessage(Text.literal(Avatar.title(x) + " considers your words...").formatted(Formatting.DARK_GRAY, Formatting.ITALIC), true); return; }
        // no model: the words that matter
        if (low.matches(".*(attack|fight|kill|hire|go for|raid).*")) { Commander.Army t = null; for (String w : low.split("\\W+")) if (w.length() > 3 && t == null) { Commander.Army q = named(st, me, w); if (q != null && q != a) t = q; } act(p, "hire", a.f, t == null ? -1 : t.f); }
else if (low.matches(".*(truce|peace|leave us|leave me|pay|money|requisition|bribe|stop|deal|offer|how much).*")) act(p, "truce", a.f, -1);
        else if (low.matches(".*(surrender|crush|destroy|or else|warn|threat|die|run).*")) act(p, "threaten", a.f, -1);
        else act(p, "talk", a.f, -1);
    }

    /** From /talk and the buttons in the chat. */
    public static void act(ServerPlayerEntity p, String what, int f, int target) {
        DowState st = DowWorld.state(p.getServer());
        int me = DowWorld.playerFaction(p);
        Commander.Army a = army(f);
        if (me < 0 || a == null || f == me) { p.sendMessage(Text.literal("That army isn't there.").formatted(Formatting.GRAY)); return; }
        if (deaf(a)) { say(p, a, line(a, "no")); return; }
        if (truce(me, f) && !what.equals("talk")) { p.sendMessage(Text.literal("You have a truce with them for " + minutes(me, f) + " more minutes.").formatted(Formatting.GRAY)); return; }
        switch (what) {
            case "talk" -> { say(p, a, line(a, "hello")); if (!truce(me, f)) buttons(p, st, a, me); }
            case "truce" -> {
                if (Commander.clock() - asked.getOrDefault(f, -999) < 20) return;
                asked.put(f, Commander.clock());
                // an army that sees its chance wants blood, not money
                if (strength(st, f) > 3.2 * strength(st, me) && a.genes.greedy() < 1.2 && rnd.nextBoolean()) { say(p, a, line(a, "no")); return; }
                offer(p, a, "truce", fair(st, a, me), 10, -1);
            }
            case "hire" -> {
                int t = target;
                if (t < 0 || t == me || t == f || army(t) == null && !Commander.sidesOf(st).contains(t)) { double most = -1; for (int o : Commander.sidesOf(st)) if (o != me && o != f && !Commander.friends(st, f, o) && Commander.heart(st, o) != null && strength(st, o) > most) { most = strength(st, o); t = o; } }
                if (t < 0 || t == me || Commander.friends(st, f, t)) { p.sendMessage(Text.literal("There is nobody they could go for.").formatted(Formatting.GRAY)); return; }
                double risk = Math.max(0.6, Math.min(2.5, strength(st, t) / strength(st, f)));
                offer(p, a, "hire", (int) Math.max(50, Math.min(Math.max(50, 1.5 * reach(st, me)), Math.round(fair(st, a, me) * (0.8 + risk) / 50) * 50)), 12, t);
            }
            case "threaten" -> threaten(p, st, a, me, null);
            case "deal" -> deal(p, st, a, me);
            case "refuse" -> { offers.remove(p.getUuid()); say(p, a, line(a, "no")); }
            default -> {}
        }
    }

    private static void threaten(ServerPlayerEntity p, DowState st, Commander.Army a, int me, String words) {
        if (angry.getOrDefault(a.f, -1) > Commander.clock()) { say(p, a, words == null ? line(a, "no") : words); return; }
        double odds = strength(st, me) / strength(st, a.f);
        boolean yields = odds > 1.6 * a.genes.bold() && rnd.nextDouble() < Math.min(0.85, odds / 5);
        if (yields) {
            say(p, a, words == null ? line(a, "yes") : words);
            sign(p.getServer(), a, me, 6);
        } else {
            say(p, a, words == null ? line(a, "no") : words);
            angry.put(a.f, Commander.clock() + 600);
            // a weak man's threat is an invitation
            if (odds < 1) { a.plan = a.plan == null ? new Oracle.Plan() : a.plan; a.plan.target = me; a.plan.bold = 1.3; a.plan.until = Commander.clock() + 600; p.sendMessage(Text.literal("They weren't impressed. They are looking your way now.").formatted(Formatting.GOLD)); }
        }
    }

    private static void offer(ServerPlayerEntity p, Commander.Army a, String kind, int req, int min, int target) {
        Offer o = new Offer();
        o.army = a.f; o.side = DowWorld.playerFaction(p); o.kind = kind; o.req = req; o.minutes = min; o.target = target; o.until = Commander.clock() + 180;
        offers.put(p.getUuid(), o);
        String l = line(a, "offer");
        say(p, a, kind.equals("hire") ? "" : l.isEmpty() ? "" : String.format(l, req, min));
        terms(p, a, o);
    }

    private static void terms(ServerPlayerEntity p, Commander.Army a, Offer o) {
        String t = o.kind.equals("hire") ? "They attack " + DowWorld.armyLabel(o.target, 0) + " and leave you alone for " + o.minutes + " minutes" : o.minutes + " minutes of truce";
        gg.dowcraft.apoc.Apocalypse.LOG.info("[talk] offer: {} for {}", t, o.req);
        p.sendMessage(Text.literal(t + " for " + o.req + " Requisition. ").formatted(Formatting.GRAY).append(button("[Accept]", "/talk deal " + a.f, Formatting.GREEN, "Pays from your bank. The offer stands for 3 minutes.")).append(" ").append(button("[Refuse]", "/talk refuse " + a.f, Formatting.RED, "No deal.")));
    }

    private static void deal(ServerPlayerEntity p, DowState st, Commander.Army a, int me) {
        Offer o = offers.get(p.getUuid());
        if (o == null || o.army != a.f || o.until < Commander.clock()) { p.sendMessage(Text.literal("There is no offer from them right now.").formatted(Formatting.GRAY)); return; }
        DowState.Choice c = st.choices.get(p.getUuid());
        if (c == null || c.bankReq < o.req) { p.sendMessage(Text.literal("You need " + o.req + " Requisition in your bank. You have " + (c == null ? 0 : (int) c.bankReq) + ".").formatted(Formatting.RED)); return; }
        c.bankReq -= o.req;
        a.req += o.req * Commander.UNIT;
        offers.remove(p.getUuid());
        say(p, a, line(a, "yes"));
        sign(p.getServer(), a, me, o.minutes);
        if (o.kind.equals("hire")) {
            a.plan = a.plan == null ? new Oracle.Plan() : a.plan;
            a.plan.target = o.target; a.plan.until = Commander.clock() + o.minutes * 60; a.plan.bold = 1.4; a.plan.trick = "";
            a.focus = o.target; a.phase = Apex.Phase.STRIKE;
        }
    }

    // ---- truces

    private static void sign(MinecraftServer s, Commander.Army a, int side, int min) {
        truces.put(key(a.f, side), Commander.clock() + min * 60);
        for (Commander.Mission m : new ArrayList<>(a.missions)) if (m.enemy == side && !m.back) Commander.home(a, m);
        if (a.focus == side) a.focus = -1;
        if (a.plan != null && a.plan.target == side) a.plan.target = -1;
        for (ServerPlayerEntity q : s.getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(q) == side) Hud.title(q, "Truce", DowWorld.armyLabel(a.f, a.look) + ", " + min + " minutes. Shooting at them ends it.", Formatting.GREEN);
    }

    static int minutes(int a, int b) { return Math.max(0, (truces.getOrDefault(key(a, b), 0) - Commander.clock() + 59) / 60); }

    /** Somebody shot at his partner. */
    static void broken(int by, int whom) {
        if (truces.remove(key(by, whom)) == null) return;
        Commander.Army a = army(whom);
        if (a != null) angry.put(whom, Commander.clock() + 1200);
        for (ServerPlayerEntity q : Match.server().getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(q) == by || DowWorld.playerFaction(q) == whom) {
            Hud.title(q, "The truce is broken", a != null ? DowWorld.armyLabel(whom, a.look) + " will remember this" : DowWorld.armyLabel(by, 0) + " opened fire", Formatting.RED);
            if (a != null) say(q, a, line(a, "end"));
        }
    }

    /** Once a second: truces that run out, and commanders who would rather be paid than fight. */
    static void tick(ServerWorld w, DowState st) {
        int now = Commander.clock();
        for (var e : new ArrayList<>(truces.entrySet())) {
            int x = (int) (e.getKey() >> 32), y = (int) (long) e.getKey(), left = e.getValue() - now;
            if (left == 60 || left <= 0) for (ServerPlayerEntity q : w.getServer().getPlayerManager().getPlayerList()) {
                int f = DowWorld.playerFaction(q);
                Commander.Army a = f == x ? army(y) : f == y ? army(x) : null;
                if (a == null) continue;
                if (left > 0) { p(q, DowWorld.armyLabel(a.f, a.look) + ": one more minute of truce. ", button("[Talk]", "/talk truce " + a.f, Formatting.YELLOW, "Ask what more time would cost.")); }
                else { say(q, a, line(a, "end")); Hud.title(q, "The truce is over", DowWorld.armyLabel(a.f, a.look), Formatting.RED); }
            }
            if (left <= 0) truces.remove(e.getKey());
        }
        if (now % 30 != 7 || !Match.settings().on(WorldOption.TAUNTS) || !Match.settings().on(WorldOption.TALK)) return;
        for (Commander.Army a : Commander.armies()) {
            // whoever has never come near you has nothing to sell
            if (a.missions.stream().noneMatch(m -> m.kind == Commander.Kind.ATTACK && m.enemy == a.focus)) continue;
            if (deaf(a) || a.phase != Apex.Phase.STRIKE || !Commander.people(a.focus) || truce(a.f, a.focus) || now - asked.getOrDefault(a.f, -9999) < 1500 || rnd.nextInt(4) > 0) continue;
            for (ServerPlayerEntity q : w.getServer().getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(q) == a.focus && !offers.containsKey(q.getUuid()) && strength(st, a.f) > 1.1 * strength(st, a.focus)) { asked.put(a.f, now); offer(q, a, "truce", fair(st, a, a.focus), 10, -1); return; }
        }
        offers.values().removeIf(o -> o.until < now);
    }

    // ---- words

    private static void p(ServerPlayerEntity q, String s, Text b) { q.sendMessage(Text.literal(s).formatted(Formatting.GRAY).append(b)); }

    static MutableText button(String t, String cmd, Formatting c, String tip) { return Text.literal(t).styled(s -> s.withColor(c).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd)).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Text.literal(tip)))); }

    private static void say(ServerPlayerEntity p, Commander.Army a, String words) {
        if (words == null || words.isBlank()) return;
        remember(a.f, DowWorld.playerFaction(p), "You: " + words);
        gg.dowcraft.apoc.Apocalypse.LOG.info("[talk] {}: {}", who(a), words);
        p.sendMessage(Text.literal(who(a) + ": ").formatted(Formatting.RED).append(Text.literal(words).formatted(Formatting.WHITE, Formatting.ITALIC)));
    }

    private static void buttons(ServerPlayerEntity p, DowState st, Commander.Army a, int me) {
        p.sendMessage(Text.literal("  ").append(button("[Ask for a truce]", "/talk truce " + a.f, Formatting.GREEN, "They name a price for leaving you alone.")).append(" ").append(button("[Hire them]", "/talk hire " + a.f, Formatting.YELLOW, "They name a price for attacking your strongest other enemy."))
            .append(" ").append(button("[Threaten]", "/talk threaten " + a.f, Formatting.RED, "Works if you are much stronger. If not, it makes them angry.")));
    }

    /** Everybody you can talk to, for /talk. */
    public static void list(ServerPlayerEntity p) {
        DowState st = DowWorld.state(p.getServer());
        int me = DowWorld.playerFaction(p);
        boolean any = false;
        for (Commander.Army a : Commander.armies()) {
            if (a.f == me) continue;
            any = true;
            p.sendMessage(Text.literal(who(a)).formatted(Formatting.RED).append(Text.literal(" of the " + DowWorld.armyLabel(a.f, a.look) + (truce(me, a.f) ? ", truce for " + minutes(me, a.f) + " minutes" : a.focus == me ? ", after you" : "")).formatted(Formatting.GRAY)));
            if (!truce(me, a.f) && !deaf(a)) buttons(p, st, a, me);
        }
        p.sendMessage(Text.literal(any ? "Or write to them in chat: start with @ and a name, like \"@Orks leave us alone\"." : "There are no enemy commanders in this world.").formatted(Formatting.DARK_GRAY));
    }

    private static void remember(int a, int side, String s) { ArrayDeque<String> l = said.computeIfAbsent(key(a, side), k -> new ArrayDeque<>()); l.add(s.length() > 200 ? s.substring(0, 200) : s); while (l.size() > 6) l.poll(); }

    // ---- with a language model

    private static String prompt(DowState st, Commander.Army a, int me) {
        double o = strength(st, me) / strength(st, a.f);
        StringBuilder s = new StringBuilder("What was said:\n");
        for (String x : said.getOrDefault(key(a.f, me), new ArrayDeque<>())) s.append(x).append('\n');
        String h = Habits.words(me);
        s.append("The player is ").append(o > 1.8 ? "much stronger than you" : o > 1.1 ? "a little stronger than you" : o > 0.7 ? "about as strong as you" : "weaker than you").append(h.isEmpty() ? "" : " (" + h + ")").append(". ");
        if (truce(a.f, me)) s.append("You have a truce for ").append(minutes(a.f, me)).append(" more minutes. ");
        s.append("Ten minutes of truce are worth ").append(fair(st, a, me)).append(" Requisition to you. Other armies: ");
        for (int f : Commander.sidesOf(st)) if (f != me && f != a.f) s.append(f).append(" = ").append(DowWorld.armyLabel(f, 0)).append(", ");
        s.append("\nFirst decide: mood is calm for ordinary talk, angry only if he insulted or threatened you, afraid only if he threatened you and is much stronger. offer is truce if he asks for peace, a deal or to be left alone and you would take money for it; hire if he wants you to attack another army; otherwise none. price in Requisition, minutes 5 to 20, target is the army number for hire, otherwise -1. "
            + "Then say: answer his last line itself, in character, in one or two short sentences. If you offer something, name the price and the minutes in it. His last line was: " + said.getOrDefault(key(a.f, me), new ArrayDeque<>(List.of(""))).peekLast());
        return s.toString();
    }

    private static void answered(ServerPlayerEntity p, Commander.Army a, JsonObject o) {
        if (p.isDisconnected() || army(a.f) != a) return;
        DowState st = DowWorld.state(p.getServer());
        int me = DowWorld.playerFaction(p);
        if (o == null) { act(p, "talk", a.f, -1); return; }
        String words = Oracle.str(o, "say").replaceAll("[\\r\\n\u00a7]+", " "), offer = Oracle.str(o, "offer").toLowerCase(Locale.ROOT), mood = Oracle.str(o, "mood").toLowerCase(Locale.ROOT);
        if (words.length() > 300) words = words.substring(0, 300);
        if (words.isBlank()) words = line(a, "hello");
        if (!truce(me, a.f) && mood.startsWith("a") && !offer.equals("truce") && !offer.equals("hire") && !mood.startsWith("al") && !mood.startsWith("am")) { threaten(p, st, a, me, words); return; }
        say(p, a, words);
        if (truce(me, a.f) || !offer.equals("truce") && !offer.equals("hire")) return;
        int min = (int) Math.max(5, Math.min(20, Oracle.num(o, "minutes", 5, 20))), t = (int) Oracle.num(o, "target", -1, 99);
        double fair = fair(st, a, me) * min / 10.0;
        Offer x = new Offer();
        x.army = a.f; x.side = me; x.minutes = min; x.until = Commander.clock() + 180;
        if (offer.equals("hire") && t != me && t != a.f && Commander.sidesOf(st).contains(t) && !Commander.friends(st, a.f, t)) { x.kind = "hire"; x.target = t; fair *= 1.6; }
        x.req = (int) Math.round(Math.max(0.5 * fair, Math.min(Math.min(2 * fair, Math.max(fair, 1.5 * reach(st, me))), Oracle.num(o, "price", 0, 100000))) / 50) * 50;
        offers.put(p.getUuid(), x);
        terms(p, a, x);
    }

    // ---- saving

    static JsonArray save() { JsonArray l = new JsonArray(); truces.forEach((k, v) -> { JsonArray a = new JsonArray(); a.add(k); a.add(v); l.add(a); }); return l; }
    static void load(JsonArray l) { truces.clear(); if (l != null) l.forEach(e -> truces.put(e.getAsJsonArray().get(0).getAsLong(), e.getAsJsonArray().get(1).getAsInt())); }
}
