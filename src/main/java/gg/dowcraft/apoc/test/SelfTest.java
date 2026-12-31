package gg.dowcraft.apoc.test;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.RuleCatalog;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.script.Scar;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Hud;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.packet.c2s.common.SyncedClientOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Runs the mod by itself on a test server. Only with -Dapoc.test=true; does nothing in a normal game. */
public final class SelfTest {
    private static int t = -1;
    private static ServerPlayerEntity p;
    private static List<String> ids;
    private static int at = -1, ticks, loops;
    private static final JsonObject report = new JsonObject();
    private static final String MODE = System.getProperty("apoc.mode", "rules");
    private static final double SECONDS = Double.parseDouble(System.getProperty("apoc.seconds", "150"));

    private SelfTest() {}

    public static void register() { ServerTickEvents.END_SERVER_TICK.register(SelfTest::tick); }

    private static void log(String s, Object... a) { Apocalypse.LOG.info("[test] " + s, a); }

    static ServerPlayerEntity join(MinecraftServer s) {
        ServerWorld w = s.getOverworld();
        GameProfile g = new GameProfile(UUID.nameUUIDFromBytes("tester".getBytes()), "Tester");
        ServerPlayerEntity q = new ServerPlayerEntity(s, w, g, SyncedClientOptions.createDefault());
        ClientConnection c = new ClientConnection(NetworkSide.SERVERBOUND);
        new EmbeddedChannel(c);
        s.getPlayerManager().onPlayerConnect(c, q, ConnectedClientData.createDefault(g, false));
        return q;
    }

    private static java.util.List<BlockPos> gates() { java.util.List<BlockPos> l = new java.util.ArrayList<>(); for (int i = 0; i < Sheets.FACTIONS.size(); i++) l.addAll(gg.dowcraft.apoc.world.Outer.gates(i)); return l; }

    private static void tick(MinecraftServer s) {
        t++;
        ServerWorld w = s.getOverworld();
        if (t == 20) {
            p = join(s);
            log("joined at {}", p.getBlockPos());
            if (MODE.equals("race")) {
                for (var pr : gg.dowcraft.Sheets.PARTS) if (pr.faction().equals("dark_eldar") || !java.util.Set.of("space_marines","chaos","orks","eldar","guard","necrons","tau","sisters").contains(pr.faction())) Play.log("PART {} {} {}", pr.id(), pr.kind(), pr.trains());
                for (var fr : gg.dowcraft.Sheets.FACTIONS) { var fd = gg.dowcraft.DowData.faction(fr.id()); Play.log("FACT {} {} armies {} roles {} vehicles {}", fr.id(), fd == null ? null : fd.name(), fd == null ? 0 : fd.armies().stream().map(a -> a.name()).toList(), gg.dowcraft.Sheets.ROLES.stream().filter(x -> x.faction().equals(fr.id())).count(), gg.dowcraft.Sheets.VEHICLES.stream().filter(x -> x.faction().equals(fr.id())).count()); }
                for (var fl : gg.dowcraft.Sheets.class.getDeclaredFields()) try {
                    fl.setAccessible(true);
                    if (!(fl.get(null) instanceof java.util.List<?> l)) continue;
                    int n = 0;
                    for (Object o : l) if (o.toString().contains("dark_eldar") && n++ < 3) Play.log("RACE {} {}", fl.getName(), o);
                    Play.log("RACE {} size {} de {}", fl.getName(), l.size(), l.stream().filter(o -> o.toString().contains("dark_eldar")).count());
                } catch (Exception e) { Play.log("RACE {}", e.toString()); }
                s.stop(false); return;
            }
            if (MODE.equals("gear")) {
                for (var r : gg.dowcraft.Sheets.ROLES) { var l = gg.dowcraft.apoc.tech.Tech.gear(gg.dowcraft.apoc.files.Blueprints.base(r.ebps())); if (!l.isEmpty()) { Play.log("GEAR {} {} {} items", r.id(), r.tier(), l.size()); if (r.id().endsWith("force_commander") || r.id().endsWith("warboss")) for (var i : l) Play.log("   {} | {} | {}/{} {}s relics {} needs {} not {} fx {}", i.name(), i.icon(), i.req(), i.power(), i.seconds(), gg.dowcraft.apoc.tech.Gear.RELICS.get(i.id()), i.needs(), i.not(), i.effects().stream().map(e -> e.type() + e.value()).distinct().toList()); } }
                s.stop(false); return;
            }
            if (MODE.equals("roster")) {
                for (var r : gg.dowcraft.Sheets.ROLES) if (gg.dowcraft.apoc.files.Newcomers.is(r.faction())) Play.log("ROST {}|{}|{}|{}|{}|{}", r.id(), r.tier(), gg.dowcraft.DowData.faction(r.faction()).role(gg.dowcraft.DowData.localSlot(r)).name(), gg.dowcraft.apoc.files.UaUnits.firstWeapon(r.ebps(), false) + " / " + gg.dowcraft.apoc.files.UaUnits.firstWeapon(r.ebps(), true), r.upgrades().stream().map(u -> u.name()).toList(), gg.dowcraft.apoc.files.Ability.active(r.ebps()).stream().map(a -> a.name()).toList());
                s.stop(false); return;
            }
            if (MODE.equals("held")) {
                for (var f : gg.dowcraft.DowData.factions()) for (var d : f.roles()) for (int u = -1; u < d.row().upgrades().size(); u++) for (boolean m : new boolean[] {false, true}) try {
                    if (u >= 0 && d.row().upgrades().get(u).melee() != m) continue;
                    String old = m ? d.meleeMesh(u) : d.rangedMesh(u), wp = u >= 0 ? gg.dowcraft.apoc.files.Blueprints.base(d.row().upgrades().get(u).weapon()) : gg.dowcraft.apoc.files.UaUnits.firstWeapon(d.row().ebps(), m);
                    if (wp.isEmpty() && (m ? d.melee() : d.ranged()) == null) continue;
                    Play.log("HELD {}|{}|{}|{}|{}|{}", d.row().id(), u, m ? "blade" : "gun", wp, gg.dowcraft.apoc.client.HeldLook.of(d, u, m, old), gg.dowcraft.apoc.files.UaUnits.ours(d.model()) ? "ua" : "old " + old);
                } catch (RuntimeException e) { Play.log("HELD {} {}", d.row().id(), e.toString()); }
                s.stop(false); return;
            }
            if (MODE.equals("units")) { Units.dump(); s.stop(false); return; }
        }
        if (Boolean.getBoolean("apoc.resume")) {
            if (t == 30) log("after loading: finished '{}' time {} rules {} distance {} census {}", Match.state().finished, Match.state().matchTime, Match.settings().rules, Match.settings().get(WorldOption.DISTANCE), Play.count());
            if (t == 32) { gg.dowcraft.apoc.ai.Commander.report(DowWorld.state(s)).forEach(l -> log("loaded {}", l)); log("outer points {} gates {}", gg.dowcraft.apoc.world.Outer.points().size(), gates()); }
            if (Boolean.getBoolean("apoc.gates")) {
                if (t > 40 && t < 5000 && t % 1200 == 60) { w.setTimeOfDay(w.getTimeOfDay() + 48000); p.setInvulnerable(true); p.changeGameMode(net.minecraft.world.GameMode.CREATIVE); }
                if (t > 1300 && t % 1200 == 200 && !gates().isEmpty()) { BlockPos g = gates().get(0); p.teleport(w, g.getX() + 20, 120, g.getZ(), 0, 0); w.getChunkManager().updatePosition(p); }
                if (t > 1300 && t % 1200 == 1000 && !gates().isEmpty()) { BlockPos g = gates().get(0); int n = 0; for (BlockPos q : BlockPos.iterate(g.add(-4, -2, -4), g.add(4, 8, 4))) if (w.getBlockState(q).isOf(net.minecraft.block.Blocks.NETHER_PORTAL)) n++; log("gate {} portal blocks {} units {}", g, n, Play.count()); if (t > 3800) w.breakBlock(g.up(), false); }
                if (t % 600 == 0) { log("t={} day {} gates {} bases {}", t, w.getTimeOfDay() / 24000, gates(), DowWorld.state(s).bases.stream().map(b -> Sheets.FACTIONS.get(b.faction).id() + " " + b.pos.toShortString() + (b.defeated ? " beaten" : "")).toList()); }
                if (t == 6000) s.stop(false);
                return;
            }
            if (t == 400) { log("resumed: time {} units {} panel {}", Match.scar() == null ? -1 : Match.scar().time, Play.count(), Hud.panel()); s.stop(false); }
            return;
        }
        if (t == 30 && Boolean.getBoolean("apoc.survival")) s.getGameRules().get(gg.dowcraft.DowCraft.SURVIVAL_MODE).set(true, s);
        if (t == 40) {
            MatchSettings set = new MatchSettings();
            String o = System.getProperty("apoc.options", "");
            for (String kv : o.split(",")) if (kv.contains("=")) set.set(WorldOption.valueOf(kv.split("=")[0].toUpperCase()), Double.parseDouble(kv.split("=")[1]));
            for (String r : System.getProperty("apoc.rules", "").split(",")) if (!r.isBlank()) set.rules.add(r);
            Match.choose(set);
            long n = System.nanoTime();
            DowWorld.choose(p, Integer.getInteger("apoc.race", 0), 0, 0, Integer.getInteger("apoc.enemies", 3), Integer.getInteger("apoc.picked", 0));
            log("world set up in {} ms", (System.nanoTime() - n) / 1_000_000);
            for (DowState.Base b : DowWorld.state(s).bases) log("base {} at {} ({} blocks away)", Sheets.FACTIONS.get(b.faction).id(), b.pos, (int) Math.hypot(b.pos.getX() - p.getX(), b.pos.getZ() - p.getZ()));
            log("{} points, furthest {}", DowWorld.state(s).points.size(), DowWorld.state(s).points.stream().mapToInt(q -> (int) Math.hypot(q.pos.getX() - p.getX(), q.pos.getZ() - p.getZ())).max().orElse(0));
        }
        if (t == 60) {
            DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
            if (!headquarters(s)) { s.stop(false); return; }
            c.bankReq = 200;
            c.bankPow = 200;
        }
        if (t < 100) return;
        if (MODE.equals("rules")) rules(s);
        else if (MODE.equals("play")) Play.tick(s, p, t - 100);
        else if (MODE.equals("grand")) Grand.tick(s, p, t - 100);
        else if (MODE.equals("land")) Land.tick(s, p, t - 100);
        else if (MODE.equals("far")) Far.tick(s, p, t - 100);
        else if (MODE.equals("stores")) Stores.tick(s, p, t - 100);
        else if (MODE.equals("work")) Stores.work(s, p, t - 100);
        else if (MODE.equals("wits")) { Wits.tick(s, p, t - 100); p.getServerWorld().getChunkManager().updatePosition(p); }
        else if (MODE.equals("tactics")) { int k = (t - 100) / 20; if ((t - 100) % 20 == 0 && k < Sheets.FACTIONS.size()) Play.log("TACTICS {}", gg.dowcraft.apoc.ai.Tactics.lab(s.getOverworld(), k, p.getBlockPos().add(30, 0, 0))); if (k > Sheets.FACTIONS.size() + 1) s.stop(false); }
        else if (MODE.equals("labour")) Labour.tick(s, p, t - 100);
        else if (MODE.equals("book")) Book.tick(s, p, t - 100);
        else if (MODE.equals("fix")) Fix.tick(s, p, t - 100);
        else if (MODE.equals("troop")) Troop.tick(s, p, t - 100);
        else if (MODE.equals("crew")) Crews.tick(s, p, t - 100);
        else if (MODE.equals("tree")) Tree.tick(s, p, t - 100);
        else if (MODE.equals("deed")) Deed.tick(s, p, t - 100);
        else if (MODE.equals("chore")) Chore.tick(s, p, t - 100);
        else if (MODE.equals("old")) Old.tick(s, p, t - 100);
        else if (MODE.equals("feat")) Feat.tick(s, p, t - 100);
        else if (MODE.equals("fresh")) Fresh.tick(s, p, t - 100);
        else if (MODE.equals("check")) Check.tick(s, p, t - 100);
        else if (MODE.equals("press")) Press.tick(s, p, t - 100);
        else if (MODE.equals("rise")) Rise.tick(s, p, t - 100);
        else if (MODE.equals("misc")) Misc.tick(s, p, t - 100);
        else if (MODE.equals("post")) Posts.tick(s, p, t - 100);
        else if (MODE.equals("become")) Stores.become(s, p, t - 100);
        else if (MODE.equals("train")) { // armies only, in numbers: which characters do well
            var tw = s.getOverworld(); var ts = gg.dowcraft.world.DowWorld.state(s);
            if (t == 101) { p.setInvulnerable(true); Match.settings().set(gg.dowcraft.apoc.rules.WorldOption.CHARACTER, 1); }
            for (int i = 0; i < 200 && t > 100; i++) gg.dowcraft.apoc.ai.Commander.tick(tw, ts, Match.settings());
            if (t == 100 + Integer.getInteger("apoc.hours", 5) * 18) { gg.dowcraft.apoc.ai.Commander.report(ts).forEach(l -> Play.log("TRAIN {}", l)); gg.dowcraft.apoc.ai.Genes.save(); s.stop(false); }
        }
        else if (MODE.equals("chat")) Chat.tick(s, p, t - 100);
        else if (MODE.equals("bots")) Bots.tick(s, p, t - 100);
        else if (MODE.equals("lords")) { Lords.tick(s, p, t - 100); p.getServerWorld().getChunkManager().updatePosition(p); }
        else if (MODE.equals("settle")) Settle.tick(s, p, t - 100);
        else if (MODE.equals("kit")) Kit.tick(s, p, t - 100);
        else if (MODE.equals("tread")) Tread.tick(s, p, t - 100);
        else if (MODE.equals("convoy")) Voyage.tick(s, p, t - 100);
        else if (MODE.equals("ride")) Ride.tick(s, p, t - 100);
        else if (MODE.equals("walls")) Walls2.tick(s, p, t - 100);
        else if (MODE.equals("war")) War.tick(s, p, t - 100);
        else if (MODE.equals("plans")) gg.dowcraft.apoc.plan.PlanTest.tick(s, p, t - 100);
    }

    private static void rules(MinecraftServer s) {
        if (ids == null) {
            ids = new ArrayList<>(RuleCatalog.all().keySet());
            String only = System.getProperty("apoc.only", "");
            if (!only.isEmpty()) ids.removeIf(x -> !x.matches(only));
            if (only.isEmpty()) ids.removeIf(RuleCatalog::hidden);
            log("{} rules to test", ids.size());
        }
        Scar scar = Match.scar();
        if (at >= 0 && scar != null && ticks < SECONDS * 20 && !scar.over) {
            // run the rule's clock ahead: many script ticks for each real one
            long until = System.nanoTime() + 45_000_000L;
            int n = 0;
            while (System.nanoTime() < until && ticks < SECONDS * 20 && !scar.over && n < 200) {
                if (ticks % 20 == 0) { Census.refresh(); scar.arena.refresh(); scar.arena.march(); }
                scar.tick();
                ticks++;
                n++;
            }
            return;
        }
        if (at >= 0) {
            if (scar == null && loops++ < 60) return;
            finish(ids.get(at), scar);
        }
        at++;
        ticks = 0;
        loops = 0;
        if (at >= ids.size()) {
            try {
                Files.writeString(Path.of("apoc_report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            } catch (Exception e) { log("could not write the report: {}", e.toString()); }
            log("done");
            s.stop(false);
            return;
        }
        MatchSettings none = new MatchSettings();
        none.set(WorldOption.RAID_SPEED, 0);
        Match.choose(none);
        for (Census.Rec r : new ArrayList<>(Census.all())) if (r.live != null && r.kind != Census.Kind.BUILDING) r.live.discard();
        for (DowState.Base b : DowWorld.state(s).bases) b.defeated = false;
        if (DowWorld.state(s).choices.get(p.getUuid()).bases.isEmpty()) headquarters(s);
        MatchSettings one = none.copy();
        one.rules.add(ids.get(at));
        for (String x : System.getProperty("apoc.with", "").split(",")) if (!x.isBlank()) one.rules.add(x);
        DowState.Choice bank = DowWorld.state(s).choices.get(p.getUuid());
        bank.bankReq = 200;
        bank.bankPow = 200;
        Match.choose(one);
    }

    private static boolean headquarters(MinecraftServer s) {
        ServerWorld w = s.getOverworld();
        DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
        Sheets.PartRow hq = DowData.partRow(c.faction, "hq");
        for (int r = 12; r < 140; r += 6) for (int i = 0; i < 12; i++) {
            BlockPos at = DowWorld.surface(w, p.getBlockX() + (int) (Math.cos(i * 0.52) * r), p.getBlockZ() + (int) (Math.sin(i * 0.52) * r));
            if (DowWorld.placeSite(p, hq, at, 0)) { log("headquarters at {}", at); return true; }
        }
        BlockPos at = DowWorld.surface(w, p.getBlockX() + 30, p.getBlockZ());
        log("placed by hand at {} because: {}", at, gg.dowcraft.entity.Placement.problem(w, hq.size(), at));
        DowWorld.spawnStructure(w, c.faction, c.army, hq.id(), at, 0, 1, p.getUuid(), -1);
        DowWorld.setHq(p, at);
        return true;
    }

    private static JsonArray list(Set<String> l) {
        JsonArray a = new JsonArray();
        if (l != null) l.forEach(a::add);
        return a;
    }

    private static void finish(String id, Scar scar) {
        JsonObject o = new JsonObject();
        RuleCatalog.Rule r = RuleCatalog.all().get(id);
        o.addProperty("title", r.title());
        o.addProperty("kind", r.kind().name());
        o.addProperty("description", r.description());
        o.addProperty("started", scar != null);
        if (scar != null) {
            o.addProperty("over", scar.over);
            o.addProperty("time", Math.round(scar.time));
            o.add("errors", list(scar.errors.get(id)));
            o.add("waits", list(scar.waits.get(id)));
            o.add("calls", list(scar.calls.get(id)));
            JsonObject m = new JsonObject();
            Map<String, Integer> c = new java.util.TreeMap<>();
            for (Mods.Mod x : Mods.list()) c.merge(x.type() + " " + (x.usage() == 1 ? "x" : "+") + x.value(), 1, Integer::sum);
            c.forEach(m::addProperty);
            o.add("mods", m);
            int bans = 0;
            for (int f = 0; f < 9; f++) bans += Mods.bans(f).size();
            o.addProperty("bans", bans);
            StringBuilder tiers = new StringBuilder();
            for (int f = 0; f < 12; f++) { tiers.append(Sheets.FACTIONS.get(f).id()).append(':'); boolean in = false; for (var d : scar.arena.sides) in |= d.faction == f; if (!in) { tiers.append("- "); continue; } for (int i = 2; i <= 6 && Match.allowedTier(f, i); i++) tiers.append(i);
                tiers.append(" (" + gg.dowcraft.apoc.files.UaUnits.tierItem.get(Sheets.FACTIONS.get(f).id() + 3) + ")"); tiers.append(' '); }
            o.addProperty("tiers", tiers.toString());
            o.addProperty("ms", Math.round(p.getServer().getAverageTickTime() * 10) / 10.0);
            o.addProperty("panel", String.join(" / ", Hud.panel()));
            o.addProperty("finished", Match.state().finished);
            int made = 0;
            for (Census.Rec q : Census.all()) if (q.live != null && q.live.getCommandTags().contains("dowcraft_apocalypse")) made++;
            o.addProperty("made", made);
            DowState.Choice bank = DowWorld.state(p.getServer()).choices.get(p.getUuid());
            o.addProperty("bank", bank.bankReq + "/" + bank.bankPow);
        }
        report.add(id, o);
        log("{}: {}", id, scar == null ? "did not start" : (scar.errors.getOrDefault(id, Set.of()).isEmpty() ? "ok" : "ERRORS " + scar.errors.get(id)));
    }
}
