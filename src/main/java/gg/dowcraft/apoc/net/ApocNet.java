package gg.dowcraft.apoc.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.script.Scar;
import gg.dowcraft.apoc.world.Hud;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Training;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/** The few messages between the player's game and the server. */
public final class ApocNet {
    /** The player's chosen match settings, as JSON. */
    public record SetRules(String json) implements CustomPayload {
        public static final Id<SetRules> ID = new Id<>(Identifier.of(Apocalypse.ID, "set_rules"));
        public static final PacketCodec<PacketByteBuf, SetRules> CODEC = PacketCodec.tuple(PacketCodecs.string(30000), SetRules::json, SetRules::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** A button that a rule put on the screen, or -1 for "get me out of this building". */
    public record Press(int button) implements CustomPayload {
        public static final Id<Press> ID = new Id<>(Identifier.of(Apocalypse.ID, "press"));
        public static final PacketCodec<PacketByteBuf, Press> CODEC = PacketCodec.tuple(PacketCodecs.VAR_INT, Press::button, Press::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Everything the player's screens show about the match, as JSON. open = also open the rules screen. */
    public record Info(String json, boolean open) implements CustomPayload {
        public static final Id<Info> ID = new Id<>(Identifier.of(Apocalypse.ID, "info"));
        public static final PacketCodec<PacketByteBuf, Info> CODEC = PacketCodec.tuple(PacketCodecs.string(400000), Info::json, PacketCodecs.BOOL, Info::open, Info::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** One of UA's events to show and play: at a spot, or on somebody. */
    public record Show(String event, double x, double y, double z, int on, float scale) implements CustomPayload {
        public static final Id<Show> ID = new Id<>(Identifier.of(Apocalypse.ID, "show"));
        public static final PacketCodec<PacketByteBuf, Show> CODEC = PacketCodec.tuple(PacketCodecs.string(300), Show::event, PacketCodecs.DOUBLE, Show::x, PacketCodecs.DOUBLE, Show::y, PacketCodecs.DOUBLE, Show::z, PacketCodecs.VAR_INT, Show::on, PacketCodecs.FLOAT, Show::scale, Show::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Shows an event to everybody near. False when UA has nothing by that name, or the players want Minecraft's own effects. */
    public static boolean show(net.minecraft.server.world.ServerWorld w, String event, net.minecraft.util.math.Vec3d at, net.minecraft.entity.Entity on, float scale) {
        if (event == null || event.isEmpty() || !Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.UA_FX) || !gg.dowcraft.apoc.files.UaEvents.real(event)) return false;
        Show s = new Show(event, at.x, at.y, at.z, on == null ? -1 : on.getId(), scale);
        for (ServerPlayerEntity p : w.getPlayers()) if (p.squaredDistanceTo(at) < 240 * 240 && ServerPlayNetworking.canSend(p, Show.ID)) ServerPlayNetworking.send(p, s);
        return true;
    }

    /** The same for small things that only matter close by. */
    public static boolean near(net.minecraft.server.world.ServerWorld w, String event, net.minecraft.util.math.Vec3d at, double far, float scale) { return near(w, event, at, far, scale, null); }

    /** The mark that splits an event's name from the way it points, for what has a direction (a muzzle flash). */
    public static final char AIM = '\u0001';

    public static boolean near(net.minecraft.server.world.ServerWorld w, String event, net.minecraft.util.math.Vec3d at, double far, float scale, net.minecraft.util.math.Vec3d aim) {
        if (!gg.dowcraft.apoc.files.UaEvents.real(event)) return false;
        Show s = new Show(aim == null ? event : event + AIM + String.format(java.util.Locale.ROOT, "%.3f,%.3f,%.3f", aim.x, aim.y, aim.z), at.x, at.y, at.z, -1, scale);
        for (ServerPlayerEntity p : w.getPlayers()) if (p.squaredDistanceTo(at) < far * far && ServerPlayNetworking.canSend(p, Show.ID)) ServerPlayNetworking.send(p, s);
        return true;
    }

    private ApocNet() {}

    public static void register() {
        PayloadTypeRegistry.playC2S().register(SetRules.ID, SetRules.CODEC);
        PayloadTypeRegistry.playC2S().register(Press.ID, Press.CODEC);
        PayloadTypeRegistry.playS2C().register(Info.ID, Info.CODEC);
        PayloadTypeRegistry.playS2C().register(Show.ID, Show.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(SetRules.ID, (m, c) -> {
            ServerPlayerEntity p = c.player();
            if (!mayEdit(p)) {
                p.sendMessage(Text.literal("Only the host can change the match rules.").formatted(Formatting.RED));
                return;
            }
            Match.choose(MatchSettings.read(m.json()));
        });
        ServerPlayNetworking.registerGlobalReceiver(Press.ID, (m, c) -> {
            if (m.button() == -1) { gg.dowcraft.apoc.world.Unstick.free(c.player(), true); return; }
            Scar s = Match.scar();
            Scar.Button b = s == null ? null : s.buttons.get(m.button());
            if (b != null && b.visible) b.pressed = true;
        });
    }

    /** The host, an operator, or whoever is first to set the world up. */
    public static boolean mayEdit(ServerPlayerEntity p) {
        return p.hasPermissionLevel(2) || p.getServer().isHost(p.getGameProfile()) || !DowWorld.state(p.getServer()).setup;
    }

    public static void sendInfoToAll() {
        if (Match.server() == null) return;
        for (ServerPlayerEntity p : Match.server().getPlayerManager().getPlayerList()) sendInfo(p);
    }

    public static void sendInfo(ServerPlayerEntity p) { send(p, false); }

    public static void send(ServerPlayerEntity p, boolean open) {
        if (Match.server() == null || !ServerPlayNetworking.canSend(p, Info.ID)) return;
        ServerPlayNetworking.send(p, new Info(info(p).toString(), open));
    }

    private static JsonObject info(ServerPlayerEntity p) {
        JsonObject o = new JsonObject();
        DowState st = DowWorld.state(p.getServer());
        int f = DowWorld.playerFaction(p);
        o.add("settings", Match.settings().write());
        o.addProperty("setup", st.setup);
        o.addProperty("edit", mayEdit(p));
        o.addProperty("running", Match.scar() != null && !Match.scar().over);
        // who plays or leads what, so that everybody is drawn as his UA soldier
        com.google.gson.JsonArray cast = new com.google.gson.JsonArray();
        for (ServerPlayerEntity q : p.getServer().getPlayerManager().getPlayerList()) if (q != p) {
            int[] c = gg.dowcraft.apoc.ai.Avatar.cast(q);
            DowState.Choice h = c == null ? st.choices.get(q.getUuid()) : null;
            if (h != null) c = new int[] {h.faction, h.army, h.slot};
            if (c == null) continue;
            JsonObject j = new JsonObject();
            j.addProperty("id", q.getUuid().toString()); j.addProperty("f", c[0]); j.addProperty("a", c[1]); j.addProperty("s", c[2]);
            cast.add(j);
        }
        o.add("cast", cast);
        o.addProperty("finished", Match.state() == null ? "" : Match.state().finished);
        JsonArray panel = new JsonArray();
        Hud.panel().forEach(panel::add);
        o.add("panel", panel);
        JsonArray tracks = new JsonArray();
        for (int i = 0; i < Math.min(60, Hud.playlist.size()); i++) tracks.add(Hud.playlist.get(i));
        o.add("tracks", tracks);
        JsonArray buttons = new JsonArray();
        if (Match.scar() != null) for (Scar.Button b : Match.scar().buttons.values()) if (b.visible) {
            JsonObject j = new JsonObject();
            j.addProperty("id", b.id);
            j.addProperty("title", b.title.isBlank() ? "Button " + b.id : b.title);
            buttons.add(j);
        }
        o.add("buttons", buttons);
        if (f >= 0) {
            JsonArray t = new JsonArray();
            Training.list(f).forEach(t::add);
            o.add("training", t);
            int[] rate = gg.dowcraft.apoc.world.Income.rate.get(p.getUuid());
            if (rate != null) { o.addProperty("reqRate", rate[0]); o.addProperty("powRate", rate[1]); }
            if (Match.settings().on(WorldOption.ARMY_CAP)) {
                o.addProperty("squads", Match.squadsUsed(f));
                o.addProperty("squadCap", Match.squadCap(f, false));
                o.addProperty("vehicles", Match.vehiclesUsed(f));
                o.addProperty("vehicleCap", Match.squadCap(f, true));
            }
            // prices that rules changed, and what they switched off, for this player's own race
            JsonObject cost = new JsonObject();
            JsonArray no = new JsonArray();
            String race = Sheets.FACTIONS.get(f).id();
            {
                for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(race)) entry(cost, no, f, r.id(), r.ebps(), Match.allowedUnit(f, r.ebps()));
                for (Sheets.VehicleRow r : Sheets.VEHICLES) if (r.faction().equals(race)) entry(cost, no, f, r.id(), r.ebps(), Match.allowedUnit(f, r.ebps()));
                for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(race)) entry(cost, no, f, r.id(), r.ebps(), Match.allowed(f, "building", r.ebps()));
                for (int i = 2; i <= 6; i++) if (DowData.tierRow(race, i) != null && !Match.allowedTier(f, i)) no.add(race + ".tier" + i);
            }
            int blocks = (int) Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BLOCK_COST);
            if (blocks > 0) { JsonArray b = new JsonArray(); b.add(blocks); b.add(Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BLOCK_SCALE)); cost.add("#blocks", b); }
            o.add("cost", cost);
            o.add("banned", no);
        }
        return o;
    }

    private static void entry(JsonObject cost, JsonArray no, int f, String id, String ebps, boolean ok) {
        if (!ok) no.add(id);
        double[] x = Costs.lines(f, ebps);
        double r = x[0], p = x[1];
        if (Math.abs(r - 1) < 1e-6 && Math.abs(p - 1) < 1e-6 && x[2] == 0 && x[3] == 0 && x[4] == 1) return;
        JsonArray a = new JsonArray();
        a.add(r);
        a.add(p);
        for (int i = 2; i < 5; i++) a.add(x[i]);
        cost.add(id, a);
    }
}
