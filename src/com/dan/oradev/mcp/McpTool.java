package com.dan.oradev.mcp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ein Werkzeug des Servers: was Claude darüber liest, welche Angaben es braucht und was es tut. */
public abstract class McpTool {

    /** Eine Angabe zu einem Werkzeug; Text oder Ja/Nein, mehr braucht es bisher nicht. */
    public static final class Param {
        final String name;
        final String type;
        final String description;
        final boolean required;
        final List<String> choices;

        private Param(String name, String type, String description, boolean required, List<String> choices) {
            this.name = name;
            this.type = type;
            this.description = description;
            this.required = required;
            this.choices = choices;
        }

        /** Text; mit {@code choices} nur einer davon. */
        public static Param text(String name, String description, boolean required, String... choices) {
            return new Param(name, "string", description, required, Arrays.asList(choices));
        }

        /** Ja oder Nein, immer freiwillig. */
        public static Param flag(String name, String description) {
            return new Param(name, "boolean", description, false, Collections.<String>emptyList());
        }
    }

    /** Ein Fehler, den Claude lesen und beheben kann: falsche Angabe, nicht freigegeben, Datenbank meldet etwas. */
    public static final class Problem extends Exception {
        private static final long serialVersionUID = 1L;

        public Problem(String message) {
            super(message);
        }
    }

    private final String name;
    private final String title;
    private final String description;
    private final boolean readOnly;
    private final List<Param> params;

    protected McpTool(String name, String title, String description, boolean readOnly, Param... params) {
        this.name = name;
        this.title = title;
        this.description = description;
        this.readOnly = readOnly;
        this.params = Collections.unmodifiableList(Arrays.asList(params));
    }

    public final String getName() { return name; }
    public final boolean isReadOnly() { return readOnly; }

    /** Die Antwort als Markdown. Läuft im Arbeits-Thread des Servers, nie zwei zugleich. */
    protected abstract String run(Map<String, Object> args, McpCall call) throws Exception;

    /** Der Eintrag für {@code tools/list}. */
    final Map<String, Object> describe() {
        Map<String, Object> props = new LinkedHashMap<String, Object>();
        List<String> required = new ArrayList<String>();
        for (Param p : params) {
            Map<String, Object> one = new LinkedHashMap<String, Object>();
            one.put("type", p.type);
            one.put("description", p.description);
            if (!p.choices.isEmpty()) {
                one.put("enum", p.choices);
            }
            props.put(p.name, one);
            if (p.required) {
                required.add(p.name);
            }
        }
        Map<String, Object> schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        schema.put("properties", props);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        schema.put("additionalProperties", Boolean.FALSE);
        Map<String, Object> hints = new LinkedHashMap<String, Object>();
        hints.put("title", title);
        hints.put("readOnlyHint", readOnly);
        if (!readOnly) {
            hints.put("destructiveHint", Boolean.FALSE);
        }
        hints.put("openWorldHint", Boolean.FALSE);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("name", name);
        out.put("title", title);
        out.put("description", description);
        out.put("inputSchema", schema);
        out.put("annotations", hints);
        return out;
    }

    /** Prüft die Angaben gegen die Beschreibung; {@code null}, wenn alles passt. */
    final String problem(Map<String, Object> args) {
        for (Param p : params) {
            Object v = args.get(p.name);
            if (v == null) {
                if (p.required) {
                    return "Die Angabe „" + p.name + "“ fehlt: " + p.description;
                }
                continue;
            }
            if (p.type.equals("string") ? !(v instanceof String) : !(v instanceof Boolean)) {
                return "Die Angabe „" + p.name + "“ muss " + (p.type.equals("string") ? "ein Text" : "true oder false") + " sein.";
            }
            if (p.required && ((v instanceof String) && ((String) v).trim().isEmpty())) {
                return "Die Angabe „" + p.name + "“ ist leer: " + p.description;
            }
            if (!p.choices.isEmpty() && !p.choices.contains(v)) {
                return "„" + v + "“ gibt es bei „" + p.name + "“ nicht. Möglich: " + String.join(", ", p.choices) + ".";
            }
        }
        for (String given : args.keySet()) {
            boolean known = false;
            for (Param p : params) {
                known |= p.name.equals(given);
            }
            if (!known) {
                return "Die Angabe „" + given + "“ kennt „" + name + "“ nicht.";
            }
        }
        return null;
    }
}
