package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaUnits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Names without UA's notes to itself, and none twice. */
public final class NamesMixin {
    private NamesMixin() {}

    @Mixin(value = DowData.Role.class, remap = false)
    public abstract static class Role {
        @ModifyReturnValue(method = "name", at = @At("RETURN"))
        private String apoc$name(String n) { return UaUnits.neat(n, Blueprints.base(((DowData.Role) (Object) this).row().ebps())); }
    }

    @Mixin(value = DowData.Vehicle.class, remap = false)
    public abstract static class Vehicle {
        @ModifyReturnValue(method = "name", at = @At("RETURN"))
        private String apoc$name(String n) { return UaUnits.neat(n, Blueprints.base(((DowData.Vehicle) (Object) this).row().ebps())); }
    }

    @Mixin(value = DowData.Part.class, remap = false)
    public abstract static class Part {
        @ModifyReturnValue(method = "name", at = @At("RETURN"))
        private String apoc$name(String n) { return UaUnits.neat(n, Blueprints.base(((DowData.Part) (Object) this).row().ebps())); }
    }
}
