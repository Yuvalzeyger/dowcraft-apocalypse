package gg.dowcraft.apoc.world;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.RuleCatalog;
import gg.dowcraft.apoc.rules.WorldOption;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.command.CommandSource;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** /rules opens the screen; the rest is for people who like typing. /unstick gets you out of a building. */
public final class ApocCommands {
    private ApocCommands() {}

    private static boolean edit(ServerCommandSource s) {
        ServerPlayerEntity p = s.getPlayer();
        return p == null ? s.hasPermissionLevel(2) : ApocNet.mayEdit(p);
    }

    private static int say(CommandContext<ServerCommandSource> c, String s) {
        c.getSource().sendFeedback(() -> Text.literal(s), false);
        return 1;
    }

    private static boolean talks(net.minecraft.server.network.ServerPlayerEntity p) {
        if (Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.TALK)) return true;
        p.sendMessage(Text.literal("Talking to commanders is switched off in the rules."));
        return false;
    }

    public static void register() {
        net.fabricmc.fabric.api.message.v1.ServerMessageEvents.CHAT_MESSAGE.register((m, p, t) -> { String s = m.getContent().getString(); if (s.startsWith("@") && Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.TALK)) p.getServer().execute(() -> gg.dowcraft.apoc.ai.Talks.hear(p, s)); });
        CommandRegistrationCallback.EVENT.register((d, access, env) -> {
            // /spawn <id> [count] [mine|wild]: anything, anywhere, for people in creative mode (or operators)
            com.mojang.brigadier.suggestion.SuggestionProvider<ServerCommandSource> ids = (c, b) -> {
                String s = b.getRemaining().toLowerCase(java.util.Locale.ROOT);
                java.util.function.Consumer<String> add = id -> { if (id.contains(s)) b.suggest(id); };
                gg.dowcraft.Sheets.ROLES.forEach(r -> add.accept(r.id())); gg.dowcraft.Sheets.VEHICLES.forEach(r -> add.accept(r.id())); gg.dowcraft.Sheets.PARTS.forEach(r -> add.accept(r.id()));
                return b.buildFuture();
            };
            d.register(CommandManager.literal("spawn").requires(s -> s.hasPermissionLevel(2) || s.getPlayer() != null && s.getPlayer().isCreative())
                    .then(CommandManager.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids)
                            .executes(c -> say(c, Spawner.spawn(c.getSource().getPlayerOrThrow(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "id"), 1, true)))
                            .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 60))
                                    .executes(c -> say(c, Spawner.spawn(c.getSource().getPlayerOrThrow(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "id"), IntegerArgumentType.getInteger(c, "count"), true)))
                                    .then(CommandManager.literal("mine").executes(c -> say(c, Spawner.spawn(c.getSource().getPlayerOrThrow(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "id"), IntegerArgumentType.getInteger(c, "count"), true))))
                                    .then(CommandManager.literal("wild").executes(c -> say(c, Spawner.spawn(c.getSource().getPlayerOrThrow(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "id"), IntegerArgumentType.getInteger(c, "count"), false)))))));
            d.register(CommandManager.literal("launch").then(CommandManager.argument("building", IntegerArgumentType.integer()).then(CommandManager.argument("n", IntegerArgumentType.integer(0, 40)).executes(c -> { Launch.press(c.getSource().getPlayerOrThrow(), IntegerArgumentType.getInteger(c, "building"), IntegerArgumentType.getInteger(c, "n")); return 1; })
                    .then(CommandManager.argument("x", IntegerArgumentType.integer()).then(CommandManager.argument("z", IntegerArgumentType.integer()).executes(c -> { Launch.pressAt(c.getSource().getPlayerOrThrow(), IntegerArgumentType.getInteger(c, "building"), IntegerArgumentType.getInteger(c, "n"), IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "z")); return 1; }))))));
            // /arm: the next weapon upgrade for the titan or relic vehicle you drive or stand by
            d.register(CommandManager.literal("arm").executes(c -> {
                ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                gg.dowcraft.entity.VehicleEntity best = p.getVehicle() instanceof gg.dowcraft.entity.VehicleEntity r ? r : null;
                if (best == null) for (gg.dowcraft.entity.VehicleEntity v : p.getServerWorld().getEntitiesByClass(gg.dowcraft.entity.VehicleEntity.class, p.getBoundingBox().expand(16), x -> x.isAlive() && (p.getUuid().equals(x.owner()) || p.isCreative()))) if (best == null || v.squaredDistanceTo(p) < best.squaredDistanceTo(p)) best = v;
                return say(c, best == null ? "No vehicle of yours within 16 blocks." : gg.dowcraft.apoc.kit.Titans.upgrade(p, best));
            }));
            // the driver's second weapon: /gun fire (right-click while driving), /gun next (key V)
            d.register(CommandManager.literal("gun").then(CommandManager.literal("fire").executes(c -> { ServerPlayerEntity p = c.getSource().getPlayerOrThrow(); if (p.getVehicle() instanceof gg.dowcraft.entity.VehicleEntity v) gg.dowcraft.apoc.kit.Titans.second(p, v, true); return 1; }))
                    .then(CommandManager.literal("next").executes(c -> { ServerPlayerEntity p = c.getSource().getPlayerOrThrow(); if (p.getVehicle() instanceof gg.dowcraft.entity.VehicleEntity v) gg.dowcraft.apoc.kit.Titans.second(p, v, false); return 1; })));
            // /drive (key G): get into your nearest vehicle and drive it yourself, or get out again
            d.register(CommandManager.literal("drive").executes(c -> {
                ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                if (p.getVehicle() instanceof gg.dowcraft.entity.VehicleEntity) { p.stopRiding(); p.removeStatusEffect(net.minecraft.entity.effect.StatusEffects.INVISIBILITY); return 1; }
                gg.dowcraft.entity.VehicleEntity best = null;
                for (gg.dowcraft.entity.VehicleEntity v : p.getServerWorld().getEntitiesByClass(gg.dowcraft.entity.VehicleEntity.class, p.getBoundingBox().expand(12), x -> x.isAlive() && !x.hasPassengers() && (p.getUuid().equals(x.owner()) || p.isCreative()))) if (best == null || v.squaredDistanceTo(p) < best.squaredDistanceTo(p)) best = v;
                if (best == null) return say(c, "No vehicle of yours within 12 blocks.");
                p.startRiding(best, true);
                return say(c, "You drive the " + best.getName().getString() + ". W and S drive, A and D turn, look to aim, click to fire. G or sneak to get out.");
            }));
            d.register(CommandManager.literal("unstick").executes(c -> { Unstick.free(c.getSource().getPlayerOrThrow(), true); return 1; }));
            d.register(CommandManager.literal("plan").executes(c -> { gg.dowcraft.apoc.plan.Plans.get().open(c.getSource().getPlayerOrThrow(), true); return 1; }));
            var talk = CommandManager.literal("talk").executes(c -> { if (talks(c.getSource().getPlayerOrThrow())) gg.dowcraft.apoc.ai.Talks.list(c.getSource().getPlayerOrThrow()); return 1; });
            for (String what : new String[] {"talk", "truce", "threaten", "deal", "refuse"}) talk.then(CommandManager.literal(what).then(CommandManager.argument("army", IntegerArgumentType.integer(0)).executes(c -> { if (talks(c.getSource().getPlayerOrThrow())) gg.dowcraft.apoc.ai.Talks.act(c.getSource().getPlayerOrThrow(), what, IntegerArgumentType.getInteger(c, "army"), -1); return 1; })));
            talk.then(CommandManager.literal("hire").then(CommandManager.argument("army", IntegerArgumentType.integer(0)).executes(c -> { if (talks(c.getSource().getPlayerOrThrow())) gg.dowcraft.apoc.ai.Talks.act(c.getSource().getPlayerOrThrow(), "hire", IntegerArgumentType.getInteger(c, "army"), -1); return 1; })
                .then(CommandManager.argument("against", IntegerArgumentType.integer(0)).executes(c -> { if (talks(c.getSource().getPlayerOrThrow())) gg.dowcraft.apoc.ai.Talks.act(c.getSource().getPlayerOrThrow(), "hire", IntegerArgumentType.getInteger(c, "army"), IntegerArgumentType.getInteger(c, "against")); return 1; }))));
            d.register(talk);
            d.register(CommandManager.literal("ai").executes(c -> { c.getSource().sendFeedback(() -> Text.literal(gg.dowcraft.apoc.ai.Oracle.state()).formatted(net.minecraft.util.Formatting.GOLD), false); for (String l : gg.dowcraft.apoc.ai.Commander.minds(gg.dowcraft.world.DowWorld.state(c.getSource().getServer()))) c.getSource().sendFeedback(() -> Text.literal(l), false); for (String l : gg.dowcraft.apoc.ai.Avatar.report()) c.getSource().sendFeedback(() -> Text.literal(l), false); return 1; }));
            d.register(CommandManager.literal("armies").executes(c -> { for (String l : gg.dowcraft.apoc.ai.Commander.report(gg.dowcraft.world.DowWorld.state(c.getSource().getServer()))) say(c, l); return 1; }));
            d.register(CommandManager.literal("aid").then(CommandManager.argument("requisition", IntegerArgumentType.integer(0)).then(CommandManager.argument("power", IntegerArgumentType.integer(0)).executes(c -> {
                var st = gg.dowcraft.world.DowWorld.state(c.getSource().getServer());
                var me = st.choices.get(c.getSource().getPlayerOrThrow().getUuid());
                return say(c, me == null ? "Choose your army first." : gg.dowcraft.apoc.ai.Commander.aid(st, me, IntegerArgumentType.getInteger(c, "requisition"), IntegerArgumentType.getInteger(c, "power")));
            }))));
            d.register(CommandManager.literal("trade").executes(c -> { Trade.tell(c.getSource().getPlayerOrThrow(), -1, ""); return 1; }).then(CommandManager.literal("accept").then(CommandManager.argument("number", IntegerArgumentType.integer(0)).executes(c -> { Trade.accept(c.getSource().getPlayerOrThrow(), IntegerArgumentType.getInteger(c, "number")); return 1; }))));
            d.register(CommandManager.literal("travel").executes(c -> { gg.dowcraft.apoc.plan.Plans.get().stops(c.getSource().getPlayerOrThrow()); return 1; }));
            d.register(CommandManager.literal("fortify")
                .executes(c -> say(c, Siege.fortify(c.getSource().getPlayerOrThrow(), false)))
                .then(CommandManager.literal("all").executes(c -> say(c, Siege.fortify(c.getSource().getPlayerOrThrow(), true)))));
            d.register(CommandManager.literal("rules")
                .executes(c -> { ApocNet.send(c.getSource().getPlayerOrThrow(), true); return 1; })
                .then(CommandManager.literal("list").executes(c -> {
                    for (RuleCatalog.Rule r : RuleCatalog.all().values()) if (!r.alwaysOn() && !RuleCatalog.hidden(r.id())) say(c, (Match.settings().rules.contains(r.id()) ? "[on] " : "") + r.kind().title + ": " + r.title() + " (" + r.id() + ")");
                    return 1;
                }))
                .then(CommandManager.literal("on").requires(ApocCommands::edit).then(CommandManager.argument("rule", StringArgumentType.word())
                    .suggests((c, b) -> CommandSource.suggestMatching(RuleCatalog.all().keySet().stream().filter(x -> !RuleCatalog.hidden(x)), b)).executes(c -> set(c, true))))
                .then(CommandManager.literal("off").requires(ApocCommands::edit).then(CommandManager.argument("rule", StringArgumentType.word())
                    .suggests((c, b) -> CommandSource.suggestMatching(Match.settings().rules, b)).executes(c -> set(c, false))))
                .then(CommandManager.literal("restart").requires(ApocCommands::edit).executes(c -> {
                    MatchSettings s = Match.settings().copy();
                    Match.choose(new MatchSettings());
                    Match.choose(s);
                    return say(c, "The match starts again.");
                }))
                .then(CommandManager.literal("button").then(CommandManager.argument("number", IntegerArgumentType.integer(1)).executes(c -> {
                    var s = Match.scar();
                    var b = s == null ? null : s.buttons.get(IntegerArgumentType.getInteger(c, "number"));
                    if (b == null) return say(c, "There is no such button.");
                    b.pressed = true;
                    return say(c, b.title.isBlank() ? "Pressed" : b.title);
                })))
                .then(CommandManager.literal("option").requires(ApocCommands::edit).then(CommandManager.argument("name", StringArgumentType.word())
                    .suggests((c, b) -> { for (WorldOption o : WorldOption.values()) b.suggest(o.name().toLowerCase()); return b.buildFuture(); })
                    .then(CommandManager.argument("value", DoubleArgumentType.doubleArg()).executes(c -> {
                        try {
                            WorldOption o = WorldOption.valueOf(StringArgumentType.getString(c, "name").toUpperCase());
                            MatchSettings s = Match.settings().copy();
                            s.set(o, DoubleArgumentType.getDouble(c, "value"));
                            Match.choose(s);
                            return say(c, o.title + ": " + o.show(s.get(o)));
                        } catch (IllegalArgumentException e) {
                            return say(c, "There is no option with that name.");
                        }
                    })))));
        });
    }

    private static int set(CommandContext<ServerCommandSource> c, boolean on) {
        RuleCatalog.Rule r = RuleCatalog.all().get(StringArgumentType.getString(c, "rule"));
        if (r == null) return say(c, "There is no rule with that name. /rules list shows them.");
        MatchSettings s = Match.settings().copy();
        if (on) s.rules.add(r.id()); else s.rules.remove(r.id());
        Match.choose(s);
        return say(c, r.title() + (on ? " is on." : " is off."));
    }
}
