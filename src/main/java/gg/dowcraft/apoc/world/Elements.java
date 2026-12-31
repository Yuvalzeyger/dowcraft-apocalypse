package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Rain, snow and high ground in battle, and what the rare places under relics give whoever holds them. */
public final class Elements {
    /** One gift: a modifier of UA's, how much, and the words for it. */
    private record Gift(String type, double times, String words) {}

    private static final Map<String, Gift> GIFTS = new HashMap<>();
    static {
        GIFTS.put("a desert pyramid", new Gift("income_requisition_player_modifier", 1.15, "15% more Requisition"));
        GIFTS.put("a jungle temple", new Gift("research_time_player_modifier", 0.85, "research 15% faster"));
        GIFTS.put("a woodland mansion", new Gift("income_power_player_modifier", 1.2, "20% more Power"));
        GIFTS.put("a pillager outpost", new Gift("recruit_time_player_modifier", 0.8, "troops trained 20% faster"));
        GIFTS.put("an igloo", new Gift("health_maximum_modifier", 1.06, "everyone 6% tougher"));
        GIFTS.put("a witch's hut", new Gift("ability_recharge_modifier", 0.8, "abilities ready 20% sooner"));
        GIFTS.put("a shipwreck", new Gift("speed_maximum_modifier", 1.08, "everyone 8% faster"));
        GIFTS.put("an ocean monument", new Gift("speed_maximum_modifier", 1.1, "everyone 10% faster"));
        GIFTS.put("trial chambers", new Gift("max_damage_weapon_modifier", 1.1, "weapons 10% stronger"));
        GIFTS.put("an ancient city", new Gift("health_maximum_modifier", 1.12, "everyone 12% tougher"));
        GIFTS.put("a stronghold", new Gift("health_maximum_modifier", 1.1, "everyone 10% tougher"));
    }
    private static final Gift RUIN = new Gift("ability_recharge_modifier", 0.9, "abilities ready 10% sooner"), RARE = new Gift("max_damage_weapon_modifier", 1.05, "weapons 5% stronger");

    /** The place under each relic point, by the point's number. */
    private static final Map<String, String> places = new HashMap<>();
    private static final Map<String, Integer> given = new HashMap<>();

    private Elements() {}

    public static void clear() { given.values().forEach(Mods::remove); given.clear(); places.clear(); }

    private static Gift gift(String place) { Gift g = GIFTS.get(place); return g != null ? g : place.contains("portal") ? RUIN : RARE; }

    private static String key(DowState.Point p) { return Long.toString(p.pos.withY(0).asLong()); }

    /** The land is there now: remember what it is, and tell what it gives. */
    static String found(DowState.Point p, String place) {
        places.put(key(p), place);
        return Match.settings().on(WorldOption.RARE_GIFTS) ? " Whoever holds it gets " + gift(place).words + "." : "";
    }

    /** Every two seconds. */
    static void tick(DowState st) {
        boolean on = Match.settings().on(WorldOption.RARE_GIFTS);
        Set<String> now = new java.util.HashSet<>();
        if (on) for (DowState.Point p : st.points) {
            String place = p.type == 2 && p.owner >= 0 ? places.get(key(p)) : null;
            if (place == null) continue;
            Gift g = gift(place);
            // the same gift twice does nothing more
            String k = p.owner + "|" + g.type;
            if (!now.add(k) || given.containsKey(k)) continue;
            given.put(k, Mods.apply(p.owner, g.type, Mods.MULTIPLY, false, g.times, ""));
            if (g.type.startsWith("max_damage")) given.put(k + "2", Mods.apply(p.owner, "min_damage_weapon_modifier", Mods.MULTIPLY, false, g.times, ""));
        }
        for (String k : new ArrayList<>(given.keySet())) if (!now.contains(k) && !(k.endsWith("2") && now.contains(k.substring(0, k.length() - 1)))) Mods.remove(given.remove(k));
    }

    static NbtCompound write() { NbtCompound n = new NbtCompound(); places.forEach(n::putString); return n; }
    static void read(NbtCompound n) { clear(); for (String k : n.getKeys()) places.put(k, n.getString(k)); }

    // ---- weather and hills

    private static boolean on() { return Match.settings().on(WorldOption.WEATHER); }

    /** Rain, or snow, where this one stands. 0 dry, 1 rain, 2 snow, 3 a storm. */
    private static int sky(Entity e) {
        if (!(e.getWorld() instanceof ServerWorld w) || !w.isRaining()) return 0;
        BlockPos p = e.getBlockPos();
        if (!w.isSkyVisible(p.up())) return 0;
        var how = w.getBiome(p).value().getPrecipitation(p);
        return how == net.minecraft.world.biome.Biome.Precipitation.NONE ? 0 : how == net.minecraft.world.biome.Biome.Precipitation.SNOW ? 2 : w.isThundering() ? 3 : 1;
    }

    /** Machines, spirits and vermin don't mind the weather. */
    private static boolean minds(int side) { return side < 0 || !Set.of("necrons", "daemons", "tyranids").contains(Sheets.FACTIONS.get(side).id()); }

    static double pace(LivingEntity e, int side) {
        if (!on() || !minds(side) || !(e instanceof WarriorEntity || e instanceof VehicleEntity)) return 1;
        if (e instanceof VehicleEntity v && v.row() != null && v.row().kind().equals("air")) return 1;
        int s = sky(e);
        return s == 0 ? 1 : s == 2 ? 0.85 : 0.92;
    }

    static double sight(LivingEntity e, int side) { if (!on() || !minds(side)) return 1; int s = sky(e); return s == 0 ? 1 : s == 3 ? 0.65 : 0.8; }

    /** High ground, and fire in the rain. */
    static float strike(Entity by, LivingEntity victim, boolean ranged, float n) {
        if (!on() || by == null || n <= 0) return n;
        if (ranged && !(by instanceof StructureEntity)) { double up = by.getY() - victim.getY(); if (up > 5) n *= 1.15f; else if (up < -5) n *= 0.88f; }
        // height counts for more than the shot itself: from well above every weapon finds its mark more often, and whoever holds the height is harder to hurt
        double high = by.getY() - victim.getY();
        if (high > 10) n *= 1.08f; else if (high < -10) n *= 0.92f;
        if (sky(victim) > 0 && Heat.of(by).flame()) n *= 0.7f;
        return n;
    }

    // ---- Sisters: servitors take enemy buildings apart

    private static final Map<java.util.UUID, Long> last = new HashMap<>();

    static void dismantle(ServerWorld w, List<gg.dowcraft.entity.WorkerEntity> crew, DowState.Choice c) {
        Ability a = Ability.get("UA_sisters_dismantle");
        if (a == null || !Match.settings().on(WorldOption.ABILITIES)) return;
        for (var k : crew) {
            StructureEntity s = w.getEntitiesByClass(StructureEntity.class, k.getBoundingBox().expand(24, 10, 24), x -> x.isAlive() && (!x.isWall() || Feats.on() && Workers.level(k.owner(), k.faction()) >= 3) && x.owner() == null && x.faction() >= 0 && x.faction() != c.faction && !Teams.allied(x.faction(), c.faction)).stream().min(java.util.Comparator.comparingDouble(x -> x.squaredDistanceTo(k))).orElse(null);
            if (s == null || !w.getEntitiesByClass(WarriorEntity.class, k.getBoundingBox().expand(16), x -> x.isAlive() && x.isEnemy(k)).isEmpty()) continue;
            double reach = Feats.on() && Workers.level(k.owner(), k.faction()) >= 5 ? 20 : s.getWidth() / 2 + 4;
            if (k.squaredDistanceTo(s) > reach * reach) { if (k.getNavigation().isIdle()) k.getNavigation().startMovingTo(s, 1.1); continue; }
            int step = Workers.on() ? Workers.level(k.owner(), k.faction()) : 0;
            if (w.getTime() - last.getOrDefault(k.getUuid(), -9999L) < Math.max(100, a.recharge() * 20 / Trees.of(k, k.owner(), k.faction(), Trees.Effect.DISMANTLE))) continue;
            last.put(k.getUuid(), w.getTime());
            float n = Scale.points(a.most());
            Scale.fixed = Scale.health(s.row() == null ? "" : s.row().ebps()) > 0 ? n : 40;
            try { s.damage(w.getDamageSources().mobAttack(k), Scale.fixed); } finally { Scale.fixed = -1; }
            c.bankReq += 25 + 5 * step;
            // Reclaim (upgrade 4): each blow also brings a twentieth of what the building cost, half of it in all
            if (Feats.on() && step >= 4 && s.row() != null) c.bankReq += (int) Math.round(s.row().cost().getOrDefault("dowcraft:requisition", 0) * 0.5 / 10);
            if (step > 0 && w.getServer().getPlayerManager().getPlayer(k.owner()) instanceof net.minecraft.server.network.ServerPlayerEntity sp) gg.dowcraft.apoc.tech.Stock.gift(sp, 1);
            w.spawnParticles(net.minecraft.particle.ParticleTypes.LARGE_SMOKE, s.getX(), s.getY() + 2, s.getZ(), 30, 1.5, 1.5, 1.5, 0.02);
        }
    }

    /** Artillery by height (rule "Weather and high ground"): a gun that reaches 40 blocks or more gains 1.5% reach for every block it stands above its target, to +40%; and loses as much from below, to -25%. */
    public static float reach(gg.dowcraft.entity.VehicleEntity v, float range) {
        net.minecraft.entity.LivingEntity t = v.getTarget();
        if (range < 40 || t == null || !on()) return range;
        double up = v.getY() - t.getY();
        return (float) (range * Math.max(0.75, Math.min(1.4, 1 + up * 0.015)));
    }
}
