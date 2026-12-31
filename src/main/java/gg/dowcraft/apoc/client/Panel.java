package gg.dowcraft.apoc.client;

import gg.dowcraft.client.DowCraftClient;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

/** Goals, scores, army limits and training, at the right edge under the mod's own bank. */
public final class Panel {
    private Panel() {}

    private static net.minecraft.entity.LivingEntity aim;
    private static long aimed, looked;

    private static int seen = -1, men;
    private static long seenAt, askedAt;
    private static boolean has, broken;
    private static float morale;

    /** The server's word on the one in your sights. */
    static void look(net.minecraft.nbt.NbtCompound n) { seen = n.getInt("id"); has = n.getBoolean("has"); broken = n.getBoolean("broken"); morale = n.getFloat("morale"); men = n.getInt("men"); seenAt = System.currentTimeMillis(); }

    /** Name and health of whatever is in your sights, at the top of the screen. */
    private static void target(DrawContext d, MinecraftClient c) {
        if (!ApocClient.settings.on(gg.dowcraft.apoc.rules.WorldOption.ENEMY_HP)) return;
        long now = System.currentTimeMillis();
        if (now - looked > 100) {
            looked = now;
            var from = c.player.getEyePos();
            var way = c.player.getRotationVec(1).multiply(64);
            var h = net.minecraft.entity.projectile.ProjectileUtil.raycast(c.player, from, from.add(way), c.player.getBoundingBox().stretch(way).expand(2), e -> e instanceof net.minecraft.entity.LivingEntity l && l.isAlive() && !l.isInvisibleTo(c.player), 64 * 64);
            if (h != null && h.getEntity() instanceof net.minecraft.entity.LivingEntity l && c.player.canSee(l)) { aim = l; aimed = now; }
        }
        if (aim == null || now - aimed > 1500 || !aim.isAlive()) return;
        boolean man = aim instanceof gg.dowcraft.entity.WarriorEntity, known = man && seen == aim.getId() && now - seenAt < 1500;
        if (man && now - askedAt > (known ? 500 : 250)) { askedAt = now; var o = PlanTool.order("look"); o.putInt("id", aim.getId()); PlanTool.ask(o); }
        boolean heart = known && has;
        String n = aim.getName().getString() + (known && men > 1 ? " x" + men : ""), hp = (int) Math.ceil(aim.getHealth()) + " / " + (int) Math.ceil(aim.getMaxHealth());
        int w = Math.max(110, Math.max(c.textRenderer.getWidth(n), c.textRenderer.getWidth(hp)) + 12), x = d.getScaledWindowWidth() / 2 - w / 2;
        float part = Math.max(0, Math.min(1, aim.getHealth() / Math.max(1, aim.getMaxHealth())));
        d.fill(x, 4, x + w, heart ? 41 : 30, 0x90000000);
        d.drawCenteredTextWithShadow(c.textRenderer, n, x + w / 2, 7, 0xFFFFFF);
        d.fill(x + 4, 18, x + w - 4, 27, 0xFF301010);
        d.fill(x + 4, 18, x + 4 + (int) ((w - 8) * part), 27, part > 0.5f ? 0xFF3C9A40 : part > 0.25f ? 0xFFB08020 : 0xFFB03020);
        d.drawCenteredTextWithShadow(c.textRenderer, hp, x + w / 2, 19, 0xF0F0F0);
        if (!heart) return;
        d.fill(x + 4, 29, x + w - 4, 38, 0xFF101830);
        d.fill(x + 4, 29, x + 4 + (int) ((w - 8) * Math.max(0, Math.min(1, morale))), 38, broken ? 0xFFB03020 : 0xFF4070C0);
        d.drawCenteredTextWithShadow(c.textRenderer, broken ? "Broken" : "Morale " + Math.round(morale * 100) + "%", x + w / 2, 30, 0xF0F0F0);
    }

    public static void draw(DrawContext d, RenderTickCounter t) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null || c.options.hudHidden || !ApocClient.showPanel || c.getDebugHud().shouldShowDebugHud() || DowCraftClient.myFaction < 0) return;
        target(d, c);
        TextRenderer f = c.textRenderer;
        int w = d.getScaledWindowWidth(), wide = Math.min(170, w / 3), y = 28;
        if (ApocClient.reqRate + ApocClient.powRate > 0) {
            String a = "+" + ApocClient.reqRate, b = "+" + ApocClient.powRate, m = " a minute";
            boolean bones = ApocClient.reqRate == 0;
            int x = w - 6 - f.getWidth(m);
            d.fill(x - 14 - f.getWidth(b) - (bones ? 0 : 8 + f.getWidth(a)), y - 2, w - 2, y + 10, 0x88000000);
            d.drawTextWithShadow(f, m, x, y, 0xA0A0A0);
            x -= f.getWidth(b); d.drawTextWithShadow(f, b, x, y, 0x60E070);
            if (!bones) { x -= 8 + f.getWidth(a); d.drawTextWithShadow(f, a, x, y, 0xE0C050); }
            y += 13;
        }
        // Orks count their boyz, not their mobs
        if (ApocClient.squads >= 0 && ApocClient.squadCap < 900) {
            boolean full = ApocClient.squads >= ApocClient.squadCap, vfull = ApocClient.vehicles >= ApocClient.vehicleCap;
            String a = "Squads " + ApocClient.squads + "/" + ApocClient.squadCap, b = "Vehicles " + ApocClient.vehicles + "/" + ApocClient.vehicleCap;
            int bx = w - 6 - f.getWidth(b), ax = bx - 8 - f.getWidth(a);
            d.fill(ax - 3, y - 2, w - 2, y + 10, 0x88000000);
            d.drawTextWithShadow(f, a, ax, y, full ? 0xFF8060 : 0xD0D0D0);
            d.drawTextWithShadow(f, b, bx, y, vfull ? 0xFF8060 : 0xD0D0D0);
            y += 15;
        }
        y = lines(d, f, w, wide, y, gg.dowcraft.apoc.tech.Stock.lines());
        int[] boyz = gg.dowcraft.apoc.tech.Stock.waaagh();
        if (boyz != null) {
            int most = boyz[boyz.length - 1], bw = Math.min(130, wide), bx = w - 6 - bw, next = 0;
            for (int i = boyz.length - 1; i > 0; i--) if (boyz[i] > boyz[0]) next = boyz[i];
            y -= 3;
            d.fill(bx - 3, y - 2, w - 2, y + 20, 0x88000000);
            d.drawTextWithShadow(f, "Waaagh!", bx, y, 0x70E040);
            String s = next > 0 ? "next at " + next : "full";
            d.drawTextWithShadow(f, s, w - 6 - f.getWidth(s), y, 0xC0C0C0);
            d.fill(bx, y + 10, bx + bw, y + 17, 0xFF202810);
            d.fill(bx, y + 10, bx + (int) (bw * Math.min(1f, boyz[0] / (float) most)), y + 17, 0xFF4FA820);
            for (int i = 1; i < boyz.length; i++) { int k = bx + (int) ((bw - 1) * (boyz[i] / (float) most)); d.fill(k, y + 10, k + 1, y + 17, boyz[0] >= boyz[i] ? 0xFFE0FFC0 : 0xFFFFD040); }
            y += 25;
        }
        y = lines(d, f, w, wide, y, ApocClient.training.stream().map(s -> {
            int cut = s.lastIndexOf('|');
            return "~" + s.substring(0, cut) + "  " + s.substring(cut + 1) + " s";
        }).toList());
        lines(d, f, w, wide, y, ApocClient.panel);
    }

    private static int lines(DrawContext d, TextRenderer f, int w, int wide, int y, List<String> l) {
        if (l.isEmpty()) return y;
        int top = y, bottom = d.getScaledWindowHeight() - 70;
        java.util.List<Object[]> rows = new java.util.ArrayList<>();
        for (String s : l) {
            char k = s.charAt(0);
            int colour = k == '+' ? 0x70E070 : k == 'x' ? 0xFF6060 : k == '=' ? 0xFFD860 : k == '~' ? 0xA0D8FF : 0xFFFFFF;
            String text = (k == '+' ? "\u2714 " : k == 'x' ? "\u2716 " : k == 'o' ? "\u2022 " : "") + s.substring(1);
            for (OrderedText o : f.wrapLines(Text.literal(text), wide)) rows.add(new Object[]{o, colour});
        }
        int max = 0;
        for (Object[] r : rows) max = Math.max(max, f.getWidth((OrderedText) r[0]));
        int n = Math.min(rows.size(), Math.max(0, (bottom - y) / 10));
        if (n == 0) return y;
        d.fill(w - max - 9, top - 2, w - 2, top + n * 10, 0x88000000);
        for (int i = 0; i < n; i++) d.drawTextWithShadow(f, (OrderedText) rows.get(i)[0], w - max - 6, top + i * 10, (int) rows.get(i)[1]);
        return top + n * 10 + 5;
    }
}
