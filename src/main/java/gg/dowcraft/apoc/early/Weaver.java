package gg.dowcraft.apoc.early;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** One comparison a mixin can't reach: "is this me?" in drawPlayer. PlayerModelMixin asks that question itself. */
public final class Weaver implements IMixinConfigPlugin {
    @Override public void onLoad(String p) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String t, String m) { return true; }
    @Override public void acceptTargets(Set<String> a, Set<String> b) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String t, ClassNode c, String m, IMixinInfo i) {
        if (!m.endsWith("PlayerModelMixin")) return;
        for (MethodNode n : c.methods) if (n.name.equals("drawPlayer")) for (AbstractInsnNode x = n.instructions.getFirst(); x != null; x = x.getNext())
            if (x.getOpcode() == Opcodes.IF_ACMPNE) { n.instructions.set(x, new InsnNode(Opcodes.POP2)); return; }
    }
    @Override public void postApply(String t, ClassNode c, String m, IMixinInfo i) {}
}
