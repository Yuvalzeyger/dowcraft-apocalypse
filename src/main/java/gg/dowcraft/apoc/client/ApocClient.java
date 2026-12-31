package gg.dowcraft.apoc.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.dowcraft.apoc.files.ApocConfig;
import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.net.Costs;
import gg.dowcraft.apoc.rules.MatchSettings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import org.lwjgl.glfw.GLFW;

/** The player's side: remembers what the server says about the match and draws it. */
public class ApocClient implements ClientModInitializer {
    /** Is the player's own race the Necrons? */
    public static boolean bones() { int f = gg.dowcraft.client.DowCraftClient.myFaction; return f >= 0 && f < gg.dowcraft.Sheets.FACTIONS.size() && gg.dowcraft.Sheets.FACTIONS.get(f).id().equals("necrons"); }

    public static MatchSettings settings = new MatchSettings();
    public static boolean setup, mayEdit = true, running;
    public static String finished = "";
    public static List<String> panel = List.of(), tracks = List.of(), training = List.of();
    public static List<JsonObject> buttons = List.of();
    public static Set<String> banned = Set.of();
    public static int reqRate, powRate;
    /** Other players and walking commanders: faction, army, slot. */
    public static final Map<java.util.UUID, int[]> cast = new java.util.concurrent.ConcurrentHashMap<>();
    public static int squads = -1, squadCap, vehicles, vehicleCap;
    public static boolean showPanel = true;
    private static boolean wasDriving, wasUsing;
    /** The main gun of the vehicle you drive: ticks until it is loaded, and how long a full reload is. */
    static int gunLeft, gunWhole = 1;
    static float nerve = -1;
    static boolean nerveBroken;
    private static net.minecraft.client.option.Perspective before;
    private static KeyBinding gunKey, spawnKey, driveKey, rulesKey, panelKey, planKey, travelKey, techKey, mapKey, armyKey, sendKey, becomeKey, wheelKey;

    /** One of UA's pictures, any size. */
    static void picture(net.minecraft.client.gui.DrawContext d, net.minecraft.util.Identifier id, int x, int y, int size) { com.mojang.blaze3d.systems.RenderSystem.enableBlend(); d.drawTexture(id, x, y, size, size, 0, 0, 1, 1, 1, 1); com.mojang.blaze3d.systems.RenderSystem.disableBlend(); }

    static String planKeyName() { return planKey == null ? "B" : planKey.getBoundKeyLocalizedText().getString().toUpperCase(); }

    /** What the next new world gets. Starts from the last choice. */
    public static MatchSettings next() {
        return MatchSettings.read(ApocConfig.lastRules);
    }

    @Override
    public void onInitializeClient() {
        if (System.getProperty("apoc.audit") != null) net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(c -> { try { org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit(); gg.dowcraft.apoc.Apocalypse.LOG.info("AUDIT ok"); } catch (Throwable t) { gg.dowcraft.apoc.Apocalypse.LOG.error("AUDIT FAILED", t); } c.scheduleStop(); });
        ClientLifecycleEvents.CLIENT_STARTED.register(c -> Costs.clientThread = Thread.currentThread());
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> reset());
        ClientPlayNetworking.registerGlobalReceiver(ApocNet.Info.ID, (m, c) -> {
            read(JsonParser.parseString(m.json()).getAsJsonObject());
            if (m.open()) c.client().setScreen(new RulesScreen(c.client().currentScreen, settings.copy(), false));
        });
        Hat.register();
        rulesKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.rules", GLFW.GLFW_KEY_UNKNOWN, "key.categories.dowcraft_apocalypse"));
        panelKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.panel", GLFW.GLFW_KEY_UNKNOWN, "key.categories.dowcraft_apocalypse"));
        planKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.plan", GLFW.GLFW_KEY_B, "key.categories.dowcraft_apocalypse"));
        mapKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.map", GLFW.GLFW_KEY_N, "key.categories.dowcraft_apocalypse"));
        KitHud.register();
        armyKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.army", GLFW.GLFW_KEY_J, "key.categories.dowcraft_apocalypse"));
        sendKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.send", GLFW.GLFW_KEY_Y, "key.categories.dowcraft_apocalypse"));
        wheelKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.wheel", GLFW.GLFW_KEY_LEFT_ALT, "key.categories.dowcraft_apocalypse"));
        becomeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.become", GLFW.GLFW_KEY_O, "key.categories.dowcraft_apocalypse"));
        techKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.tech", GLFW.GLFW_KEY_K, "key.categories.dowcraft_apocalypse"));
        gunKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.gun", GLFW.GLFW_KEY_V, "key.categories.dowcraft_apocalypse"));
        spawnKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.spawn", GLFW.GLFW_KEY_F7, "key.categories.dowcraft_apocalypse"));
        driveKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.drive", GLFW.GLFW_KEY_G, "key.categories.dowcraft_apocalypse"));
        travelKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.travel", GLFW.GLFW_KEY_H, "key.categories.dowcraft_apocalypse"));
        ClientPlayNetworking.registerGlobalReceiver(gg.dowcraft.apoc.plan.PlanNet.Tell.ID, (m, c) -> PlanTool.hear(m.nbt()));
        ClientPlayNetworking.registerGlobalReceiver(gg.dowcraft.apoc.net.ApocNet.Show.ID, (m, c) -> { var on = m.on() < 0 || c.client().world == null ? null : c.client().world.getEntityById(m.on()); String ev = m.event(); net.minecraft.util.math.Vec3d aim = null; int cut = ev.indexOf(gg.dowcraft.apoc.net.ApocNet.AIM); if (cut >= 0) { try { String[] q = ev.substring(cut + 1).split(","); aim = new net.minecraft.util.math.Vec3d(Double.parseDouble(q[0]), Double.parseDouble(q[1]), Double.parseDouble(q[2])); } catch (RuntimeException ignored) {} ev = ev.substring(0, cut); } UaFx.aim = aim; try { UaFx.play(ev, new net.minecraft.util.math.Vec3d(m.x(), m.y(), m.z()), on, m.scale()); } finally { UaFx.aim = null; } });
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.AFTER_TRANSLUCENT.register(Ghosts::draw);
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.LAST.register(UaFx::draw);
        // your own morale: a thin bar over the hotbar, only while it is not full
        net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register((d, tick) -> {
            var c = net.minecraft.client.MinecraftClient.getInstance();
            if (c.player == null || c.options.hudHidden || nerve < 0 || nerve >= 0.999f && !nerveBroken || c.player.isSpectator()) return;
            int w = c.getWindow().getScaledWidth(), h = c.getWindow().getScaledHeight(), x = w / 2 - 91, y = h - (c.player.getVehicle() instanceof gg.dowcraft.entity.VehicleEntity ? 78 : c.player.isCreative() ? 30 : 55);
            d.fill(x, y, x + 182, y + 4, 0x90000000);
            d.fill(x + 1, y + 1, x + 1 + (int) (180 * Math.max(0, Math.min(1, nerve))), y + 3, nerveBroken ? 0xFFD03030 : nerve > 0.35f ? 0xFF50A0FF : 0xFFE0B020);
            String s = nerveBroken ? "Morale broken" : "Morale";
            d.drawTextWithShadow(c.textRenderer, s, x + 182 - c.textRenderer.getWidth(s), y - 9, nerveBroken ? 0xFF6060 : 0xB0C8FF);
        });
        // what you need to see while you drive: what it is, how whole it is, how to get out
        net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register((d, tick) -> {
            var c = net.minecraft.client.MinecraftClient.getInstance();
            if (c.player == null || c.options.hudHidden || !(c.player.getVehicle() instanceof gg.dowcraft.entity.VehicleEntity v)) return;
            int w = c.getWindow().getScaledWidth(), h = c.getWindow().getScaledHeight(), x = w / 2 - 91, y = h - 62;
            float part = Math.max(0, Math.min(1, v.getHealth() / Math.max(1, v.getMaxHealth())));
            d.fill(x, y, x + 182, y + 7, 0x90000000);
            d.fill(x + 1, y + 1, x + 1 + (int) (180 * part), y + 6, part > 0.5f ? 0xFF3FBF3F : part > 0.25f ? 0xFFE0B020 : 0xFFD03030);
            // the main gun: a thin bar that fills as it loads
            float loaded = 1 - Math.max(0, Math.min(1, gunLeft / (float) gunWhole));
            d.fill(x, y + 8, x + 182, y + 11, 0x90000000);
            d.fill(x + 1, y + 9, x + 1 + (int) (180 * loaded), y + 10, loaded >= 1 ? 0xFFFFFFFF : 0xFF70A0FF);
            String name = v.getName().getString() + "  " + (int) v.getHealth() + " / " + (int) v.getMaxHealth();
            d.drawTextWithShadow(c.textRenderer, name, x, y - 10, 0xFFFFFF);
            String keys = "click: main gun  right-click: second gun  [" + gunKey.getBoundKeyLocalizedText().getString() + "] next gun  [" + driveKey.getBoundKeyLocalizedText().getString() + "] out";
            d.drawTextWithShadow(c.textRenderer, keys, x + 182 - c.textRenderer.getWidth(keys), y - 10, 0xB0B0B0);
        });
        HudRenderCallback.EVENT.register(PlanTool::hint);
        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            while (mapKey.wasPressed()) if (c.currentScreen == null && c.player != null) WarMap.open(c);
            while (armyKey.wasPressed()) if (c.currentScreen == null && c.player != null) { c.setScreen(new ArmyScreen()); PlanTool.ask(PlanTool.order("army")); }
            while (becomeKey.wasPressed()) if (c.currentScreen == null && c.player != null) PlanTool.ask(PlanTool.order("become"));
            while (wheelKey.wasPressed()) if (c.currentScreen == null && c.player != null) c.setScreen(new WheelScreen(wheelKey));
            while (sendKey.wasPressed()) if (c.currentScreen == null && c.player != null) ArmyScreen.send(c);
            while (techKey.wasPressed()) if (c.currentScreen == null && c.player != null) TechScreen.open(c, null);
            // in the driver's seat: right-click fires the second weapon, the gun key picks which one
            if (c.player != null && c.player.getVehicle() instanceof gg.dowcraft.entity.VehicleEntity && c.currentScreen == null) {
                while (gunKey.wasPressed()) c.player.networkHandler.sendChatCommand("gun next");
                boolean use = c.options.useKey.isPressed();
                if (use && !wasUsing) c.player.networkHandler.sendChatCommand("gun fire");
                wasUsing = use;
            } else wasUsing = false;
            while (spawnKey.wasPressed()) if (c.player != null && c.currentScreen == null) { if (c.player.isCreative() || c.player.hasPermissionLevel(2)) c.setScreen(new SpawnScreen()); else c.player.sendMessage(net.minecraft.text.Text.literal("The spawn list is for creative mode."), true); }
            while (driveKey.wasPressed()) if (c.player != null) c.player.networkHandler.sendChatCommand("drive");
            // behind the vehicle while you drive it, back to your own eyes when you get out
            boolean driving = c.player != null && c.player.getVehicle() instanceof gg.dowcraft.entity.VehicleEntity;
            if (driving != wasDriving) { wasDriving = driving; if (driving) { before = c.options.getPerspective(); c.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK); } else if (before != null) c.options.setPerspective(before); }
            while (travelKey.wasPressed()) if (c.player != null) PlanTool.ask(PlanTool.order("stops"));
            while (planKey.wasPressed()) if (c.player != null) { PlanTool.off(); c.setScreen(new PlanScreen()); }
            while (rulesKey.wasPressed()) if (c.player != null) c.setScreen(new RulesScreen(null, settings.copy(), false));
            while (panelKey.wasPressed()) showPanel = !showPanel;
        });
        HudRenderCallback.EVENT.register(Panel::draw);
        Autostart.register();
        Shots.register();
    }

    private static void reset() { nerve = -1; nerveBroken = false;
        PlanTool.reset();
        settings = new MatchSettings();
        setup = running = false;
        mayEdit = true;
        finished = "";
        panel = tracks = training = List.of();
        buttons = List.of();
        banned = Set.of();
        squads = -1;
        Costs.client = Map.of();
        gg.dowcraft.apoc.net.Prices.client = Map.of();
        gg.dowcraft.apoc.net.Prices.clientFollow = Set.of();
    }

    private static List<String> strings(JsonObject o, String k) {
        List<String> l = new ArrayList<>();
        if (o.has(k)) for (JsonElement e : o.getAsJsonArray(k)) l.add(e.getAsString());
        return l;
    }

    private static void read(JsonObject o) {
        settings = MatchSettings.read(o.getAsJsonObject("settings"));
        setup = o.get("setup").getAsBoolean();
        mayEdit = o.get("edit").getAsBoolean();
        running = o.get("running").getAsBoolean();
        finished = o.get("finished").getAsString();
        panel = strings(o, "panel");
        tracks = strings(o, "tracks");
        training = strings(o, "training");
        List<JsonObject> b = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("buttons")) b.add(e.getAsJsonObject());
        buttons = b;
        banned = new HashSet<>(strings(o, "banned"));
        cast.clear();
        if (o.has("cast")) for (var e : o.getAsJsonArray("cast")) { var j = e.getAsJsonObject(); cast.put(java.util.UUID.fromString(j.get("id").getAsString()), new int[] {j.get("f").getAsInt(), j.get("a").getAsInt(), j.get("s").getAsInt()}); }
        reqRate = o.has("reqRate") ? o.get("reqRate").getAsInt() : 0;
        powRate = o.has("powRate") ? o.get("powRate").getAsInt() : 0;
        squads = o.has("squads") ? o.get("squads").getAsInt() : -1;
        if (squads >= 0) {
            squadCap = o.get("squadCap").getAsInt();
            vehicles = o.get("vehicles").getAsInt();
            vehicleCap = o.get("vehicleCap").getAsInt();
        }
        Map<String, double[]> cost = new HashMap<>();
        if (o.has("cost")) for (var e : o.getAsJsonObject("cost").entrySet()) {
            JsonArray a = e.getValue().getAsJsonArray();
            double[] d = {1, 1, 0, 0, 1};
            for (int i = 0; i < a.size() && i < 5; i++) d[i] = a.get(i).getAsDouble();
            cost.put(e.getKey(), d);
        }
        Costs.client = cost;
    }

    public static void send(MatchSettings s) {
        if (MinecraftClient.getInstance().player != null) ClientPlayNetworking.send(new ApocNet.SetRules(s.write().toString()));
    }

    /** Remembers the choice for the next world too. */
    public static void remember(MatchSettings s) {
        ApocConfig.lastRules = s.write();
        ApocConfig.save();
    }

    public static void research(String building) { TechScreen.open(MinecraftClient.getInstance(), building); }
}
