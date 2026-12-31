package apoc;

import com.google.gson.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** Sets which blocks everything costs. The mod writes the list of what there is; we write only what was changed, and a running game takes it over within two seconds. */
public final class CostEditor {
    static final Color BACK = Launcher.BACK, CARD = Launcher.CARD, LINE = Launcher.LINE, TEXT = Launcher.TEXT, SOFT = Launcher.SOFT, BRASS = Launcher.BRASS, HOVER = Launcher.HOVER;
    static final Map<String, String> KINDS = new LinkedHashMap<>();
    static { KINDS.put("tier", "Tier"); KINDS.put("building", "Building"); KINDS.put("squad", "Squad"); KINDS.put("vehicle", "Vehicle"); KINDS.put("research", "Research"); KINDS.put("post", "Post add-on"); KINDS.put("wargear", "Wargear"); }

    record Item(String id, String race, String kind, String name, long req, long pow, Map<String, Integer> normal) {}
    record Block(String id, String name, String group) { String shown() { return name; } }

    final Path file, listFile;
    final List<Item> items = new ArrayList<>();
    final Map<String, String> races = new LinkedHashMap<>();
    final Map<String, Block> blocks = new LinkedHashMap<>();
    /** Only what differs from the mod's own prices. */
    Map<String, Map<String, Integer>> own = new TreeMap<>();
    Map<String, Map<String, Integer>> saved = new TreeMap<>();
    /** Squads and vehicles whose blocks were only swapped or multiplied: they still cost blocks only when the rule includes them. */
    Set<String> follow = new TreeSet<>(), savedFollow = new TreeSet<>();
    /** Requisition and Power, where he changed them. */
    Map<String, List<Long>> money = new TreeMap<>(), savedMoney = new TreeMap<>();
    record State(Map<String, Map<String, Integer>> own, Set<String> follow, Map<String, List<Long>> money) {}
    final Deque<State> undo = new ArrayDeque<>();
    String times = "1";
    int blockRule = 1;

    final JFrame frame = new JFrame("Cost Editor");
    final JComboBox<String> race, kind = Launcher.combo("Everything");
    final JTextField search = Launcher.field("");
    final Launcher.Switch only = new Launcher.Switch(false);
    final JPanel side = new JPanel();
    final JLabel status = Launcher.label(" ", Launcher.BODY, SOFT);
    final List<Item> shown = new ArrayList<>();
    JButton save, back;

    final AbstractTableModel model = new AbstractTableModel() {
        final String[] cols = {"Name", "Race", "Kind", "Requisition + Power", "Blocks"};
        @Override public int getRowCount() { return shown.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Object getValueAt(int r, int c) {
            Item i = shown.get(r);
            return switch (c) { case 0 -> i.name; case 1 -> races.getOrDefault(i.race, i.race); case 2 -> KINDS.getOrDefault(i.kind, i.kind); case 3 -> coin(i, 0) + " + " + coin(i, 1); default -> words(cost(i)); };
        }
    };
    final JTable table = new JTable(model);

    public static void main(String[] a) throws Exception {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        Path here = Path.of(a.length > 0 ? a[0] : ".").toAbsolutePath().normalize();
        SwingUtilities.invokeAndWait(() -> new CostEditor(here));
    }

    CostEditor(Path home) {
        Path config = home.resolve("game/instances/dowcraft-apocalypse/.minecraft/config");
        file = config.resolve("dowcraft-apocalypse-costs.json");
        listFile = config.resolve("dowcraft-apocalypse-costs-list.json");
        String no = read(config);
        race = Launcher.combo("All races");
        if (no != null) { JOptionPane.showMessageDialog(null, no, "Cost Editor", JOptionPane.WARNING_MESSAGE); return; }
        races.values().forEach(race::addItem);
        KINDS.values().forEach(kind::addItem);
        build();
    }

    // ---- files

    private String read(Path config) {
        JsonElement l = Launcher.json(listFile);
        if (!l.isJsonObject()) return "The list of prices isn't there yet.\nStart the game and open a world once, then try again.";
        JsonObject o = l.getAsJsonObject();
        for (JsonElement e : o.getAsJsonArray("races")) races.put(e.getAsJsonObject().get("id").getAsString(), e.getAsJsonObject().get("name").getAsString());
        for (JsonElement e : o.getAsJsonArray("blocks")) { JsonObject b = e.getAsJsonObject(); blocks.put(b.get("id").getAsString(), new Block(b.get("id").getAsString(), b.get("name").getAsString(), Launcher.str(b, "group", ""))); }
        for (JsonElement e : o.getAsJsonArray("items")) { JsonObject i = e.getAsJsonObject(); items.add(new Item(i.get("id").getAsString(), i.get("race").getAsString(), i.get("kind").getAsString(), i.get("name").getAsString(), i.get("req").getAsLong(), i.get("pow").getAsLong(), map(i.getAsJsonObject("blocks")))); }
        if (Files.isRegularFile(file)) try {
            for (var e : JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("costs").entrySet()) own.put(e.getKey(), map(e.getValue().getAsJsonObject()));
            JsonObject all = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (all.has("money")) for (var e : all.getAsJsonObject("money").entrySet()) { JsonArray a = e.getValue().getAsJsonArray(); money.put(e.getKey(), List.of(a.get(0).getAsLong(), a.get(1).getAsLong())); }
            if (all.has("follow")) for (JsonElement e : all.getAsJsonArray("follow")) follow.add(e.getAsString());
        } catch (Exception e) { return "Your saved prices can't be read:\n" + file + "\nMove that file away to start again."; }
        saved = copy(own); savedFollow = new TreeSet<>(follow); savedMoney = new TreeMap<>(money);
        JsonElement c = Launcher.json(config.resolve("dowcraft-apocalypse.json"));
        if (c.isJsonObject() && c.getAsJsonObject().has("last_rules")) blockRule = (int) gg.dowcraft.apoc.rules.MatchSettings.read(c.getAsJsonObject().getAsJsonObject("last_rules")).get(gg.dowcraft.apoc.rules.WorldOption.BLOCK_COST);
        return null;
    }

    private static Map<String, Integer> map(JsonObject o) { Map<String, Integer> m = new LinkedHashMap<>(); for (var e : o.entrySet()) m.put(e.getKey(), e.getValue().getAsInt()); return m; }
    private static Map<String, Map<String, Integer>> copy(Map<String, Map<String, Integer>> m) { Map<String, Map<String, Integer>> c = new TreeMap<>(); m.forEach((k, v) -> c.put(k, new LinkedHashMap<>(v))); return c; }

    boolean save() {
        JsonObject o = new JsonObject(), c = new JsonObject();
        own.forEach((id, m) -> { JsonObject b = new JsonObject(); m.forEach(b::addProperty); c.add(id, b); });
        o.add("costs", c);
        JsonArray fo = new JsonArray(); follow.forEach(fo::add); o.add("follow", fo);
        JsonObject mo = new JsonObject(); money.forEach((id, m) -> { JsonArray a = new JsonArray(); a.add(m.get(0)); a.add(m.get(1)); mo.add(id, a); }); o.add("money", mo);
        try {
            if (Files.isRegularFile(file)) Files.copy(file, file.resolveSibling("dowcraft-apocalypse-costs-before.json"), StandardCopyOption.REPLACE_EXISTING);
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.write(part, Launcher.GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) { JOptionPane.showMessageDialog(frame, "Could not save:\n" + e.getMessage(), "Cost Editor", JOptionPane.ERROR_MESSAGE); return false; }
        saved = copy(own); savedFollow = new TreeSet<>(follow); savedMoney = new TreeMap<>(money);
        status();
        return true;
    }

    // ---- prices

    Map<String, Integer> cost(Item i) { Map<String, Integer> m = own.get(i.id); return m != null ? m : i.normal; }
    String block(String id) { Block b = blocks.get(id); return b == null ? id : b.name; }
    String words(Map<String, Integer> m) { if (m.isEmpty()) return "none"; StringJoiner j = new StringJoiner(", "); m.forEach((k, n) -> j.add(n + " " + block(k))); return j.toString(); }

    private static boolean troop(Item i) { return i.kind.equals("squad") || i.kind.equals("vehicle"); }
    boolean dirty() { return !own.equals(saved) || !follow.equals(savedFollow) || !money.equals(savedMoney); }
    boolean mine(Item i) { return own.containsKey(i.id) || money.containsKey(i.id); }
    long coin(Item i, int which) { List<Long> m = money.get(i.id); return m != null ? m.get(which) : which == 0 ? i.req : i.pow; }
    private State now() { return new State(copy(own), new TreeSet<>(follow), new TreeMap<>(money)); }

    /** Requisition and Power: f gets the thing and gives both numbers. */
    void pay(List<Item> on, java.util.function.Function<Item, long[]> f) {
        State old = now();
        for (Item i : on) { long[] n = f.apply(i); for (int k = 0; k < 2; k++) n[k] = Math.max(0, Math.min(1000000, n[k])); if (n[0] == i.req && n[1] == i.pow) money.remove(i.id); else money.put(i.id, List.of(n[0], n[1])); }
        kept(old);
    }

    /** A price you set yourself. */
    void change(List<Item> on, java.util.function.UnaryOperator<Map<String, Integer>> how) { change(on, how, false); }

    /** One step that Undo takes back, whatever it changes. Reworked prices (swapped, multiplied) don't make a squad cost blocks that cost none before. */
    void change(List<Item> on, java.util.function.UnaryOperator<Map<String, Integer>> how, boolean rework) {
        State old = now();
        for (Item i : on) {
            Map<String, Integer> m = how.apply(new LinkedHashMap<>(cost(i)));
            if (m.equals(cost(i))) continue;
            boolean mine = own.containsKey(i.id) && !follow.contains(i.id);
            follow.remove(i.id);
            if (m.equals(i.normal)) own.remove(i.id);
            else { own.put(i.id, m); if (rework && troop(i) && !mine) follow.add(i.id); }
        }
        kept(old);
    }

    void normal(List<Item> on) {
        State old = now();
        for (Item i : on) { own.remove(i.id); follow.remove(i.id); money.remove(i.id); }
        kept(old);
    }

    private void kept(State old) {
        if (old.own.equals(own) && old.follow.equals(follow) && old.money.equals(money)) return;
        undo.push(old);
        while (undo.size() > 200) undo.removeLast();
        after();
    }

    void undo() { if (undo.isEmpty()) return; State s = undo.pop(); own = s.own; follow = s.follow; money = s.money; after(); }

    private void after() { if (only.on) { fill(); return; } if (!shown.isEmpty()) model.fireTableRowsUpdated(0, shown.size() - 1); side(); status(); }

    private void status() {
        boolean dirty = dirty();
        Set<String> all = new HashSet<>(own.keySet()); all.addAll(money.keySet());
        long n = all.size();
        status.setText((n == 0 ? "Nothing changed: all prices are the mod's own." : n + (n == 1 ? " price is yours." : " prices are yours.")) + (dirty ? "   Not saved yet." : n > 0 ? "   Saved." : ""));
        status.setForeground(dirty ? BRASS : SOFT);
        back.setEnabled(!undo.isEmpty());
        frame.setTitle("Cost Editor" + (dirty ? " *" : ""));
    }

    // ---- window

    private static DocumentListener typed(Runnable r) { return new DocumentListener() { public void insertUpdate(DocumentEvent e) { r.run(); } public void removeUpdate(DocumentEvent e) { r.run(); } public void changedUpdate(DocumentEvent e) { r.run(); } }; }

    static JScrollPane scroll(JComponent c) {
        JScrollPane s = new JScrollPane(c, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        s.setBorder(BorderFactory.createLineBorder(LINE)); s.getViewport().setBackground(CARD); s.getVerticalScrollBar().setUnitIncrement(20);
        s.getVerticalScrollBar().setPreferredSize(new Dimension(12, 0));
        s.getVerticalScrollBar().setUI(new javax.swing.plaf.basic.BasicScrollBarUI() {
            @Override protected void configureScrollBarColors() { thumbColor = LINE; trackColor = BACK; }
            private JButton none() { JButton b = new JButton(); b.setPreferredSize(new Dimension(0, 0)); return b; }
            @Override protected JButton createDecreaseButton(int o) { return none(); }
            @Override protected JButton createIncreaseButton(int o) { return none(); }
        });
        return s;
    }

    private void build() {
        JPanel all = new JPanel(new BorderLayout(14, 12));
        all.setBackground(BACK); all.setBorder(new EmptyBorder(16, 20, 16, 20));
        JPanel head = new JPanel(); head.setOpaque(false); head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        JLabel t = Launcher.label("Costs", Launcher.TITLE, BRASS); t.setAlignmentX(0); head.add(t);
        JLabel q = Launcher.label("Pick one or more lines, change them on the right, then save. Requisition and Power are UA's until you change them. Blocks are for 1x: the rule \"How many blocks\" multiplies them.", Launcher.SMALL, SOFT); q.setAlignmentX(0); q.setBorder(new EmptyBorder(4, 0, 10, 0)); head.add(q);
        if (blockRule == 0) { JLabel w = Launcher.label("The rule \"Buildings and tiers cost blocks\" was off in your last match. While it is off, nothing costs blocks.", Launcher.BODY, new Color(0xE08060)); w.setAlignmentX(0); w.setBorder(new EmptyBorder(0, 0, 10, 0)); head.add(w); }
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0)); bar.setOpaque(false); bar.setAlignmentX(0); bar.setBorder(new EmptyBorder(0, -8, 0, 0));
        race.setFocusable(false); kind.setFocusable(false);
        bar.add(race); bar.add(kind);
        bar.add(Launcher.label("Search", Launcher.BODY, SOFT)); search.setColumns(18); bar.add(search);
        bar.add(only); bar.add(Launcher.label("Only what I changed", Launcher.BODY, TEXT));
        bar.add(Launcher.button("Whole race", false, () -> { search.setText(""); kind.setSelectedIndex(0); if (only.on) { only.on = false; only.repaint(); fill(); } table.clearSelection(); side(); }));
        head.add(bar);
        all.add(head, BorderLayout.NORTH);

        table.setBackground(CARD); table.setForeground(TEXT); table.setFont(Launcher.BODY); table.setRowHeight(28); table.setShowGrid(false); table.setIntercellSpacing(new Dimension(0, 0)); table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setDefaultRenderer((x, v, s, f, r, c) -> { JLabel l = Launcher.label(String.valueOf(v), Launcher.SMALL, SOFT); l.setOpaque(true); l.setBackground(BACK); l.setBorder(new EmptyBorder(6, 8, 6, 8)); return l; });
        int[] w = {230, 110, 70, 130, 330};
        for (int i = 0; i < w.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable x, Object v, boolean on, boolean f, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(x, v, on, false, r, c);
                Item i = shown.get(r);
                l.setBorder(new EmptyBorder(0, 8, 0, 8)); l.setBackground(on ? new Color(0x4A3E1C) : r % 2 == 0 ? CARD : new Color(0x1C1A13));
                l.setForeground(mine(i) && c == 0 || own.containsKey(i.id) && c == 4 || money.containsKey(i.id) && c == 3 ? BRASS : c == 0 || c == 4 ? TEXT : SOFT);
                l.setToolTipText(c == 4 ? String.valueOf(v) : i.name);
                return l;
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) side(); });
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS)); side.setBackground(CARD); side.setBorder(new EmptyBorder(14, 14, 14, 14));
        JPanel hold = new JPanel(new BorderLayout()); hold.setBackground(CARD); hold.add(side, BorderLayout.NORTH);
        JScrollPane right = scroll(hold); right.setPreferredSize(new Dimension(370, 0));
        all.add(scroll(table), BorderLayout.CENTER); all.add(right, BorderLayout.EAST);

        JPanel foot = new JPanel(new BorderLayout()); foot.setOpaque(false);
        JPanel keys = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0)); keys.setOpaque(false);
        back = Launcher.button("Undo", false, this::undo); save = Launcher.button("Save", true, () -> { commit(); if (dirty()) save(); });
        keys.add(back); keys.add(save); foot.add(status, BorderLayout.CENTER); foot.add(keys, BorderLayout.EAST);
        all.add(foot, BorderLayout.SOUTH);

        race.addActionListener(e -> fill()); kind.addActionListener(e -> fill()); search.getDocument().addDocumentListener(typed(this::fill));
        only.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        only.addMouseListener(new MouseAdapter() { @Override public void mousePressed(MouseEvent e) { only.on = !only.on; only.repaint(); fill(); } });
        key("control S", () -> { commit(); if (dirty()) save(); }); key("control Z", this::undo);

        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) {
            commit();
            if (dirty()) {
                int a = JOptionPane.showOptionDialog(frame, "You have changes that aren't saved.", "Cost Editor", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, new String[] {"Save", "Don't save", "Stay here"}, "Save");
                if (a != 1 && (a != 0 || !save())) return;
            }
            System.exit(0);
        } });
        try { frame.setIconImage(new ImageIcon(CostEditor.class.getResource("/icon.png")).getImage()); } catch (Exception ignored) {}
        frame.setContentPane(all);
        fill();
        Rectangle s = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setSize(Math.min(1320, s.width), Math.min(800, s.height)); frame.setMinimumSize(new Dimension(900, 520)); frame.setLocationRelativeTo(null); frame.setVisible(true);
    }

    private void key(String k, Runnable r) {
        frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(k), k);
        frame.getRootPane().getActionMap().put(k, new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { r.run(); } });
    }

    void fill() {
        Set<String> kept = new HashSet<>();
        for (Item i : picked()) kept.add(i.id);
        String rc = String.valueOf(race.getSelectedItem()), kd = String.valueOf(kind.getSelectedItem()), q = search.getText().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (Item i : items) {
            if (race.getSelectedIndex() > 0 && !races.get(i.race).equals(rc) || kind.getSelectedIndex() > 0 && !KINDS.get(i.kind).equals(kd) || only.on && !mine(i)) continue;
            // the blocks count too: type "netherite" to see everything that takes it
            if (!q.isEmpty() && !i.name.toLowerCase(Locale.ROOT).contains(q) && !words(cost(i)).toLowerCase(Locale.ROOT).contains(q)) continue;
            shown.add(i);
        }
        model.fireTableDataChanged();
        for (int k = 0; k < shown.size(); k++) if (kept.contains(shown.get(k).id)) table.addRowSelectionInterval(k, k);
        side(); status();
    }

    List<Item> picked() { List<Item> l = new ArrayList<>(); for (int r : table.getSelectedRows()) if (r < shown.size()) l.add(shown.get(r)); return l; }

    // ---- right side

    private JPanel line(Component... l) { JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3)); p.setOpaque(false); p.setAlignmentX(0); p.setBorder(new EmptyBorder(0, -6, 0, 0)); for (Component c : l) p.add(c); return p; }
    private void note(String t, Color c) { JLabel l = Launcher.label("<html><div style='width:245px'>" + t + "</div></html>", Launcher.SMALL, c); l.setAlignmentX(0); l.setBorder(new EmptyBorder(4, 0, 4, 0)); side.add(l); }
    private void title(String t) { JLabel l = Launcher.label("<html><div style='width:230px'>" + t.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>", Launcher.BOLD, BRASS); l.setAlignmentX(0); l.setBorder(new EmptyBorder(4, 0, 4, 0)); side.add(l); }

    private JButton blockButton(String id, Consumer<String> then) {
        JButton b = Launcher.button(block(id), false, () -> { String n = choose(); if (n != null) then.accept(n); });
        b.setHorizontalAlignment(SwingConstants.LEFT); b.setPreferredSize(new Dimension(190, 32)); b.setToolTipText(id);
        return b;
    }

    private JTextField number(int n, Consumer<Integer> then) {
        JTextField f = Launcher.field(String.valueOf(n)); f.setColumns(4); f.setHorizontalAlignment(SwingConstants.RIGHT);
        Runnable done = () -> { try { int v = Math.max(0, Math.min(1000000, Integer.parseInt(f.getText().trim()))); if (v != n) then.accept(v); } catch (NumberFormatException e) { f.setText(String.valueOf(n)); } };
        f.putClientProperty("number", true);
        f.addActionListener(e -> done.run());
        f.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { if (!e.isTemporary()) done.run(); } @Override public void focusGained(FocusEvent e) { f.selectAll(); } });
        return f;
    }

    /** A number that was typed but not confirmed counts too. */
    private void commit() { if (frame.getFocusOwner() instanceof JTextField f && f.getClientProperty("number") != null) f.postActionEvent(); }

    private JTextField big(long n, Consumer<Integer> then) { JTextField f = number((int) n, then); f.setColumns(5); return f; }

    void side() {
        List<Item> l = picked();
        side.removeAll();
        if (l.isEmpty()) whole();
        else if (l.size() == 1) one(l.get(0));
        else {
            title(l.size() + " things picked");
            note("What you do here counts for all of them, in one step.", SOFT);
            tools(l);
        }
        side.revalidate(); side.repaint();
    }

    /** Nothing picked: the blocks of everything in the list, to change one for the whole race at once. */
    private void whole() {
        List<Item> l = new ArrayList<>(shown);
        boolean one = race.getSelectedIndex() > 0;
        String what = (one ? String.valueOf(race.getSelectedItem()) : "All races") + (kind.getSelectedIndex() > 0 ? ", only: " + kind.getSelectedItem() : "") + (search.getText().isBlank() ? "" : ", only: \"" + search.getText().trim() + "\"");
        title("Blocks of " + what);
        note(one ? "Swap a block here and it changes everywhere in the list on the left." : "Choose a race at the top to change the blocks of that race only. Here you change all races.", one ? SOFT : BRASS);
        note("For a single thing, click its line. Hold Ctrl or Shift for more than one.", SOFT);
        Map<String, Integer> uses = new HashMap<>();
        for (Item i : l) for (String b : cost(i).keySet()) uses.merge(b, 1, Integer::sum);
        if (uses.isEmpty()) { note("Nothing here costs blocks.", TEXT); return; }
        JTextField by = Launcher.field(times); by.setColumns(4); by.setHorizontalAlignment(SwingConstants.RIGHT);
        by.getDocument().addDocumentListener(typed(() -> { times = by.getText(); by.setForeground(factor() > 0 ? TEXT : new Color(0xE08060)); }));
        side.add(line(Launcher.label("When swapping, amount times", Launcher.BODY, TEXT), by));
        note("1 keeps the amount. 0.25 is good for a rare block, 2 doubles it.", SOFT);
        uses.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(e -> block(e.getKey()))).forEach(e -> {
            String id = e.getKey();
            JButton b = blockButton(id, to -> { double k = factor(); if (k > 0) change(l, x -> swap(x, id, to, k), true); });
            JLabel n = Launcher.label(e.getValue() + (e.getValue() == 1 ? " thing" : " things"), Launcher.SMALL, SOFT);
            side.add(line(b, n));
        });
        if (l.stream().anyMatch(this::mine)) side.add(line(Launcher.button("All of these back to normal", false, () -> normal(l))));
    }

    private double factor() { try { double k = Double.parseDouble(times.trim().replace(',', '.')); return k > 0 && k <= 1000 ? k : -1; } catch (NumberFormatException e) { return -1; } }

    private void one(Item i) {
        List<Item> l = List.of(i);
        title(i.name);
        note(races.getOrDefault(i.race, i.race) + ", " + KINDS.getOrDefault(i.kind, i.kind).toLowerCase(Locale.ROOT) + ".", SOFT);
        side.add(line(Launcher.label("Requisition", Launcher.BODY, TEXT), big(coin(i, 0), n -> pay(l, x -> new long[] {n, coin(x, 1)})), Launcher.label("Power", Launcher.BODY, TEXT), big(coin(i, 1), n -> pay(l, x -> new long[] {coin(x, 0), n}))));
        if (money.containsKey(i.id)) note("UA's own: " + i.req + " Requisition, " + i.pow + " Power.", SOFT);
        Map<String, Integer> m = cost(i);
        if (m.isEmpty()) note("Costs no blocks.", TEXT);
        for (var e : m.entrySet()) {
            String id = e.getKey();
            side.add(line(number(e.getValue(), n -> change(l, x -> { if (n <= 0) x.remove(id); else x.put(id, n); return x; })),
                blockButton(id, to -> change(l, x -> swap(x, id, to))),
                Launcher.button("\u00D7", false, () -> change(l, x -> { x.remove(id); return x; }))));
            Block b = blocks.get(id);
            if (b != null && !b.group.isEmpty()) note("Paid with " + b.group + ".", SOFT);
        }
        side.add(line(Launcher.button("+ Add a block", false, () -> { String n = choose(); if (n != null) change(l, x -> { x.putIfAbsent(n, 1); return x; }); })));
        if (own.containsKey(i.id)) note("The mod's own price: " + words(i.normal), SOFT);
        if (troop(i) && (!own.containsKey(i.id) || follow.contains(i.id))) note("Blocks for squads and vehicles only count when the rule \"Buildings and tiers cost blocks\" includes them. A price you set here for this one always counts, unless that rule is off.", SOFT);
        tools(l);
    }

    static Map<String, Integer> swap(Map<String, Integer> x, String from, String to) { return swap(x, from, to, 1); }

    static Map<String, Integer> swap(Map<String, Integer> x, String from, String to, double k) {
        if (!x.containsKey(from) || from.equals(to) && k == 1) return x;
        Map<String, Integer> m = new LinkedHashMap<>();
        x.forEach((b, n) -> m.merge(b.equals(from) ? to : b, b.equals(from) ? (int) Math.max(1, Math.min(100000, Math.round(n * k))) : n, Integer::sum));
        return m;
    }

    private void tools(List<Item> l) {
        side.add(Box.createVerticalStrut(10));
        JTextField by = Launcher.field("2"); by.setColumns(4); by.setHorizontalAlignment(SwingConstants.RIGHT);
        Runnable times = () -> {
            double k;
            try { k = Double.parseDouble(by.getText().trim().replace(',', '.')); } catch (NumberFormatException e) { k = -1; }
            if (!(k > 0) || k > 1000) { by.setForeground(new Color(0xE08060)); return; }
            double f = k;
            change(l, x -> { x.replaceAll((b, n) -> (int) Math.max(1, Math.min(100000, Math.round(n * f)))); return x; }, l.size() > 1);
        };
        by.addActionListener(e -> times.run());
        Runnable coins = () -> {
            double k;
            try { k = Double.parseDouble(by.getText().trim().replace(',', '.')); } catch (NumberFormatException e) { k = -1; }
            if (!(k >= 0) || k > 1000) { by.setForeground(new Color(0xE08060)); return; }
            double f = k;
            pay(l, x -> new long[] {Math.round(coin(x, 0) * f), Math.round(coin(x, 1) * f)});
        };
        side.add(line(Launcher.label("Times", Launcher.BODY, TEXT), by, Launcher.button("Blocks", false, times), Launcher.button("Requisition, Power", false, coins)));
        if (l.size() > 1) {
            Set<String> in = new TreeSet<>(Comparator.comparing(this::block).thenComparing(x -> x));
            for (Item i : l) in.addAll(cost(i).keySet());
            if (!in.isEmpty()) {
                List<String> ids = new ArrayList<>(in);
                JComboBox<String> from = Launcher.combo(ids.stream().map(this::block).toArray(String[]::new));
                side.add(line(Launcher.label("Swap", Launcher.BODY, TEXT), from));
                side.add(line(Launcher.button("for another block...", false, () -> { String to = choose(); if (to != null) { String f = ids.get(from.getSelectedIndex()); change(l, x -> swap(x, f, to), true); } }), Launcher.button("Take it out", false, () -> { String f = ids.get(from.getSelectedIndex()); change(l, x -> { x.remove(f); return x; }, true); })));
            }
            JTextField many = Launcher.field("1"); many.setColumns(4); many.setHorizontalAlignment(SwingConstants.RIGHT);
            side.add(line(Launcher.label("Add", Launcher.BODY, TEXT), many, Launcher.button("of a block...", false, () -> {
                int n;
                try { n = Math.max(1, Math.min(100000, Integer.parseInt(many.getText().trim()))); } catch (NumberFormatException e) { return; }
                String b = choose();
                if (b != null) change(l, x -> { x.merge(b, n, Integer::sum); return x; });
            })));
        }
        side.add(line(Launcher.button("No blocks", false, () -> change(l, x -> new LinkedHashMap<>())), Launcher.button("Back to normal", false, () -> normal(l))));
    }

    /** Any block or item in the game, found by typing. */
    String choose() {
        JDialog d = new JDialog(frame, "Pick a block", true);
        JTextField f = Launcher.field("");
        DefaultListModel<Block> m = new DefaultListModel<>();
        JList<Block> l = new JList<>(m);
        l.setBackground(CARD); l.setForeground(TEXT); l.setFont(Launcher.BODY); l.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); l.setFixedCellHeight(26);
        l.setCellRenderer((x, b, i, on, fo) -> { JLabel q = Launcher.label(b.name, Launcher.BODY, on ? BRASS : TEXT); q.setOpaque(true); q.setBackground(on ? HOVER : CARD); q.setBorder(new EmptyBorder(0, 8, 0, 8)); return q; });
        Runnable fill = () -> {
            String q = f.getText().trim().toLowerCase(Locale.ROOT);
            m.clear();
            blocks.values().stream().filter(b -> b.name.toLowerCase(Locale.ROOT).contains(q) || b.id.contains(q.replace(' ', '_')))
                .sorted(Comparator.comparing((Block b) -> !b.name.toLowerCase(Locale.ROOT).startsWith(q)).thenComparing(Block::name)).forEach(m::addElement);
            if (!m.isEmpty()) l.setSelectedIndex(0);
        };
        f.getDocument().addDocumentListener(typed(fill));
        String[] out = {null};
        Runnable ok = () -> { if (l.getSelectedValue() != null) { out[0] = l.getSelectedValue().id; d.dispose(); } };
        f.addActionListener(e -> ok.run());
        f.addKeyListener(new KeyAdapter() { @Override public void keyPressed(KeyEvent e) { int k = e.getKeyCode() == KeyEvent.VK_DOWN ? 1 : e.getKeyCode() == KeyEvent.VK_UP ? -1 : 0; if (k == 0 || m.isEmpty()) return; int i = Math.max(0, Math.min(m.size() - 1, l.getSelectedIndex() + k)); l.setSelectedIndex(i); l.ensureIndexIsVisible(i); } });
        l.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) ok.run(); } });
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        JPanel p = new JPanel(new BorderLayout(0, 10)); p.setBackground(BACK); p.setBorder(new EmptyBorder(14, 14, 14, 14));
        p.add(f, BorderLayout.NORTH); p.add(scroll(l), BorderLayout.CENTER);
        JPanel k = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0)); k.setOpaque(false); k.add(Launcher.button("Cancel", false, d::dispose)); k.add(Launcher.button("Take this", true, ok)); p.add(k, BorderLayout.SOUTH);
        d.setContentPane(p); fill.run(); d.setSize(420, 520); d.setLocationRelativeTo(frame); d.setVisible(true);
        return out[0];
    }
}
