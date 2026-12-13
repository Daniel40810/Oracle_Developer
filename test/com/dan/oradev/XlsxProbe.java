package com.dan.oradev;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Liest eine .xlsx-Mappe für die Tests zurück: alle Teile müssen wohlgeformtes
 * XML sein, die Blätter stehen mit Zellen (Typ, Wert, Format), fixierter Zeile,
 * Autofilter, Verweisen und Spaltenbreiten bereit.
 */
final class XlsxProbe {

    /** Eine Zelle. */
    static final class C {
        final String type;
        final String value;
        final int style;

        C(String type, String value, int style) {
            this.type = type;
            this.value = value;
            this.style = style;
        }

        boolean isNumber() {
            return type.isEmpty() || type.equals("n");
        }

        double number() {
            return Double.parseDouble(value);
        }
    }

    /** Ein Blatt. */
    static final class Sheet {
        String name;
        final Map<String, C> cells = new LinkedHashMap<String, C>();
        String freeze;
        String filter;
        String dimension;
        String orientation;
        String footer = "";
        String tabColor;
        final Map<String, String> links = new LinkedHashMap<String, String>();
        final List<Double> widths = new ArrayList<Double>();
        int lastRow;

        C get(String ref) {
            return cells.get(ref);
        }

        String text(String ref) {
            C c = cells.get(ref);
            return c == null ? null : c.value;
        }
    }

    final Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
    final List<Sheet> sheets = new ArrayList<Sheet>();
    final List<String> definedNames = new ArrayList<String>();
    final List<Integer> numFmts = new ArrayList<Integer>();
    final Map<Integer, String> formatCodes = new LinkedHashMap<Integer, String>();
    String contentTypes = "";
    String title = "";
    String problem;

    XlsxProbe(File file) throws Exception {
        this(Files.readAllBytes(file.toPath()));
    }

    XlsxProbe(byte[] data) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                parts.put(e.getName(), readAll(zip));
            }
        }
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(false);
        DocumentBuilder b = f.newDocumentBuilder();
        b.setErrorHandler(null);
        Map<String, Document> docs = new LinkedHashMap<String, Document>();
        for (Map.Entry<String, byte[]> p : parts.entrySet()) {
            try {
                docs.put(p.getKey(), b.parse(new ByteArrayInputStream(p.getValue())));
            } catch (Exception ex) {
                problem = "kein wohlgeformtes XML in " + p.getKey() + ": " + ex.getMessage();
                return;
            }
        }
        contentTypes = new String(parts.getOrDefault("[Content_Types].xml", new byte[0]), "UTF-8");
        Document core = docs.get("docProps/core.xml");
        if (core != null && core.getElementsByTagName("dc:title").getLength() > 0) {
            title = core.getElementsByTagName("dc:title").item(0).getTextContent();
        }
        Document styles = docs.get("xl/styles.xml");
        if (styles == null) {
            problem = "styles.xml fehlt";
            return;
        }
        NodeList fmts = styles.getElementsByTagName("numFmt");
        for (int i = 0; i < fmts.getLength(); i++) {
            Element n = (Element) fmts.item(i);
            formatCodes.put(Integer.parseInt(n.getAttribute("numFmtId")), n.getAttribute("formatCode"));
        }
        Element xfs = (Element) styles.getElementsByTagName("cellXfs").item(0);
        NodeList xf = xfs.getElementsByTagName("xf");
        if (Integer.parseInt(xfs.getAttribute("count")) != xf.getLength()) {
            problem = "cellXfs count stimmt nicht";
        }
        for (int i = 0; i < xf.getLength(); i++) {
            numFmts.add(Integer.parseInt(((Element) xf.item(i)).getAttribute("numFmtId")));
        }
        Document wb = docs.get("xl/workbook.xml");
        NodeList sh = wb.getElementsByTagName("sheet");
        NodeList dn = wb.getElementsByTagName("definedName");
        for (int i = 0; i < dn.getLength(); i++) {
            Element d = (Element) dn.item(i);
            definedNames.add(d.getAttribute("name") + "@" + d.getAttribute("localSheetId") + "=" + d.getTextContent());
        }
        for (int i = 0; i < sh.getLength(); i++) {
            Sheet s = new Sheet();
            s.name = ((Element) sh.item(i)).getAttribute("name");
            String part = "xl/worksheets/sheet" + (i + 1) + ".xml";
            Document d = docs.get(part);
            if (d == null || !contentTypes.contains("/" + part)) {
                problem = "Blatt " + part + " fehlt oder ohne Inhaltstyp";
                return;
            }
            read(d, s);
            sheets.add(s);
        }
    }

    private static void read(Document d, Sheet s) {
        Element dim = first(d, "dimension");
        s.dimension = dim == null ? null : dim.getAttribute("ref");
        Element pane = first(d, "pane");
        s.freeze = pane == null ? null : pane.getAttribute("topLeftCell") + "/" + pane.getAttribute("state");
        Element af = first(d, "autoFilter");
        s.filter = af == null ? null : af.getAttribute("ref");
        Element ps = first(d, "pageSetup");
        s.orientation = ps == null ? null : ps.getAttribute("orientation");
        Element ft = first(d, "oddFooter");
        s.footer = ft == null ? "" : ft.getTextContent();
        Element tab = first(d, "tabColor");
        s.tabColor = tab == null ? null : tab.getAttribute("rgb");
        NodeList cols = d.getElementsByTagName("col");
        for (int i = 0; i < cols.getLength(); i++) {
            s.widths.add(Double.parseDouble(((Element) cols.item(i)).getAttribute("width")));
        }
        NodeList hl = d.getElementsByTagName("hyperlink");
        for (int i = 0; i < hl.getLength(); i++) {
            Element h = (Element) hl.item(i);
            s.links.put(h.getAttribute("ref"), h.getAttribute("location"));
        }
        NodeList rows = d.getElementsByTagName("row");
        for (int i = 0; i < rows.getLength(); i++) {
            Element r = (Element) rows.item(i);
            s.lastRow = Math.max(s.lastRow, Integer.parseInt(r.getAttribute("r")));
        }
        NodeList cells = d.getElementsByTagName("c");
        for (int i = 0; i < cells.getLength(); i++) {
            Element c = (Element) cells.item(i);
            String t = c.getAttribute("t");
            String v;
            if (t.equals("inlineStr")) {
                v = c.getElementsByTagName("t").item(0).getTextContent();
            } else {
                NodeList vs = c.getElementsByTagName("v");
                v = vs.getLength() == 0 ? "" : vs.item(0).getTextContent();
            }
            String st = c.getAttribute("s");
            s.cells.put(c.getAttribute("r"), new C(t, v, st.isEmpty() ? 0 : Integer.parseInt(st)));
        }
    }

    private static Element first(Document d, String tag) {
        NodeList n = d.getElementsByTagName(tag);
        return n.getLength() == 0 ? null : (Element) n.item(0);
    }

    Sheet sheet(String name) {
        for (Sheet s : sheets) {
            if (s.name.equals(name)) {
                return s;
            }
        }
        return null;
    }

    List<String> names() {
        List<String> out = new ArrayList<String>();
        for (Sheet s : sheets) {
            out.add(s.name);
        }
        return out;
    }

    /** Zahlenformat-Code einer Zelle (eingebaute: „General“, „0“). */
    String format(C c) {
        int id = numFmts.get(c.style);
        if (id == 0) {
            return "General";
        }
        if (id == 1) {
            return "0";
        }
        return formatCodes.getOrDefault(id, "#" + id);
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
