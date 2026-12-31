package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.client.ApocClient;
import gg.dowcraft.apoc.client.RulesScreen;
import gg.dowcraft.client.ChooserScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds "Match rules" to the screen where you choose your army for a new world. */
@Mixin(ChooserScreen.class)
public abstract class ChooserScreenMixin extends Screen {
    @Shadow(remap = false) @Final private boolean newWorld;
    @Shadow(remap = false) private int step;
    @Shadow(remap = false) private String joinLeader;

    protected ChooserScreenMixin(Text t) { super(t); }

    /** Our own screen takes its place: it asks for the god or the kind of marines, and shows what UA says of each unit. */
    @Inject(method = "init", at = @At("HEAD"), cancellable = true)
    private void apoc$ours(CallbackInfo ci) {
        boolean fresh = newWorld;
        client.execute(() -> { if (client.currentScreen == (Object) this) client.setScreen(new gg.dowcraft.apoc.client.StartScreen(fresh)); });
        ci.cancel();
    }

    @Inject(method = "init", at = @At("RETURN"))
    private void apoc$rules(CallbackInfo ci) {
        if (!newWorld || step == 4 || ApocClient.setup) return;
        int n = ApocClient.next().rules.size();
        addDrawableChild(ButtonWidget.builder(Text.literal(n == 0 ? "Match rules" : "Match rules (" + n + ")").formatted(Formatting.GOLD), b -> client.setScreen(new RulesScreen(this, ApocClient.next(), true)))
                .dimensions(width - 118, height - 28, 110, 20).build());
    }

    /** The second armies are not races of their own to choose from. */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "init", at = @At(value = "INVOKE", target = "Lgg/dowcraft/DowData;factions()Ljava/util/List;", remap = false))
    private java.util.List<gg.dowcraft.DowData.Faction> apoc$once(java.util.List<gg.dowcraft.DowData.Faction> l) { return step == 4 || l.size() <= gg.dowcraft.apoc.files.Twins.races() ? l : l.subList(0, gg.dowcraft.apoc.files.Twins.races()); }

    @Inject(method = "send", at = @At("HEAD"), remap = false)
    private void apoc$send(CallbackInfo ci) {
        if (joinLeader == null && newWorld && !ApocClient.setup) ApocClient.send(ApocClient.next());
    }
}
