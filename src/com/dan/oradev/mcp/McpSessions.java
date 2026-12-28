package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ClaudeShares;
import com.dan.oradev.conn.ConnectionFactory;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.PasswordVault;
import com.dan.oradev.conn.ProfileStore;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Die Verbindungen des MCP-Servers: welche freigegeben sind und die offenen Sitzungen dazu, höchstens eine je Profil. Profile und
 * Freigaben liest er vor jedem Aufruf neu aus der Ablage von Oracle_Developer; nimmt der Benutzer eine zurück, gilt das ab dem
 * nächsten Aufruf. Er schreibt dort nichts.
 */
public final class McpSessions {

    /** Eine freigegebene Verbindung mit ihren Häkchen. */
    static final class Released {
        final ConnectionProfile profile;
        final Set<ClaudeShare> shares;

        Released(ConnectionProfile profile, Set<ClaudeShare> shares) {
            this.profile = profile;
            this.shares = shares;
        }
    }

    /** Eine Arbeit mit der Datenbank; danach ist die Transaktion zurückgerollt. */
    interface Work {
        String run(McpDb db) throws Exception;
    }

    /** Hört bei jeder Abfrage mit, auch bei gescheiterten; für den Prüflauf und die Suche nach langsamen Stellen. */
    public interface Trace {
        void query(String sql, long ms);
    }

    private static final class Open {
        final OraSession session;
        final String target;
        final McpMemory memory = new McpMemory();
        long used = System.currentTimeMillis();
        boolean busy;

        Open(OraSession session, String target) {
            this.session = session;
            this.target = target;
        }
    }

    static final String HOW_TO_RELEASE = "Freigeben kann nur der Benutzer, in Oracle_Developer: Rechtsklick auf die Verbindung, "
            + "„Für Claude freigeben …“.";

    /** So lange bleibt eine unbenutzte Sitzung offen. */
    private static final long IDLE_MS = 600000;
    /** Nach dieser Pause wird vor der Arbeit geprüft, ob die Sitzung noch lebt. */
    private static final long TRUST_MS = 20000;
    private static final int WRONG_PASSWORD = 1017;

    private final File data;
    private final File profileFile;
    private final File vaultFile;
    private final PasswordVault vault;
    private final ConnectionManager manager;
    private final Map<String, Open> open = new HashMap<String, Open>();
    /** Abgelehnte Passwörter: Profil und Stand des Tresors. Ohne diese Sperre könnten Wiederholungen das Konto sperren. */
    private final Map<String, String> refused = new HashMap<String, String>();
    private Thread janitor;
    private Trace trace;

    /**
     * @param data  Datenverzeichnis von Oracle_Developer; wird nur gelesen
     * @param vault {@code null}, wenn es hier keinen Tresor gibt
     */
    public McpSessions(File data, PasswordVault vault, ConnectionFactory factory) {
        this.data = data;
        this.profileFile = new File(data, "connections.properties");
        this.vaultFile = new File(data, "vault.properties");
        this.vault = vault;
        this.manager = new ConnectionManager((url, props) -> {
            // So steht der Server in V$SESSION und im Cockpit unter eigenem Namen
            props.setProperty("v$session.program", "Oracle_Developer MCP");
            return factory.open(url, props);
        });
    }

    public void setTrace(Trace trace) {
        this.trace = trace;
    }

    /** Datenverzeichnis von Oracle_Developer; nur zum Lesen. */
    File data() { return data; }

    /** Die freigegebenen Verbindungen nach Namen. Sitzungen zurückgenommener Freigaben schließt der Aufruf gleich mit. */
    List<Released> released() {
        List<Released> out = new ArrayList<Released>();
        List<String> ids = new ArrayList<String>();
        ClaudeShares shares = new ClaudeShares(new File(data, ClaudeShares.FILE));
        for (ConnectionProfile p : profiles()) {
            Set<ClaudeShare> s = shares.of(p);
            if (!s.isEmpty()) {
                out.add(new Released(p, s));
                ids.add(p.getId());
            }
        }
        synchronized (open) {
            for (Iterator<Map.Entry<String, Open>> it = open.entrySet().iterator(); it.hasNext();) {
                Map.Entry<String, Open> e = it.next();
                if (!ids.contains(e.getKey()) && !e.getValue().busy) {
                    close(e.getValue().session);
                    it.remove();
                }
            }
        }
        return out;
    }

    private List<ConnectionProfile> profiles() {
        // Beim Speichern ersetzt das Programm die Datei; dazwischen fehlt sie einen Augenblick
        File fresh = new File(profileFile.getParentFile(), profileFile.getName() + ".tmp");
        for (int i = 0; i < 20 && !profileFile.isFile() && fresh.isFile(); i++) {
            pause(25);
        }
        return new ProfileStore(profileFile).list();
    }

    /**
     * Die Verbindung zu einer Angabe von Claude: Name oder Anmeldung ({@code DEMO@PDBORCL}).
     *
     * @param name {@code null}, wenn Claude keine nennt; dann gilt die einzige, an der {@code need} freigegeben ist
     * @param need das Häkchen, das der Aufruf braucht
     * @param call erfährt den Namen der Verbindung für die Mitschrift
     */
    ConnectionProfile find(String name, ClaudeShare need, McpCall call) throws McpTool.Problem {
        List<Released> all = released();
        if (all.isEmpty()) {
            throw new McpTool.Problem("Keine Verbindung ist für Claude freigegeben. " + HOW_TO_RELEASE);
        }
        Released hit = name == null ? only(all, need) : named(all, name);
        call.setConnection(hit.profile.getName());
        if (!hit.shares.contains(need)) {
            throw new McpTool.Problem("An „" + hit.profile.getName() + "“ ist „" + need.getLabel() + "“ nicht freigegeben, nur: "
                    + ClaudeShare.list(hit.shares) + ". " + HOW_TO_RELEASE);
        }
        return hit.profile;
    }

    /** Ob an diesem Profil auch das andere Häkchen gesetzt ist. */
    boolean has(ConnectionProfile p, ClaudeShare share) {
        return new ClaudeShares(new File(data, ClaudeShares.FILE)).of(p).contains(share);
    }

    private static Released only(List<Released> all, ClaudeShare need) throws McpTool.Problem {
        List<Released> fit = new ArrayList<Released>();
        for (Released r : all) {
            if (r.shares.contains(need)) {
                fit.add(r);
            }
        }
        if (fit.size() == 1) {
            return fit.get(0);
        }
        if (fit.isEmpty()) {
            throw new McpTool.Problem("„" + need.getLabel() + "“ ist an keiner Verbindung freigegeben. " + HOW_TO_RELEASE);
        }
        throw new McpTool.Problem("Mehrere Verbindungen sind freigegeben, „verbindung“ muss eine nennen: " + names(fit) + ".");
    }

    private static Released named(List<Released> all, String name) throws McpTool.Problem {
        for (Released r : all) {
            if (r.profile.getName().equalsIgnoreCase(name)) {
                return r;
            }
        }
        Released hit = null;
        for (Released r : all) {
            if (r.profile.shortLabel().equalsIgnoreCase(name)) {
                if (hit != null) {
                    throw new McpTool.Problem("„" + name + "“ passt zu mehreren Verbindungen; bitte den Namen nennen: " + names(all) + ".");
                }
                hit = r;
            }
        }
        if (hit == null) {
            // Ob es die Verbindung gibt, sagt der Server mit Absicht nicht
            throw new McpTool.Problem("„" + name + "“ ist für Claude nicht freigegeben, oder es gibt die Verbindung nicht. Freigegeben: "
                    + names(all) + ".");
        }
        return hit;
    }

    private static String names(List<Released> l) {
        StringBuilder sb = new StringBuilder();
        for (Released r : l) {
            sb.append(sb.length() == 0 ? "" : ", ").append('„').append(r.profile.getName()).append('“');
        }
        return sb.toString();
    }

    /** Führt eine Arbeit in einer Nur-Lese-Transaktion auf der Sitzung des Profils aus; öffnet sie, wenn nötig. */
    String read(ConnectionProfile p, McpCall call, Work work) throws Exception {
        return run(p, call, true, work);
    }

    /** Wie {@link #read}, ohne die Nur-Lese-Sperre: Oracle legt einen Ausführungsplan in {@code PLAN_TABLE} ab. */
    String plan(ConnectionProfile p, McpCall call, Work work) throws Exception {
        return run(p, call, false, work);
    }

    private String run(ConnectionProfile p, McpCall call, boolean readOnly, Work work) throws Exception {
        Open o = session(p);
        McpDb db = new McpDb(o.session, call, o.memory, trace);
        boolean healthy = false;
        try {
            if (readOnly) {
                db.begin();
            } else {
                db.beginPlan();
            }
            String text = work.run(db);
            db.end();
            healthy = true;
            return text;
        } catch (SQLException ex) {
            throw new McpTool.Problem("Die Datenbank meldet über „" + p.getName() + "“: " + McpDb.reason(ex));
        } finally {
            if (!healthy) {
                healthy = rolledBack(db) && o.session.isAlive();
            }
            synchronized (open) {
                o.busy = false;
                o.used = System.currentTimeMillis();
                if (!healthy) {
                    open.remove(p.getId());
                    close(o.session);
                }
            }
        }
    }

    private static boolean rolledBack(McpDb db) {
        try {
            db.end();
            return true;
        } catch (SQLException | RuntimeException ex) {
            return false;
        }
    }

    private Open session(ConnectionProfile p) throws McpTool.Problem {
        String target = p.buildUrl() + ' ' + p.getUser() + ' ' + p.getRole();
        synchronized (open) {
            Open o = open.get(p.getId());
            if (o != null) {
                boolean fresh = System.currentTimeMillis() - o.used < TRUST_MS;
                if (o.target.equals(target) && (fresh || o.session.isAlive())) {
                    o.busy = true;
                    return o;
                }
                open.remove(p.getId());
                close(o.session);
            }
        }
        Open o = new Open(connect(p), target);
        o.busy = true;
        synchronized (open) {
            open.put(p.getId(), o);
            if (janitor == null) {
                janitor = new Thread(this::tidy, "oradev-mcp-aufraeumen");
                janitor.setDaemon(true);
                janitor.start();
            }
        }
        return o;
    }

    private OraSession connect(ConnectionProfile p) throws McpTool.Problem {
        String name = "„" + p.getName() + "“";
        if (vault == null) {
            throw new McpTool.Problem("Gemerkte Passwörter gibt es nur unter Windows; ohne sie kann der Server " + name + " nicht öffnen.");
        }
        String again = " Das geht nur in Oracle_Developer: die Verbindung bearbeiten, Passwort eingeben, „Passwort merken“ an, speichern.";
        if (!p.isSavePassword()) {
            throw new McpTool.Problem("Zu " + name + " ist kein Passwort gemerkt, und der Server kann nicht danach fragen." + again);
        }
        String state = p.getUser() + ' ' + vaultFile.lastModified();
        if (state.equals(refused.get(p.getId()))) {
            throw new McpTool.Problem("Das gemerkte Passwort zu " + name + " wurde vorhin abgelehnt (ORA-01017). Der Server versucht es "
                    + "nicht noch einmal, damit das Konto nicht gesperrt wird." + again);
        }
        char[] pw;
        try {
            pw = vault.load(p.getId());
        } catch (Exception ex) {
            throw new McpTool.Problem("Das gemerkte Passwort zu " + name + " ist nicht lesbar: " + ConnectionManager.describeError(ex));
        }
        if (pw == null || pw.length == 0) {
            throw new McpTool.Problem("Zu " + name + " liegt kein Passwort im Tresor." + again);
        }
        try {
            OraSession s = manager.openPrivate(p, pw);
            refused.remove(p.getId());
            return s;
        } catch (SQLException ex) {
            if (ex.getErrorCode() == WRONG_PASSWORD) {
                refused.put(p.getId(), state);
                throw new McpTool.Problem("Das gemerkte Passwort zu " + name + " lehnt die Datenbank ab (ORA-01017)." + again);
            }
            throw new McpTool.Problem(name + " lässt sich nicht öffnen: " + ConnectionManager.describeError(ex));
        } finally {
            Arrays.fill(pw, '\0');
        }
    }

    /** Schließt jede Minute, was lange niemand gebraucht hat. */
    private void tidy() {
        while (pause(60000)) {
            closeIdle(System.currentTimeMillis() - IDLE_MS);
        }
    }

    /** Schließt Sitzungen, die seit diesem Zeitpunkt nicht benutzt wurden. */
    void closeIdle(long before) {
        synchronized (open) {
            for (Iterator<Open> it = open.values().iterator(); it.hasNext();) {
                Open o = it.next();
                if (!o.busy && o.used <= before) {
                    close(o.session);
                    it.remove();
                }
            }
        }
    }

    /** Schließt alles; am Ende des Servers. */
    public void closeAll() {
        closeIdle(Long.MAX_VALUE);
    }

    int openCount() {
        synchronized (open) {
            return open.size();
        }
    }

    private static void close(OraSession s) {
        Connection con = s.getConnection();
        try {
            con.rollback();
        } catch (SQLException | RuntimeException ex) {
            // Schließen genügt
        }
        try {
            con.close();
        } catch (SQLException | RuntimeException ex) {
            // nichts mehr zu retten
        }
    }

    private static boolean pause(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
