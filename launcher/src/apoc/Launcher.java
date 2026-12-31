package apoc;

import com.google.gson.*;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Pick the war, press Play. Writes the choices where the mod looks for them and starts the game. */
public final class Launcher {
    static final Color BACK = new Color(0x16150F), CARD = new Color(0x211F17), LINE = new Color(0x3A3627), TEXT = new Color(0xE9E2CC), SOFT = new Color(0xA59D84), BRASS = new Color(0xD9A441), RED = new Color(0xA3271D), HOVER = new Color(0x2C291E);
    static final Font BODY = new Font("Segoe UI", Font.PLAIN, 14), BOLD = BODY.deriveFont(Font.BOLD), SMALL = BODY.deriveFont(12.5f), TITLE = new Font("Georgia", Font.BOLD, 26);
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    record Rule(String id, String kind, String title, String text, boolean only) {}

    final Path home, dir, config, own;
    final List<Rule> rules = new ArrayList<>();
    MatchSettings set = new MatchSettings();
    JsonObject saved = new JsonObject();

    final JFrame frame = new JFrame("DowCraft Apocalypse");
    final JPanel list = new JPanel(), tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6)) ;
    final JTextArea info = new JTextArea();
    final JLabel infoTitle = new JLabel(" "), sum = new JLabel(" ");
    final JTextField search = field(""), name = field("Apocalypse"), seed = field("");
    final JComboBox<String> action = combo("New world", "Continue a world", "Just open the menu"), world = combo(), mode = combo("Survival", "Hardcore", "Creative"), style = combo("Match (start with a base)", "Survival (find your way)"), hard = combo("Peaceful", "Easy", "Normal", "Hard"), presets = combo();
    final JPanel fresh = new JPanel(new GridBagLayout()), old = new JPanel(new GridBagLayout());
    final JButton play = new JButton("PLAY");
    final Map<String, String> folders = new LinkedHashMap<>();
    String tab = "World";

    public static void main(String[] a) throws Exception {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        Path here = Path.of(a.length > 0 ? a[0] : ".").toAbsolutePath().normalize();
        SwingUtilities.invokeAndWait(() -> new Launcher(here));
    }

    Launcher(Path home) {
        this.home = home;
        dir = home.resolve("game/instances/dowcraft-apocalypse/.minecraft");
        config = dir.resolve("config");
        own = config.resolve("dowcraft-apocalypse-launcher.json");
        read();
        build();
    }

    static JsonElement json(Path p) {
        try { return JsonParser.parseString(Files.readString(p)); } catch (Exception e) { return JsonNull.INSTANCE; }
    }

    static String str(JsonObject o, String k, String d) { return o.has(k) ? o.get(k).getAsString() : d; }

    void read() {
        JsonElement r = json(config.resolve("dowcraft-apocalypse-rules.json"));
        if (r.isJsonArray()) for (JsonElement e : r.getAsJsonArray()) {
            JsonObject o = e.getAsJsonObject();
            rules.add(new Rule(str(o, "id", ""), str(o, "kind", ""), str(o, "title", ""), str(o, "text", ""), o.get("only").getAsBoolean()));
        }
        JsonElement c = json(config.resolve("dowcraft-apocalypse.json"));
        if (c.isJsonObject() && c.getAsJsonObject().has("last_rules")) set = MatchSettings.read(c.getAsJsonObject().getAsJsonObject("last_rules"));
        // rules that are no longer offered shouldn't stay on unseen
        if (!rules.isEmpty()) set.rules.removeIf(id -> rules.stream().noneMatch(x -> x.id().equals(id)));
        JsonElement s = json(own);
        if (s.isJsonObject()) saved = s.getAsJsonObject();
        if (!saved.has("presets")) saved.add("presets", new JsonObject());
        try (Stream<Path> w = Files.list(dir.resolve("saves"))) {
            w.filter(p -> Files.isRegularFile(p.resolve("level.dat"))).sorted(Comparator.comparingLong((Path p) -> p.resolve("level.dat").toFile().lastModified()).reversed()).forEach(p -> {
                String f = p.getFileName().toString();
                folders.put(f + "   (" + new java.text.SimpleDateFormat("d MMM, HH:mm").format(p.resolve("level.dat").toFile().lastModified()) + ")", f);
            });
        } catch (Exception ignored) {}
    }

    // ---- looks

    static JTextField field(String t) {
        JTextField f = new JTextField(t);
        f.setFont(BODY); f.setBackground(BACK); f.setForeground(TEXT); f.setCaretColor(BRASS);
        f.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(5, 8, 5, 8)));
        return f;
    }

    static JComboBox<String> combo(String... l) {
        JComboBox<String> c = new JComboBox<>(l);
        c.setFont(BODY); c.setBackground(BACK); c.setForeground(TEXT); c.setMaximumRowCount(14);
        c.setPrototypeDisplayValue("Some name of a world");
        c.setBorder(BorderFactory.createLineBorder(LINE));
        c.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                JButton b = new JButton("\u25BE");
                b.setFont(BODY); b.setForeground(BRASS); b.setBackground(BACK); b.setBorder(new EmptyBorder(0, 6, 0, 6)); b.setFocusable(false); b.setContentAreaFilled(false);
                return b;
            }
            @Override public void paintCurrentValueBackground(Graphics g, Rectangle r, boolean f) { g.setColor(BACK); g.fillRect(r.x, r.y, r.width, r.height); }
        });
        c.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean on, boolean f) {
                JLabel x = (JLabel) super.getListCellRendererComponent(l, v, i, on, false);
                x.setBorder(new EmptyBorder(5, 8, 5, 8)); x.setBackground(on && i >= 0 ? HOVER : BACK); x.setForeground(on && i >= 0 ? BRASS : TEXT); l.setBackground(BACK);
                return x;
            }
        });
        return c;
    }

    static JLabel label(String t, Font f, Color c) { JLabel l = new JLabel(t); l.setFont(f); l.setForeground(c); return l; }

    static JButton button(String t, boolean on, Runnable r) {
        JButton b = new JButton(t) {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(getModel().isRollover() && !on ? HOVER : getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                super.paintComponent(g);
            }
        };
        b.setFont(on ? BOLD : BODY); b.setForeground(on ? BACK : TEXT); b.setBackground(on ? BRASS : CARD); b.setContentAreaFilled(false); b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(on ? BRASS : LINE), new EmptyBorder(6, 12, 6, 12)));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> r.run());
        return b;
    }

    static void row(JPanel p, int y, String t, JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0; g.gridy = y * 2; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.insets = new Insets(y == 0 ? 0 : 10, 0, 3, 0);
        p.add(label(t, SMALL, SOFT), g);
        g.gridy++; g.insets = new Insets(0, 0, 0, 0);
        p.add(c, g);
    }

    // ---- the window

    void build() {
        JPanel all = new JPanel(new BorderLayout(16, 14));
        all.setBackground(BACK);
        all.setBorder(new EmptyBorder(16, 20, 18, 20));

        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(label("DowCraft Apocalypse", TITLE, TEXT), BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(label("Preset", SMALL, SOFT));
        presets.setPreferredSize(new Dimension(210, 32));
        right.add(presets);
        right.add(button("Save as...", false, this::keep));
        right.add(button("Reset", false, () -> { set = new MatchSettings(); fill(); }));
        head.add(right, BorderLayout.EAST);
        all.add(head, BorderLayout.NORTH);

        JPanel left = new JPanel(new BorderLayout(0, 14));
        left.setBackground(CARD);
        left.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(16, 16, 16, 16)));
        left.setPreferredSize(new Dimension(290, 0));
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false); fresh.setOpaque(false); old.setOpaque(false);
        row(form, 0, "What to play", action);
        row(fresh, 0, "Name", name);
        row(fresh, 1, "Kind of war", style);
        row(fresh, 2, "Minecraft mode", mode);
        row(fresh, 3, "Difficulty", hard);
        row(fresh, 4, "Seed (empty is random)", seed);
        folders.keySet().forEach(world::addItem);
        row(old, 0, "World", world);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0; g.gridy = 10; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.insets = new Insets(14, 0, 0, 0);
        form.add(fresh, g); g.gridy = 11; form.add(old, g);
        g.gridy = 12;
        JLabel brain = label("<html>Language model: looking\u2026</html>", SMALL, SOFT);
        form.add(brain, g);
        String help = "Enemy commanders can use a language model for their big decisions. Get Ollama from ollama.com, then type in a command window: ollama pull qwen3.5:9b. The game finds it by itself. Without one, enemies play the same tricks and learn all the same. Turn it off under World, Enemy armies.";
        brain.addMouseListener(new MouseAdapter() { @Override public void mouseEntered(MouseEvent e) { show("Language model", help); } });
        Thread ask = new Thread(() -> { String t = brain(); SwingUtilities.invokeLater(() -> brain.setText("<html>" + t + "</html>")); });
        ask.setDaemon(true); ask.start();
        JPanel hold = new JPanel(new BorderLayout()); hold.setOpaque(false); hold.add(form, BorderLayout.NORTH);
        left.add(hold, BorderLayout.CENTER);
        JPanel go = new JPanel(new BorderLayout(0, 10)); go.setOpaque(false);
        sum.setFont(SMALL); sum.setForeground(SOFT);
        go.add(sum, BorderLayout.NORTH);
        play.setFont(new Font("Georgia", Font.BOLD, 24)); play.setForeground(TEXT); play.setBackground(RED); play.setFocusPainted(false); play.setBorder(new EmptyBorder(12, 0, 12, 0)); play.setOpaque(true); play.setBorderPainted(false);
        play.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        play.addActionListener(e -> play());
        go.add(play, BorderLayout.CENTER);
        left.add(go, BorderLayout.SOUTH);
        all.add(left, BorderLayout.WEST);

        JPanel mid = new JPanel(new BorderLayout(0, 8));
        mid.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout(10, 6)); top.setOpaque(false);
        tabs.setOpaque(false);
        tabs.setLayout(new GridLayout(0, 5, 5, 5));
        top.add(tabs, BorderLayout.CENTER);
        search.setToolTipText("Search all rules and settings");
        JPanel find = new JPanel(new BorderLayout(8, 0)); find.setOpaque(false); find.add(label("Search", SMALL, SOFT), BorderLayout.WEST); find.add(search);
        top.add(find, BorderLayout.SOUTH);
        mid.add(top, BorderLayout.NORTH);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setBackground(CARD);
        JPanel stick = new JPanel(new BorderLayout()) ; stick.setBackground(CARD); stick.add(list, BorderLayout.NORTH);
        JScrollPane sc = new JScrollPane(stick, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sc.setBorder(BorderFactory.createLineBorder(LINE)); sc.getVerticalScrollBar().setUnitIncrement(18); sc.getViewport().setBackground(CARD);
        sc.getVerticalScrollBar().setUI(new javax.swing.plaf.basic.BasicScrollBarUI() {
            @Override protected void configureScrollBarColors() { thumbColor = LINE; trackColor = CARD; }
            JButton none() { JButton b = new JButton(); b.setPreferredSize(new Dimension(0, 0)); return b; }
            @Override protected JButton createDecreaseButton(int o) { return none(); }
            @Override protected JButton createIncreaseButton(int o) { return none(); }
        });
        mid.add(sc, BorderLayout.CENTER);
        JPanel about = new JPanel(new BorderLayout(0, 4));
        about.setBackground(CARD); about.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), new EmptyBorder(10, 14, 10, 14)));
        about.setPreferredSize(new Dimension(0, 132));
        infoTitle.setFont(BOLD); infoTitle.setForeground(BRASS);
        info.setFont(BODY); info.setForeground(TEXT); info.setBackground(CARD); info.setLineWrap(true); info.setWrapStyleWord(true); info.setEditable(false); info.setFocusable(false);
        about.add(infoTitle, BorderLayout.NORTH); about.add(info, BorderLayout.CENTER);
        mid.add(about, BorderLayout.SOUTH);
        all.add(mid, BorderLayout.CENTER);

        action.addActionListener(e -> sides());
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { fill(); }
            public void removeUpdate(DocumentEvent e) { fill(); }
            public void changedUpdate(DocumentEvent e) { fill(); }
        });
        name.setText(str(saved, "name", "Apocalypse")); seed.setText("");
        style.setSelectedIndex(str(saved, "survival", "false").equals("true") ? 1 : 0);
        mode.setSelectedIndex(Integer.parseInt(str(saved, "mode", "0"))); hard.setSelectedIndex(Integer.parseInt(str(saved, "hard", "2")));
        if (folders.isEmpty()) action.removeItem("Continue a world");
        presetList();
        presets.addActionListener(e -> preset());
        show("Pick your war", "Choose a preset at the top right, or go through the tabs and switch on what you like. Point at anything to read what it does. You choose your race and your enemies in the game.");
        sides(); fill();
        frame.setContentPane(all);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(900, 600));
        frame.setSize(1100, 740);
        frame.setLocationRelativeTo(null);
        try { frame.setIconImage(new ImageIcon(Launcher.class.getResource("/icon.png")).getImage()); } catch (Exception ignored) {}
        frame.setVisible(true);
        play.requestFocusInWindow();
    }

    /** Is there a model the enemy commanders can think with? */
    static String brain() {
        try {
            var c = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(3)).build();
            var a = c.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:11434/api/tags")).timeout(java.time.Duration.ofSeconds(4)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
            int n = 0;
            for (var m : new com.google.gson.Gson().fromJson(a.body(), com.google.gson.JsonObject.class).getAsJsonArray("models")) if (!m.getAsJsonObject().get("name").getAsString().contains("embed")) n++;
            return n > 0 ? "Language model: Ollama is running, " + n + (n == 1 ? " model" : " models") : "Language model: Ollama is running, but has no model yet. Point here for help.";
        } catch (Throwable e) { return "Language model: none running. Enemies think for themselves. Point here for help."; }
    }

    void sides() {
        String a = (String) action.getSelectedItem();
        fresh.setVisible(a.startsWith("New")); old.setVisible(a.startsWith("Cont"));
        sum();
    }

    void sum() {
        String a = (String) action.getSelectedItem();
        int n = set.rules.size();
        sum.setText(a.startsWith("Cont") ? "<html>This world keeps its own rules. Change them in the game with /rules.</html>" : "<html>" + (n == 0 ? "No extra rules" : n + (n == 1 ? " rule" : " rules") + " on") + ", armies " + set.options.getOrDefault(WorldOption.DISTANCE, WorldOption.DISTANCE.normal).intValue() + " blocks apart</html>");
    }

    void show(String t, String s) { infoTitle.setText(t); info.setText(s); }

    void presetList() {
        presets.removeAllItems();
        presets.addItem("Choose...");
        for (MatchSettings.Preset p : MatchSettings.Preset.values()) presets.addItem(p.title);
        for (String k : saved.getAsJsonObject("presets").keySet()) presets.addItem("\u2605 " + k);
    }

    void preset() {
        String s = (String) presets.getSelectedItem();
        if (s == null || presets.getSelectedIndex() == 0) return;
        if (s.startsWith("\u2605 ")) set = MatchSettings.read(saved.getAsJsonObject("presets").getAsJsonObject(s.substring(2)));
        else for (MatchSettings.Preset p : MatchSettings.Preset.values()) if (p.title.equals(s)) p.apply(set);
        fill();
    }

    void keep() {
        String n = JOptionPane.showInputDialog(frame, "Name for this preset", "Save preset", JOptionPane.PLAIN_MESSAGE);
        if (n == null || n.isBlank()) return;
        saved.getAsJsonObject("presets").add(n.strip(), set.write());
        save();
        presetList();
        presets.setSelectedItem("\u2605 " + n.strip());
    }

    void fill() {
        tabs.removeAll();
        List<String> names = new ArrayList<>(List.of("World"));
        names.add("Commanders"); names.add("Start units");
        for (Rule r : rules) if (!names.contains(r.kind())) names.add(r.kind());
        String q = search.getText().strip().toLowerCase();
        for (String t : names) {
            long on = rules.stream().filter(r -> r.kind().equals(t) && set.rules.contains(r.id())).count();
            tabs.add(button(t + (on > 0 ? "  " + on : ""), t.equals(tab) && q.isEmpty(), () -> { tab = t; if (search.getText().isEmpty()) fill(); else search.setText(""); }));
        }
        list.removeAll();
        if (q.isEmpty() && tab.equals("Commanders")) makers();
        if (q.isEmpty() && tab.equals("Start units")) starts();
        for (var g : WorldOption.GROUPS.entrySet()) {
            boolean head = false;
            for (WorldOption o : g.getValue()) if (q.isEmpty() ? tab.equals("World") : (o.title + " " + o.text + " " + g.getKey()).toLowerCase().contains(q)) { if (!head) { list.add(heading(g.getKey())); head = true; } list.add(option(o)); }
        }
        for (Rule r : rules) if (q.isEmpty() ? r.kind().equals(tab) : (r.title() + " " + r.text() + " " + r.id()).toLowerCase().contains(q)) list.add(rule(r));
        if (list.getComponentCount() == 0) { JLabel l = label("Nothing found for \u201C" + search.getText() + "\u201D.", BODY, SOFT); l.setBorder(new EmptyBorder(14, 14, 14, 14)); list.add(l); }
        tabs.revalidate(); list.revalidate(); list.repaint(); tabs.repaint();
        sum();
    }

    // ---- commanders you make yourself

    static final String[][] RACES = {{"space_marines", "Space Marines"}, {"chaos", "Chaos"}, {"orks", "Orks"}, {"eldar", "Eldar"}, {"guard", "Imperial Guard"}, {"necrons", "Necrons"}, {"tau", "Tau"}, {"sisters", "Sisters of Battle"}, {"dark_eldar", "Dark Eldar"}, {"tyranids", "Tyranids"}, {"daemons", "Daemons"}, {"inquisition", "Inquisition"}};
    static final String[][] TRAITS = {
        {"bold", "Boldness", "Careful", "Bold", "How good the odds must be before he attacks."},
        {"greedy", "Hunger for land", "Modest", "Greedy", "How many points and new bases he goes for."},
        {"sly", "Cunning", "Straight", "Sly", "Ambushes, mines, tunnels, feints and night raids."},
        {"patient", "Patience", "Hasty", "Patient", "How long he builds up before the first big attack."},
        {"tanks", "Tanks", "Infantry", "Tanks", "What he spends his money on."},
        {"builder", "Defences", "Few", "A fort", "Turrets, walls, bunkers and forts at his points."}};
    int race = 0;
    JsonObject made;

    Path madeFile() { return config.resolve("dowcraft-apocalypse-commanders.json"); }

    JsonObject one() {
        if (made == null) { JsonElement e = json(madeFile()); made = e.isJsonObject() ? e.getAsJsonObject() : new JsonObject(); }
        String k = RACES[race][0];
        if (!made.has(k)) made.add(k, new JsonObject());
        return made.getAsJsonObject(k);
    }

    void keepMade() { try { Files.createDirectories(config); Files.writeString(madeFile(), GSON.toJson(made)); } catch (java.io.IOException e) { show("Commanders", "The file could not be written: " + e.getMessage()); } }

    /** One commander for each race: his name, his character and how he talks. */
    void makers() {
        list.add(heading("Your own enemy commanders"));
        JComboBox<String> which = combo(java.util.Arrays.stream(RACES).map(r -> r[1]).toArray(String[]::new));
        which.setSelectedIndex(race);
        which.setPreferredSize(new Dimension(230, 32));
        which.addActionListener(e -> { race = which.getSelectedIndex(); fill(); });
        list.add(line("Race", "Every race can have one commander of your own making. He leads every enemy army of that race, whatever the rule Personalities says.", which, null));
        JsonObject o = one();
        Switch on = new Switch(o.has("on") && o.get("on").getAsBoolean());
        Runnable flip = () -> { boolean b = !(o.has("on") && o.get("on").getAsBoolean()); o.addProperty("on", b); keepMade(); fill(); };
        on.addMouseListener(new MouseAdapter() { @Override public void mouseReleased(MouseEvent e) { flip.run(); } });
        list.add(line("Use my commander for " + RACES[race][1], "Off: this race keeps its usual commanders.", on, flip));
        list.add(line("Name", "Empty: one of the usual names.", words(o, "name", 300), null));
        for (String[] t : TRAITS) {
            double v = o.has(t[0]) ? o.get(t[0]).getAsDouble() : 1;
            JSlider s = new JSlider(0, 100, (int) Math.round(50 + 50 * Math.log(v) / Math.log(3)));
            s.setOpaque(false); s.setPreferredSize(new Dimension(230, 28));
            JLabel l = label("", SMALL, SOFT);
            l.setPreferredSize(new Dimension(80, 24));
            Runnable say = () -> l.setText(s.getValue() < 35 ? t[2] : s.getValue() > 65 ? t[3] : "Normal");
            say.run();
            s.addChangeListener(e -> { say.run(); if (!s.getValueIsAdjusting()) { o.addProperty(t[0], Math.round(100 * Math.pow(3, (s.getValue() - 50) / 50.0)) / 100.0); keepMade(); } });
            JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0)); p.setOpaque(false); p.add(l); p.add(s);
            list.add(line(t[1], t[4], p, null));
        }
        list.add(line("Who he is", "For the language model, in your own words: what he wants, what he hates, how he fights. For example: A bitter old general who lost his home world and never forgives. Empty: as usual for his race.", words(o, "how", 420), null));
        list.add(line("How he talks", "For the language model: his voice. For example: Short, dry sentences. Calls everyone lad.", words(o, "voice", 420), null));
    }

    // ---- whom you may begin a match as

    Path startFile() { return config.resolve("dowcraft-apocalypse-start.json"); }

    void starts() {
        list.add(heading("Who can you start as?"));
        JComboBox<String> which = combo(java.util.Arrays.stream(RACES).map(r -> r[1]).toArray(String[]::new));
        which.setSelectedIndex(race);
        which.setPreferredSize(new Dimension(230, 32));
        which.addActionListener(e -> { race = which.getSelectedIndex(); fill(); });
        list.add(line("Race", "Automatic: units that are too strong for the first minute are left out. Never and Always are your own word on it. It counts from the next world you open.", which, null));
        JsonElement known = json(config.resolve("dowcraft-apocalypse-costs-list.json")), kept = json(startFile());
        java.util.Set<String> never = new java.util.TreeSet<>(), always = new java.util.TreeSet<>();
        if (kept.isJsonObject()) for (var x : java.util.Map.of("never", never, "always", always).entrySet()) if (kept.getAsJsonObject().has(x.getKey())) kept.getAsJsonObject().getAsJsonArray(x.getKey()).forEach(e -> x.getValue().add(e.getAsString()));
        int n = 0;
        if (known.isJsonObject() && known.getAsJsonObject().has("items")) for (JsonElement e : known.getAsJsonObject().getAsJsonArray("items")) {
            JsonObject o = e.getAsJsonObject();
            String id = str(o, "id", "");
            if (!str(o, "kind", "").equals("squad") || !str(o, "race", "").equals(RACES[race][0])) continue;
            n++;
            JComboBox<String> c = combo("Automatic", "Never", "Always");
            c.setPreferredSize(new Dimension(130, 32));
            c.setSelectedIndex(never.contains(id) ? 1 : always.contains(id) ? 2 : 0);
            c.addActionListener(z -> {
                never.remove(id); always.remove(id);
                if (c.getSelectedIndex() == 1) never.add(id); else if (c.getSelectedIndex() == 2) always.add(id);
                JsonObject out = new JsonObject();
                for (var x : List.of("never", "always")) { com.google.gson.JsonArray a = new com.google.gson.JsonArray(); (x.equals("never") ? never : always).forEach(a::add); out.add(x, a); }
                try { Files.createDirectories(config); Files.writeString(startFile(), GSON.toJson(out)); } catch (java.io.IOException q) { show("Start units", "The file could not be written: " + q.getMessage()); }
            });
            list.add(line(str(o, "name", id), "Automatic, never, or always one of the choices when a match begins.", c, null));
        }
        if (n == 0) list.add(line("Start the game once to fill this list.", "", new JLabel(), null));
    }

    JTextField words(JsonObject o, String k, int wide) {
        JTextField f = field(str(o, k, ""));
        f.setPreferredSize(new Dimension(wide, 32));
        f.getDocument().addDocumentListener(new DocumentListener() {
            void now() { o.addProperty(k, f.getText()); keepMade(); }
            public void insertUpdate(DocumentEvent e) { now(); }
            public void removeUpdate(DocumentEvent e) { now(); }
            public void changedUpdate(DocumentEvent e) { now(); }
        });
        return f;
    }

    JPanel heading(String s) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(BACK);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(16, 14, 6, 14)));
        p.add(label(s, BODY, BRASS), BorderLayout.CENTER);
        return p;
    }

    JPanel line(String title, String text, JComponent c, Runnable click) {
        JPanel p = new JPanel(new BorderLayout(12, 0));
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(7, 14, 7, 14)));
        p.add(label(title, BODY, TEXT), BorderLayout.CENTER);
        p.add(c, BorderLayout.EAST);
        MouseAdapter m = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { p.setBackground(HOVER); show(title, text); }
            @Override public void mouseExited(MouseEvent e) { p.setBackground(CARD); }
            @Override public void mouseClicked(MouseEvent e) { if (click != null && e.getComponent() == p) click.run(); }
        };
        p.addMouseListener(m); c.addMouseListener(m);
        for (Component x : c.getComponents()) x.addMouseListener(m);
        return p;
    }

    /** A switch, drawn by hand so it reads the same on every Windows theme. */
    static final class Switch extends JComponent {
        boolean on;
        Switch(boolean on) { this.on = on; setPreferredSize(new Dimension(44, 24)); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int y = (getHeight() - 22) / 2;
            g.setColor(on ? BRASS : LINE); g.fillRoundRect(1, y, 42, 22, 22, 22);
            g.setColor(on ? BACK : SOFT); g.fillOval(on ? 23 : 4, y + 3, 16, 16);
        }
    }

    JPanel rule(Rule r) {
        Switch s = new Switch(set.rules.contains(r.id()));
        Runnable flip = () -> {
            if (!set.rules.remove(r.id())) {
                if (r.only()) rules.stream().filter(Rule::only).forEach(x -> set.rules.remove(x.id()));
                set.rules.add(r.id());
            }
            if (r.only()) fill(); else { s.on = set.rules.contains(r.id()); s.repaint(); sum(); }
        };
        s.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { flip.run(); } });
        return line(r.title(), r.text() + (r.only() ? " Only one rule of this sort can be on." : ""), s, flip);
    }

    JPanel option(WorldOption o) {
        double v = set.get(o);
        if (o.type == WorldOption.Type.TOGGLE) {
            Switch s = new Switch(v > 0);
            Runnable flip = () -> { set.set(o, set.get(o) > 0 ? 0 : 1); s.on = set.get(o) > 0; s.repaint(); };
            s.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { flip.run(); } });
            return line(o.title, o.text, s, flip);
        }
        if (o.type == WorldOption.Type.CHOICE) {
            JComboBox<String> c = combo(o.choices.toArray(new String[0]));
            c.setPreferredSize(new Dimension(270, 32));
            c.setSelectedIndex((int) Math.max(0, Math.min(o.choices.size() - 1, v)));
            c.addActionListener(e -> set.set(o, c.getSelectedIndex()));
            return line(o.title, o.text, c, null);
        }
        boolean log = o.type != WorldOption.Type.NUMBER && o.max / Math.max(0.01, o.min) > 8;
        double lo = log ? Math.max(o.min, o.type == WorldOption.Type.LOG ? 1 : 0.05) : o.min;
        JSlider s = new JSlider(0, 1000, at(v, lo, o.max, log));
        s.setPreferredSize(new Dimension(170, 28)); s.setOpaque(false); s.setFocusable(false);
        s.setUI(new javax.swing.plaf.basic.BasicSliderUI(s) {
            @Override public void paintTrack(Graphics g) { g.setColor(LINE); g.fillRect(trackRect.x, trackRect.y + trackRect.height / 2 - 2, trackRect.width, 4); g.setColor(BRASS); g.fillRect(trackRect.x, trackRect.y + trackRect.height / 2 - 2, Math.max(0, thumbRect.x - trackRect.x), 4); }
            @Override public void paintThumb(Graphics g) { ((Graphics2D) g).setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setColor(BRASS); g.fillOval(thumbRect.x, trackRect.y + trackRect.height / 2 - 7, 14, 14); }
            @Override protected Dimension getThumbSize() { return new Dimension(14, 18); }
            @Override public void paintFocus(Graphics g) {}
        });
        JTextField n = field(num(v));
        n.setPreferredSize(new Dimension(76, 30)); n.setHorizontalAlignment(JTextField.RIGHT);
        n.setToolTipText("Type any number from " + num(o.min) + " to " + num(o.max));
        JLabel unit = label("", SMALL, SOFT);
        String plain = o.type == WorldOption.Type.LOG ? "blocks" : o.type == WorldOption.Type.TIMES ? "times" : "";
        Runnable warn = () -> unit.setText(o.heavy(set.get(o)) ? "can lag" : plain);
        warn.run();
        boolean[] busy = {false};
        s.addChangeListener(e -> {
            if (busy[0]) return;
            double t = s.getValue() / 1000.0, x = log ? lo * Math.pow(o.max / lo, t) : lo + (o.max - lo) * t;
            if (log && t == 0) x = o.min;
            if (o.type == WorldOption.Type.LOG) { double r = x < 100 ? 5 : x < 1000 ? 25 : x < 10000 ? 100 : 1000; x = Math.max(o.min, Math.round(x / r) * r); }
            else if (o.type == WorldOption.Type.TIMES) { double r = x < 2 ? 0.05 : x < 5 ? 0.25 : 0.5; x = Math.round(x / r) * r; if (Math.abs(x - 1) < 0.06) x = 1; }
            set.set(o, x);
            n.setText(num(set.get(o))); warn.run(); sum();
        });
        Runnable typed = () -> {
            try { set.set(o, Double.parseDouble(n.getText().replace(",", "").strip())); } catch (NumberFormatException ignored) {}
            busy[0] = true; s.setValue(at(set.get(o), lo, o.max, log)); busy[0] = false;
            n.setText(num(set.get(o))); warn.run(); sum();
        };
        n.addActionListener(e -> typed.run());
        n.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { typed.run(); } });
        unit.setPreferredSize(new Dimension(48, 20));
        JPanel c = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        c.setOpaque(false); c.add(s); c.add(n); c.add(unit);
        return line(o.title, o.text, c, null);
    }

    static int at(double v, double lo, double max, boolean log) {
        double t = log ? Math.log(Math.max(lo, v) / lo) / Math.log(max / lo) : (v - lo) / (max - lo);
        return (int) Math.round(Math.max(0, Math.min(1, t)) * 1000);
    }

    static String num(double v) { return v == Math.rint(v) ? String.format("%,d", (long) v) : String.valueOf(Math.round(v * 100) / 100.0); }

    // ---- play

    void save() {
        saved.addProperty("name", name.getText().strip());
        saved.addProperty("survival", style.getSelectedIndex() == 1 ? "true" : "false");
        saved.addProperty("mode", String.valueOf(mode.getSelectedIndex()));
        saved.addProperty("hard", String.valueOf(hard.getSelectedIndex()));
        try { Files.createDirectories(config); Files.writeString(own, GSON.toJson(saved)); } catch (Exception e) { oops("Could not save your choices: " + e.getMessage()); }
    }

    void oops(String s) { JOptionPane.showMessageDialog(frame, s, "DowCraft Apocalypse", JOptionPane.WARNING_MESSAGE); }

    boolean write() {
        frame.getContentPane().requestFocusInWindow();
        save();
        try {
            Path f = config.resolve("dowcraft-apocalypse.json");
            JsonElement e = json(f);
            JsonObject c = e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
            c.add("last_rules", set.write());
            Files.writeString(f, GSON.toJson(c));
            JsonObject l = new JsonObject();
            String a = (String) action.getSelectedItem();
            if (a.startsWith("New")) {
                l.addProperty("action", "new");
                l.addProperty("name", name.getText().strip());
                l.addProperty("mode", ((String) mode.getSelectedItem()).toLowerCase());
                l.addProperty("difficulty", ((String) hard.getSelectedItem()).toLowerCase());
                l.addProperty("seed", seed.getText().strip());
                l.addProperty("survival", style.getSelectedIndex() == 1);
            } else if (a.startsWith("Cont") && world.getSelectedItem() != null) {
                l.addProperty("action", "load");
                l.addProperty("world", folders.get((String) world.getSelectedItem()));
            }
            Files.writeString(config.resolve("dowcraft-apocalypse-launch.json"), GSON.toJson(l));
            return true;
        } catch (Exception e) {
            oops("Could not write the settings: " + e.getMessage());
            return false;
        }
    }

    void play() {
        if (!write()) return;
        String app = System.getenv("APPDATA");
        Path exe = Path.of(app == null ? "." : app, "Melty/mods/shared/minecraft/launcher/prismlauncher.exe");
        if (!Files.isRegularFile(exe)) { oops("The game was not found at\n" + exe + "\n\nStart Dawn of War once from Melty, then try again."); return; }
        try {
            new ProcessBuilder(exe.toString(), "--dir", home.resolve("game").toString(), "--launch", "dowcraft-apocalypse").directory(home.toFile()).start();
            play.setText("STARTING..."); play.setEnabled(false);
            show("The game is starting", "This takes a minute or two. The window closes by itself.");
            javax.swing.Timer t = new javax.swing.Timer(12000, e -> System.exit(0));
            t.setRepeats(false); t.start();
        } catch (Exception e) { oops("Could not start the game: " + e.getMessage()); }
    }
}
