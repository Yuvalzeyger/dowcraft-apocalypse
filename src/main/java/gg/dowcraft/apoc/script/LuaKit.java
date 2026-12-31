package gg.dowcraft.apoc.script;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LoadState;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.compiler.LuaC;
import org.luaj.vm2.lib.BaseLib;
import org.luaj.vm2.lib.DebugLib;
import org.luaj.vm2.lib.PackageLib;
import org.luaj.vm2.lib.StringLib;
import org.luaj.vm2.lib.TableLib;
import org.luaj.vm2.lib.VarArgFunction;
import org.luaj.vm2.lib.jse.JseMathLib;

/** A closed Lua world for Relic's scripts: no files, no programs, no network, and a limit on how long one step may run. */
public final class LuaKit {
    /** Steps left before a script counts as stuck. Set before each call into Lua. */
    public static final long STEP_LIMIT = 60_000_000L;
    private static final ThreadLocal<long[]> steps = ThreadLocal.withInitial(() -> new long[]{Long.MAX_VALUE});
    /** Old Lua 5.0 loops: "for k, v in table do". */
    private static final Pattern OLD_LOOP = Pattern.compile("(\\bfor\\s+[\\w\\s,]+?\\s+in\\s+)(?!\\s*(?:pairs|ipairs|next|string\\.|table\\.|io\\.))([A-Za-z_][\\w.]*(?:\\[[^\\]\\n]*\\]|\\.\\w+)*)(\\s+do\\b)");

    private LuaKit() {}

    public static void budget(long n) {
        steps.get()[0] = n;
    }

    public static Globals plain() {
        Globals g = new Globals();
        g.load(new BaseLib());
        g.load(new PackageLib());
        g.load(new TableLib());
        g.load(new StringLib());
        g.load(new JseMathLib());
        g.load(new DebugLib() {
            @Override
            public void onInstruction(int pc, Varargs v, int top) {
                long[] left = steps.get();
                if (--left[0] < 0) {
                    left[0] = Long.MAX_VALUE;
                    throw new LuaError("the script ran for too long");
                }
            }

            @Override
            public void onCall(org.luaj.vm2.LuaFunction f) {}

            @Override
            public void onCall(org.luaj.vm2.LuaClosure c, Varargs varargs, LuaValue[] stack) {}

            @Override
            public void onReturn() {}

            @Override
            public String traceback(int level) { return ""; }
        });
        LoadState.install(g);
        LuaC.install(g);
        for (String s : new String[]{"debug", "package", "require", "dofile", "loadfile", "collectgarbage", "module"}) g.set(s, LuaValue.NIL);
        old(g);
        return g;
    }

    /** The parts of Lua 5.0 the scripts still use. */
    private static void old(Globals g) {
        LuaTable t = (LuaTable) g.get("table"), m = (LuaTable) g.get("math"), s = (LuaTable) g.get("string");
        t.set("getn", fn(a -> LuaValue.valueOf(getn(a.arg1()))));
        t.set("setn", fn(a -> LuaValue.NIL));
        t.set("foreach", fn(a -> {
            LuaTable tab = a.checktable(1);
            for (Varargs n = tab.next(LuaValue.NIL); !n.arg1().isnil(); n = tab.next(n.arg1())) {
                LuaValue r = a.arg(2).call(n.arg1(), n.arg(2));
                if (!r.isnil()) return r;
            }
            return LuaValue.NIL;
        }));
        t.set("foreachi", fn(a -> {
            LuaTable tab = a.checktable(1);
            for (int i = 1; i <= getn(tab); i++) {
                LuaValue r = a.arg(2).call(LuaValue.valueOf(i), tab.get(i));
                if (!r.isnil()) return r;
            }
            return LuaValue.NIL;
        }));
        m.set("mod", fn(a -> LuaValue.valueOf(a.checkdouble(1) % a.checkdouble(2))));
        s.set("gfind", s.get("gmatch"));
        LuaTable os = new LuaTable();
        os.set("clock", fn(a -> LuaValue.valueOf(System.nanoTime() / 1e9)));
        os.set("time", fn(a -> LuaValue.valueOf(System.currentTimeMillis() / 1000)));
        os.set("date", fn(a -> LuaValue.valueOf("")));
        g.set("os", os);
        g.set("gcinfo", fn(a -> LuaValue.valueOf(0)));
        g.set("getn", t.get("getn"));
        g.set("unpack", t.get("unpack"));
        g.set("_VERSION", LuaValue.valueOf("Lua 5.1")); // UA checks this
        LuaValue load = g.get("load");
        g.set("loadstring", fn(a -> load.invoke(a)));
    }

    /** Lua 5.0's table.getn: the "n" field if there is one, else the border. */
    static int getn(LuaValue v) {
        if (!v.istable()) return 0;
        LuaValue n = v.get("n");
        return n.isnumber() ? n.toint() : v.length();
    }

    public interface Fn { Varargs call(Varargs a); }

    public static VarArgFunction fn(Fn f) {
        return new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs a) {
                Varargs r = f.call(a);
                return r == null ? LuaValue.NONE : r;
            }
        };
    }

    public static LuaValue load(Globals g, String source, String name) {
        budget(STEP_LIMIT);
        String s = source.startsWith("\u00ef\u00bb\u00bf") ? source.substring(3) : source;
        Matcher m = OLD_LOOP.matcher(s);
        s = m.replaceAll(r -> Matcher.quoteReplacement(r.group(1) + "pairs(" + r.group(2) + ")" + r.group(3)));
        try {
            return g.load(new ByteArrayInputStream(s.getBytes(StandardCharsets.ISO_8859_1)), "@" + name, "t", g);
        } catch (LuaError e) {
            if (!String.valueOf(e.getMessage()).contains("nesting of [[")) throw e;
            // the old long-string rule: [[ inside [[ ]] was allowed
            s = Pattern.compile("\\[\\[([^\\]]*?)\\[\\[").matcher(s).replaceAll(r -> Matcher.quoteReplacement("[[" + r.group(1) + "[ ["));
            return g.load(new ByteArrayInputStream(s.getBytes(StandardCharsets.ISO_8859_1)), "@" + name, "t", g);
        }
    }
}
