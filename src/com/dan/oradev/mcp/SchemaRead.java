package com.dan.oradev.mcp;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.InfoComposer;
import com.dan.oradev.info.InfoDoc;
import com.dan.oradev.info.InfoMarkdown;
import com.dan.oradev.info.InfoOptions;
import com.dan.oradev.info.InfoReader;

import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ein gelesenes Schema: dieselben Angaben wie die Claude-Info. Die Sitzung merkt es sich zehn Minuten. */
final class SchemaRead {

    static final long KEEP_MS = 600000;
    /** So viele Schemata merkt sich eine Sitzung. */
    private static final int KEEP = 3;
    private static final String KEY = "schema ";

    private final String owner;
    private final boolean own;
    private final ConnectionProfile profile;
    private final InfoReader.Data data;
    private final long time = System.currentTimeMillis();
    private boolean samples;

    private SchemaRead(String owner, boolean own, ConnectionProfile profile, InfoReader.Data data) {
        this.owner = owner;
        this.own = own;
        this.profile = profile;
        this.data = data;
    }

    /** Das Schema, gelesen oder gemerkt. */
    static SchemaRead of(McpDb db, String owner, boolean fresh) throws SQLException, McpTool.Problem {
        SchemaRead known = fresh ? null : db.memory().get(SchemaRead.class, KEY + owner);
        if (known != null) {
            return known;
        }
        boolean own = db.user().equals(owner);
        SchemaRead r = new SchemaRead(owner, own, db.profile(), read(db, new InfoOptions(owner, own)));
        InfoReader.Result objects = r.data.get("CI:objcount");
        if (objects != null && objects.ok() && objects.rows().isEmpty()) {
            throw new McpTool.Problem("In „" + owner + "“ ist nichts zu sehen. Entweder ist das Schema leer, es gibt es nicht, oder die "
                    + "Verbindung darf nichts darin sehen. „schemata“ nennt die sichtbaren.");
        }
        db.memory().put(KEY + owner, r, KEEP_MS);
        db.memory().limit(KEY, KEEP);
        return r;
    }

    private static InfoReader.Data read(McpDb db, InfoOptions opt) throws SQLException {
        McpDb.SchemaSource src = db.new SchemaSource();
        InfoReader.Data d;
        try {
            d = InfoReader.read(src, opt, null, src::isOver);
        } catch (SQLException ex) {
            throw src.isOver() ? src.reason() : ex;
        }
        if (src.isOver()) {
            throw src.reason();
        }
        return d;
    }

    /** Liest die Beispielzeilen nach, falls das noch nicht geschah. */
    void needSamples(McpDb db) throws SQLException {
        if (samples) {
            return;
        }
        McpDb.SchemaSource src = db.new SchemaSource();
        try {
            InfoReader.readSamples(src, options().setSamples(true), data, src::isOver);
        } catch (SQLException ex) {
            throw src.isOver() ? src.reason() : ex;
        }
        samples = true;
    }

    InfoOptions options() {
        return new InfoOptions(owner, own).setProfileName(profile.getName()).setCreatedAt(time);
    }

    InfoReader.Data data() { return data; }

    String owner() { return owner; }

    /** „Gelesen um 10:31 in 4,2 s …“ */
    String stamp() {
        return "Gelesen um " + new SimpleDateFormat("HH:mm").format(new Date(time)) + " Uhr; gilt bis zu zehn Minuten, „neu_lesen“ liest sofort neu.";
    }

    /**
     * Die Kapitel als Markdown, nach ihrer Überschrift.
     *
     * @param withSamples mit dem Kapitel „Beispielzeilen“; sie müssen gelesen sein
     */
    Map<String, String> chapters(boolean withSamples) {
        InfoDoc doc = InfoComposer.compose(data, options().setSamples(withSamples), -1);
        Map<String, String> out = new LinkedHashMap<String, String>();
        String title = null;
        List<InfoDoc.Node> nodes = new ArrayList<InfoDoc.Node>();
        for (InfoDoc.Node n : doc.getNodes()) {
            if (n instanceof InfoDoc.Heading && ((InfoDoc.Heading) n).getLevel() == 1) {
                if (title != null) {
                    out.put(title, InfoMarkdown.render(nodes).trim());
                }
                title = ((InfoDoc.Heading) n).getText();
                nodes.clear();
            }
            nodes.add(n);
        }
        if (title != null) {
            out.put(title, InfoMarkdown.render(nodes).trim());
        }
        return out;
    }
}
