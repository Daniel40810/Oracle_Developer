package com.dan.oradev.text;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fsplitpane.FSplitPane;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.chart.ChartColors;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;

/**
 * Entitäten eines Texts mit {@code CTX_ENTITY.EXTRACT}: oben Policy, Typen und der
 * Schalter „Umschrift“, in der Mitte der Text mit den Funden (Farbe je Typ), unten
 * die Funde als Tabelle. Ein Klick auf eine Zeile springt zur Fundstelle.
 *
 * <p>Zwei Verwendungen: in der Objektansicht einer Policy als „Probe“ (fester
 * Policy-Name, Text zum Eintippen) und in der Werkbank als Pille „Entitäten“
 * (Policy wählbar, Text = das Dokument des gewählten Treffers, nur lesend).</p>
 */
public final class EntityView extends JPanel {

    private static final long serialVersionUID = 1L;

    /**
     * Deutscher Beispieltext der Probe, mit allem, woran EXTRACT ohne Umschrift
     * scheitert: Fähre (ä), Grad-Zeichen, „weiß“. Die Koordinate steht mitten im
     * Satz – direkt vor dem Satzpunkt findet EXTRACT sie nicht (Phase 27, Grenzen).
     */
    public static final String SAMPLE = "Der Kutter Seeadler meldet bei 54°11,2'N 007°53,4'E einen Wassereinbruch. "
            + "Die Fähre Uthlande läuft am 13.12.2026 aus Wyk aus; das Leuchtfeuer Blitz weiß 10 s ist in Sicht.";

    /** Englischer Beispieltext für Policies mit Oracles Regeln und Wörterbuch (Name mit „EN“). */
    public static final String SAMPLE_EN = "Professor Maria Weber flew from Hamburg to London on 14 December 2026. "
            + "Contact her at maria.weber@example.com or call +49 40 1234567.";

    /** Der Beispieltext passend zur Policy: englisch, wenn der Name „EN“ als Teil hat. */
    public static String sampleFor(String policy) {
        return policy != null && policy.toUpperCase(java.util.Locale.ROOT).matches(".*(^|_)EN($|_).*") ? SAMPLE_EN : SAMPLE;
    }

    private final transient SqlRunner runner;
    private final String fixedPolicy;
    private final FComboBox policyBox = new FComboBox();
    private final FTextfield types = new FTextfield();
    private final FCheckBox umschrift = new FCheckBox("Umschrift");
    private final FButton run = new FButton("Entitäten suchen");
    private final JTextPane text = new JTextPane();
    private final ResultGrid grid = new ResultGrid();
    private final JLabel note = new JLabel(" ");
    private final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    private final FSplitPane split;
    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();
    private transient List<Entities.Entity> found = Collections.emptyList();
    private final Map<String, Color> typeColors = new LinkedHashMap<String, Color>();
    private String noteText = " ";
    private boolean noteError;
    private int generation;
    private int pending;
    private boolean policiesLoaded;
    private Runnable listener;

    /**
     * @param policy   fester Name der Policy (Probe) oder {@code null}: Auswahl aus den Policies des Benutzers
     * @param editable ob der Text eingetippt werden darf
     */
    public EntityView(SqlRunner runner, String policy, boolean editable) {
        super(new BorderLayout());
        this.runner = runner;
        this.fixedPolicy = policy;
        types.setLabelText("Typen, durch Komma (leer: alle)");
        types.setToolTipText("Grenzt EXTRACT auf diese Typen ein, z. B. city, schiffsname; Groß/klein egal");
        types.setPreferredSize(new Dimension(230, types.getPreferredSize().height));
        umschrift.setSelected(true);
        umschrift.setOpaque(false);
        umschrift.setToolTipText("<html>EXTRACT kennt nur Englisch und verschluckt nach ä, ö, ü, ß und ° den folgenden Leerraum.<br>"
                + "Mit Umschrift bekommt es den Text in ASCII (ä→a, ß→s, °→# …), gleich lang;<br>"
                + "die Funde kommen aus dem Original. Eigene Regeln müssen dann in Umschrift geschrieben sein.</html>");
        umschrift.addActionListener(e -> extract());
        run.setVariant(FButtonVariant.PRIMARY);
        run.addActionListener(e -> extract());
        if (policy == null) {
            policyBox.setToolTipText("Extraktions-Policy des angemeldeten Benutzers (CTX_USER_EXTRACT_POLICIES)");
            policyBox.setPreferredSize(new Dimension(220, policyBox.getPreferredSize().height));
            policyBox.addActionListener(e -> {
                if (policiesLoaded) {
                    extract();
                }
            });
            bar.add(policyBox);
        }
        bar.add(types);
        bar.add(umschrift);
        bar.add(run);
        text.setEditable(editable);
        if (editable) {
            text.setText(sampleFor(policy));
        }
        grid.setLoader(new ResultGrid.Loader() {
            @Override
            public void fetchMore(ResultCursor cursor) { }

            @Override
            public void fetchAll(ResultCursor cursor, Runnable done) {
                done.run();
            }
        });
        grid.getTable().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showEntity(grid.getSelectedRow());
            }
        });
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(bar, BorderLayout.CENTER);
        note.setBorder(BorderFactory.createEmptyBorder(0, 10, 4, 10));
        top.add(note, BorderLayout.SOUTH);
        FScrollPane scroll = new FScrollPane(text);
        split = FSplitPane.verticalSplit(scroll, grid);
        split.setDividerPosition(0.45);
        add(top, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        applyTheme();
    }

    // ------------------------------------------------------------------ Zugriff (Programm, Tests)

    public FComboBox getPolicyBox() { return policyBox; }
    public FTextfield getTypesField() { return types; }
    public FCheckBox getUmschriftBox() { return umschrift; }
    public FButton getRunButton() { return run; }
    public JTextPane getTextPane() { return text; }
    public ResultGrid getGrid() { return grid; }
    public List<Entities.Entity> getFound() { return Collections.unmodifiableList(found); }
    public String getNote() { return noteText; }
    public boolean isNoteError() { return noteError; }
    public boolean isBusy() { return pending > 0; }

    /** Die gewählte Policy oder {@code null}. */
    public String getPolicy() {
        if (fixedPolicy != null) {
            return fixedPolicy;
        }
        Object o = policyBox.getSelectedItem();
        return o == null ? null : o.toString();
    }

    /** Die Policies, aus denen gewählt werden kann. */
    public List<String> getPolicies() {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < policyBox.getItemCount(); i++) {
            out.add(String.valueOf(policyBox.getItemAt(i)));
        }
        return out;
    }

    /** Wird nach jedem Ergebnis aufgerufen (die Werkbank zeigt dann den Status). */
    public void setListener(Runnable listener) {
        this.listener = listener;
    }

    /** Die markierten Funde als Text (für Tests). */
    public List<String> getMarkedTexts() {
        List<String> out = new ArrayList<String>();
        for (Highlighter.Highlight h : text.getHighlighter().getHighlights()) {
            try {
                out.add(text.getText(h.getStartOffset(), h.getEndOffset() - h.getStartOffset()));
            } catch (BadLocationException ex) {
                // Markierung und Text passen zusammen
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ Ablauf

    /** Liest die Policies des Benutzers in die Auswahl (nur ohne festen Namen); danach {@code done}. */
    public void loadPolicies(Runnable done) {
        if (fixedPolicy != null) {
            if (done != null) {
                done.run();
            }
            return;
        }
        pending++;
        runner.work((con, w) -> Entities.policies(con, w), false, new SqlRunner.WorkCallback<List<String>>() {
            @Override
            public void done(List<String> list) {
                pending--;
                Object before = policyBox.getSelectedItem();
                policiesLoaded = false;
                policyBox.removeAllItems();
                for (String p : list) {
                    policyBox.addItem(p);
                }
                if (before != null && list.contains(before.toString())) {
                    policyBox.setSelectedItem(before);
                } else if (!list.isEmpty()) {
                    policyBox.setSelectedIndex(preferred(list));
                }
                policiesLoaded = true;
                policyBox.setEnabled(!list.isEmpty());
                if (list.isEmpty()) {
                    setNote("Keine Extraktions-Policy im Schema des angemeldeten Benutzers (CTX_ENTITY.CREATE_EXTRACT_POLICY)", false);
                }
                if (done != null) {
                    done.run();
                }
            }

            @Override
            public void failed(OraError error) {
                pending--;
                setNote("Policies nicht lesbar: " + error.firstLine(), true);
                if (done != null) {
                    done.run();
                }
            }
        });
    }

    /** Setzt die Policies zur Auswahl ohne Abfrage (die Werkbank liest sie beim Laden mit). */
    public void setPolicies(List<String> list) {
        if (fixedPolicy != null) {
            return;
        }
        Object before = policyBox.getSelectedItem();
        policiesLoaded = false;
        policyBox.removeAllItems();
        for (String p : list) {
            policyBox.addItem(p);
        }
        if (before != null && list.contains(before.toString())) {
            policyBox.setSelectedItem(before);
        } else if (!list.isEmpty()) {
            policyBox.setSelectedIndex(preferred(list));
        }
        policyBox.setEnabled(!list.isEmpty());
        policiesLoaded = true;
    }

    /** Vorbelegung: eine Policy mit „DE“ im Namen (die Werkbank zeigt meist deutsche Texte), sonst die erste. */
    private static int preferred(List<String> list) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).toUpperCase(java.util.Locale.ROOT).matches(".*(^|_)DE($|_).*")) {
                return i;
            }
        }
        return 0;
    }

    /** Setzt den Text (Werkbank: das Dokument) und löscht die alten Funde. */
    public void setText(String value) {
        generation++;
        text.setText(value == null ? "" : value);
        text.setCaretPosition(0);
        found = Collections.emptyList();
        text.getHighlighter().removeAllHighlights();
        grid.showResult(Entities.table(found).cursor(this));
        setNote(" ", false);
    }

    /** Leert Text und Funde und zeigt einen Hinweis (Werkbank: kein Treffer gewählt, Text nicht lesbar). */
    public void empty(String message, boolean error) {
        setText("");
        setNote(message, error);
    }

    /** Untersucht den Text mit der gewählten Policy. */
    public void extract() {
        final String policy = getPolicy();
        if (policy == null || policy.trim().isEmpty()) {
            setNote("Keine Extraktions-Policy gewählt", true);
            return;
        }
        final String value = text.getText();
        if (value.trim().isEmpty()) {
            setNote("Kein Text", true);
            return;
        }
        final String t = types.getText();
        final boolean u = umschrift.isSelected();
        final int gen = ++generation;
        pending++;
        setNote("sucht Entitäten …", false);
        runner.work((con, w) -> Entities.extract(con, w, policy, value, t, u), false,
                new SqlRunner.WorkCallback<List<Entities.Entity>>() {
                    @Override
                    public void done(List<Entities.Entity> list) {
                        pending--;
                        if (gen != generation) {
                            return;
                        }
                        show(list, u);
                        fire();
                    }

                    @Override
                    public void failed(OraError error) {
                        pending--;
                        if (gen != generation) {
                            return;
                        }
                        found = Collections.emptyList();
                        text.getHighlighter().removeAllHighlights();
                        grid.showResult(Entities.table(found).cursor(EntityView.this));
                        setNote(policy + ": " + error.firstLine(), true);
                        fire();
                    }
                });
    }

    private void fire() {
        if (listener != null) {
            listener.run();
        }
    }

    private void show(List<Entities.Entity> list, boolean u) {
        found = list;
        grid.showResult(Entities.table(list).cursor(this));
        paintMarks();
        String s = Entities.summary(list) + (u ? " · mit Umschrift" : " · ohne Umschrift");
        setNote(s, false);
    }

    private void paintMarks() {
        Highlighter h = text.getHighlighter();
        h.removeAllHighlights();
        typeColors.clear();
        int len = text.getDocument().getLength();
        for (Entities.Entity e : found) {
            int s = e.getOffset();
            int end = s + e.getLength();
            if (s < 0 || end > len || e.getLength() <= 0) {
                continue;
            }
            try {
                h.addHighlight(s, end, new DefaultHighlighter.DefaultHighlightPainter(FColors.withAlpha(colorOf(e.getType()), 110)));
            } catch (BadLocationException ex) {
                // außerhalb des Texts: übergehen
            }
        }
    }

    /** Farbe je Typ in der Reihenfolge des ersten Auftretens. */
    public Color colorOf(String type) {
        Color c = typeColors.get(type);
        if (c == null) {
            c = ChartColors.series(typeColors.size());
            typeColors.put(type, c);
        }
        return c;
    }

    private void showEntity(int row) {
        if (row < 0 || row >= found.size()) {
            return;
        }
        Entities.Entity e = found.get(row);
        int len = text.getDocument().getLength();
        int s = Math.max(0, Math.min(e.getOffset(), len));
        int end = Math.max(s, Math.min(e.getOffset() + e.getLength(), len));
        try {
            text.setCaretPosition(s);
            text.moveCaretPosition(end);
            Rectangle r = text.modelToView(s);
            if (r != null) {
                text.scrollRectToVisible(r);
            }
        } catch (BadLocationException | IllegalArgumentException ex) {
            // Stelle außerhalb des Texts
        }
    }

    private void setNote(String value, boolean error) {
        noteText = value;
        noteError = error;
        note.setText(value);
        note.setForeground(error ? OraLook.error() : OraLook.muted());
    }

    // ------------------------------------------------------------------ Aussehen

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    private void applyTheme() {
        setBackground(OraLook.bg());
        bar.setBackground(OraLook.surface());
        umschrift.setTextColor(OraLook.text());
        note.setFont(OraLook.font(FFontRole.CAPTION));
        note.setForeground(noteError ? OraLook.error() : OraLook.muted());
        text.setBackground(OraLook.surface());
        text.setForeground(OraLook.text());
        text.setCaretColor(OraLook.primary());
        text.setFont(OraLook.font(FFontRole.BODY));
        text.setSelectionColor(FColors.withAlpha(OraLook.primary(), 140));
        text.setSelectedTextColor(OraLook.text());
        if (!found.isEmpty()) {
            paintMarks();
        }
    }
}
