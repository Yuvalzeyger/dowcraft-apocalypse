package gg.dowcraft.apoc.mixin;

import gg.dowcraft.client.DowModels;
import gg.dowcraft.dow.DowTex;
import gg.dowcraft.dow.Whm;
import java.util.Map;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = DowModels.class, remap = false)
public interface ModelCalls {
    @Invoker("textures")
    static Map<String, Identifier> textures(String path, Whm m, DowTex.Paint p) { throw new AssertionError(); }

    /** Where every bone is at this moment of a clip. */
    @Invoker("pose")
    static Matrix4f[] pose(Whm m, Whm.Anim a, float t) { throw new AssertionError(); }
}
