package gg.dowcraft.apoc.files;

import gg.dowcraft.apoc.Apocalypse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Relic's animation trees (.whe). They say which animations play, and which parts of a model show, for a given state: this weapon in hand,
 * walking, firing. Playing the same tree gives the look the unit has in UA.
 */
public final class Whe {
    private record Test(int type, String var, int op, Object value, Object normal) {}
    private record Branch(String name, int kind, String test) {}

    private final Map<String, Test> tests = new HashMap<>();
    private final Map<String, List<String>> conditions = new HashMap<>();
    /** Animations that play together, or motions to choose from. */
    private final Map<String, List<String>> plays = new HashMap<>(), chooses = new HashMap<>();
    private final Map<String, List<Branch>> tree = new HashMap<>();

    /** Animations that live in another model's file: name to { model, its name there }. */
    public final Map<String, String[]> borrowed = new HashMap<>();
    private String folder = "";

    private static final Map<String, Optional<Whe>> known = new ConcurrentHashMap<>();

    /** The tree that belongs to a model, or null. */
    public static Whe of(String whm) {
        return known.computeIfAbsent(whm, k -> {
            byte[] b = UaFiles.own(k.replaceAll("\\.whm$", ".whe"));
            if (b == null) return Optional.empty();
            try {
                return Optional.of(new Whe(b));
            } catch (RuntimeException e) {
                Apocalypse.LOG.warn("Can't read the animations of {}: {}", k, e.toString());
                return Optional.empty();
            }
        }).orElse(null);
    }

    private Whe(byte[] b) { walk(ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN), 24, b.length); }

    private static String text(ByteBuffer b, int n) {
        byte[] s = new byte[n];
        b.get(s);
        int end = n;
        while (end > 0 && s[end - 1] == 0) end--;
        return new String(s, 0, end, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
    }

    private static String str(ByteBuffer b) { return text(b, b.getInt()); }

    private void walk(ByteBuffer b, int from, int to) {
        int p = from;
        while (p + 20 <= to) {
            b.position(p);
            byte[] t = new byte[8];
            b.get(t);
            String kind = new String(t, 0, 4, StandardCharsets.ISO_8859_1), type = new String(t, 4, 4, StandardCharsets.ISO_8859_1);
            if (!kind.equals("DATA") && !kind.equals("FOLD")) return;
            b.getInt();
            int size = b.getInt(), nl = b.getInt();
            String name = text(b, nl);
            int at = b.position();
            if (kind.equals("FOLD")) { folder = type.equals("ANIM") ? name : ""; walk(b, at, at + size); }
            else switch (type) {
                case "CLAS" -> {
                    int ty = b.getInt();
                    String var = str(b);
                    int op = b.getInt();
                    tests.put(name, new Test(ty, var, op, ty == 2 ? str(b) : ty == 1 ? (Object) (float) b.get() : (Object) b.getFloat(), ty == 2 ? str(b) : ty == 1 ? (Object) (float) b.get() : (Object) b.getFloat()));
                }
                case "XREF" -> {
                    String m = str(b).replace('\\', '/'), a = str(b);
                    borrowed.put(folder.isEmpty() ? a : folder, new String[] {m.endsWith(".whm") ? m : m + ".whm", a});
                }
                case "COND" -> {
                    List<String> l = new ArrayList<>();
                    for (int n = b.getInt(); n > 0; n--) l.add(str(b));
                    conditions.put(name, l);
                }
                case "MTON" -> {
                    List<String> l = new ArrayList<>();
                    int n = b.getInt();
                    if (n > 0) { while (n-- > 0) l.add(str(b)); plays.put(name, l); }
                    else { for (n = b.getInt(); n > 0; n--) { l.add(str(b)); b.getFloat(); } chooses.put(name, l); }
                }
                case "ACTS" -> {
                    for (int n = b.getInt(); n > 0; n--) {
                        String node = str(b);
                        List<Branch> l = new ArrayList<>();
                        for (int part = 0; part < 2; part++) for (int k = b.getInt(); k > 0; k--) {
                            String c = str(b);
                            int ty = b.getInt();
                            l.add(new Branch(c, ty, ty < 2 ? str(b) : null));
                        }
                        tree.put(node, l);
                    }
                }
                default -> {}
            }
            p = at + size;
        }
    }

    // ---- playing it

    private boolean test(String name, Map<String, Object> state) {
        Test t = tests.get(name);
        if (t == null) return false;
        Object v = state.getOrDefault(t.var, t.normal);
        if (t.type == 2) return v.toString().equalsIgnoreCase(t.value.toString()) == (t.op == 0);
        if (!(v instanceof Number n)) return false;
        float x = n.floatValue(), y = (Float) t.value;
        return switch (t.op) { case 0 -> x == y; case 1 -> x != y; case 2 -> x < y; case 3 -> x <= y; case 4 -> x > y; default -> x >= y; };
    }

    private boolean holds(String c, Map<String, Object> state) {
        List<String> l = conditions.get(c);
        if (l == null) return test(c, state);
        for (String s : l) if (!test(s, state)) return false;
        return true;
    }

    public boolean has(String action) { return tree.containsKey(action.toLowerCase(Locale.ROOT)); }

    /** Every animation that is on in this state, in order. */
    public List<String> play(String action, Map<String, Object> state) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        node(action.toLowerCase(Locale.ROOT), state, out, new ArrayList<>());
        return new ArrayList<>(out);
    }

    private void node(String n, Map<String, Object> state, LinkedHashSet<String> out, List<String> path) {
        List<Branch> l = tree.get(n);
        if (l == null || path.size() > 14) { motion(n, out, 0); return; }
        path.add(n);
        boolean done = false;
        for (Branch b : l) {
            boolean go = switch (b.kind) {
                case 0 -> done = holds(b.test, state);
                case 1 -> !done && (done = holds(b.test, state));
                case 2 -> { boolean g = !done; done = false; yield g; }
                default -> true;
            };
            if (!go) continue;
            // a step named like the node it is in is the animation itself
            if (path.contains(b.name) || !tree.containsKey(b.name)) motion(b.name, out, 0);
            else node(b.name, state, out, path);
        }
        path.remove(path.size() - 1);
    }

    private void motion(String n, LinkedHashSet<String> out, int depth) {
        List<String> p = plays.get(n), c = chooses.get(n);
        if (p != null) out.addAll(p);
        else if (c != null && !c.isEmpty() && depth < 6) motion(c.get(0), out, depth + 1);
    }

    /** Names of the parts of the tree, to see what a model can do. */
    public java.util.Set<String> actions() { return tree.keySet(); }

    /** Every value this variable is compared with. */
    public List<String> values(String var) {
        List<String> l = new ArrayList<>();
        for (Test t : tests.values()) if (t.type == 2 && t.var.equals(var.toLowerCase(Locale.ROOT)) && t.op == 0) l.add(t.value.toString());
        return l;
    }
}
