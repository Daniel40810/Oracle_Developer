package com.dan.oradev.user;

import com.dan.fDialog.FDialog;
import com.dan.ficons.FIconType;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.sql.Connection;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/**
 * Was die Dialoge der Benutzerverwaltung teilen: eine eigene DBA-Sitzung, damit ihre DDL nichts festschreibt, was in
 * einem Worksheet noch offen ist, Arbeit im Hintergrund mit Meldung in der Fußzeile und die Bausteine der Seiten.
 */
public abstract class WorkPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    static final Color WARN = new Color(0xE8A33D);
    static final Color ERR = new Color(0xE5534B);
    static final Color OK = new Color(0x4CC38A);

    final transient ConnectionManager manager;
    final transient UserWizard.Host host;
    transient Runnable close = () -> { };
    final JLabel message = new JLabel(" ");

    transient OraSession session;
    private transient SqlRunner runner;
    private String sessionProfile;
    boolean busy;
    boolean closed;

    WorkPanel(ConnectionManager manager, UserWizard.Host host) {
        super(new BorderLayout());
        this.manager = manager;
        this.host = host;
        setOpaque(true);
        setBackground(FTheme.getInstance().getBackground());
        setBorder(BorderFactory.createEmptyBorder(14, 22, 16, 22));
        message.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
    }

    /** Knöpfe und Anzeigen an den Stand anpassen. */
    abstract void afterStep();

    /** Passwörter aus Feldern und Speicher löschen. */
    abstract void wipe();

    /** Darf das Fenster zu? */
    abstract boolean mayClose();

    // ------------------------------------------------------------------ Dialog

    /** Zeigt die Seite als Dialog; kehrt zurück, wenn er geschlossen ist. */
    final void showDialog(Window owner, String title, FIconType logo, Dimension size) {
        final FDialog dialog = new FDialog(owner, title, true) {
            private static final long serialVersionUID = 1L;

            @Override
            public void dispose() {
                // auch das Kreuz oben fragt nach, wenn etwas erst halb fertig ist
                if (mayClose()) {
                    super.dispose();
                }
            }
        };
        dialog.setLogoType(logo);
        close = dialog::dispose;
        dialog.getComponentPane().setLayout(new BorderLayout());
        dialog.getComponentPane().add(this, BorderLayout.CENTER);
        dialog.setComponentPaneColor(FTheme.getInstance().getBackground());
        dialog.setPreferredDialogSize(size);
        Faerber.faerbe(dialog.getRootPane());
        paintTheme();
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        dispose();
    }

    void paintTheme() {
        setBackground(FTheme.getInstance().getBackground());
        message.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
    }

    /** Schließt die eigene Sitzung und löscht die Passwörter aus dem Speicher; läuft noch etwas, danach. */
    public void dispose() {
        closed = true;
        if (busy) {
            return;
        }
        closeSession();
        wipe();
    }

    // ------------------------------------------------------------------ Sitzung

    final void closeSession() {
        final OraSession s = session;
        final SqlRunner r = runner;
        session = null;
        runner = null;
        sessionProfile = null;
        if (r != null) {
            r.shutdown();
        }
        if (s != null) {
            Thread t = new Thread(() -> {
                try {
                    s.getConnection().close();
                } catch (Exception ex) {
                    // beim Schließen gibt es nichts mehr zu retten
                }
            }, "oradev-benutzer-schliessen");
            t.setDaemon(true);
            t.start();
        }
    }

    /** Öffnet die eigene Sitzung als {@code p}, wenn sie nicht schon offen ist, und macht dann weiter. */
    final void connect(final ConnectionProfile p, final Consumer<char[]> then) {
        if (session != null && p.getId().equals(sessionProfile)) {
            then.accept(null);
            return;
        }
        final char[] pw = host.password(SwingUtilities.getWindowAncestor(this), p);
        if (pw == null || pw.length == 0) {
            say("Ohne Passwort für " + p.getName() + " geht es nicht weiter.", WARN);
            return;
        }
        closeSession();
        begin("Verbinde mit " + p.shortLabel() + " …");
        new SwingWorker<OraSession, Void>() {
            @Override
            protected OraSession doInBackground() throws Exception {
                return manager.openPrivate(p, pw);
            }

            @Override
            protected void done() {
                try {
                    session = get();
                    runner = new SqlRunner(session);
                    sessionProfile = p.getId();
                    end();
                    if (!closed) {
                        then.accept(pw);
                    }
                } catch (Exception ex) {
                    end();
                    say(loginFailed(ConnectionManager.describeError(ex.getCause() != null ? ex.getCause() : ex)), ERR);
                } finally {
                    Arrays.fill(pw, '\0');
                }
            }
        }.execute();
    }

    /** Meldung zu einer gescheiterten Anmeldung. */
    String loginFailed(String error) {
        return "Anmeldung gescheitert: " + error;
    }

    /** Eine Arbeit auf der eigenen Sitzung. */
    interface Job<T> {
        T run(Connection con) throws Exception;
    }

    final <T> void work(String what, final Job<T> job, final Consumer<T> then, final UnaryOperator<String> error) {
        if (runner == null) {
            say("Die DBA-Verbindung ist geschlossen.", ERR);
            return;
        }
        begin(what);
        runner.work((con, watch) -> job.run(con), false, new SqlRunner.WorkCallback<T>() {
            @Override
            public void done(T value) {
                end();
                say(" ", null);
                if (!closed) {
                    then.accept(value);
                }
                afterStep();
            }

            @Override
            public void failed(OraError e) {
                end();
                say(error.apply(e.firstLine()), ERR);
                afterStep();
            }
        });
    }

    /** Fehlertext, wenn eine Verbindung die DBA-Sichten nicht lesen darf. */
    static String needsDba(String text) {
        return text.contains("ORA-00942") ? "Dieser Benutzer darf die DBA-Sichten nicht lesen. Bitte SYSTEM oder SYS (Rolle SYSDBA) nehmen." : text;
    }

    final void begin(String what) {
        busy = true;
        say(what, null);
        afterStep();
    }

    final void end() {
        busy = false;
        if (closed) {
            dispose();
        }
        afterStep();
    }

    final void say(String text, Color color) {
        message.setText(text == null || text.isEmpty() ? " " : text);
        message.setToolTipText(color == null ? null : text);
        message.setForeground(color == null ? FTheme.getInstance().getTextMuted() : color);
    }

    public boolean isBusy() { return busy; }
    public String getMessage() { return message.getText(); }
    public void setCloser(Runnable r) { close = r; }

    // ------------------------------------------------------------------ Bausteine

    static FTextfield field(String label) {
        FTextfield f = new FTextfield();
        f.setLabelText(label);
        return f;
    }

    static JLabel small(String text) {
        JLabel l = new JLabel(text);
        l.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        l.setForeground(FTheme.getInstance().getTextMuted());
        return l;
    }

    static JLabel text(String t, boolean bold) {
        JLabel l = new JLabel(t);
        Font f = FTheme.getInstance().getFont(FFontRole.BODY);
        l.setFont(bold ? f.deriveFont(Font.BOLD) : f);
        l.setForeground(FTheme.getInstance().getText());
        l.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
        return l;
    }

    static JPanel clear(java.awt.LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }

    static String html(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static JPanel pair(JComponent left, JComponent right) {
        JPanel p = clear(new BorderLayout(12, 0));
        p.add(left, BorderLayout.CENTER);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    /** Zwei Teile nebeneinander, gleich breit. */
    static JPanel halves(JComponent left, JComponent right) {
        JPanel p = clear(new java.awt.GridLayout(1, 2, 16, 0));
        p.add(left);
        p.add(right);
        return p;
    }

    /**
     * Ein Häkchen mit etwas Luft hinter dem Text: Unter Windows malt FCheckBox mit geglätteten Zeichen, die breiter
     * sind als vermessen, und schnitte sonst den letzten Buchstaben an.
     */
    static class Check extends com.dan.fcheckbox.FCheckBox {
        private static final long serialVersionUID = 1L;

        Check(String text) {
            super(text);
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(d.width + 8 + d.width / 16, d.height);
        }

        /** Wie ein Klick: Zustand setzen und die Hörer rufen. */
        void set(boolean on) {
            if (isSelected() != on) {
                setSelected(on);
                for (java.awt.event.ActionListener l : getActionListeners()) {
                    l.actionPerformed(new java.awt.event.ActionEvent(this, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
                }
            }
        }
    }

    /** Liste im Rollbereich, so breit wie dieser: gerollt wird nur nach unten. */
    static class Column extends JPanel implements Scrollable {
        private static final long serialVersionUID = 1L;

        Column() {
            super(new GridBagLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) { return 18; }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) { return Math.max(18, r.height - 18); }

        @Override
        public boolean getScrollableTracksViewportWidth() { return true; }

        @Override
        public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** Eine Seite aus Zeilen; am Ende bleibt Luft. */
    static final class Page {
        final JPanel panel = clear(new GridBagLayout());
        private final GridBagConstraints c = new GridBagConstraints();

        Page() {
            panel.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
            c.gridx = 0;
            c.gridy = 0;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.anchor = GridBagConstraints.NORTHWEST;
        }

        Page head(String text) {
            return add(text(text, true), c.gridy == 0 ? 0 : 16, 6);
        }

        Page add(JComponent x, int above, int below) {
            c.insets = new Insets(above, 0, below, 0);
            panel.add(x, c);
            c.gridy++;
            return this;
        }

        JPanel done() {
            c.weighty = 1;
            c.fill = GridBagConstraints.BOTH;
            panel.add(clear(new BorderLayout()), c);
            return panel;
        }
    }

    /** Beschriftung eines Profils in einer Auswahlliste. */
    static String label(ConnectionProfile p) {
        return p.getName() + "  ·  " + p.shortLabel();
    }

    /** {@code „A“, „B“ und „C“}. */
    static String names(List<ConnectionProfile> profiles) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < profiles.size(); i++) {
            sb.append(i == 0 ? "" : i == profiles.size() - 1 ? " und " : ", ").append('„').append(profiles.get(i).getName()).append('“');
        }
        return sb.toString();
    }
}
