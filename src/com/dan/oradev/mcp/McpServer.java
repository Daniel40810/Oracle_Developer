package com.dan.oradev.mcp;

import com.dan.oradev.gdal.Json;
import com.dan.oradev.sql.SecretMask;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Der Protokollkern: spricht MCP über zwei Datenströme, eine Nachricht je Zeile, und ruft die Werkzeuge auf.
 *
 * <p>Zwei Fassungen zugleich, weil nicht feststeht, welche Claude Desktop für lokale Server benutzt:</p>
 * <ul>
 * <li><b>Neu</b> (2026-07-28): keine Begrüßung; jede Anfrage nennt Fassung und Absender in {@code _meta}.</li>
 * <li><b>Alt</b> (bis 2025-11-25): erst {@code initialize}, danach gilt die ausgehandelte Fassung bis zum Ende des Prozesses.</li>
 * </ul>
 * <p>Die Fassung 2025-03-26 fehlt mit Absicht: Nur sie verlangt gebündelte Anfragen, und die versteht dieser Server nicht.</p>
 *
 * <p>Gelesen wird in einem Thread, die Werkzeuge laufen nacheinander in einem zweiten. So bleiben {@code ping} und der Abbruch
 * auch während einer langen Abfrage möglich.</p>
 */
public final class McpServer {

    public static final String MODERN = "2026-07-28";
    /** Neueste zuerst; sie ist die Antwort auf eine unbekannte alte Fassung. */
    public static final List<String> LEGACY =
            Collections.unmodifiableList(Arrays.asList("2025-11-25", "2025-06-18", "2024-11-05"));

    static final int PARSE_ERROR = -32700;
    static final int INVALID_REQUEST = -32600;
    static final int METHOD_NOT_FOUND = -32601;
    static final int INVALID_PARAMS = -32602;
    static final int INTERNAL_ERROR = -32603;
    static final int UNSUPPORTED_VERSION = -32022;

    private static final String META = "io.modelcontextprotocol/";
    /** So lange darf Claude die Werkzeugliste behalten; sie ändert sich nur mit dem Programm. */
    private static final long LIST_TTL_MS = 300000;
    /** So lange wartet das Ende auf einen laufenden Aufruf. */
    private static final int END_WAIT_S = 5;

    private final String name;
    private final String title;
    private final String version;
    private final String instructions;
    private final Map<String, McpTool> tools = new LinkedHashMap<String, McpTool>();
    private final PrintStream log;
    private final Map<Object, McpCall> running = new ConcurrentHashMap<Object, McpCall>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "oradev-mcp-werkzeug");
        t.setDaemon(true);
        return t;
    });

    private McpJournal journal;
    private OutputStream out;
    private String legacyVersion;
    private String legacyClient = "";

    /** @param log Mitschrift für Menschen, unter Claude Desktop landet sie in dessen Protokolldatei; nie die Standardausgabe */
    public McpServer(String name, String title, String version, String instructions, List<McpTool> tools, PrintStream log) {
        this.name = name;
        this.title = title;
        this.version = version;
        this.instructions = instructions;
        this.log = log;
        for (McpTool t : tools) {
            this.tools.put(t.getName(), t);
        }
    }

    /** Das Protokoll der Aufrufe auf der Platte; ohne es gibt es nur die Mitschrift. */
    public void setJournal(McpJournal journal) {
        this.journal = journal;
    }

    /** Bedient den Partner, bis er seine Seite schließt. */
    public void serve(InputStream in, OutputStream to) throws IOException {
        this.out = to;
        say("bereit, " + tools.size() + (tools.size() == 1 ? " Werkzeug" : " Werkzeuge"));
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            if (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
                line = line.substring(1);
            }
            if (!line.trim().isEmpty()) {
                receive(line);
            }
        }
        // Wer nur eine Datei hineinschiebt, bekommt seine Antworten noch; ein hängender Aufruf hält das Ende nicht auf
        worker.shutdown();
        try {
            if (!worker.awaitTermination(END_WAIT_S, TimeUnit.SECONDS)) {
                for (McpCall c : running.values()) {
                    c.cancel();
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        say("beendet");
    }

    // ------------------------------------------------------------------ Empfang

    @SuppressWarnings("unchecked")
    private void receive(String line) {
        Object msg;
        try {
            msg = Json.parse(line);
        } catch (IllegalArgumentException | StackOverflowError ex) {
            fail(null, PARSE_ERROR, "Kein gültiges JSON", null);
            return;
        }
        if (!(msg instanceof Map)) {
            fail(null, INVALID_REQUEST, "Erwartet wird ein einzelnes JSON-Objekt je Zeile", null);
            return;
        }
        Map<String, Object> m = (Map<String, Object>) msg;
        Object id = m.get("id");
        if (!(m.get("method") instanceof String)) {
            if (m.containsKey("result") || m.containsKey("error")) {
                return;     // eine Antwort; dieser Server fragt nie zurück
            }
            fail(usable(id) ? id : null, INVALID_REQUEST, "Die Methode fehlt", null);
            return;
        }
        String method = (String) m.get("method");
        Object p = m.get("params");
        if (!m.containsKey("id")) {
            notified(method, p);
            return;
        }
        if (!usable(id)) {
            fail(null, INVALID_REQUEST, "Die Kennung muss ein Text oder eine Zahl sein", null);
            return;
        }
        if (p != null && !(p instanceof Map)) {
            fail(id, INVALID_PARAMS, "„params“ muss ein Objekt sein", null);
            return;
        }
        Map<String, Object> params = p == null ? new LinkedHashMap<String, Object>() : (Map<String, Object>) p;
        try {
            asked(id, method, params);
        } catch (RuntimeException ex) {
            say("Fehler bei " + method + ": " + ex);
            fail(id, INTERNAL_ERROR, "Interner Fehler: " + ex.getClass().getSimpleName(), null);
        }
    }

    private static boolean usable(Object id) {
        return id instanceof String || (id instanceof Double && !((Double) id).isNaN() && !((Double) id).isInfinite());
    }

    private void notified(String method, Object params) {
        if (method.equals("notifications/cancelled")) {
            Object id = Json.at(params, "requestId");
            McpCall c = id == null ? null : running.get(id);
            if (c != null) {
                say("abgebrochen");
                c.cancel();
            }
        }
        // alles andere, auch „notifications/initialized“, braucht keine Reaktion
    }

    private void asked(Object id, String method, Map<String, Object> params) {
        if (method.equals("initialize")) {
            initialize(id, params);
            return;
        }
        Object meta = params.get("_meta");
        Object asked = Json.at(meta, META + "protocolVersion");
        if (asked != null) {
            modern(id, method, params, meta, asked);
        } else if (legacyVersion != null) {
            legacy(id, method, params);
        } else if (method.equals("ping")) {
            answer(id, new LinkedHashMap<String, Object>(), false);
        } else {
            fail(id, INVALID_PARAMS, "In „_meta“ fehlt " + META + "protocolVersion (Fassung " + MODERN
                    + "), oder es fehlt vorher „initialize“ (bis " + LEGACY.get(0) + ")", null);
        }
    }

    // ------------------------------------------------------------------ Neue Fassung

    private void modern(Object id, String method, Map<String, Object> params, Object meta, Object asked) {
        if (!MODERN.equals(asked)) {
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("supported", Collections.singletonList(MODERN));
            data.put("requested", asked);
            fail(id, UNSUPPORTED_VERSION, "Diese Protokoll-Fassung kennt der Server nicht", data);
            return;
        }
        if (!(Json.at(meta, META + "clientCapabilities") instanceof Map)) {
            fail(id, INVALID_PARAMS, "In „_meta“ fehlt " + META + "clientCapabilities", null);
            return;
        }
        if (method.equals("server/discover")) {
            Map<String, Object> r = new LinkedHashMap<String, Object>();
            r.put("supportedVersions", Collections.singletonList(MODERN));
            r.put("capabilities", capabilities());
            r.put("instructions", instructions);
            cacheable(r);
            answer(id, r, true);
        } else if (method.equals("tools/list")) {
            Map<String, Object> r = toolList();
            cacheable(r);
            answer(id, r, true);
        } else if (method.equals("tools/call")) {
            call(id, params, new McpCall(client(Json.at(meta, META + "clientInfo")), MODERN, true));
        } else {
            fail(id, METHOD_NOT_FOUND, "Unbekannte Methode: " + method, null);
        }
    }

    private static void cacheable(Map<String, Object> r) {
        r.put("ttlMs", LIST_TTL_MS);
        r.put("cacheScope", "public");
    }

    // ------------------------------------------------------------------ Alte Fassung

    private void initialize(Object id, Map<String, Object> params) {
        Object wanted = params.get("protocolVersion");
        legacyVersion = LEGACY.contains(wanted) ? (String) wanted : LEGACY.get(0);
        legacyClient = client(params.get("clientInfo"));
        say("Begrüßung von " + legacyClient + ", gewünscht " + wanted + ", vereinbart " + legacyVersion);
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("protocolVersion", legacyVersion);
        r.put("capabilities", capabilities());
        r.put("serverInfo", serverInfo());
        r.put("instructions", instructions);
        answer(id, r, false);
    }

    private void legacy(Object id, String method, Map<String, Object> params) {
        if (method.equals("ping")) {
            answer(id, new LinkedHashMap<String, Object>(), false);
        } else if (method.equals("tools/list")) {
            answer(id, toolList(), false);
        } else if (method.equals("tools/call")) {
            call(id, params, new McpCall(legacyClient, legacyVersion, false));
        } else {
            fail(id, METHOD_NOT_FOUND, "Unbekannte Methode: " + method, null);
        }
    }

    // ------------------------------------------------------------------ Gemeinsames

    private static Map<String, Object> capabilities() {
        Map<String, Object> c = new LinkedHashMap<String, Object>();
        c.put("tools", new LinkedHashMap<String, Object>());
        return c;
    }

    private Map<String, Object> serverInfo() {
        Map<String, Object> i = new LinkedHashMap<String, Object>();
        i.put("name", name);
        i.put("title", title);
        i.put("version", version);
        return i;
    }

    private static String client(Object info) {
        String n = Json.text(info, "name");
        String v = Json.text(info, "version");
        return n == null ? "ohne Namen" : v == null ? n : n + " " + v;
    }

    private Map<String, Object> toolList() {
        List<Object> l = new ArrayList<Object>();
        for (McpTool t : tools.values()) {
            l.add(t.describe());
        }
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("tools", l);
        return r;
    }

    @SuppressWarnings("unchecked")
    private void call(final Object id, Map<String, Object> params, final McpCall call) {
        final McpTool tool = tools.get(params.get("name"));
        Object a = params.get("arguments");
        if (tool == null) {
            fail(id, INVALID_PARAMS, "Unbekanntes Werkzeug: " + params.get("name"), null);
            return;
        }
        if (a != null && !(a instanceof Map)) {
            fail(id, INVALID_PARAMS, "„arguments“ muss ein Objekt sein", null);
            return;
        }
        final Map<String, Object> args = a == null ? new LinkedHashMap<String, Object>() : (Map<String, Object>) a;
        String problem = tool.problem(args);
        if (problem != null) {
            result(id, problem, true, call.isModern());
            return;
        }
        if (running.putIfAbsent(id, call) != null) {
            fail(id, INVALID_REQUEST, "Unter dieser Kennung läuft schon ein Aufruf", null);
            return;
        }
        worker.execute(() -> work(id, tool, args, call));
    }

    private void work(Object id, McpTool tool, Map<String, Object> args, McpCall call) {
        long t0 = System.nanoTime();
        String text;
        boolean error = true;
        try {
            if (call.isCancelled()) {
                running.remove(id);
                return;
            }
            text = tool.run(args, call);
            error = false;
        } catch (McpTool.Problem ex) {
            text = ex.getMessage();
        } catch (Exception | LinkageError | StackOverflowError | OutOfMemoryError ex) {
            text = "„" + tool.getName() + "“ ist gescheitert: " + (ex.getMessage() == null ? ex.toString() : ex.getMessage());
        }
        // Erst austragen, dann antworten: Danach darf der Partner die Kennung wieder verwenden
        running.remove(id);
        long ms = (System.nanoTime() - t0) / 1000000;
        if (call.isCancelled()) {
            say(tool.getName() + ": abgebrochen nach " + ms + " ms");
            note(tool, call, "abgebrochen", ms, 0);
            return;
        }
        say(tool.getName() + ": " + (error ? "Fehler" : text.length() + " Zeichen") + ", " + ms + " ms");
        note(tool, call, error ? "Fehler" : "ok", ms, text == null ? 0 : text.length());
        result(id, text, error, call.isModern());
    }

    private void note(McpTool tool, McpCall call, String outcome, long ms, int chars) {
        if (journal != null) {
            try {
                journal.add(tool.getName(), call.getConnection(), outcome, ms, chars);
            } catch (IOException | RuntimeException ex) {
                say("Protokoll nicht geschrieben: " + ex.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ Senden

    /** Jeder Text geht durch die Maske: Was ein Werkzeug liefert, kann ein Passwort aus fremdem Quelltext enthalten. */
    private void result(Object id, String text, boolean error, boolean modern) {
        Map<String, Object> part = new LinkedHashMap<String, Object>();
        part.put("type", "text");
        part.put("text", SecretMask.mask(text == null ? "" : text));
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("content", Collections.singletonList(part));
        r.put("isError", error);
        answer(id, r, modern);
    }

    private void answer(Object id, Map<String, Object> result, boolean modern) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        if (modern) {
            Map<String, Object> r = new LinkedHashMap<String, Object>();
            r.put("resultType", "complete");
            r.putAll(result);
            r.put("_meta", Collections.singletonMap(META + "serverInfo", serverInfo()));
            m.put("result", r);
        } else {
            m.put("result", result);
        }
        send(m);
    }

    private void fail(Object id, int code, String message, Map<String, Object> data) {
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        e.put("code", code);
        e.put("message", SecretMask.mask(message));
        if (data != null) {
            e.put("data", data);
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        if (id != null) {
            m.put("id", id);
        }
        m.put("error", e);
        say("abgelehnt: " + code + " " + message);
        send(m);
    }

    private void send(Map<String, Object> message) {
        byte[] b = (JsonWriter.write(message) + "\n").getBytes(StandardCharsets.UTF_8);
        synchronized (this) {
            try {
                out.write(b);
                out.flush();
            } catch (IOException ex) {
                say("Der Partner liest nicht mehr: " + ex.getMessage());
            }
        }
    }

    private void say(String text) {
        log.println(new SimpleDateFormat("HH:mm:ss").format(new Date()) + " " + SecretMask.mask(text));
    }
}
