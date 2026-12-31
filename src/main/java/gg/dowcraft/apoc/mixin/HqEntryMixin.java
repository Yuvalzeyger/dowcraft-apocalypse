package gg.dowcraft.apoc.mixin;

import java.util.regex.Pattern;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The Headquarters screen counts a fresh base as tier 1. UA calls that no tier yet, and counts the upgrades I to V. */
@Mixin(targets = "gg.dowcraft.client.HqScreen$Entry")
public abstract class HqEntryMixin {
    @Unique private static final Pattern apoc$TIER = Pattern.compile("^(Headquarters tier: Tier |Headquarters tier: |Unlocks tier |Tier )(\\d)");

    @Unique private static final Pattern apoc$COINS = Pattern.compile("Withdraw (\\d+) (Requisition|Power)");

    @Unique
    private static String apoc$fix(String s) {
        if (s == null) return null;
        if (s.equals("For loading turrets or crafting")) s = "For crafting things at the crafting table";
        if (gg.dowcraft.apoc.client.ApocClient.bones()) { s = s.replaceFirst("^Bank: Requisition \\d+ . ", "Bank: "); if (s.startsWith("The Requisition and Power in your")) s = "The Power in your inventory goes to the bank"; }
        if (s.equals("Headquarters tier: Tier 1") || s.equals("Headquarters tier: 1")) return "Headquarters tier: none yet";
        var w = apoc$COINS.matcher(s);
        if (w.matches()) return "Take out " + Integer.parseInt(w.group(1)) * 20 + " " + w.group(2) + " as " + w.group(1) + " coins";
        var m = apoc$TIER.matcher(s);
        return m.find() ? m.group(1) + (Integer.parseInt(m.group(2)) - 1) + s.substring(m.end()) : s;
    }

    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 0) private static String apoc$heading(String s) { return apoc$fix(s); }
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 1) private static String apoc$name(String s) { return apoc$fix(s); }
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 2) private static String apoc$sub(String s) { return apoc$fix(s); }
}
