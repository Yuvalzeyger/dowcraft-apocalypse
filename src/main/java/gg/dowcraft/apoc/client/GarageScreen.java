package gg.dowcraft.apoc.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;

/** Sneak and right-click your own transport or support vehicle. */
final class GarageScreen extends Screen {
    private final NbtCompound n;
    private int row, col, first;

    GarageScreen(NbtCompound n) { super(Text.literal(n.getString("name"))); this.n = n; }

    private void button(String name, String what, int page, String tip, boolean on) {
        ButtonWidget b = ButtonWidget.builder(Text.literal(name), q -> { NbtCompound o = PlanTool.order("garage"); o.putUuid("id", n.getUuid("id")); o.putString("what", what); o.putInt("page", page); PlanTool.ask(o); }).dimensions(n.getBoolean("support") && n.getInt("all") > 0 ? width / 2 + (col == 0 ? -224 : 4) : width / 2 - 110, height / 2 - 46 + row++ * 22, 220, 20).tooltip(Tooltip.of(Text.literal(tip))).build();
        b.active = on;
        addDrawableChild(b);
    }

    @Override
    protected void init() {
        row = 0;
        col = 0;
        int all = n.getInt("all"), used = n.getInt("used"), chests = n.getInt("chests"), drops = n.getInt("droppers");
        button("Drive it yourself", "drive", 0, "You take the controls: W and S drive, A and D turn, look to aim, click to fire. G or sneak to get out.", true);
        if (n.getInt("gunsMost") > 0) button(n.getInt("guns") >= n.getInt("gunsMost") ? "Weapons: fully upgraded" : "Upgrade weapons " + (n.getInt("guns") + 1) + "/" + n.getInt("gunsMost") + " (" + n.getInt("gunsReq") + " Req, " + n.getInt("gunsPow") + " Power)", "arm", 0, "Its next set of weapons, at UA's price: " + n.getString("gunsNext") + ".", n.getInt("guns") < n.getInt("gunsMost"));
        if (n.getBoolean("dozer")) button(n.getBoolean("dozing") ? "Dozer blade: down (raise it)" : "Dozer blade: up (lower it)", "dozer", 0, "With the blade down it levels everything it drives through, at the height of its tracks: earth, stone, trees, walls. Not bedrock, chests or Dawn of War buildings.", true);
        if (all > 0) {
            for (int i = 0; i < Math.min(3, (chests + 1) / 2); i++) button(chests > 2 ? "Open cargo " + (i + 1) : "Open cargo", "open", i, "What this vehicle carries. It drops everything if it is destroyed.", true);
            button("Swap a squad space for a chest", "chest", 0, "Uses a chest from your pockets and one free squad space. You can do it again until the whole vehicle is a cargo hauler.", used + chests + drops < all && n.getInt("have") > 0);
            if (chests > 0) button("Take a chest out", "unchest", 0, "Frees the space for a squad again. The last chest has to be empty.", true);
            button("Swap a squad space for a dropper" + (drops > 0 ? " (" + drops + ")" : ""), "dropper", 0, "Uses a dropper from your pockets and one free squad space. The vehicle then throws splash and lingering potions from its chests: harmful ones at enemies, the rest at friends who need them. Each dropper more makes it throw faster.", used + chests + drops < all && n.getInt("haveDrop") > 0);
            if (drops > 0) button("Take a dropper out", "undropper", 0, "Frees the space for a squad again.", true);
            button("Everyone out", "out", 0, "All squads aboard get out here.", used > 0);
        }
        first = row;
        boolean two = n.getBoolean("support");
        if (two) {
            // the second column: what makes it a support vehicle
            col = 1; row = 0;
            button("Workbench", "bench", 0, "Craft here. Support vehicles also feed you, close your wounds, mend what you hold and wear, and pick up items nearby if they carry a chest.", true);
            button(n.getBoolean("camp") ? "Stop using it as a camp" : "Use it as a camp", "camp", 0, "If you fall, you come back at this vehicle instead of your Headquarters, with half your health and weak for ten seconds.", true);
            button("Wall with firing slits (4 Req)", "wall", 0, "Nine blocks wide and three high, four blocks in front of you, across the way you look. Uses solid blocks from its chests, then from your pockets.", true);
            button("Low cover (2 Req)", "cover", 0, "A long, low line to crouch behind, eleven blocks wide.", true);
            button("Small fort (9 Req)", "fort", 0, "Four walls with firing slits, nine blocks each way, open on your side.", true);
            row = Math.max(row, first);
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height / 2 - 40 + row * 22, 100, 20).build());
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        int all = n.getInt("all");
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, height / 2 - 78, 0xFFAA00);
        if (all > 0) {
            int used = n.getInt("used"), chests = n.getInt("chests"), w = Math.min(18, 200 / all), x = width / 2 - w * all / 2;
            d.drawCenteredTextWithShadow(textRenderer, used + " squad spaces taken, " + chests + (chests == 1 ? " chest, " : " chests, ") + (all - used - chests) + " free", width / 2, height / 2 - 66, 0xC0C0C0);
            for (int i = 0; i < all; i++) d.fill(x + i * w, height / 2 - 56, x + i * w + w - 2, height / 2 - 50, i < used ? 0xFF50C050 : i < used + chests ? 0xFFB07830 : 0xFF404040);
        } else d.drawCenteredTextWithShadow(textRenderer, "Support vehicle", width / 2, height / 2 - 66, 0xC0C0C0);
    }
}
