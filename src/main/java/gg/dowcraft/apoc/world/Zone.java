package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;

/**
 * Control areas. In UA you build only near a Headquarters or a listening post. Here each of them makes a bubble, as far up and down as it is
 * wide, and overlapping bubbles are one area. A Headquarters has a UA radius of 50 metres, which is 100 blocks here.
 */
public final class Zone {
    public record Bubble(BlockPos at, double radius) {
        public boolean has(BlockPos p) { return at.getSquaredDistance(p) <= radius * radius; }
    }

    /** Blocks for a UA metre. Buildings in this mod are big, so the areas are too. */
    private static final double METRE = 2;
    private static final Map<String, Float> radii = new HashMap<>();
    private static final Map<UUID, List<Bubble>> last = new HashMap<>();
    private static final Map<UUID, Long> when = new HashMap<>();

    private Zone() {}

    public static void clear() { last.clear(); when.clear(); }

    public static boolean on() { return Match.server() != null && Match.settings().get(WorldOption.ZONE_SIZE) > 0; }

    private static double radius(String ebp, String kind) {
        float r = radii.computeIfAbsent(ebp, k -> {
            for (String p : UaFiles.list("attrib/ebps/races")) if (p.endsWith("/structures/" + k + ".rgd")) {
                byte[] b = UaFiles.read(p);
                if (b != null) return Rgd.parse(b).num(0, "structure_ext", "control_structure_radius");
            }
            return 0f;
        });
        if (r <= 0) r = kind.equals("hq") ? 50 : 25;
        return r * METRE * Match.settings().get(WorldOption.ZONE_SIZE);
    }

    /** Every bubble of this player's side. */
    public static List<Bubble> of(MinecraftServer s, UUID who) {
        long now = s.getTicks();
        List<Bubble> have = last.get(who);
        if (have != null && now - when.getOrDefault(who, 0L) < 40 && now >= when.getOrDefault(who, 0L)) return have;
        List<Bubble> l = new ArrayList<>();
        DowState st = DowWorld.state(s);
        for (Census.Rec r : Census.all()) {
            if (r.kind != Census.Kind.BUILDING || !r.built || r.owner == null || !DowWorld.sameBase(s, r.owner, who)) continue;
            var row = gg.dowcraft.apoc.files.Blueprints.building(r.ebp, r.faction);
            if (row == null || !row.kind().equals("hq") && !row.kind().equals("listening_post")) continue;
            l.add(new Bubble(r.pos(), radius(r.ebp, row.kind())));
        }
        DowState.Choice c = st.choices.get(who);
        if (c != null) for (BlockPos b : c.bases) if (l.stream().noneMatch(x -> x.at.isWithinDistance(b, 12))) l.add(new Bubble(b, radius("", "hq")));
        // listening posts can also be a block standing on one of your points
        if (c != null) for (BlockPos b : st.listeningPosts) for (DowState.Point p : st.points) if (p.owner == c.faction && p.pos.isWithinDistance(b, 8)) { l.add(new Bubble(b, radius("", "listening_post"))); break; }
        last.put(who, l);
        when.put(who, now);
        return l;
    }

    public static boolean has(MinecraftServer s, UUID who, BlockPos p) {
        if (!on() || who == null) return true;
        List<Bubble> l = of(s, who);
        if (l.isEmpty()) return true;
        for (Bubble b : l) if (b.has(p)) return true;
        return false;
    }

    /** Why this can't be built here, or null. A Headquarters goes anywhere, a listening post on any point you hold. */
    public static String refuse(ServerPlayerEntity p, String kind, BlockPos at) {
        if (Outer.barred(p.getServerWorld(), at)) return "Nothing can be built within 40 blocks of a critical point.";
        if (kind.equals("listening_post") && !p.isCreative()) return Outer.of(p.getServerWorld()).stream().anyMatch(q -> q.owner == DowWorld.playerFaction(p) && q.pos.isWithinDistance(at, 16)) ? null : "A listening post stands on a capture point you hold. Take a point first, then aim near its flag.";
        if (!on() || kind.equals("hq") || p.isCreative() && Match.settings().get(WorldOption.ZONE_SIZE) <= 0) return null;
        DowState st = DowWorld.state(p.getServer());
        if (kind.equals("listening_post") && Outer.of(p.getServerWorld()).stream().anyMatch(q -> q.owner == DowWorld.playerFaction(p) && q.pos.isWithinDistance(at, 16))) return null;
        return has(p.getServer(), p.getUuid(), at) ? null : "Outside your control area. Build a listening post or another Headquarters closer.";
    }

    /** Is the flag of a capture point near? Its platform is no obstacle for a listening post. */
    public static boolean flag(net.minecraft.world.World w, BlockPos at) {
        for (BlockPos p : BlockPos.iterate(at.add(-12, -8, -12), at.add(12, 8, 12))) if (w.isChunkLoaded(p) && w.getBlockState(p).getBlock() instanceof gg.dowcraft.block.PointFlagBlock) return true;
        return false;
    }
}
