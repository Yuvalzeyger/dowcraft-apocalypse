package gg.dowcraft.apoc.rules;

import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.script.LuaKit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaValue;

/** Every match rule in UA's folder and our own. What each one does here is written in rule_text.json, because UA's descriptions are about Dawn of War. */
public final class RuleCatalog {
    public enum Kind { WIN("Win rules"), SURVIVAL("Survival"), EMPIRE("Slow empire"), MODIFIER("Modifiers"), INCOME("Resources"), RESTRICTION("Restrictions"), AI("Enemy AI"), DEV("Developer");
        public final String title;
        Kind(String t) { title = t; }
    }

    public record Rule(String id, String path, Kind kind, String title, String description, String win, String lose, boolean exclusive, boolean victory, boolean alwaysOn, boolean addon) {}

    private static Map<String, Rule> rules;
    private static com.google.gson.JsonObject texts;

    private static com.google.gson.JsonObject own(String id) {
        if (texts == null) try (var in = RuleCatalog.class.getResourceAsStream("/rule_text.json")) {
            texts = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) { texts = new com.google.gson.JsonObject(); }
        return texts.has(id) ? texts.getAsJsonObject(id) : null;
    }

    private static String own(String id, String key, String other) { var o = own(id); return o != null && o.has(key) ? o.get(key).getAsString() : other; }

    /** Doubles, and rules that can't do anything in Minecraft: not offered, and not run. */
    public static boolean hidden(String id) { var o = own(id); return o != null && o.has("hide"); }
    /** "full" or "part". */
    public static String status(String id) { return own(id, "s", ""); }

    private RuleCatalog() {}

    public static synchronized Map<String, Rule> all() {
        if (rules != null) return rules;
        Map<String, Rule> out = new LinkedHashMap<>();
        List<Rule> found = new ArrayList<>();
        for (String f : UaFiles.list("scar/winconditions/")) {
            if (!f.endsWith("_local.lua")) continue;
            String id = f.substring("scar/winconditions/".length(), f.length() - "_local.lua".length());
            String script = "scar/winconditions/" + id + ".scar";
            if (id.contains("category") || id.contains("apex_ab_") || !UaFiles.exists(script)) continue;
            try {
                Globals g = LuaKit.plain();
                LuaKit.load(g, UaFiles.source(f), f).call();
                LuaValue l = g.get("Localization");
                if (!l.istable()) continue;
                String title = clean(l.get("title"));
                boolean victory = l.get("victory_condition").toboolean();
                found.add(new Rule(id, script, kind(id, title, victory), own(id, "title", pretty(title, id)) + (own(id, "tag", "").isEmpty() ? "" : " [" + own(id, "tag", "") + "]"), own(id, "text", clean(l.get("description"))), clean(l.get("win_message")), clean(l.get("lose_message")),
                        l.get("exclusive").toboolean(), victory, l.get("always_on").toboolean(), !id.startsWith("_") && isAddon(id)));
            } catch (Throwable e) {
                Apocalypse.LOG.warn("Rule {} has an unreadable description file: {}", id, e.getMessage());
            }
        }
        found.sort((a, b) -> a.kind() != b.kind() ? a.kind().compareTo(b.kind()) : a.title().compareToIgnoreCase(b.title()));
        for (Rule r : found) out.put(r.id(), r);
        rules = Collections.unmodifiableMap(out);
        return rules;
    }

    private static boolean isAddon(String id) {
        return id.startsWith("yy_") || id.startsWith("survival_") || id.startsWith("victorypoints") || id.startsWith("strategicobjectivemod") || id.equals("zombieapocalypse");
    }

    private static String clean(LuaValue v) {
        if (v.isnil()) return "";
        String s = UaFiles.text(v.tojstring()).trim();
        return s.replace("\\'", "'").replace("\\n", " ").replaceAll("\\s+", " ");
    }

    private static String pretty(String title, String id) {
        String t = title.replaceFirst("(?i)^\\[CCM\\]\\s*", "").replaceFirst("(?i)^(Win/lose|Addon|Restriction|Incomes|Dev|Core|Music-Addon|AI Addon):\\s*", "").replaceFirst("(?i)^\\[(Survival|Zombie)\\]\\s*", "").trim();
        return t.isEmpty() ? id : t;
    }

    private static Kind kind(String id, String title, boolean victory) {
        String t = title.toLowerCase(), i = id.toLowerCase();
        if (i.equals("civilian_slaughter") || i.equals("slow_build_an_empire") || i.equals("our_hold_the_line")) return Kind.WIN;
        if (i.equals("our_bounty") || i.equals("our_underdog")) return Kind.INCOME;
        if (i.startsWith("slow_")) return Kind.EMPIRE;
        if (i.startsWith("zzz_dev") || t.startsWith("dev:")) return Kind.DEV;
        if (t.contains("[survival]") || t.contains("[zombie]") || i.startsWith("survival_") || i.equals("_survival") || i.equals("_curse_of_disbelief")) return Kind.SURVIVAL;
        if (t.contains("restriction") || i.startsWith("yy_no") || i.startsWith("yy_restrict") || i.startsWith("zzz_restrict")) return Kind.RESTRICTION;
        if (i.startsWith("zzz_incomes") || i.startsWith("yy_handout") || i.contains("scarce_resources") || i.equals("yy_resourcedrain")) return Kind.INCOME;
        if (i.contains("apex") || i.contains("ai_addon") || i.startsWith("aa_addon_ai") || i.contains("aimapdb") || i.contains("custom_ai")) return Kind.AI;
        if (victory || t.startsWith("win/lose") || t.contains("] win")) return Kind.WIN;
        return Kind.MODIFIER;
    }
}
