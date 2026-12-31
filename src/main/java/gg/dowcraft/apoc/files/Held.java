package gg.dowcraft.apoc.files;

import gg.dowcraft.Sheets;
import gg.dowcraft.dow.Whm;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Which pieces of a UA soldier's model are the gun or the blade in his hands. */
public final class Held {
    private Held() {}

    public record Piece(String mesh, String bone, float size) {}

    /** The pieces that show with these animations, each with the bone that carries it and how long it is. */
    public static List<Piece> shown(Whm m, String vis) {
        List<Whm.Anim> layers = new ArrayList<>();
        for (String s : vis.split(",")) if (m.animNames().contains(s)) layers.add(m.anim(s));
        List<Piece> l = new ArrayList<>();
        for (Whm.Mesh k : m.meshes.values()) {
            boolean on = !m.turnedOn().contains(k.name);
            for (Whm.Anim a : layers) {
                float[] v = a.vis.get(k.name);
                if (v == null || v.length < 2) continue;
                if (v[v.length - 1] >= 0.5f) { on = true; break; }
                on = false;
            }
            if (!on || k.pos == null || k.pos.length < 9) continue;
            float[] lo = {9e9f, 9e9f, 9e9f}, hi = {-9e9f, -9e9f, -9e9f};
            for (int i = 0; i < k.pos.length; i++) { lo[i % 3] = Math.min(lo[i % 3], k.pos[i]); hi[i % 3] = Math.max(hi[i % 3], k.pos[i]); }
            l.add(new Piece(k.name, bone(m, k), Math.max(hi[0] - lo[0], Math.max(hi[1] - lo[1], hi[2] - lo[2]))));
        }
        return l;
    }

    private static List<Piece> every(Whm m) {
        List<Piece> l = new ArrayList<>();
        for (Whm.Mesh k : m.meshes.values()) {
            if (k.pos == null || k.pos.length < 9) continue;
            float[] lo = {9e9f, 9e9f, 9e9f}, hi = {-9e9f, -9e9f, -9e9f};
            for (int i = 0; i < k.pos.length; i++) { lo[i % 3] = Math.min(lo[i % 3], k.pos[i]); hi[i % 3] = Math.max(hi[i % 3], k.pos[i]); }
            l.add(new Piece(k.name, bone(m, k), Math.max(hi[0] - lo[0], Math.max(hi[1] - lo[1], hi[2] - lo[2]))));
        }
        return l;
    }

    /** The bone most of the piece hangs on. A piece with no weights sits on the bone of its own name. */
    private static String bone(Whm m, Whm.Mesh k) {
        if (k.weights == null || k.boneIdx == null || k.skinBones == null || k.skinBones.length == 0) return k.name;
        Map<Integer, Float> w = new java.util.HashMap<>();
        int per = k.weights.length / Math.max(1, k.vertexCount()), idx = k.boneIdx.length / Math.max(1, k.vertexCount());
        for (int v = 0; v < k.vertexCount(); v++) for (int i = 0; i < Math.min(per, idx); i++) {
            int b = k.boneIdx[v * idx + i] & 255;
            if (b < k.skinBones.length) w.merge(k.skinBones[b], k.weights[v * per + i], Float::sum);
        }
        int b = w.entrySet().stream().max(Comparator.comparingDouble(Map.Entry::getValue)).map(Map.Entry::getKey).orElse(-1);
        return b < 0 || b >= m.bones.size() ? k.name : m.bones.get(b).name + String.format(Locale.ROOT, "(%.2f)", w.get(b) / Math.max(1, k.vertexCount()));
    }

    private static final java.util.regex.Pattern BLADE = java.util.regex.Pattern.compile("sword|blade|axe|hammer|claw|fist|knife|knive|choppa|spear|staff|stave|scythe|glaive|whip|mace|club|lance|halberd|dagger|stiletto|crozius|eviscerator|repentia|cleaver|saw|kopesh|crook|force_weapon|teeth|harlequin_kiss|reaver|klaw");
    private static final java.util.regex.Pattern GUN = java.util.regex.Pattern.compile("gun|bolter|pistol|rifle|carab|carbine|cannon|canon(?!e)|launcher|flamer|melta|plasma|catapult|spinner|blaster|gauss|flayer|annihilator|tesla|splinter|shoota|slugga|burna|rokkit|rocket|culverin|caliver|graviton|autocannon|las(?!t)|shredder|deathmaster|(?<!el)bow|ballista|sniper|projector|missile_system");
    private static final java.util.regex.Pattern NOT = java.util.regex.Pattern.compile("holster|back_?pack|belt|cable|hose|shoulder|_pad|pad_|holder|shell|scabbard|sheath|rosarius|finder|jump|purity|ammo|skirt|torso|legs?_|sleeve|cyclone|backgrav|trophee|muzzle|flash$|_arm_|_cloth|hair|cape|body|head|helmet|glove|_hand_|^missionary$|smart_missile|upgrade_missles|shield");
    private static final java.util.regex.Pattern HEAD = java.util.regex.Pattern.compile("head|neck|jaw|face|skull|helmet|hat");
    private static final Map<String, String> found = new ConcurrentHashMap<>();

    /** The pieces to draw for the weapon in a player's hand, joined with "+", main piece first. Null when UA's model shows none. */
    public static String mesh(Whm m, String ebps, int up, boolean melee, List<Sheets.Upgrade> ups, String old) {
        if (m == null) return null;
        String s = found.computeIfAbsent(ebps + "|" + up + "|" + melee, k -> {
            try { String x = find(m, ebps, up, melee, ups, old); return x == null ? "" : x; }
            catch (RuntimeException e) { return ""; }
        });
        return s.isEmpty() ? null : s;
    }

    private static String find(Whm m, String ebps, int up, boolean melee, List<Sheets.Upgrade> ups, String old) {
        boolean mine = up >= 0 && up < ups.size() && ups.get(up).melee() == melee;
        UaUnits.Clips c = UaUnits.look(ebps, mine && !melee ? up : -1, mine && melee ? up : -1, ups);
        List<Piece> all = shown(m, c.vis() == null ? "-" : c.vis());
        // UA names no pieces to show for some heroes (the Guard General): then every piece of the model may be the weapon
        if (all.isEmpty()) all = every(m);
        String weapon = mine ? Blueprints.base(ups.get(up).weapon()) : UaUnits.firstWeapon(ebps, melee);
        Piece p = best(all, melee ? BLADE : GUN, melee ? GUN : BLADE, weapon);
        // a staff that shoots, or a rifle butt
        if (p == null && !melee) p = best(all, BLADE, NOT, weapon);
        if (p == null && old != null && m.meshes.containsKey(old) && (melee || !BLADE.matcher(old).find() || GUN.matcher(old).find())) return old;
        if (p == null && melee) for (String n : m.meshes.keySet()) if (n.contains("knife")) return n;
        if (p == null) p = best(all, GUN, NOT, weapon);
        if (p == null) return null;
        StringBuilder b = new StringBuilder(p.mesh());
        // a word on many pieces is the soldier's name, not the weapon's
        Map<String, Integer> often = new java.util.HashMap<>();
        for (Piece q : all) for (String t : new java.util.HashSet<>(List.of(q.mesh().toLowerCase(Locale.ROOT).split("_")))) often.merge(t, 1, Integer::sum);
        java.util.regex.Pattern same = GUN.matcher(p.mesh()).find() ? GUN : BLADE, other = same == GUN ? BLADE : GUN;
        String key = stem(p.mesh(), often);
        for (Piece q : all) if (q != p && !NOT.matcher(q.mesh()).find() && !twin(p.mesh(), q.mesh()) && !(other.matcher(q.mesh()).find() && !same.matcher(q.mesh()).find()) && q.mesh().toLowerCase(Locale.ROOT).contains(key)) b.append('+').append(q.mesh());
        return b.toString();
    }

    private static Piece best(List<Piece> l, java.util.regex.Pattern want, java.util.regex.Pattern less, String weapon) {
        Piece best = null;
        double most = 0;
        for (Piece p : l) {
            String n = p.mesh().toLowerCase(Locale.ROOT);
            if (NOT.matcher(n).find() || !want.matcher(n).find() || p.size() < 0.3f) continue;
            // a face with teeth, a hat with a badge: what hangs on the head is never in the hand
            if (p.bone() != null && HEAD.matcher(p.bone().toLowerCase(Locale.ROOT)).find()) continue;
            double v = 1 + p.size() * 0.1;
            for (String t : weapon.split("_")) if (t.length() > 2 && !t.equals("marine") && !t.equals("space") && n.contains(t)) v += 4 + t.length() * 0.2;
            if (less.matcher(n).find()) v -= 0.5;
            if (n.endsWith("_l") || n.endsWith("dual") || n.contains("_l_")) v -= 0.3;
            // drawn, plain and his own before sheathed, gilded and campaign extras
            if (n.contains("retract")) v -= 0.6;
            if (n.contains("gold")) v -= 0.2;
            if (n.startsWith("dxp3")) v -= 0.25;
            if (v > most) { most = v; best = p; }
        }
        return best;
    }

    /** Is this really a piece for that hand? A blade called bolter is not. */
    public static boolean fits(String mesh, boolean melee, String weapon) {
        if (mesh == null || mesh.length() < 2) return false;
        String n = mesh.toLowerCase(Locale.ROOT).replaceAll("\\+.*", "");
        boolean gun = GUN.matcher(n).find(), blade = BLADE.matcher(n).find();
        return melee ? blade || !gun || GUN.matcher(weapon).find() && !BLADE.matcher(weapon).find() || weapon.contains("rifle") : gun || !blade || weapon.contains("staff");
    }

    private static final List<String> KEYS = List.of("chainsword", "chainaxe", "power_sword", "power_fist", "power_axe", "manreaper", "man_reaper", "lightning_claw", "chain_fist", "thunder_hammer", "executioner", "choppa", "knife", "halberd", "stiletto", "bolt_pistol", "plasma_pistol", "shuriken_pistol", "splinter_pistol",
        "splinter_rifle", "destructor", "laspistol", "storm_bolter", "heavy_bolter", "bolter", "flamer", "melta", "plasma", "lascannon", "missile_launcher", "sword", "axe", "staff", "claw", "pistol", "rifle");

    /** The word that says what sort of weapon it is. */
    public static String key(String weapon) { for (String k : KEYS) if (weapon.contains(k)) return k; return ""; }

    private static final List<String> PLAIN = List.of("weapon", "marine", "chaos", "obj", "sb", "dw", "ms", "vis", "upgrade", "base", "top", "bottom", "blade", "attachment", "fingers", "teeth", "drum", "pump", "chamber", "rotor", "silencer", "chain", "power", "eldar", "dark", "nec", "lord", "mesh", "right", "left", "hand", "terminator");

    /** The word that names it: weapon_chainsword and chainsword_blade are both the chainsword. */
    private static String stem(String n, Map<String, Integer> often) {
        String best = "";
        for (String t : n.toLowerCase(Locale.ROOT).split("_")) { t = t.replaceAll("[0-9]+$", ""); if (!PLAIN.contains(t) && often.getOrDefault(t, 0) < 4 && t.length() > best.length()) best = t; }
        return best.isEmpty() ? n : best;
    }

    /** The same thing for the other hand. */
    private static boolean twin(String a, String b) {
        String x = a.replaceAll("(_?[lr]|_dual|_?[0-9]+)$", ""), y = b.replaceAll("(_?[lr]|_dual|_?[0-9]+)$", "");
        return x.equals(y);
    }
}
