package gg.dowcraft.apoc.mixin;

import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Screen.class)
public interface ScreenAccess {
    @Invoker("init") void apoc$init();
    @Invoker("addDrawableChild") Element apoc$add(Element e);
}
