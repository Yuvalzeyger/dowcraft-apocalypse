package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.files.Borrow;
import gg.dowcraft.dow.Whm;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Whm.class, remap = false)
public abstract class WhmMixin implements Borrow.Holder {
    @Unique private Map<String, Whm.Anim> apoc$more;
    @Unique private Set<String> apoc$names;
    @Unique private boolean apoc$ua;

    @Override public void apoc$fromUa() { apoc$ua = true; }
    @Override public boolean apoc$isUa() { return apoc$ua; }

    @Override
    public void apoc$lend(Map<String, Whm.Anim> more) { apoc$more = more; apoc$names = null; }

    @Inject(method = "anim", at = @At("RETURN"), cancellable = true)
    private void apoc$anim(String name, CallbackInfoReturnable<Whm.Anim> cir) {
        if (cir.getReturnValue() == null && apoc$more != null) cir.setReturnValue(apoc$more.get(name));
    }

    @Inject(method = "animNames", at = @At("RETURN"), cancellable = true)
    private void apoc$names(CallbackInfoReturnable<Set<String>> cir) {
        if (apoc$more == null) return;
        if (apoc$names == null) { Set<String> s = new LinkedHashSet<>(cir.getReturnValue()); s.addAll(apoc$more.keySet()); apoc$names = s; }
        cir.setReturnValue(apoc$names);
    }
}
