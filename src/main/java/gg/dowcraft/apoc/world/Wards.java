package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

/**
 * "Protect the village" (Yuval, 31 Dec): UA's Protect the Civilians with a Minecraft village instead of civilians.
 * Every army gets a whole Minecraft village (houses, people, the village point) about 96 blocks from its first base; eight villagers by a bell if a village cannot be set down. An army whose villagers are all dead has lost.
 * A village far from every player is only a number until somebody comes near; then its people stand there. Rule PROTECT_VILLAGE.
 */
public final class Wards {
    public static final String TAG = "apoc_ward_";
    public static final int FOLK = 8;

    /** Races that cannot use a village (Yuval, 31 Dec): theirs has nothing to trade and they cannot hurt it themselves; instead they start richer. Tyranids are my addition. */
    public static final java.util.Set<String> NO_USE = java.util.Set.of("orks", "daemons", "tyranids");
    public static final int GIFT_REQ = 300, GIFT_POW = 150;
    public static boolean useless(int f) { return f >= 0 && f < Sheets.FACTIONS.size() && NO_USE.contains(Sheets.FACTIONS.get(f).id()); }

    /** May this blow land? Not on the village of a race that cannot use one, from that race's own side. */
    public static boolean allow(LivingEntity e, net.minecraft.entity.damage.DamageSource src) {
        int f = of(e);
        if (f < 0 || !useless(f) || src.getAttacker() == null) return true;
        net.minecraft.entity.Entity by = src.getAttacker();
        int side = by instanceof ServerPlayerEntity p ? DowWorld.playerFaction(p) : Census.get(by.getUuid()) == null ? -1 : Census.get(by.getUuid()).faction;
        return side != f;
    }

    private Wards() {}

    public static boolean on() { return Match.server() != null && Match.settings().on(WorldOption.PROTECT_VILLAGE); }
    private static NbtCompound all(MinecraftServer s) { return ApocState.get(s).tech.getCompound("wards"); }
    private static void save(MinecraftServer s, NbtCompound n) { ApocState.get(s).tech.put("wards", n); ApocState.get(s).markDirty(); }
    public static int left(MinecraftServer s, int faction) { NbtCompound n = all(s); return n.contains("f" + faction) ? n.getCompound("f" + faction).getInt("n") : -1; }

    /** Where this army's village stands, or null when it has none left. */
    public static BlockPos place(MinecraftServer s, int faction) {
        if (!on()) return null;
        NbtCompound n = all(s);
        if (!n.contains("f" + faction)) return null;
        NbtCompound v = n.getCompound("f" + faction);
        return v.getInt("n") <= 0 ? null : new BlockPos(v.getInt("x"), 64, v.getInt("z"));
    }

    /** The faction whose ward this villager is, or -1. */
    public static int of(LivingEntity e) {
        if (!(e instanceof VillagerEntity) || e.getCommandTags().isEmpty()) return -1;
        for (String t : e.getCommandTags()) if (t.startsWith(TAG)) try { return Integer.parseInt(t.substring(TAG.length())); } catch (NumberFormatException x) { return -1; }
        return -1;
    }

    private static void found(NbtCompound n, int faction, BlockPos base) {
        if (n.contains("f" + faction)) return;
        NbtCompound v = new NbtCompound();
        // behind the base as seen from the other armies; with nobody else known yet, a side picked by the base's own place
        double ox = 0, oz = 0; int others = 0;
        if (Match.server() != null) for (gg.dowcraft.world.DowState.Choice c : gg.dowcraft.world.DowWorld.state(Match.server()).choices.values()) if (c.faction != faction && c.hq != null) { ox += c.hq.getX(); oz += c.hq.getZ(); others++; }
        if (Match.server() != null) for (gg.dowcraft.world.DowState.Base o : gg.dowcraft.world.DowWorld.state(Match.server()).bases) if (o.faction != faction && !o.defeated && !o.settlement) { ox += o.pos.getX(); oz += o.pos.getZ(); others++; }
        double dx, dz;
        if (others > 0 && Math.hypot(base.getX() - ox / others, base.getZ() - oz / others) > 8) { dx = base.getX() - ox / others; dz = base.getZ() - oz / others; }
        else { double turn = Math.floorMod(base.getX() * 31L + base.getZ() * 17L, 360) * Math.PI / 180; dx = Math.cos(turn); dz = Math.sin(turn); }
        double len = Math.hypot(dx, dz);
        v.putInt("n", FOLK); v.putInt("x", base.getX() + (int) Math.round(dx / len * 96)); v.putInt("z", base.getZ() + (int) Math.round(dz / len * 96)); v.putBoolean("made", false);
        n.put("f" + faction, v);
        if (!useless(faction) || Match.server() == null) return;
        // their village is of no use to them: they start richer instead
        DowState st = DowWorld.state(Match.server());
        boolean human = false;
        for (var e : st.choices.entrySet()) if (e.getValue().faction == faction) {
            human = true;
            e.getValue().bankReq += GIFT_REQ; e.getValue().bankPow += GIFT_POW;
            ServerPlayerEntity p = Match.server().getPlayerManager().getPlayer(e.getKey());
            if (p != null) p.sendMessage(Text.literal("Your kind has no use for a village: you cannot trade with yours or harm it, but you must still keep it alive. You start with " + GIFT_REQ + " Requisition and " + GIFT_POW + " Power more.").formatted(Formatting.GOLD), false);
        }
        if (!human) gg.dowcraft.apoc.ai.Commander.purse(faction, GIFT_REQ, GIFT_POW);
        st.markDirty();
    }

    /** Every five seconds. */
    public static void tick(MinecraftServer s, ServerWorld w, DowState st) {
        if (!on()) return;
        NbtCompound n = all(s);
        int before = n.getKeys().size();
        for (DowState.Choice c : st.choices.values()) if (c.hq != null) found(n, c.faction, c.hq);
        for (DowState.Base b : st.bases) if (!b.defeated && !b.settlement) found(n, b.faction, b.pos);
        boolean changed = n.getKeys().size() != before;
        for (String k : n.getKeys()) {
            NbtCompound v = n.getCompound(k);
            if (v.getInt("n") <= 0) continue;
            if (v.getBoolean("made")) {
                int f = Integer.parseInt(k.substring(1));
                int[] x = v.getIntArray("box");
                if (!v.getBoolean("counted") && x.length == 4) {
                    java.util.List<VillagerEntity> l = w.getEntitiesByClass(VillagerEntity.class, new net.minecraft.util.math.Box(x[0], -64, x[1], x[2] + 1, 320, x[3] + 1), e -> e.isAlive() && of(e) < 0);
                    for (VillagerEntity one : l) ward(one, f);
                    // an empty village gets settlers
                    BlockPos mid = DowWorld.surface(w, (x[0] + x[2]) / 2, (x[1] + x[3]) / 2);
                    for (int i = l.size(); i < FOLK; i++) { VillagerEntity one = EntityType.VILLAGER.create(w); if (one == null) continue; one.refreshPositionAndAngles(mid.getX() + 0.5 + i % 3, mid.getY(), mid.getZ() + 0.5 + i / 3, 0, 0); ward(one, f); w.spawnEntity(one); }
                    v.putInt("n", Math.max(FOLK, l.size())); v.putInt("of", Math.max(FOLK, l.size())); v.putBoolean("counted", true);
                    n.put(k, v); changed = true;
                    for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(p) == f) p.sendMessage(Text.literal("Your village stands around " + mid.getX() + ", " + mid.getZ() + " with " + v.getInt("n") + " people. If all of them die, you have lost.").formatted(Formatting.GOLD), false);
                }
                // a race that cannot use a village cannot hold its own village's point either
                if (useless(f) && v.getInt("p") > 0) for (DowState.Point q : st.points) if (q.number == v.getInt("p") && q.owner == f) { q.owner = q.ownerArmy = -1; st.markDirty(); }
                continue;
            }
            BlockPos at = DowWorld.surface(w, v.getInt("x"), v.getInt("z"));
            if (!w.isChunkLoaded(at) || w.getClosestPlayer(at.getX(), at.getY(), at.getZ(), 160, false) == null) continue;
            int f = Integer.parseInt(k.substring(1));
            net.minecraft.util.math.BlockBox box = village(w, at);
            if (box != null) {
                // a whole village: its people are counted a moment later, when they stand
                v.putIntArray("box", new int[] {box.getMinX(), box.getMinZ(), box.getMaxX(), box.getMaxZ()});
                v.putInt("p", Villages.add(st, new BlockPos(box.getCenter().getX(), 64, box.getCenter().getZ())));
            } else {
                w.setBlockState(at, Blocks.BELL.getDefaultState());
                for (int i = 0; i < v.getInt("n"); i++) {
                    VillagerEntity one = EntityType.VILLAGER.create(w);
                    if (one == null) continue;
                    one.refreshPositionAndAngles(at.getX() + 1.5 + i % 4, at.getY(), at.getZ() + 1.5 + i / 4, 0, 0);
                    ward(one, f);
                    w.spawnEntity(one);
                }
                v.putBoolean("counted", true);
            }
            v.putBoolean("made", true);
            n.put(k, v);
            changed = true;
            if (box == null) for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(p) == f) p.sendMessage(Text.literal("Your village stands at " + at.getX() + ", " + at.getZ() + ", by the bell. If all " + v.getInt("n") + " of its people die, you have lost.").formatted(Formatting.GOLD), false);
        }
        if (changed) save(s, n);
    }

    private static void ward(VillagerEntity one, int f) {
        one.addCommandTag(TAG + f);
        one.setPersistent();
        if (useless(f)) one.setVillagerData(one.getVillagerData().withProfession(net.minecraft.village.VillagerProfession.NITWIT));
    }

    /** Sets a whole Minecraft village down here, the kind that fits the land (as the /place command does). Null when it cannot. */
    private static net.minecraft.util.math.BlockBox village(ServerWorld w, BlockPos at) {
        try {
            var biome = w.getBiome(at);
            String kind = biome.isIn(net.minecraft.registry.tag.BiomeTags.VILLAGE_DESERT_HAS_STRUCTURE) ? "desert" : biome.isIn(net.minecraft.registry.tag.BiomeTags.VILLAGE_SAVANNA_HAS_STRUCTURE) ? "savanna" : biome.isIn(net.minecraft.registry.tag.BiomeTags.VILLAGE_SNOWY_HAS_STRUCTURE) ? "snowy" : biome.isIn(net.minecraft.registry.tag.BiomeTags.VILLAGE_TAIGA_HAS_STRUCTURE) ? "taiga" : "plains";
            net.minecraft.world.gen.structure.Structure st = w.getRegistryManager().get(net.minecraft.registry.RegistryKeys.STRUCTURE).get(net.minecraft.util.Identifier.ofVanilla("village_" + kind));
            if (st == null) return null;
            var gen = w.getChunkManager().getChunkGenerator();
            net.minecraft.structure.StructureStart start = st.createStructureStart(w.getRegistryManager(), gen, gen.getBiomeSource(), w.getChunkManager().getNoiseConfig(), w.getStructureTemplateManager(), w.getSeed() ^ at.asLong(), new net.minecraft.util.math.ChunkPos(at), 0, w, b -> true);
            if (!start.hasChildren()) return null;
            net.minecraft.util.math.BlockBox box = start.getBoundingBox();
            net.minecraft.util.math.ChunkPos a = new net.minecraft.util.math.ChunkPos(box.getMinX() >> 4, box.getMinZ() >> 4), b = new net.minecraft.util.math.ChunkPos(box.getMaxX() >> 4, box.getMaxZ() >> 4);
            net.minecraft.util.math.ChunkPos.stream(a, b).forEach(c -> w.getChunk(c.x, c.z));
            net.minecraft.util.math.ChunkPos.stream(a, b).forEach(c -> start.place(w, w.getStructureAccessor(), gen, w.getRandom(), new net.minecraft.util.math.BlockBox(c.getStartX(), w.getBottomY(), c.getStartZ(), c.getEndX(), w.getTopY(), c.getEndZ()), c));
            return box;
        } catch (RuntimeException e) {
            gg.dowcraft.apoc.Apocalypse.LOG.warn("No village could be set down at {}: {}", at.toShortString(), e.toString());
            return null;
        }
    }

    /** One of them died. */
    public static void died(LivingEntity e) {
        int f = of(e);
        if (f < 0 || e.getServer() == null || !on()) return;
        MinecraftServer s = e.getServer();
        NbtCompound n = all(s), v = n.getCompound("f" + f);
        int left = Math.max(0, v.getInt("n") - 1);
        v.putInt("n", left);
        n.put("f" + f, v);
        save(s, n);
        String who = DowWorld.armyLabel(f, 0);
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            boolean mine = DowWorld.playerFaction(p) == f;
            if (left == 0) p.sendMessage(Text.literal(mine ? "The last of your villagers is dead. You have lost." : "The village of " + who + " is dead. They have lost.").formatted(mine ? Formatting.RED : Formatting.GOLD), false);
            else if (mine && (left == Math.max(FOLK, v.getInt("of")) / 2 || left <= 2)) p.sendMessage(Text.literal("Your village is dying: " + left + " of " + Math.max(FOLK, v.getInt("of")) + " people are left.").formatted(Formatting.RED), false);
        }
        if (left == 0) Match.fallen(f, "its village is dead");
    }

    /** Their base fell while nobody watched: so did its people. */
    public static void lost(MinecraftServer s, int faction) { if (!on()) return; NbtCompound n = all(s); if (n.contains("f" + faction)) { NbtCompound v = n.getCompound("f" + faction); v.putInt("n", 0); n.put("f" + faction, v); save(s, n); } }
}
