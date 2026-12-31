package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.kit.Cast;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;

/**
 * What a building of yours can do on command, straight from UA's file of that building: the nukes of a nuclear facility,
 * the locators of a Basilisk Magnus. The button is in the building's menu. An aimed one is armed first:
 * look at the target and sneak, and it goes where you look, up to 512 blocks away.
 */
public final class Launch {
    private record Armed(UUID building, String ability, long until) {}
    private static final Map<UUID, Armed> armed = new HashMap<>();
    public static final int REACH = 512;

    private Launch() {}

    public static void clear() { armed.clear(); cool.clear(); boost.clear(); strikes.clear(); }

    /** The buttons of this building, in UA's order. Nothing that runs by itself, no self repair (the mod has its own). */
    public static List<Ability> list(Sheets.PartRow row) {
        if (row == null) return List.of();
        // no game enders (Yuval, 31 Dec; and for now also the Necron Cataclysmic Obliterator and the Sisters' Rein of Fire, his word 13:56): what UA itself calls a game ender or a win button, the Exterminatus and its kin
        return Ability.active(row.ebps()).stream().filter(a -> !a.id().toLowerCase(java.util.Locale.ROOT).matches(".*(autorepair|ceizefire|ceasefire).*") && !ender(a)).toList();
    }

    public static boolean ender(Ability a) { return (a.name() + " " + String.join(" ", a.help()) + " " + a.id()).toLowerCase(java.util.Locale.ROOT).matches("(?s).*(game.?ender|win button|exterminat|world end|cataclysmic obliterator|rein of fire).*"); }
    public static boolean superweapon(Ability a) { return a.name().toLowerCase(java.util.Locale.ROOT).contains("superweapon") || a.recharge() >= 600; }
    private static boolean womd(Ability a) { return a.name().toUpperCase(java.util.Locale.ROOT).replace(".", "").contains("WOMD"); }

    /** Ticks until a building's ability is ready again, and until when a side's superweapons load twice as fast (the thermonuclear generators' "Boost W.O.M.D."). */
    private static final Map<String, Double> cool = new HashMap<>();
    private static final Map<Integer, Long> boost = new HashMap<>();

    /** Seconds to load. With the war's pace slowed down, a superweapon takes an hour. */
    public static double recharge(Ability a) { return superweapon(a) && Match.settings().pace() > 1 ? 3600 : Math.max(4, a.recharge()) * Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.SLOW_COOLDOWN); }
    private static String clock(double ticks) { int s = (int) Math.ceil(ticks / 20); return s >= 60 ? s / 60 + " min " + s % 60 + " s" : s + " s"; }

    /** Only the race's armoury sells the base mod's grenades and armour sets: not every building with research. */
    public static boolean armoury(Sheets.PartRow row) {
        if (row == null) return true;
        if (row.id().matches(".*(armou?ry|wargear).*")) return true;
        if (Sheets.PARTS.stream().anyMatch(p -> p.faction().equals(row.faction()) && p.id().matches(".*(armou?ry|wargear).*"))) return false;
        return Sheets.PARTS.stream().filter(p -> p.faction().equals(row.faction()) && p.kind().equals("research")).findFirst().map(p -> p == row).orElse(true);
    }

    private static String say(ServerPlayerEntity p, String s, Formatting f) { p.sendMessage(Text.literal(s).formatted(f), false); return s; }

    /** The button was pressed. */
    public static String press(ServerPlayerEntity p, int entity, int n) {
        Entity e = p.getServerWorld().getEntityById(entity);
        if (!(e instanceof StructureEntity s) || !s.isAlive() || !p.getUuid().equals(s.owner()) && !p.isCreative()) return say(p, "That is not a building of yours.", Formatting.YELLOW);
        if (!s.built()) return say(p, "It is not finished yet.", Formatting.YELLOW);
        List<Ability> l = list(s.row());
        if (n < 0 || n >= l.size()) return say(p, "This building has no such ability.", Formatting.YELLOW);
        Ability a = l.get(n);
        String no = p.isCreative() ? null : Cast.waits(a, gg.dowcraft.apoc.tech.Tech.of(p.getUuid()));
        if (no != null) return say(p, a.name() + ": " + no, Formatting.YELLOW);
        Double left = cool.get(s.getUuid() + "|" + a.id());
        if (left != null && left > 0) return say(p, a.name() + " is loading: " + clock(left) + " left" + (boost.getOrDefault(s.faction(), 0L) > p.getServerWorld().getTime() ? " (boosted)." : "."), Formatting.YELLOW);
        if (!a.aimed() && !a.ground()) return fire(p, s, a, null);
        armed.put(p.getUuid(), new Armed(s.getUuid(), a.id(), p.getServerWorld().getTime() + 1200));
        return say(p, a.name() + " is armed. Look at the target and sneak to fire, within one minute. It reaches " + REACH + " blocks.", Formatting.GOLD);
    }

    /** Land that is kept awake for a strike far from every player, and until when. */
    private static final Map<Long, Long> awake = new HashMap<>();

    /** The target was picked on the war map: anywhere in this world. The land there is woken up for the strike. */
    public static String pressAt(ServerPlayerEntity p, int entity, int n, int x, int z) {
        Entity e = p.getServerWorld().getEntityById(entity);
        if (!(e instanceof StructureEntity s) || !s.isAlive() || !p.getUuid().equals(s.owner()) && !p.isCreative()) return say(p, "That is not a building of yours.", Formatting.YELLOW);
        if (!s.built()) return say(p, "It is not finished yet.", Formatting.YELLOW);
        List<Ability> l = list(s.row());
        if (n < 0 || n >= l.size()) return say(p, "This building has no such ability.", Formatting.YELLOW);
        Ability a = l.get(n);
        String no = p.isCreative() ? null : Cast.waits(a, gg.dowcraft.apoc.tech.Tech.of(p.getUuid()));
        if (no != null) return say(p, a.name() + ": " + no, Formatting.YELLOW);
        Double left = cool.get(s.getUuid() + "|" + a.id());
        if (left != null && left > 0) return say(p, a.name() + " is loading: " + clock(left) + " left.", Formatting.YELLOW);
        net.minecraft.server.world.ServerWorld w = p.getServerWorld();
        int cr = (int) Math.ceil(Math.min(64, a.radius()) / 16) + 1;
        long until = w.getTime() + (long) (Math.max(3, a.delay()) * 20) + 400;
        for (int cx = (x >> 4) - cr; cx <= (x >> 4) + cr; cx++) for (int cz = (z >> 4) - cr; cz <= (z >> 4) + cr; cz++) { long k = net.minecraft.util.math.ChunkPos.toLong(cx, cz); if (!awake.containsKey(k) && !w.getForcedChunks().contains(k)) { w.setChunkForced(cx, cz, true); awake.put(k, until); } else if (awake.containsKey(k)) awake.put(k, Math.max(awake.get(k), until)); }
        armed.remove(p.getUuid());
        int y = w.getChunk(x >> 4, z >> 4).sampleHeightmap(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        return fire(p, s, a, new Vec3d(x + 0.5, y, z + 0.5));
    }

    private static String fire(ServerPlayerEntity p, StructureEntity s, Ability a, Vec3d spot) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        double[] k = a.cost();
        int req = k == null || k.length < 2 ? 0 : (int) Math.round(k[0]), pow = k == null || k.length < 2 ? 0 : (int) Math.round(k[1]);
        if (!p.isCreative() && c != null && (c.bankReq < req || c.bankPow < pow)) return say(p, a.name() + " costs " + req + " Requisition and " + pow + " Power.", Formatting.YELLOW);
        if (!p.isCreative() && c != null) { c.bankReq -= req; c.bankPow -= pow; DowWorld.state(p.getServer()).markDirty(); }
        Cast.start(s, a, null, spot, s.faction());
        if (a.id().toLowerCase(java.util.Locale.ROOT).contains("shieldrecharge")) { int n = Shields.boost(p.getServerWorld(), s.faction()); say(p, n == 0 ? "You have no void shields to boost." : "Void shields whole again: " + n + ".", Formatting.AQUA); }
        if (spot != null && superweapon(a) && a.radius() >= 6) strikes.add(new Strike(p.getServerWorld(), spot, a, s.getUuid(), s.faction(), p.getServerWorld().getTime() + (long) (Math.max(3, a.delay()) * 20)));
        cool.put(s.getUuid() + "|" + a.id(), recharge(a) * 20);
        if (womd(a)) boost.put(s.faction(), p.getServerWorld().getTime() + (long) (Math.max(60, a.duration()) * 20));
        return say(p, a.name() + (spot == null ? ": done." : " is on its way to " + (int) spot.x + ", " + (int) spot.z + "."), Formatting.GOLD);
    }

    /** A superweapon on its way: when it lands it does UA's own damage in UA's own proportion to health (the ability engine alone squeezes big numbers down), and digs its crater. */
    private record Strike(net.minecraft.server.world.ServerWorld w, Vec3d at, Ability a, UUID by, int side, long when) {}
    private static final List<Strike> strikes = new java.util.ArrayList<>();

    /** A computer army's superweapon: its race's first one. Null when the race has none. */
    public static Ability first(String race) {
        for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(race)) for (Ability a : list(r)) if (superweapon(a) && (a.aimed() || a.ground()) && a.radius() >= 6 && a.name().toLowerCase(java.util.Locale.ROOT).contains("superweapon")) return a;
        return null;
    }
    public static Sheets.PartRow home(String race) {
        for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(race)) for (Ability a : list(r)) if (superweapon(a) && a.name().toLowerCase(java.util.Locale.ROOT).contains("superweapon")) return r;
        return null;
    }
    /** Launched by an army that is only numbers: lands after this many ticks. */
    public static void strike(net.minecraft.server.world.ServerWorld w, Vec3d at, Ability a, int side, int ticks) { strikes.add(new Strike(w, at, a, null, side, w.getTime() + ticks)); }

    private static void land(Strike x) {
        double r = Math.min(Cast.blastReach(), x.a().radius());
        float mean = (x.a().least() + x.a().most()) / 2;
        Entity from = x.by() == null ? null : x.w().getEntity(x.by());
        x.w().spawnParticles(net.minecraft.particle.ParticleTypes.EXPLOSION_EMITTER, x.at().x, x.at().y + 2, x.at().z, (int) Math.max(6, r), r / 2.5, r / 5, r / 2.5, 0);
        x.w().spawnParticles(net.minecraft.particle.ParticleTypes.FLASH, x.at().x, x.at().y + 3, x.at().z, 6, r / 4, 2, r / 4, 0);
        x.w().playSound(null, net.minecraft.util.math.BlockPos.ofFloored(x.at()), net.minecraft.sound.SoundEvents.ENTITY_GENERIC_EXPLODE.value(), net.minecraft.sound.SoundCategory.HOSTILE, 16f, 0.4f);
        if (mean > 0 && Scale.on()) for (net.minecraft.entity.LivingEntity e : x.w().getEntitiesByClass(net.minecraft.entity.LivingEntity.class, net.minecraft.util.math.Box.of(x.at(), r * 2, r * 2, r * 2), e -> e.isAlive() && e.squaredDistanceTo(x.at()) <= r * r && !e.getUuid().equals(x.by()))) {
            if (x.by() == null && x.a().filter().equals("enemy")) { int o = Siege.side(e); if (o >= 0 && (o == x.side() || Teams.allied(o, x.side()))) continue; }
            if (x.a().filter().equals("enemy") && from instanceof StructureEntity s && !s.isEnemy(e)) continue;
            if (e instanceof ServerPlayerEntity q && (q.isCreative() || q.isSpectator())) continue;
            float pierce = x.a().pierce().getOrDefault(Scale.armourOf(e), 100f) / 100f;
            // UA: full at the middle, 30% at the edge
            float n = Scale.points(mean * pierce) * (float) Math.max(0.3, 1 - 0.7 * Math.sqrt(e.squaredDistanceTo(x.at())) / r);
            if (n <= 0) continue;
            e.timeUntilRegen = 0;
            Scale.fixed = n;
            try { e.damage(x.w().getDamageSources().explosion(null, from), n); } finally { Scale.fixed = -1; }
        }
        Craters.blow(x.w(), x.at(), r);
    }

    /** Every other tick. */
    /** The warning everybody gets when somebody's superweapon building is finished. */
    public static void built(MinecraftServer server, String who, String building, String weapon) {
        String what = weapon.replaceFirst("^Superweapon: ", "");
        Hud.cue(server, "Superweapon building", who + ": " + (building.isEmpty() ? what : building), "warning");
        for (ServerPlayerEntity q : server.getPlayerManager().getPlayerList()) q.sendMessage(net.minecraft.text.Text.literal("Warning: " + who + " has built " + (building.isEmpty() ? "a superweapon building" : "a " + building) + ". It can launch: " + what + ".").formatted(Formatting.RED), false);
    }

    public static void tick(MinecraftServer server) {
        long now = server.getOverworld().getTime();
        // as in UA: everybody is warned when a superweapon building stands, not when it fires
        if (now % 40 == 7) for (gg.dowcraft.apoc.world.Census.Rec r : new java.util.ArrayList<>(gg.dowcraft.apoc.world.Census.all())) {
            if (r.kind != gg.dowcraft.apoc.world.Census.Kind.BUILDING || !r.built || !(r.live instanceof StructureEntity s) || s.row() == null || s.getCommandTags().contains("apoc_sw_told")) continue;
            List<Ability> l = list(s.row()).stream().filter(Launch::superweapon).toList();
            if (l.isEmpty()) continue;
            s.addCommandTag("apoc_sw_told");
            ServerPlayerEntity owner = s.owner() == null ? null : server.getPlayerManager().getPlayer(s.owner());
            built(server, owner != null ? owner.getName().getString() : DowWorld.armyLabel(s.faction(), s.army()), gg.dowcraft.apoc.files.UaUnits.nameOf(s.row().ebps()), l.get(0).name());
        }
        if (!cool.isEmpty()) cool.entrySet().removeIf(e -> {
            Entity b = server.getOverworld().getEntity(UUID.fromString(e.getKey().substring(0, 36)));
            double step = b instanceof StructureEntity s && boost.getOrDefault(s.faction(), 0L) > now ? 4 : 2;
            e.setValue(e.getValue() - step);
            return e.getValue() <= 0;
        });
        if (!strikes.isEmpty()) for (Strike x : new java.util.ArrayList<>(strikes)) if (x.w().getTime() >= x.when()) { strikes.remove(x); land(x); }
        if (!awake.isEmpty()) awake.entrySet().removeIf(e -> { if (now < e.getValue()) return false; server.getOverworld().setChunkForced(net.minecraft.util.math.ChunkPos.getPackedX(e.getKey()), net.minecraft.util.math.ChunkPos.getPackedZ(e.getKey()), false); return true; });
        if (armed.isEmpty()) return;
        for (var it = armed.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(en.getKey());
            Armed x = en.getValue();
            if (p == null || p.getServerWorld().getTime() > x.until()) { if (p != null) say(p, "Not fired: the minute is over.", Formatting.YELLOW); it.remove(); continue; }
            if (!p.isSneaking()) continue;
            it.remove();
            Entity e = p.getServerWorld().getEntity(x.building());
            Ability a = Ability.get(x.ability());
            if (!(e instanceof StructureEntity s) || !s.isAlive() || a == null) { say(p, "The building is gone.", Formatting.YELLOW); continue; }
            HitResult h = p.raycast(REACH, 1, false);
            if (h.getType() == HitResult.Type.MISS) { say(p, "Not fired: you were looking at the sky. Press the button again.", Formatting.YELLOW); continue; }
            fire(p, s, a, h.getPos());
        }
    }
}
