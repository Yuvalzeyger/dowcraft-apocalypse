package gg.dowcraft.apoc.mixin;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.client.ApocClient;
import gg.dowcraft.apoc.client.HqEntries;
import gg.dowcraft.apoc.world.Materials;
import gg.dowcraft.client.HqScreen;
import gg.dowcraft.net.Payloads;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The building menu keeps its place after every click, shows what the rules forbid, and counts similar blocks as one. */
@Mixin(HqScreen.class)
public abstract class HqScreenMixin {
    @Unique private static int apoc$entity = -1, apoc$scroll;
    @Unique private static long apoc$seen;
    @Shadow(remap = false) private int scroll;
    @Shadow(remap = false) @Final private Payloads.OpenHq info;
    @Shadow(remap = false) @Final private Sheets.PartRow row;
    @Shadow(remap = false) @Final private List<Object> entries;
    @Shadow(remap = false) @Final private Map<String, Integer> store;

    /** The mod opens a new menu after each click. If the same building's menu was on screen a moment ago, go back to the same place. */
    @Inject(method = "<init>", at = @At("RETURN"))
    private void apoc$back(Payloads.OpenHq i, CallbackInfo ci) {
        if (i.entity() == apoc$entity && System.currentTimeMillis() - apoc$seen < 1500) scroll = apoc$scroll;
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void apoc$remember(DrawContext d, int x, int y, float t, CallbackInfo ci) {
        apoc$entity = info.entity();
        apoc$scroll = scroll;
        apoc$seen = System.currentTimeMillis();
    }

    /** UA's prices run into five figures; the mod left room for three. Long ones are drawn smaller. */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render", remap = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/DrawContext;drawTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;III)I"))
    private int apoc$long(net.minecraft.client.gui.DrawContext d, net.minecraft.client.font.TextRenderer f, net.minecraft.text.Text s, int x, int y, int c, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> was) {
        if (!s.getString().matches("\\d{4,}")) return was.call(d, f, s, x, y, c);
        float k = 18f / f.getWidth(s);
        d.getMatrices().push();
        d.getMatrices().translate(x, y + 4 * (1 - k), 0);
        d.getMatrices().scale(k, k, 1);
        int r = was.call(d, f, s, 0, 0, c);
        d.getMatrices().pop();
        return r;
    }

    /** The buttons that send workers out: in every match, not only in the mod's Survival. */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "build", at = @At(value = "FIELD", target = "Lgg/dowcraft/client/HqScreen;mult:F", ordinal = 0))
    private float apoc$workers(float was) { return 2; }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "render", remap = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/text/Text;literal(Ljava/lang/String;)Lnet/minecraft/text/MutableText;"))
    private net.minecraft.text.MutableText apoc$bones(net.minecraft.text.MutableText s) { return ApocClient.bones() && s.getString().startsWith("Requisition: ") ? net.minecraft.text.Text.literal(s.getString().replaceFirst("^Requisition: \\d+\\s+", "")) : s; }

    // ---- one section at a time, with tabs on the left

    @Unique private static final java.util.Map<String, String> apoc$section = new java.util.HashMap<>();
    @Unique private final List<Object> apoc$all = new java.util.ArrayList<>();
    @Unique private final java.util.Map<String, List<Object>> apoc$tabs = new java.util.LinkedHashMap<>();

    @Unique
    private static String apoc$tab(String heading) {
        String h = heading.replaceAll("[:(].*$", "").replace("Headquarters tier", "Tier").trim();
        return h.length() > 18 ? h.substring(0, 17) + "." : h;
    }

    @Unique private String apoc$key() { return row == null ? "" : row.id(); }

    @Unique
    private boolean apoc$wide() { return ((net.minecraft.client.gui.screen.Screen) (Object) this).width / 2 - 190 >= 84; }

    @Unique
    private void apoc$show() {
        if (apoc$all.isEmpty()) apoc$all.addAll(entries);
        entries.clear();
        String want = apoc$section.get(apoc$key());
        if (apoc$tabs.size() < 2 || !apoc$wide()) { entries.addAll(apoc$all); return; }
        if (want == null || !apoc$tabs.containsKey(want)) want = apoc$tabs.containsKey("Train") ? "Train" : apoc$tabs.keySet().iterator().next();
        entries.addAll(apoc$tabs.get(want));
    }

    @Inject(method = "build", at = @At("TAIL"), remap = false)
    private void apoc$sort(CallbackInfo ci) {
        // grenades and armour sets are the armoury's, not every research building's
        if (row != null && !gg.dowcraft.apoc.world.Launch.armoury(row)) entries.removeIf(e -> HqEntries.action(e) == 13 || HqEntries.action(e) == 14 || "Grenades".equals(HqEntries.heading(e)) || HqEntries.heading(e) != null && HqEntries.heading(e).startsWith("Your armour"));
        if (ApocClient.bones()) entries.removeIf(e -> HqEntries.action(e) == 11 && (HqEntries.arg(e) == 1 || HqEntries.arg(e) == 2));
        // workers: only what they have learned
        int step = Math.max(gg.dowcraft.apoc.client.PlanTool.steps(), gg.dowcraft.apoc.tech.Extra.level(gg.dowcraft.apoc.tech.Tech.mine, gg.dowcraft.apoc.tech.Extra.WORK));
        entries.removeIf(e -> HqEntries.action(e) == 15 && HqEntries.arg(e) > 0 && gg.dowcraft.apoc.world.Workers.need(HqEntries.arg(e)) > step);
        apoc$all.clear();
        apoc$tabs.clear();
        List<Object> now = null;
        for (Object e : entries) {
            String h = HqEntries.heading(e);
            if (h != null) apoc$tabs.put(apoc$tab(h), now = new java.util.ArrayList<>());
            if (now != null) now.add(e);
        }
        // what you can train now comes first, then what needs the least
        List<Object> t = apoc$tabs.get("Train");
        if (t != null && t.size() > 2) t.subList(1, t.size()).sort(java.util.Comparator.comparingInt(e -> HqEntries.enabled(e) ? 0 : HqEntries.sub(e).startsWith("Needs") ? 2 : 1));
        if (t != null) for (int i = 0, k = 0; i < entries.size(); i++) if (entries.get(i) == t.get(0)) { for (Object e : t) entries.set(i + k++, e); break; }
    }

    @Inject(method = "init", at = @At("HEAD"))
    private void apoc$pick(CallbackInfo ci) { apoc$show(); }

    @Inject(method = "init", at = @At("RETURN"))
    private void apoc$addTabs(CallbackInfo ci) {
        if (apoc$tabs.size() < 2 || !apoc$wide()) return;
        net.minecraft.client.gui.screen.Screen s = (net.minecraft.client.gui.screen.Screen) (Object) this;
        int right = s.width / 2 - 196, w = Math.min(110, right - 6), y = 36;
        String on = entries.isEmpty() || HqEntries.heading(entries.get(0)) == null ? "" : apoc$tab(HqEntries.heading(entries.get(0)));
        for (String k : apoc$tabs.keySet()) {
            var b = net.minecraft.client.gui.widget.ButtonWidget.builder(net.minecraft.text.Text.literal(k), q -> { apoc$section.put(apoc$key(), k); scroll = 0; ((ScreenAccess) s).apoc$init(); }).dimensions(right - w, y, w, 20).build();
            b.active = !k.equals(on);
            ((ScreenAccess) s).apoc$add(b);
            y += 22;
        }
    }

    @Inject(method = "build", at = @At("RETURN"), remap = false)
    private void apoc$forbid(CallbackInfo ci) {
        if (row != null) for (int i = 0; i < entries.size(); i++) {
            Object e = entries.get(i);
            int arg = HqEntries.arg(e);
            if (HqEntries.action(e) != 2 || arg < 0 || arg >= row.trains().size()) continue;
            Sheets.RoleRow r = DowData.roleRow(row.trains().get(arg));
            Sheets.VehicleRow v = DowData.vehicleRow(row.trains().get(arg));
            if (r == null && v == null) continue;
            double[] c = gg.dowcraft.apoc.tech.Stock.cost(r != null ? r.ebps() : v.ebps(), r != null ? Math.max(1, r.squadStart()) : 1, gg.dowcraft.client.DowCraftClient.myFaction), m = gg.dowcraft.apoc.tech.Stock.mine;
            StringBuilder t = new StringBuilder();
            boolean poor = false;
            for (int k = 0; k < 3; k++) if (c[k] > 0) { t.append((int) c[k]).append(' ').append(gg.dowcraft.apoc.tech.Stock.name(row.faction(), k)).append(" \u00b7 "); poor |= m[k] < c[k]; }
            if (!t.isEmpty()) entries.set(i, HqEntries.note(e, t.toString(), poor));
        }
        if (row == null || ApocClient.banned.isEmpty()) return;
        for (int i = 0; i < entries.size(); i++) {
            Object e = entries.get(i);
            int action = HqEntries.action(e), arg = HqEntries.arg(e);
            String id = null;
            if (action == 2 && arg >= 0 && arg < row.trains().size()) id = row.trains().get(arg);
            else if (action == 1 && arg >= 0 && arg < Sheets.PARTS.size()) id = Sheets.PARTS.get(arg).id();
            else if (action == 6) id = row.faction() + ".tier" + arg;
            if (id != null && ApocClient.banned.contains(id)) entries.set(i, HqEntries.forbid(e));
        }
        if (DowData.factions().isEmpty()) return;
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "missions", at = {@At(value = "INVOKE", target = "Lgg/dowcraft/Sheets$MissionRow;rewardReq()I"), @At(value = "INVOKE", target = "Lgg/dowcraft/Sheets$MissionRow;rewardPower()I")}, remap = false)
    private int apoc$reward(int n) { return Math.max(n > 0 ? 1 : 0, Math.round(n * 0.4f)) * Materials.COIN; }

    @Inject(method = "have", at = @At("RETURN"), cancellable = true, remap = false)
    private void apoc$similar(Item item, CallbackInfoReturnable<Integer> cir) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player != null && !c.player.isCreative() && (item == gg.dowcraft.DowCraft.REQUISITION || item == gg.dowcraft.DowCraft.POWER)) { cir.setReturnValue(cir.getReturnValue() + c.player.getInventory().count(item) * (Materials.COIN - 1)); return; }
        if (c.player == null || c.player.isCreative() || Materials.groupName(item) == null) return;
        Predicate<ItemStack> m = Materials.match(item);
        int n = cir.getReturnValue();
        for (var e : store.entrySet()) {
            Item have = Registries.ITEM.get(Identifier.of(e.getKey()));
            if (have != item && m.test(new ItemStack(have))) n += e.getValue();
        }
        for (int i = 0; i < c.player.getInventory().size(); i++) {
            ItemStack s = c.player.getInventory().getStack(i);
            if (!s.isEmpty() && !s.isOf(item) && m.test(s)) n += s.getCount();
        }
        cir.setReturnValue(n);
    }

    /** What this building can do on command in UA: its superweapon, its locators. */
    @Inject(method = "init", at = @At("RETURN"))
    private void apoc$launch(CallbackInfo ci) {
        if (row == null) return;
        net.minecraft.client.gui.screen.Screen s = (net.minecraft.client.gui.screen.Screen) (Object) this;
        java.util.List<gg.dowcraft.apoc.files.Ability> l = gg.dowcraft.apoc.world.Launch.list(row);
        for (int i = 0; i < l.size() && i < 8; i++) {
            int n = i;
            gg.dowcraft.apoc.files.Ability a = l.get(i);
            String help = String.join(" ", a.help()) + (a.aimed() || a.ground() ? " The war map opens: click where it lands." : "");
            ((ScreenAccess) s).apoc$add(net.minecraft.client.gui.widget.ButtonWidget.builder(net.minecraft.text.Text.literal((a.name().isBlank() ? a.id() : a.name()).replaceFirst("^(The Apocalypse )?Superweapon: ", "")), b -> { var c = net.minecraft.client.MinecraftClient.getInstance(); if (c.player == null) return; if (a.aimed() || a.ground()) gg.dowcraft.apoc.client.WarMap.launch(c, info.entity(), n, (a.name().isBlank() ? a.id() : a.name()).replaceFirst("^(The Apocalypse )?Superweapon: ", ""), a.radius()); else { c.player.networkHandler.sendChatCommand("launch " + info.entity() + " " + n); s.close(); } })
                    .dimensions(s.width - 206, 110 + i * 22, 200, 20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(net.minecraft.text.Text.literal(help))).build());
        }
    }

    /** What UA researches in this building. */
    @Inject(method = "init", at = @At("RETURN"))
    private void apoc$research(CallbackInfo ci) {
        if (row == null || gg.dowcraft.apoc.tech.Tech.of(row.faction()).stream().noneMatch(i -> i.at().contains(row.id()))) return;
        net.minecraft.client.gui.screen.Screen s = (net.minecraft.client.gui.screen.Screen) (Object) this;
        ((ScreenAccess) s).apoc$add(net.minecraft.client.gui.widget.ButtonWidget.builder(net.minecraft.text.Text.literal("Research"), b -> gg.dowcraft.apoc.client.ApocClient.research(row.id())).dimensions(s.width - 86, 6, 80, 20).build());
    }

    /** The board shows the story and today's offers, not every mission there is. */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "missions", at = @At(value = "FIELD", target = "Lgg/dowcraft/Sheets;MISSIONS:Ljava/util/List;", ordinal = 2), remap = false)
    private List<Sheets.MissionRow> apoc$board(List<Sheets.MissionRow> all) {
        java.util.Set<Integer> m = gg.dowcraft.apoc.world.Quests.mine;
        return m == null ? all.subList(0, Math.min(6, all.size())) : all.stream().filter(r -> m.contains(r.index())).toList();
    }

    /** Hover a row to read all of it. Units and buildings also show UA's own description. */
    @Inject(method = "render", at = @At("RETURN"))
    private void apoc$tip(DrawContext d, int mx, int my, float t, CallbackInfo ci) {
        net.minecraft.client.gui.screen.Screen s = (net.minecraft.client.gui.screen.Screen) (Object) this;
        int x = s.width / 2 - 190, i = (my - 34) / 30;
        if (mx < x || mx > x + 306 || my < 34 || (my - 34) % 30 > 27 || i >= Math.max(3, (s.height - 68) / 30) || scroll + i >= entries.size()) return;
        Object e = entries.get(scroll + i);
        if (HqEntries.heading(e) != null) return;
        var tr = MinecraftClient.getInstance().textRenderer;
        List<net.minecraft.text.OrderedText> l = new java.util.ArrayList<>(tr.wrapLines(net.minecraft.text.Text.literal(HqEntries.name(e)).formatted(net.minecraft.util.Formatting.GOLD), 240));
        String sub = HqEntries.sub(e);
        int head = l.size();
        List<String> help = List.of();
        int a = HqEntries.action(e), g = HqEntries.arg(e);
        String ebps = null;
        if (a == 2 && row != null && g >= 0 && g < row.trains().size()) {
            Sheets.RoleRow r = DowData.roleRow(row.trains().get(g));
            Sheets.VehicleRow v = DowData.vehicleRow(row.trains().get(g));
            ebps = r != null ? r.ebps() : v != null ? v.ebps() : null;
        } else if (a == 1 && g >= 0 && g < Sheets.PARTS.size()) ebps = Sheets.PARTS.get(g).ebps();
        if (ebps != null) help = gg.dowcraft.apoc.files.UaUnits.help(ebps);
        if (ebps != null && a == 0) {
            List<String> can = gg.dowcraft.apoc.files.Ability.active(ebps).stream().filter(q -> gg.dowcraft.apoc.kit.Cast.lock(q, gg.dowcraft.apoc.tech.Tech.mine, 6, z -> true) == null).map(gg.dowcraft.apoc.files.Ability::name).distinct().toList();
            List<String> not = gg.dowcraft.apoc.kit.Cast.later(gg.dowcraft.apoc.files.Ability.active(ebps), q -> gg.dowcraft.apoc.kit.Cast.lock(q, gg.dowcraft.apoc.tech.Tech.mine, 6, z -> true));
            if (!not.isEmpty()) { help = new java.util.ArrayList<>(help); help.add("Not yet: " + String.join(", ", not.subList(0, Math.min(5, not.size()))) + (not.size() > 5 ? " and more" : "")); }
            if (!can.isEmpty()) { help = new java.util.ArrayList<>(help); help.add("Abilities: " + String.join(", ", can)); }
        }
        for (String h : help) l.addAll(tr.wrapLines(net.minecraft.text.Text.literal(h).formatted(net.minecraft.util.Formatting.GRAY), 240));
        if (!sub.isEmpty()) for (String p : sub.split(" \u00b7 ")) l.addAll(tr.wrapLines(net.minecraft.text.Text.literal(p).formatted(p.startsWith("Needs") ? net.minecraft.util.Formatting.RED : net.minecraft.util.Formatting.WHITE), 240));
        if (l.size() == head || help.isEmpty() && tr.getWidth(sub) < 230) return;
        d.drawOrderedTooltip(tr, l, mx, my);
    }
}
