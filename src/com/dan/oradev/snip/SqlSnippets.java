package com.dan.oradev.snip;

import java.util.ArrayList;
import java.util.List;

/**
 * Die mitgelieferten SQL-Bausteine: Standardanweisungen, PL/SQL-Gerüste
 * und, nach dem Vorbild des SQL Developer, Funktionen, Formate und Hinweise
 * nach Gruppen. Anweisungen sind ganze Zeilen; Funktionen und Formate sind
 * Ausdrücke für mitten in der Zeile. Platzhalter stehen klein geschrieben
 * (tabelle, spalte, bedingung; bei Oracle Text textspalte und text_index).
 */
final class SqlSnippets {

    static final String QUERY = "Abfragen";
    static final String DML = "Daten ändern";
    static final String DDL = "Tabellen und Objekte";
    static final String PLSQL = "PL/SQL";
    static final String CHAR = "Zeichenfunktionen";
    static final String NUMBER = "Zahlenfunktionen";
    static final String DATE = "Datum und Zeit";
    static final String CONVERT = "Umwandlung und NULL";
    static final String ANALYTIC = "Aggregat und Analyse";
    static final String PSEUDO = "Pseudospalten und Hinweise";
    static final String SPATIAL = "Spatial";
    static final String RASTER = "Raster";
    static final String TEXT = "Oracle Text";
    static final String DICT = "Dictionary";
    static final String ADMIN = "Verwaltung";

    private SqlSnippets() { }

    private static final List<Snippet> LIST = new ArrayList<Snippet>();

    /** Anweisung: ganze Zeilen. */
    private static void st(String category, String name, String description, String... lines) {
        LIST.add(new Snippet(name, category, Snippet.Language.SQL, description, String.join("\n", lines) + "\n", null));
    }

    /** Ausdruck für mitten in der Zeile. */
    private static void ex(String category, String name, String description, String text) {
        LIST.add(new Snippet(name, category, Snippet.Language.SQL, description, text, null));
    }

    static List<Snippet> all() {
        return new ArrayList<Snippet>(LIST);
    }

    static {
        // ------------------------------------------------------------ Abfragen
        st(QUERY, "SELECT", "Spalten, Bedingung, Sortierung",
            "SELECT spalte1, spalte2",
            "  FROM tabelle",
            " WHERE bedingung",
            " ORDER BY spalte1;");
        st(QUERY, "SELECT DISTINCT", "Jede Wertekombination nur einmal",
            "SELECT DISTINCT spalte1, spalte2",
            "  FROM tabelle",
            " ORDER BY spalte1, spalte2;");
        st(QUERY, "JOIN", "Nur Zeilen, die in beiden Tabellen ein Gegenstück haben",
            "SELECT a.spalte1, b.spalte2",
            "  FROM tabelle_a a",
            "  JOIN tabelle_b b ON b.a_id = a.id",
            " WHERE bedingung;");
        st(QUERY, "LEFT JOIN", "Alle Zeilen der linken Tabelle, rechts NULL, wo nichts passt",
            "SELECT a.spalte1, b.spalte2",
            "  FROM tabelle_a a",
            "  LEFT JOIN tabelle_b b ON b.a_id = a.id",
            " WHERE bedingung;");
        st(QUERY, "GROUP BY mit HAVING", "Gruppen bilden und nach Gruppenwerten filtern",
            "SELECT spalte, COUNT(*) AS anzahl, SUM(betrag) AS summe",
            "  FROM tabelle",
            " WHERE bedingung",
            " GROUP BY spalte",
            "HAVING COUNT(*) > 1",
            " ORDER BY anzahl DESC;");
        st(QUERY, "Unterabfrage mit IN", "Zeilen, deren Wert in einer zweiten Abfrage vorkommt",
            "SELECT *",
            "  FROM tabelle_a",
            " WHERE id IN (SELECT a_id",
            "                FROM tabelle_b",
            "               WHERE bedingung);");
        st(QUERY, "EXISTS / NOT EXISTS", "Zeilen mit (oder ohne) Gegenstück in einer zweiten Tabelle",
            "SELECT a.*",
            "  FROM tabelle_a a",
            " WHERE EXISTS (SELECT 1",
            "                 FROM tabelle_b b",
            "                WHERE b.a_id = a.id);");
        st(QUERY, "WITH (benannte Unterabfrage)", "Zwischenergebnis benennen und darunter verwenden",
            "WITH auswahl AS (",
            "    SELECT spalte1, spalte2",
            "      FROM tabelle",
            "     WHERE bedingung",
            ")",
            "SELECT *",
            "  FROM auswahl",
            " ORDER BY spalte1;");
        st(QUERY, "UNION ALL", "Ergebnisse zweier Abfragen untereinander; UNION entfernt Doppelte",
            "SELECT spalte1, spalte2 FROM tabelle_a",
            "UNION ALL",
            "SELECT spalte1, spalte2 FROM tabelle_b;");
        st(QUERY, "Die ersten n Zeilen", "FETCH FIRST nach der Sortierung (ab Oracle 12c)",
            "SELECT *",
            "  FROM tabelle",
            " ORDER BY spalte DESC",
            " FETCH FIRST 10 ROWS ONLY;");
        st(QUERY, "Seitenweise lesen", "Zeilen 21 bis 30 nach der Sortierung",
            "SELECT *",
            "  FROM tabelle",
            " ORDER BY spalte",
            "OFFSET 20 ROWS FETCH NEXT 10 ROWS ONLY;");
        st(QUERY, "CASE-Ausdruck", "Wert je nach Bedingung",
            "SELECT spalte,",
            "       CASE",
            "           WHEN betrag < 100 THEN 'klein'",
            "           WHEN betrag < 1000 THEN 'mittel'",
            "           ELSE 'groß'",
            "       END AS klasse",
            "  FROM tabelle;");
        st(QUERY, "Hierarchie (CONNECT BY)", "Baum von der Wurzel abwärts, eingerückt nach Ebene",
            "SELECT LEVEL, LPAD(' ', 2 * (LEVEL - 1)) || name AS name, id, eltern_id",
            "  FROM tabelle",
            " START WITH eltern_id IS NULL",
            "CONNECT BY PRIOR id = eltern_id",
            " ORDER SIBLINGS BY name;");
        st(QUERY, "PIVOT", "Werte einer Spalte zu Spalten drehen",
            "SELECT *",
            "  FROM (SELECT gruppe, monat, betrag FROM tabelle)",
            " PIVOT (SUM(betrag) FOR monat IN (1 AS jan, 2 AS feb, 3 AS mrz))",
            " ORDER BY gruppe;");
        st(QUERY, "Doppelte finden", "Werte, die mehr als einmal vorkommen",
            "SELECT spalte, COUNT(*) AS anzahl",
            "  FROM tabelle",
            " GROUP BY spalte",
            "HAVING COUNT(*) > 1",
            " ORDER BY anzahl DESC;");
        st(QUERY, "SELECT FOR UPDATE", "Zeilen lesen und bis zum Commit sperren",
            "SELECT *",
            "  FROM tabelle",
            " WHERE bedingung",
            "   FOR UPDATE NOWAIT;");

        // ------------------------------------------------------------ Daten ändern
        st(DML, "INSERT", "Eine Zeile einfügen",
            "INSERT INTO tabelle (spalte1, spalte2, spalte3)",
            "VALUES (wert1, wert2, wert3);");
        st(DML, "INSERT … SELECT", "Zeilen aus einer Abfrage einfügen",
            "INSERT INTO ziel (spalte1, spalte2)",
            "SELECT spalte1, spalte2",
            "  FROM quelle",
            " WHERE bedingung;");
        st(DML, "UPDATE", "Zeilen ändern; ohne WHERE trifft es alle",
            "UPDATE tabelle",
            "   SET spalte1 = wert1,",
            "       spalte2 = wert2",
            " WHERE bedingung;");
        st(DML, "UPDATE mit Unterabfrage", "Wert aus einer anderen Tabelle übernehmen",
            "UPDATE ziel z",
            "   SET z.spalte = (SELECT q.spalte",
            "                     FROM quelle q",
            "                    WHERE q.id = z.id)",
            " WHERE EXISTS (SELECT 1 FROM quelle q WHERE q.id = z.id);");
        st(DML, "DELETE", "Zeilen löschen; ohne WHERE trifft es alle",
            "DELETE FROM tabelle",
            " WHERE bedingung;");
        st(DML, "MERGE", "Einfügen oder ändern, je nachdem, ob die Zeile schon da ist",
            "MERGE INTO ziel z",
            "USING quelle q",
            "   ON (z.id = q.id)",
            " WHEN MATCHED THEN",
            "      UPDATE SET z.spalte1 = q.spalte1,",
            "                 z.spalte2 = q.spalte2",
            " WHEN NOT MATCHED THEN",
            "      INSERT (id, spalte1, spalte2)",
            "      VALUES (q.id, q.spalte1, q.spalte2);");
        st(DML, "COMMIT", "Änderungen der Transaktion festschreiben",
            "COMMIT;");
        st(DML, "ROLLBACK", "Änderungen der Transaktion verwerfen",
            "ROLLBACK;");
        st(DML, "SAVEPOINT", "Zwischenstand setzen und nur bis dorthin zurückrollen",
            "SAVEPOINT vorher;",
            "-- Änderungen",
            "ROLLBACK TO SAVEPOINT vorher;");
        st(DML, "TRUNCATE TABLE", "Leert die Tabelle sofort und endgültig, ohne Rollback",
            "TRUNCATE TABLE tabelle;");

        // ------------------------------------------------------------ Tabellen und Objekte
        st(DDL, "CREATE TABLE", "Tabelle mit Primärschlüssel, Pflichtfeld, Vorgabewert und Prüfung",
            "CREATE TABLE tabelle (",
            "    id          NUMBER(10)      NOT NULL,",
            "    name        VARCHAR2(100)   NOT NULL,",
            "    betrag      NUMBER(12,2)    DEFAULT 0,",
            "    status      VARCHAR2(10)    DEFAULT 'NEU',",
            "    angelegt_am DATE            DEFAULT SYSDATE NOT NULL,",
            "    CONSTRAINT tabelle_pk PRIMARY KEY (id),",
            "    CONSTRAINT tabelle_status_ck CHECK (status IN ('NEU', 'AKTIV', 'ALT'))",
            ");");
        st(DDL, "Tabelle mit Sequence und Trigger", "Schlüssel wird beim Einfügen aus der Sequence vergeben",
            "CREATE TABLE tabelle (",
            "    id          NUMBER(10)      NOT NULL,",
            "    name        VARCHAR2(100)   NOT NULL,",
            "    angelegt_am DATE            DEFAULT SYSDATE NOT NULL,",
            "    CONSTRAINT tabelle_pk PRIMARY KEY (id)",
            ");",
            "",
            "CREATE SEQUENCE tabelle_seq START WITH 1 INCREMENT BY 1 NOCACHE;",
            "",
            "CREATE OR REPLACE TRIGGER tabelle_bi",
            "BEFORE INSERT ON tabelle",
            "FOR EACH ROW",
            "BEGIN",
            "    IF :NEW.id IS NULL THEN",
            "        :NEW.id := tabelle_seq.NEXTVAL;",
            "    END IF;",
            "END;",
            "/");
        st(DDL, "CREATE TABLE AS SELECT", "Tabelle aus einer Abfrage anlegen, mit Daten",
            "CREATE TABLE neue_tabelle AS",
            "SELECT spalte1, spalte2",
            "  FROM tabelle",
            " WHERE bedingung;");
        st(DDL, "Spalte hinzufügen", "ALTER TABLE … ADD",
            "ALTER TABLE tabelle ADD (spalte VARCHAR2(50));");
        st(DDL, "Spalte ändern", "Datentyp, Länge oder Pflicht ändern",
            "ALTER TABLE tabelle MODIFY (spalte VARCHAR2(200) NOT NULL);");
        st(DDL, "Spalte umbenennen", "ALTER TABLE … RENAME COLUMN",
            "ALTER TABLE tabelle RENAME COLUMN alt TO neu;");
        st(DDL, "Spalte entfernen", "Die Daten der Spalte sind danach weg",
            "ALTER TABLE tabelle DROP COLUMN spalte;");
        st(DDL, "Primärschlüssel", "Nachträglich anlegen",
            "ALTER TABLE tabelle ADD CONSTRAINT tabelle_pk PRIMARY KEY (id);");
        st(DDL, "Fremdschlüssel", "Verweis auf eine andere Tabelle",
            "ALTER TABLE kind ADD CONSTRAINT kind_eltern_fk",
            "    FOREIGN KEY (eltern_id) REFERENCES eltern (id);");
        st(DDL, "UNIQUE und CHECK", "Eindeutigkeit und Wertebereich",
            "ALTER TABLE tabelle ADD CONSTRAINT tabelle_name_uk UNIQUE (name);",
            "ALTER TABLE tabelle ADD CONSTRAINT tabelle_betrag_ck CHECK (betrag >= 0);");
        st(DDL, "CREATE INDEX", "Index auf einer oder mehreren Spalten",
            "CREATE INDEX tabelle_spalte_ix ON tabelle (spalte1, spalte2);");
        st(DDL, "CREATE VIEW", "Abfrage als View ablegen",
            "CREATE OR REPLACE VIEW v_name AS",
            "SELECT spalte1, spalte2",
            "  FROM tabelle",
            " WHERE bedingung;");
        st(DDL, "CREATE SEQUENCE", "Fortlaufende Nummern",
            "CREATE SEQUENCE name_seq START WITH 1 INCREMENT BY 1 NOCACHE;");
        st(DDL, "CREATE SYNONYM", "Anderer Name für ein Objekt, auch eines anderen Schemas",
            "CREATE OR REPLACE SYNONYM name FOR schema.objekt;");
        st(DDL, "Kommentare", "Beschreibung an Tabelle und Spalte",
            "COMMENT ON TABLE tabelle IS 'Beschreibung der Tabelle';",
            "COMMENT ON COLUMN tabelle.spalte IS 'Beschreibung der Spalte';");
        st(DDL, "GRANT", "Rechte an einem Objekt vergeben",
            "GRANT SELECT, INSERT, UPDATE, DELETE ON tabelle TO benutzer;");
        st(DDL, "REVOKE", "Rechte wieder entziehen",
            "REVOKE INSERT, UPDATE, DELETE ON tabelle FROM benutzer;");
        st(DDL, "Tabelle umbenennen", "RENAME … TO",
            "RENAME alt TO neu;");
        st(DDL, "DROP TABLE", "Löscht die Tabelle mit allen Daten; PURGE umgeht den Papierkorb",
            "DROP TABLE tabelle CASCADE CONSTRAINTS PURGE;");
        st(DDL, "Statistiken sammeln", "Für eine Tabelle des eigenen Schemas",
            "BEGIN",
            "    DBMS_STATS.GATHER_TABLE_STATS(ownname => USER, tabname => 'TABELLE', cascade => TRUE);",
            "END;",
            "/");

        // ------------------------------------------------------------ PL/SQL
        st(PLSQL, "Anonymer Block", "DECLARE, BEGIN, EXCEPTION, END",
            "DECLARE",
            "    v_anzahl PLS_INTEGER;",
            "BEGIN",
            "    SELECT COUNT(*) INTO v_anzahl FROM tabelle;",
            "    DBMS_OUTPUT.PUT_LINE('Zeilen: ' || v_anzahl);",
            "EXCEPTION",
            "    WHEN OTHERS THEN",
            "        DBMS_OUTPUT.PUT_LINE(SQLERRM);",
            "        RAISE;",
            "END;",
            "/");
        st(PLSQL, "IF / ELSIF / ELSE", "Verzweigung",
            "IF bedingung1 THEN",
            "    NULL;",
            "ELSIF bedingung2 THEN",
            "    NULL;",
            "ELSE",
            "    NULL;",
            "END IF;");
        st(PLSQL, "CASE", "Verzweigung nach Wert",
            "CASE v_status",
            "    WHEN 'NEU' THEN",
            "        NULL;",
            "    WHEN 'AKTIV' THEN",
            "        NULL;",
            "    ELSE",
            "        NULL;",
            "END CASE;");
        st(PLSQL, "FOR-Schleife", "Zählschleife",
            "FOR i IN 1 .. 10 LOOP",
            "    DBMS_OUTPUT.PUT_LINE(i);",
            "END LOOP;");
        st(PLSQL, "WHILE-Schleife", "Solange die Bedingung gilt",
            "WHILE bedingung LOOP",
            "    NULL;",
            "END LOOP;");
        st(PLSQL, "LOOP mit EXIT", "Schleife mit Abbruch in der Mitte",
            "LOOP",
            "    EXIT WHEN bedingung;",
            "    NULL;",
            "END LOOP;");
        st(PLSQL, "Cursor-FOR-Schleife", "Jede Zeile einer Abfrage bearbeiten",
            "FOR r IN (SELECT id, name FROM tabelle WHERE bedingung) LOOP",
            "    DBMS_OUTPUT.PUT_LINE(r.id || ': ' || r.name);",
            "END LOOP;");
        st(PLSQL, "Expliziter Cursor", "OPEN, FETCH, CLOSE von Hand",
            "DECLARE",
            "    CURSOR c_zeilen IS",
            "        SELECT id, name FROM tabelle WHERE bedingung;",
            "    r c_zeilen%ROWTYPE;",
            "BEGIN",
            "    OPEN c_zeilen;",
            "    LOOP",
            "        FETCH c_zeilen INTO r;",
            "        EXIT WHEN c_zeilen%NOTFOUND;",
            "        DBMS_OUTPUT.PUT_LINE(r.id || ': ' || r.name);",
            "    END LOOP;",
            "    CLOSE c_zeilen;",
            "END;",
            "/");
        st(PLSQL, "SELECT INTO", "Genau eine Zeile in Variablen lesen",
            "BEGIN",
            "    SELECT spalte INTO v_wert FROM tabelle WHERE id = v_id;",
            "EXCEPTION",
            "    WHEN NO_DATA_FOUND THEN",
            "        v_wert := NULL;",
            "    WHEN TOO_MANY_ROWS THEN",
            "        RAISE;",
            "END;");
        st(PLSQL, "%TYPE und %ROWTYPE", "Variablen nach dem Vorbild von Spalte und Zeile",
            "v_name  tabelle.name%TYPE;",
            "r_zeile tabelle%ROWTYPE;");
        st(PLSQL, "BULK COLLECT und FORALL", "Viele Zeilen in einem Zug lesen und schreiben",
            "DECLARE",
            "    TYPE t_ids IS TABLE OF tabelle.id%TYPE;",
            "    v_ids t_ids;",
            "BEGIN",
            "    SELECT id BULK COLLECT INTO v_ids FROM tabelle WHERE bedingung;",
            "    FORALL i IN 1 .. v_ids.COUNT",
            "        UPDATE tabelle SET status = 'ALT' WHERE id = v_ids(i);",
            "    DBMS_OUTPUT.PUT_LINE(SQL%ROWCOUNT || ' Zeilen geändert');",
            "END;",
            "/");
        st(PLSQL, "Exception-Block", "Fehler abfangen und behandeln",
            "EXCEPTION",
            "    WHEN NO_DATA_FOUND THEN",
            "        NULL;",
            "    WHEN DUP_VAL_ON_INDEX THEN",
            "        NULL;",
            "    WHEN OTHERS THEN",
            "        DBMS_OUTPUT.PUT_LINE(SQLCODE || ': ' || SQLERRM);",
            "        RAISE;");
        st(PLSQL, "Eigene Fehlermeldung", "RAISE_APPLICATION_ERROR mit Nummer von -20000 bis -20999",
            "RAISE_APPLICATION_ERROR(-20001, 'Meldung: ' || v_wert);");
        st(PLSQL, "Prozedur", "CREATE OR REPLACE PROCEDURE",
            "CREATE OR REPLACE PROCEDURE prozedur_name (",
            "    p_id   IN  NUMBER,",
            "    p_text OUT VARCHAR2",
            ") IS",
            "BEGIN",
            "    SELECT name INTO p_text FROM tabelle WHERE id = p_id;",
            "END prozedur_name;",
            "/");
        st(PLSQL, "Funktion", "CREATE OR REPLACE FUNCTION",
            "CREATE OR REPLACE FUNCTION funktion_name (",
            "    p_id IN NUMBER",
            ") RETURN VARCHAR2 IS",
            "    v_text VARCHAR2(100);",
            "BEGIN",
            "    SELECT name INTO v_text FROM tabelle WHERE id = p_id;",
            "    RETURN v_text;",
            "END funktion_name;",
            "/");
        st(PLSQL, "Package", "Spezifikation und Rumpf",
            "CREATE OR REPLACE PACKAGE paket_name AS",
            "    PROCEDURE tu_etwas (p_id IN NUMBER);",
            "    FUNCTION gib_etwas (p_id IN NUMBER) RETURN VARCHAR2;",
            "END paket_name;",
            "/",
            "",
            "CREATE OR REPLACE PACKAGE BODY paket_name AS",
            "",
            "    PROCEDURE tu_etwas (p_id IN NUMBER) IS",
            "    BEGIN",
            "        NULL;",
            "    END tu_etwas;",
            "",
            "    FUNCTION gib_etwas (p_id IN NUMBER) RETURN VARCHAR2 IS",
            "    BEGIN",
            "        RETURN NULL;",
            "    END gib_etwas;",
            "",
            "END paket_name;",
            "/");
        st(PLSQL, "Trigger", "Vor dem Einfügen oder Ändern je Zeile",
            "CREATE OR REPLACE TRIGGER tabelle_biu",
            "BEFORE INSERT OR UPDATE ON tabelle",
            "FOR EACH ROW",
            "BEGIN",
            "    IF INSERTING THEN",
            "        :NEW.angelegt_am := SYSDATE;",
            "    END IF;",
            "    :NEW.geaendert_am := SYSDATE;",
            "END;",
            "/");
        st(PLSQL, "EXECUTE IMMEDIATE", "Anweisung als Text ausführen, Werte über USING binden",
            "EXECUTE IMMEDIATE 'UPDATE tabelle SET status = :1 WHERE id = :2'",
            "    USING v_status, v_id;");
        st(PLSQL, "DBMS_OUTPUT", "Text in die Ausgabe schreiben",
            "DBMS_OUTPUT.PUT_LINE('Text: ' || v_wert);");
        st(PLSQL, "Record und Tabellentyp", "Eigene Typen im Block",
            "TYPE t_zeile IS RECORD (",
            "    id   NUMBER,",
            "    name VARCHAR2(100)",
            ");",
            "TYPE t_zeilen IS TABLE OF t_zeile INDEX BY PLS_INTEGER;",
            "v_zeilen t_zeilen;");
        st(PLSQL, "Autonome Transaktion", "Eigener Commit, unabhängig vom Aufrufer (z. B. für ein Protokoll)",
            "CREATE OR REPLACE PROCEDURE protokolliere (p_text IN VARCHAR2) IS",
            "    PRAGMA AUTONOMOUS_TRANSACTION;",
            "BEGIN",
            "    INSERT INTO protokoll (zeit, text) VALUES (SYSTIMESTAMP, p_text);",
            "    COMMIT;",
            "END protokolliere;",
            "/");

        // ------------------------------------------------------------ Zeichenfunktionen
        ex(CHAR, "SUBSTR", "Teil ab Position, Länge wahlweise; Position 1 ist das erste Zeichen", "SUBSTR(text, 1, 10)");
        ex(CHAR, "INSTR", "Position eines Teiltexts, 0 wenn er fehlt", "INSTR(text, 'such')");
        ex(CHAR, "REPLACE", "Teiltext ersetzen", "REPLACE(text, 'alt', 'neu')");
        ex(CHAR, "TRIM", "Leerzeichen an beiden Enden entfernen", "TRIM(text)");
        ex(CHAR, "LTRIM / RTRIM", "Zeichen links bzw. rechts entfernen", "RTRIM(LTRIM(text, '0'), '.')");
        ex(CHAR, "UPPER / LOWER / INITCAP", "Groß, klein, erster Buchstabe groß", "UPPER(text)");
        ex(CHAR, "LPAD", "Links auffüllen bis zur Länge", "LPAD(text, 10, '0')");
        ex(CHAR, "RPAD", "Rechts auffüllen bis zur Länge", "RPAD(text, 20, ' ')");
        ex(CHAR, "LENGTH", "Länge in Zeichen", "LENGTH(text)");
        ex(CHAR, "Verketten", "Texte aneinanderhängen", "text1 || ' ' || text2");
        ex(CHAR, "TRANSLATE", "Zeichen einzeln austauschen", "TRANSLATE(text, 'äöü', 'aou')");
        ex(CHAR, "REGEXP_LIKE", "Bedingung mit regulärem Ausdruck", "REGEXP_LIKE(text, '^[A-Z]{2}[0-9]+$')");
        ex(CHAR, "REGEXP_REPLACE", "Ersetzen mit regulärem Ausdruck", "REGEXP_REPLACE(text, '[^0-9]', '')");
        ex(CHAR, "REGEXP_SUBSTR", "Treffer eines regulären Ausdrucks herauslösen", "REGEXP_SUBSTR(text, '[0-9]+')");

        // ------------------------------------------------------------ Zahlenfunktionen
        ex(NUMBER, "ROUND", "Runden auf Nachkommastellen", "ROUND(zahl, 2)");
        ex(NUMBER, "TRUNC", "Abschneiden ohne Runden", "TRUNC(zahl, 2)");
        ex(NUMBER, "MOD", "Rest der Division", "MOD(zahl, 10)");
        ex(NUMBER, "CEIL / FLOOR", "Auf die nächste ganze Zahl auf- bzw. abrunden", "CEIL(zahl)");
        ex(NUMBER, "ABS", "Betrag ohne Vorzeichen", "ABS(zahl)");
        ex(NUMBER, "POWER / SQRT", "Potenz und Quadratwurzel", "POWER(zahl, 2)");
        ex(NUMBER, "SIGN", "-1, 0 oder 1 je nach Vorzeichen", "SIGN(zahl)");
        ex(NUMBER, "GREATEST / LEAST", "Größter bzw. kleinster der Werte", "GREATEST(wert1, wert2, wert3)");

        // ------------------------------------------------------------ Datum und Zeit
        ex(DATE, "SYSDATE", "Datum und Uhrzeit der Datenbank", "SYSDATE");
        ex(DATE, "SYSTIMESTAMP", "Zeitpunkt mit Sekundenbruchteilen und Zeitzone", "SYSTIMESTAMP");
        ex(DATE, "Datum ohne Uhrzeit", "TRUNC schneidet die Uhrzeit ab; mit 'MM' auf den Monatsersten", "TRUNC(SYSDATE)");
        ex(DATE, "Datumsliteral", "Festes Datum, unabhängig von Spracheinstellungen", "DATE '2026-01-31'");
        ex(DATE, "TO_DATE", "Text in ein Datum umwandeln", "TO_DATE('31.01.2026 14:30', 'DD.MM.YYYY HH24:MI')");
        ex(DATE, "Tage addieren", "Datum plus Zahl sind Tage; 1/24 ist eine Stunde", "datum + 7");
        ex(DATE, "ADD_MONTHS", "Monate addieren oder abziehen", "ADD_MONTHS(datum, 1)");
        ex(DATE, "MONTHS_BETWEEN", "Abstand zweier Daten in Monaten", "MONTHS_BETWEEN(spaeter, frueher)");
        ex(DATE, "LAST_DAY", "Letzter Tag des Monats", "LAST_DAY(datum)");
        ex(DATE, "NEXT_DAY", "Nächster Wochentag nach dem Datum (Name in der Sprache der Sitzung)", "NEXT_DAY(datum, 'MONTAG')");
        ex(DATE, "EXTRACT", "Jahr, Monat oder Tag als Zahl", "EXTRACT(YEAR FROM datum)");
        ex(DATE, "INTERVAL", "Zeitspanne als Literal", "datum + INTERVAL '90' MINUTE");
        ex(DATE, "Format: Datum", "31.01.2026", "TO_CHAR(datum, 'DD.MM.YYYY')");
        ex(DATE, "Format: Datum und Uhrzeit", "31.01.2026 14:30:00", "TO_CHAR(datum, 'DD.MM.YYYY HH24:MI:SS')");
        ex(DATE, "Format: ISO", "2026-01-31T14:30:00", "TO_CHAR(datum, 'YYYY-MM-DD\"T\"HH24:MI:SS')");
        ex(DATE, "Format: Kalenderwoche", "Jahr und Woche nach ISO, z. B. 2026-05", "TO_CHAR(datum, 'IYYY-IW')");
        ex(DATE, "Format: Wochentag und Monat", "Samstag, 31. Januar 2026", "TO_CHAR(datum, 'FMDay, DD. Month YYYY', 'NLS_DATE_LANGUAGE=GERMAN')");

        // ------------------------------------------------------------ Umwandlung und NULL
        ex(CONVERT, "TO_CHAR (Zahl)", "Zahl als Text mit Tausenderpunkt und zwei Nachkommastellen", "TO_CHAR(zahl, 'FM999G999G990D00')");
        ex(CONVERT, "TO_CHAR mit führenden Nullen", "00042", "TO_CHAR(zahl, 'FM00000')");
        ex(CONVERT, "TO_NUMBER", "Text in eine Zahl umwandeln", "TO_NUMBER(text)");
        ex(CONVERT, "TO_NUMBER mit Format", "Deutsche Schreibweise 1.234,56 lesen", "TO_NUMBER(text, '999G999D99', 'NLS_NUMERIC_CHARACTERS='',.''')");
        ex(CONVERT, "CAST", "In einen anderen Datentyp umwandeln", "CAST(wert AS VARCHAR2(100))");
        ex(CONVERT, "NVL", "Ersatzwert, wenn NULL", "NVL(wert, ersatz)");
        ex(CONVERT, "NVL2", "Ein Wert, wenn nicht NULL, sonst ein anderer", "NVL2(wert, wenn_da, wenn_null)");
        ex(CONVERT, "COALESCE", "Der erste Wert, der nicht NULL ist", "COALESCE(wert1, wert2, wert3)");
        ex(CONVERT, "NULLIF", "NULL, wenn beide Werte gleich sind (z. B. gegen Division durch 0)", "NULLIF(nenner, 0)");
        ex(CONVERT, "DECODE", "Wert übersetzen: Paare aus Suche und Ergebnis, zuletzt der Vorgabewert", "DECODE(status, 'N', 'Neu', 'A', 'Aktiv', 'Unbekannt')");

        // ------------------------------------------------------------ Aggregat und Analyse
        ex(ANALYTIC, "COUNT", "Zeilen zählen; COUNT(spalte) zählt nur Werte, die nicht NULL sind", "COUNT(*)");
        ex(ANALYTIC, "COUNT DISTINCT", "Verschiedene Werte zählen", "COUNT(DISTINCT spalte)");
        ex(ANALYTIC, "SUM / AVG / MIN / MAX", "Summe, Mittel, kleinster und größter Wert", "SUM(betrag)");
        ex(ANALYTIC, "LISTAGG", "Werte einer Gruppe zu einer Liste verketten", "LISTAGG(name, ', ') WITHIN GROUP (ORDER BY name)");
        ex(ANALYTIC, "ROW_NUMBER", "Laufende Nummer je Gruppe", "ROW_NUMBER() OVER (PARTITION BY gruppe ORDER BY datum DESC)");
        ex(ANALYTIC, "RANK / DENSE_RANK", "Rang je Gruppe; gleiche Werte teilen sich den Rang", "RANK() OVER (PARTITION BY gruppe ORDER BY betrag DESC)");
        ex(ANALYTIC, "LAG", "Wert der Zeile davor", "LAG(betrag) OVER (PARTITION BY gruppe ORDER BY datum)");
        ex(ANALYTIC, "LEAD", "Wert der Zeile danach", "LEAD(betrag) OVER (PARTITION BY gruppe ORDER BY datum)");
        ex(ANALYTIC, "Laufende Summe", "Summe von der ersten bis zur aktuellen Zeile", "SUM(betrag) OVER (PARTITION BY gruppe ORDER BY datum)");
        ex(ANALYTIC, "Anteil an der Gruppe", "Anteil der Zeile an der Summe ihrer Gruppe", "RATIO_TO_REPORT(betrag) OVER (PARTITION BY gruppe)");
        ex(ANALYTIC, "NTILE", "Zeilen in gleich große Klassen teilen", "NTILE(4) OVER (ORDER BY betrag)");
        ex(ANALYTIC, "FIRST_VALUE", "Erster Wert der Gruppe in der Sortierung", "FIRST_VALUE(name) OVER (PARTITION BY gruppe ORDER BY datum)");
        st(ANALYTIC, "Neueste Zeile je Gruppe", "Mit ROW_NUMBER die jeweils jüngste Zeile herausgreifen",
            "SELECT *",
            "  FROM (SELECT t.*,",
            "               ROW_NUMBER() OVER (PARTITION BY gruppe ORDER BY datum DESC) AS rn",
            "          FROM tabelle t)",
            " WHERE rn = 1;");

        // ------------------------------------------------------------ Pseudospalten und Hinweise
        ex(PSEUDO, "ROWNUM", "Laufende Nummer vor der Sortierung; für die ersten n Zeilen besser FETCH FIRST", "ROWNUM");
        ex(PSEUDO, "ROWID", "Adresse der Zeile", "ROWID");
        ex(PSEUDO, "LEVEL", "Ebene in einer CONNECT-BY-Abfrage", "LEVEL");
        ex(PSEUDO, "USER", "Angemeldeter Benutzer", "USER");
        ex(PSEUDO, "SYS_CONTEXT", "Angaben zur Sitzung: CURRENT_SCHEMA, HOST, OS_USER, MODULE, SID", "SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA')");
        ex(PSEUDO, "Sequence: NEXTVAL", "Nächste Nummer ziehen", "name_seq.NEXTVAL");
        ex(PSEUDO, "Sequence: CURRVAL", "Zuletzt in dieser Sitzung gezogene Nummer", "name_seq.CURRVAL");
        st(PSEUDO, "Zahlenreihe", "Zeilen 1 bis n aus dem Nichts",
            "SELECT LEVEL AS n",
            "  FROM dual",
            "CONNECT BY LEVEL <= 10;");
        st(PSEUDO, "Flashback-Abfrage", "Stand der Tabelle zu einem früheren Zeitpunkt",
            "SELECT *",
            "  FROM tabelle AS OF TIMESTAMP (SYSTIMESTAMP - INTERVAL '15' MINUTE)",
            " WHERE bedingung;");
        ex(PSEUDO, "Hinweis: FULL", "Vollständiger Tabellendurchlauf", "/*+ FULL(t) */");
        ex(PSEUDO, "Hinweis: INDEX", "Bestimmten Index verwenden", "/*+ INDEX(t index_name) */");
        ex(PSEUDO, "Hinweis: PARALLEL", "Parallele Ausführung", "/*+ PARALLEL(t, 4) */");
        ex(PSEUDO, "Hinweis: LEADING und USE_NL", "Reihenfolge und Art der Verknüpfung: Nested Loops", "/*+ LEADING(a b) USE_NL(b) */");
        ex(PSEUDO, "Hinweis: USE_HASH", "Verknüpfung als Hash-Join", "/*+ LEADING(a b) USE_HASH(b) */");
        ex(PSEUDO, "Hinweis: APPEND", "INSERT im direkten Pfad", "/*+ APPEND */");

        // ------------------------------------------------------------ Spatial
        ex(SPATIAL, "Punkt", "SDO_GEOMETRY: Punkt in WGS 84 (Länge, Breite)", "SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.75, 53.99, NULL), NULL, NULL)");
        ex(SPATIAL, "Linie", "SDO_GEOMETRY: Linienzug aus Koordinatenpaaren",
            "SDO_GEOMETRY(2002, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 2, 1), SDO_ORDINATE_ARRAY(10.75, 53.99, 10.76, 54.00, 10.78, 54.00))");
        ex(SPATIAL, "Rechteck", "SDO_GEOMETRY: Fläche aus linker unterer und rechter oberer Ecke",
            "SDO_GEOMETRY(2003, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 3), SDO_ORDINATE_ARRAY(10.70, 53.95, 10.85, 54.05))");
        ex(SPATIAL, "Polygon", "SDO_GEOMETRY: Fläche, Punkte gegen den Uhrzeigersinn, erster gleich letzter",
            "SDO_GEOMETRY(2003, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1), SDO_ORDINATE_ARRAY(10.70, 53.95, 10.85, 53.95, 10.85, 54.05, 10.70, 54.05, 10.70, 53.95))");
        st(SPATIAL, "Im Umkreis (SDO_WITHIN_DISTANCE)", "Zeilen im Abstand um einen Punkt; braucht einen Spatial-Index",
            "SELECT t.*",
            "  FROM tabelle t",
            " WHERE SDO_WITHIN_DISTANCE(t.geometrie,",
            "           SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.75, 53.99, NULL), NULL, NULL),",
            "           'distance=500 unit=M') = 'TRUE';");
        st(SPATIAL, "Berührt oder überdeckt (SDO_ANYINTERACT)", "Zeilen, die eine Geometrie schneiden; braucht einen Spatial-Index",
            "SELECT a.*",
            "  FROM tabelle_a a, tabelle_b b",
            " WHERE b.id = 1",
            "   AND SDO_ANYINTERACT(a.geometrie, b.geometrie) = 'TRUE';");
        st(SPATIAL, "Die nächsten Nachbarn (SDO_NN)", "Die fünf nächsten Zeilen zu einem Punkt, mit Abstand in Metern",
            "SELECT t.*, SDO_NN_DISTANCE(1) AS abstand_m",
            "  FROM tabelle t",
            " WHERE SDO_NN(t.geometrie,",
            "           SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.75, 53.99, NULL), NULL, NULL),",
            "           'sdo_num_res=5 unit=M', 1) = 'TRUE'",
            " ORDER BY abstand_m;");
        ex(SPATIAL, "Abstand", "Abstand zweier Geometrien in Metern", "SDO_GEOM.SDO_DISTANCE(a.geometrie, b.geometrie, 0.05, 'unit=M')");
        ex(SPATIAL, "Länge", "Länge einer Linie in Metern", "SDO_GEOM.SDO_LENGTH(t.geometrie, 0.05, 'unit=M')");
        ex(SPATIAL, "Fläche", "Fläche in Quadratmetern", "SDO_GEOM.SDO_AREA(t.geometrie, 0.05, 'unit=SQ_M')");
        ex(SPATIAL, "Puffer", "Fläche im Abstand um eine Geometrie", "SDO_GEOM.SDO_BUFFER(t.geometrie, 100, 0.05, 'unit=M')");
        ex(SPATIAL, "Umrechnen", "In ein anderes Koordinatensystem, hier UTM Zone 32N", "SDO_CS.TRANSFORM(t.geometrie, 25832)");
        ex(SPATIAL, "Als WKT", "Geometrie als Text", "SDO_UTIL.TO_WKTGEOMETRY(t.geometrie)");
        ex(SPATIAL, "Prüfen", "TRUE oder Fehlernummer mit Fundstelle", "SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(t.geometrie, 0.05)");
        st(SPATIAL, "Metadaten eintragen", "Voraussetzung für den Spatial-Index; Grenzen und Toleranz für WGS 84",
            "INSERT INTO user_sdo_geom_metadata (table_name, column_name, diminfo, srid)",
            "VALUES ('TABELLE', 'GEOMETRIE',",
            "        SDO_DIM_ARRAY(SDO_DIM_ELEMENT('LON', -180, 180, 0.05),",
            "                      SDO_DIM_ELEMENT('LAT', -90, 90, 0.05)),",
            "        8307);");
        st(SPATIAL, "Spatial-Index", "Nach dem Eintragen der Metadaten",
            "CREATE INDEX tabelle_geometrie_sx ON tabelle (geometrie)",
            "    INDEXTYPE IS MDSYS.SPATIAL_INDEX_V2;");

        // ------------------------------------------------------------ Raster (GeoRaster)
        st(RASTER, "GeoRaster einrichten (einschalten, Rastertabelle, RDT)",
            "Einmal je Schema einschalten, dann Rastertabelle und Rasterdatentabelle anlegen",
            "-- 1. GeoRaster für dieses Schema einschalten (einmal je Schema; als Besitzer, braucht CREATE TRIGGER)",
            "SELECT SDO_GEOR_ADMIN.isGeoRasterEnabled FROM dual;",
            "EXECUTE SDO_GEOR_ADMIN.enableGeoRaster;",
            "",
            "-- 2. Rastertabelle",
            "CREATE TABLE rastertabelle (",
            "    id      NUMBER(10)     NOT NULL,",
            "    name    VARCHAR2(200),",
            "    raster  SDO_GEORASTER,",
            "    CONSTRAINT rastertabelle_pk PRIMARY KEY (id)",
            ");",
            "",
            "-- 3. Rasterdatentabelle (RDT): hier legt Oracle die Zellblöcke ab",
            "CREATE TABLE rastertabelle_rdt OF SDO_RASTER (",
            "    PRIMARY KEY (rasterID, pyramidLevel, bandBlockNumber, rowBlockNumber, columnBlockNumber)",
            ") LOB (rasterBlock) STORE AS SECUREFILE (NOCACHE NOLOGGING);");

        // ------------------------------------------------------------ Oracle Text
        st(TEXT, "Volltextsuche mit SCORE", "Treffer nach Relevanz; braucht einen CONTEXT- oder SEARCH-Index",
            "SELECT SCORE(1) AS punkte, t.*",
            "  FROM tabelle t",
            " WHERE CONTAINS(t.textspalte, 'Leuchtturm', 1) > 0",
            " ORDER BY punkte DESC;");
        ex(TEXT, "CONTAINS-Bedingung", "Wort im Text; die 1 verbindet die Bedingung mit SCORE(1)",
            "CONTAINS(t.textspalte, 'Leuchtturm', 1) > 0");
        ex(TEXT, "SCORE", "Relevanz 0 bis 100 zur CONTAINS-Bedingung mit derselben Nummer", "SCORE(1)");
        ex(TEXT, "Und, oder, ohne", "AND (&), OR (|), NOT (~); Klammern wie gewohnt",
            "CONTAINS(t.textspalte, 'Leuchtturm AND (Sturm OR Nebel) NOT Ebbe', 1) > 0");
        ex(TEXT, "Wort mit Bindestrich", "In geschweiften Klammern; ohne sie ist „-“ der MINUS-Operator",
            "CONTAINS(t.textspalte, '{Nord-Ostsee-Kanal}', 1) > 0");
        ex(TEXT, "Phrase", "Mehrere Wörter ohne Operator: genau so hintereinander",
            "CONTAINS(t.textspalte, 'rotes Feuer', 1) > 0");
        ex(TEXT, "Nähe (NEAR)", "Höchstens 6 Wörter auseinander; TRUE verlangt die Reihenfolge",
            "CONTAINS(t.textspalte, 'NEAR((Deich, Sturmflut), 6, FALSE)', 1) > 0");
        ex(TEXT, "Wortanfang (%)", "% für beliebig viele Zeichen, _ für genau eines",
            "CONTAINS(t.textspalte, 'Leucht%', 1) > 0");
        ex(TEXT, "Ähnlich geschrieben (FUZZY)", "Findet auch Tippfehler; Ähnlichkeit ab 60, höchstens 100 Wörter",
            "CONTAINS(t.textspalte, 'FUZZY(Leuchturm, 60, 100, WEIGHT)', 1) > 0");
        ex(TEXT, "Wortstamm ($)", "Alle Formen: fahren, fährt, fuhr; braucht einen STEMMER in der Wortliste",
            "CONTAINS(t.textspalte, '$fahren', 1) > 0");
        ex(TEXT, "Gleich klingend (!)", "Soundex: Meier, Mayer, Maier",
            "CONTAINS(t.textspalte, '!Meier', 1) > 0");
        ex(TEXT, "Nur in einem Abschnitt (WITHIN)", "Braucht eine Section Group am Index",
            "CONTAINS(t.textspalte, 'Leuchtturm WITHIN abschnitt', 1) > 0");
        ex(TEXT, "Gewichten und sammeln", "*2 verdoppelt das Gewicht; ACCUM gibt mehr Punkte, je mehr Wörter vorkommen",
            "CONTAINS(t.textspalte, 'Leuchtturm*2 ACCUM Sturm', 1) > 0");
        ex(TEXT, "Synonyme (SYN)", "Aus einem Thesaurus; ebenso BT (Oberbegriff), NT (Unterbegriff), RT (verwandt)",
            "CONTAINS(t.textspalte, 'SYN(Leuchtturm, thesaurus)', 1) > 0");
        ex(TEXT, "Gespeicherte Abfrage (SQE)", "Abfrage, die mit CTX_QUERY.STORE_SQE abgelegt wurde",
            "CONTAINS(t.textspalte, 'SQE(abfrage_name)', 1) > 0");
        st(TEXT, "Schrittweise lockern", "Erst genau, dann Wortanfang, dann ähnlich geschrieben; die ersten Stufen zählen am meisten",
            "SELECT SCORE(1) AS punkte, t.*",
            "  FROM tabelle t",
            " WHERE CONTAINS(t.textspalte,",
            "           '<query><textquery grammar=\"CONTEXT\"><progression>'",
            "        || '<seq>Leuchtturm</seq><seq>Leuchtturm%</seq><seq>?Leuchtturm</seq>'",
            "        || '</progression></textquery><score datatype=\"INTEGER\"/></query>', 1) > 0",
            " ORDER BY punkte DESC;");
        st(TEXT, "Katalogsuche (CATSEARCH)", "Für CTXCAT-Indizes; Bedingungen nur auf Spalten des Index-Sets, auch order by",
            "SELECT t.*",
            "  FROM tabelle t",
            " WHERE CATSEARCH(t.textspalte, 'Sturm', 'kategorie = ''Elbe''') > 0;");
        st(TEXT, "Regeln anwenden (MATCHES)", "CTXRULE: welche gespeicherten Regeln zu einem Text passen",
            "SELECT r.*",
            "  FROM regeltabelle r",
            " WHERE MATCHES(r.regelspalte, 'Nordwest 8 bis 9, Sturm, Böen 10.') > 0;");
        st(TEXT, "JSON durchsuchen (JSON_TEXTCONTAINS)", "Volltext unter einem JSON-Pfad; braucht einen SEARCH INDEX … FOR JSON",
            "SELECT t.*",
            "  FROM tabelle t",
            " WHERE JSON_TEXTCONTAINS(t.jsonspalte, '$.feld', 'Husum');");
        st(TEXT, "Ausschnitte mit Treffern (CTX_DOC.SNIPPET)", "Für jeden Treffer eine Zeile mit « » um die Fundstellen",
            "BEGIN",
            "    CTX_DOC.SET_KEY_TYPE('ROWID');",
            "    FOR r IN (SELECT ROWID AS rid FROM tabelle WHERE CONTAINS(textspalte, 'Sturmflut') > 0) LOOP",
            "        DBMS_OUTPUT.PUT_LINE(CTX_DOC.SNIPPET(index_name => 'text_index', textkey => ROWIDTOCHAR(r.rid),",
            "                             text_query => 'Sturmflut', starttag => '«', endtag => '»'));",
            "    END LOOP;",
            "END;",
            "/");
        st(TEXT, "Ganzer Text mit Markierung (CTX_DOC.MARKUP)", "Ein Dokument mit « » um jede Fundstelle",
            "DECLARE",
            "    v_rid  ROWID;",
            "    v_text CLOB;",
            "BEGIN",
            "    SELECT ROWID INTO v_rid FROM tabelle WHERE id = 1;",
            "    CTX_DOC.SET_KEY_TYPE('ROWID');",
            "    CTX_DOC.MARKUP(index_name => 'text_index', textkey => ROWIDTOCHAR(v_rid), text_query => 'Sturmflut',",
            "                   restab => v_text, plaintext => TRUE, starttag => '«', endtag => '»');",
            "    DBMS_OUTPUT.PUT_LINE(DBMS_LOB.SUBSTR(v_text, 4000, 1));",
            "END;",
            "/");
        st(TEXT, "Treffer zählen (COUNT_HITS)", "Anzahl, ohne die Tabelle zu lesen",
            "BEGIN",
            "    DBMS_OUTPUT.PUT_LINE('Treffer: ' || CTX_QUERY.COUNT_HITS('text_index', 'Sturmflut', exact => TRUE));",
            "END;",
            "/");
        st(TEXT, "Abfrage ablegen (STORE_SQE)", "Unter einem Namen speichern; in CONTAINS dann SQE(abfrage_name)",
            "BEGIN",
            "    CTX_QUERY.STORE_SQE('abfrage_name', 'Sturm OR Orkan OR Sturmflut');",
            "END;",
            "/");
        st(TEXT, "Text-Index anlegen (CONTEXT)", "Mit eigenem Lexer und eigener Wortliste, aktuell gehalten beim Commit",
            "CREATE INDEX text_index ON tabelle (textspalte)",
            "    INDEXTYPE IS CTXSYS.CONTEXT",
            "    PARAMETERS ('LEXER deutsch_lexer WORDLIST deutsch_wortliste SYNC (ON COMMIT)');");
        st(TEXT, "Suchindex anlegen (SEARCH INDEX)", "Die kurze Form seit 21c; hält sich beim Commit aktuell",
            "CREATE SEARCH INDEX text_index ON tabelle (textspalte);");
        st(TEXT, "JSON-Suchindex", "Für JSON_TEXTCONTAINS und schnelle JSON-Abfragen",
            "CREATE SEARCH INDEX json_index ON tabelle (jsonspalte) FOR JSON;");
        st(TEXT, "Katalog-Index (CTXCAT)", "Index-Set für die Bedingungen von CATSEARCH, dann der Index",
            "BEGIN",
            "    CTX_DDL.CREATE_INDEX_SET('tabelle_iset');",
            "    CTX_DDL.ADD_INDEX('tabelle_iset', 'kategorie');",
            "    CTX_DDL.ADD_INDEX('tabelle_iset', 'kategorie, datum');",
            "END;",
            "/",
            "",
            "CREATE INDEX tabelle_cat ON tabelle (textspalte)",
            "    INDEXTYPE IS CTXSYS.CTXCAT",
            "    PARAMETERS ('INDEX SET tabelle_iset');");
        st(TEXT, "Regel-Index (CTXRULE)", "Für MATCHES: jede Zeile ist eine Abfrage",
            "CREATE INDEX regel_index ON regeltabelle (regelspalte)",
            "    INDEXTYPE IS CTXSYS.CTXRULE;");
        st(TEXT, "Deutscher Lexer", "Zerlegt Zusammensetzungen, ae/oe/ue/ss wie ä/ö/ü/ß, Groß und klein gleich",
            "BEGIN",
            "    CTX_DDL.CREATE_PREFERENCE('deutsch_lexer', 'BASIC_LEXER');",
            "    CTX_DDL.SET_ATTRIBUTE('deutsch_lexer', 'COMPOSITE', 'GERMAN');",
            "    CTX_DDL.SET_ATTRIBUTE('deutsch_lexer', 'ALTERNATE_SPELLING', 'GERMAN');",
            "    CTX_DDL.SET_ATTRIBUTE('deutsch_lexer', 'MIXED_CASE', 'NO');",
            "END;",
            "/");
        st(TEXT, "Deutsche Wortliste", "Wortstamm und FUZZY auf Deutsch, Wortanfänge vorab im Index",
            "BEGIN",
            "    CTX_DDL.CREATE_PREFERENCE('deutsch_wortliste', 'BASIC_WORDLIST');",
            "    CTX_DDL.SET_ATTRIBUTE('deutsch_wortliste', 'STEMMER', 'GERMAN');",
            "    CTX_DDL.SET_ATTRIBUTE('deutsch_wortliste', 'FUZZY_MATCH', 'GERMAN');",
            "    CTX_DDL.SET_ATTRIBUTE('deutsch_wortliste', 'PREFIX_INDEX', 'TRUE');",
            "END;",
            "/");
        st(TEXT, "Stoppliste", "Wörter, die nicht in den Index kommen",
            "BEGIN",
            "    CTX_DDL.CREATE_STOPLIST('meine_stoppliste', 'BASIC_STOPLIST');",
            "    CTX_DDL.ADD_STOPWORD('meine_stoppliste', 'und');",
            "    CTX_DDL.ADD_STOPWORD('meine_stoppliste', 'der');",
            "END;",
            "/");
        st(TEXT, "Abschnitte (Section Group)", "Feld- und Zonenabschnitte für WITHIN",
            "BEGIN",
            "    CTX_DDL.CREATE_SECTION_GROUP('meine_abschnitte', 'BASIC_SECTION_GROUP');",
            "    CTX_DDL.ADD_FIELD_SECTION('meine_abschnitte', 'titel', 'titel', TRUE);",
            "    CTX_DDL.ADD_ZONE_SECTION('meine_abschnitte', 'absatz', 'absatz');",
            "END;",
            "/");
        st(TEXT, "Thesaurus", "Synonym und Oberbegriff für SYN, BT, NT",
            "BEGIN",
            "    CTX_THES.CREATE_THESAURUS('mein_thesaurus');",
            "    CTX_THES.CREATE_RELATION('mein_thesaurus', 'Leuchtturm', 'SYN', 'Leuchtfeuer');",
            "    CTX_THES.CREATE_RELATION('mein_thesaurus', 'Kutter', 'BT', 'Schiff');",
            "END;",
            "/");
        st(TEXT, "Index synchronisieren (SYNC)", "Wartende Zeilen in den Index übernehmen",
            "BEGIN",
            "    CTX_DDL.SYNC_INDEX('text_index');",
            "END;",
            "/");
        st(TEXT, "Index optimieren (OPTIMIZE)", "Zerstückelte Einträge zusammenfassen; FULL höchstens 10 Minuten",
            "BEGIN",
            "    CTX_DDL.OPTIMIZE_INDEX('text_index', 'FULL', maxtime => 10);",
            "END;",
            "/");
        st(TEXT, "Text-Indizes des Schemas", "Art, Tabelle, Spalte, Zustand und wie sie aktuell gehalten werden",
            "SELECT idx_name, idx_type, idx_table, idx_text_name, idx_status, idx_sync_type, idx_sync_interval",
            "  FROM ctx_user_indexes",
            " ORDER BY idx_name;");
        st(TEXT, "Wartende Zeilen", "Geänderte Zeilen, die noch nicht im Index sind",
            "SELECT pnd_index_name, pnd_partition_name, COUNT(*) AS anzahl",
            "  FROM ctx_user_pending",
            " GROUP BY pnd_index_name, pnd_partition_name",
            " ORDER BY pnd_index_name;");
        st(TEXT, "Fehler beim Indizieren", "Dokumente, die der Index nicht lesen konnte",
            "SELECT err_index_name, err_timestamp, err_textkey, err_text",
            "  FROM ctx_user_index_errors",
            " ORDER BY err_timestamp DESC;");
        st(TEXT, "Häufigste Wörter im Index", "Aus der Hilfstabelle DR$…$I, mit Zahl der Dokumente",
            "SELECT token_text, SUM(token_count) AS dokumente",
            "  FROM dr$text_index$i",
            " WHERE token_type = 0",
            " GROUP BY token_text",
            " ORDER BY dokumente DESC",
            " FETCH FIRST 50 ROWS ONLY;");
        st(TEXT, "Beschreibung eines Index (CTX_REPORT)", "Präferenzen, Abschnitte, Stoppwörter als Text",
            "SELECT CTX_REPORT.DESCRIBE_INDEX('text_index') AS bericht",
            "  FROM dual;");
        st(TEXT, "Größe eines Index (CTX_REPORT)", "Platz der Hilfstabellen und ihrer Indizes",
            "SELECT CTX_REPORT.INDEX_SIZE('text_index') AS bericht",
            "  FROM dual;");

        // Phase 28: Klassifikation, Clustering, Entitäten – Vorlagen mit den Fallstricken aus CTX_DEMO (Phase 27)
        st(TEXT, "Klassifikation: Regeln lernen (CTX_CLS.TRAIN)", "Entscheidungsbaum: lesbare Abfragen je Kategorie, mit Konfidenz",
            "-- Platzhalter: text_index (CONTEXT-Index der Dokumente, Schlüssel ID), dokument_kategorie (Zuordnung",
            "-- DOKUMENT_ID → KATEGORIE_ID, nur Trainingsdokumente), regel_tabelle (Ergebnis), meine_regeln (Präferenz).",
            "-- Fallstrick: Mit Namen aufgerufen meldet TRAIN PLS-00306 – der letzte Parameter heißt im Paket",
            "-- PREF_NAME, nicht preference wie in der Dokumentation. Darum mit Position aufrufen.",
            "CREATE TABLE regel_tabelle (kategorie_id NUMBER, abfrage VARCHAR2(4000), konfidenz NUMBER);",
            "",
            "BEGIN",
            "    CTX_DDL.CREATE_PREFERENCE('meine_regeln', 'RULE_CLASSIFIER');",
            "    CTX_DDL.SET_ATTRIBUTE('meine_regeln', 'THRESHOLD', '50');   -- Wörter unter 50 % Konfidenz bleiben draußen",
            "    -- zehn Argumente = Form mit Regeltabelle",
            "    CTX_CLS.TRAIN('text_index', 'ID',",
            "                  'dokument_kategorie', 'DOKUMENT_ID', 'KATEGORIE_ID',",
            "                  'regel_tabelle', 'KATEGORIE_ID', 'ABFRAGE', 'KONFIDENZ',",
            "                  'meine_regeln');",
            "END;",
            "/",
            "",
            "-- CTXRULE-Index mit dem Lexer des Text-Index, damit neue Texte genauso zerlegt werden",
            "CREATE INDEX regel_tabelle_ix ON regel_tabelle (abfrage)",
            "    INDEXTYPE IS CTXSYS.CTXRULE PARAMETERS ('LEXER mein_lexer');");
        st(TEXT, "Klassifikation: Modell lernen (SVM, CTX_CLS.TRAIN)", "Gelerntes Modell als BLOB; trifft meist besser als der Entscheidungsbaum",
            "-- Platzhalter wie bei „Regeln lernen“; modell_tabelle (Ergebnis), mein_svm, mein_null_filter (Präferenzen).",
            "-- Spalten genau so, wie TRAIN sie für SVM_CLASSIFIER erwartet (Namen frei, Reihenfolge und Typen fest).",
            "-- In CTX_DEMO traf SVM 24 von 24 Prüfmeldungen, der Entscheidungsbaum 9 von 24.",
            "CREATE TABLE modell_tabelle (cat_id NUMBER, type NUMBER(3) NOT NULL, rule BLOB);",
            "",
            "BEGIN",
            "    CTX_DDL.CREATE_PREFERENCE('mein_svm', 'SVM_CLASSIFIER');",
            "    CTX_DDL.SET_ATTRIBUTE('mein_svm', 'MAX_FEATURES', '1000');",
            "    CTX_DDL.CREATE_PREFERENCE('mein_null_filter', 'NULL_FILTER');",
            "    -- sieben Argumente = Form mit binärem Modell; mit Position (PREF_NAME, siehe „Regeln lernen“)",
            "    CTX_CLS.TRAIN('text_index', 'ID',",
            "                  'dokument_kategorie', 'DOKUMENT_ID', 'KATEGORIE_ID',",
            "                  'modell_tabelle', 'mein_svm');",
            "END;",
            "/",
            "",
            "-- CLASSIFIER verbindet den Index mit dem Modell; NULL_FILTER, weil RULE ein BLOB ist",
            "CREATE INDEX modell_tabelle_ix ON modell_tabelle (rule)",
            "    INDEXTYPE IS CTXSYS.CTXRULE PARAMETERS ('LEXER mein_lexer FILTER mein_null_filter CLASSIFIER mein_svm');");
        st(TEXT, "Kategorie eines Texts (MATCHES mit Modell)", "Welche Kategorien das gelernte Modell einem neuen Text gibt",
            "SELECT k.name, MATCH_SCORE(1) AS punkte",
            "  FROM modell_tabelle r",
            "  JOIN kategorie_tabelle k ON k.id = r.cat_id",
            " WHERE MATCHES(r.rule, 'Kutter in Seenot vor Helgoland, Wassereinbruch', 1) > 0",
            " ORDER BY punkte DESC;");
        st(TEXT, "Clustering (CTX_CLS.CLUSTERING)", "Dokumente ohne Vorgabe in Gruppen; legt beide Ergebnistabellen selbst an",
            "-- Platzhalter: text_index, dokument_gruppen (DOCID, CLUSTERID, SCORE; -1 = Sonstiges),",
            "-- gruppen_tabelle (CLUSTERID, DESCRIPT, LABEL, SZE, QUALITY_SCORE, PARENT; 0 = keine), meine_gruppen.",
            "-- Fallstrick: In einer deutschen Sitzung (Dezimalkomma) endet CLUSTERING mit ORA-00936 in",
            "-- drvodm.odm_genmodel. Darum mit Dezimalpunkt; danach gilt wieder die Einstellung der Sitzung.",
            "BEGIN",
            "    CTX_DDL.CREATE_PREFERENCE('meine_gruppen', 'KMEAN_CLUSTERING');",
            "    CTX_DDL.SET_ATTRIBUTE('meine_gruppen', 'CLUSTER_NUM', '8');   -- Vorgabe wären 200 Blattgruppen",
            "END;",
            "/",
            "",
            "DECLARE",
            "    l_zeichen VARCHAR2(10);",
            "BEGIN",
            "    SELECT value INTO l_zeichen FROM nls_session_parameters WHERE parameter = 'NLS_NUMERIC_CHARACTERS';",
            "    EXECUTE IMMEDIATE q'[ALTER SESSION SET NLS_NUMERIC_CHARACTERS = '.,']';",
            "    -- mit Position: Index, Schlüssel, Dokumenttabelle, Gruppentabelle, Präferenz",
            "    CTX_CLS.CLUSTERING('text_index', 'ID', 'dokument_gruppen', 'gruppen_tabelle', 'meine_gruppen');",
            "    EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_NUMERIC_CHARACTERS = ''' || l_zeichen || '''';",
            "EXCEPTION",
            "    WHEN OTHERS THEN",
            "        IF l_zeichen IS NOT NULL THEN",
            "            EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_NUMERIC_CHARACTERS = ''' || l_zeichen || '''';",
            "        END IF;",
            "        RAISE;",
            "END;",
            "/");
        st(TEXT, "Clustering-Gruppen als Baum", "Ober- und Blattgruppen mit Größe und Güte",
            "SELECT LPAD(' ', 2 * (LEVEL - 1)) || NVL(label, descript) AS gruppe,",
            "       sze AS dokumente, ROUND(quality_score, 2) AS guete, clusterid",
            "  FROM gruppen_tabelle",
            " START WITH parent = 0",
            "CONNECT BY PRIOR clusterid = parent",
            " ORDER SIBLINGS BY sze DESC;");
        st(TEXT, "Dokumente einer Clustering-Gruppe", "Nach SCORE der Zuordnung; CLUSTERID aus der Gruppentabelle",
            "SELECT d.score, t.id, t.textspalte",
            "  FROM dokument_gruppen d",
            "  JOIN tabelle t ON t.id = d.docid",
            " WHERE d.clusterid = 1",
            " ORDER BY d.score DESC;");
        st(TEXT, "Extraktions-Policy anlegen (CTX_ENTITY)", "Policy, eigene Regel, Stopp-Entität, COMPILE",
            "-- Fallstricke: EXTRACT kennt nur Englisch, und nach ä, ö, ü, ß und ° verschluckt es den folgenden",
            "-- Leerraum. Für deutschen Text: den Text in Umschrift übergeben (ä→a, ö→o, ü→u, ß→s, °→#, gleich lang)",
            "-- und die eigenen Regeln in Umschrift schreiben; Stelle und Länge gelten dann auch im Original.",
            "-- Regeln und Stopp-Entitäten wirken erst nach COMPILE. Mit Position aufrufen wie bei CTX_CLS.",
            "BEGIN",
            "    -- Policy, Lexer (NULL = AUTO_LEXER), Oracles Regeln, Oracles Wörterbuch",
            "    CTX_ENTITY.CREATE_EXTRACT_POLICY('meine_policy', NULL, FALSE, FALSE);",
            "    CTX_ENTITY.ADD_EXTRACT_RULE('meine_policy', 1,",
            "        q'[<rule><expression>((MS|Kutter|Fahre) [A-Z][a-z]+)</expression><type>schiffsname</type></rule>]');",
            "    -- Name (NULL = jeder), Typ (NULL = jeder), Kommentar",
            "    CTX_ENTITY.ADD_STOP_ENTITY('meine_policy', 'Kutter Mowe', 'schiffsname', 'nicht ausgeben');",
            "    CTX_ENTITY.COMPILE('meine_policy');",
            "END;",
            "/");
        st(TEXT, "Entitäten eines Texts (CTX_ENTITY.EXTRACT)", "Ergebnis-XML als Zeilen: Typ, Text, Stelle, Länge, Quelle",
            "-- EXTRACT schreibt XML in einen CLOB; XMLTABLE macht Zeilen daraus. Stelle zählt ab 0.",
            "-- Für deutschen Text vorher in Umschrift (siehe „Extraktions-Policy anlegen“). Die Ausgabe zeigt das",
            "-- Worksheet unter DBMS_OUTPUT.",
            "DECLARE",
            "    l_text CLOB := 'Die Fahre Uthlande lauft am 13.12.2026 aus Wyk aus.';",
            "    l_xml  CLOB;",
            "BEGIN",
            "    CTX_ENTITY.EXTRACT('meine_policy', l_text, 'ENGLISH', l_xml);",
            "    FOR e IN (SELECT x.typ, x.fund, x.stelle, x.laenge, x.quelle",
            "                FROM XMLTABLE('/entities/entity' PASSING XMLTYPE(l_xml)",
            "                              COLUMNS typ    VARCHAR2(100)  PATH 'type',",
            "                                      fund   VARCHAR2(4000) PATH 'text',",
            "                                      stelle NUMBER         PATH '@offset',",
            "                                      laenge NUMBER         PATH '@length',",
            "                                      quelle VARCHAR2(40)   PATH '@source') x) LOOP",
            "        DBMS_OUTPUT.PUT_LINE(e.typ || ': ' || e.fund || ' (' || e.stelle || ', ' || e.laenge || ', ' || e.quelle || ')');",
            "    END LOOP;",
            "END;",
            "/");
        st(TEXT, "Extraktions-Policies des Schemas", "Mit Zahl der eigenen Regeln und Stopp-Entitäten",
            "SELECT p.epl_name,",
            "       (SELECT COUNT(*) FROM ctx_user_extract_rules r WHERE r.erl_policy_name = p.epl_name) AS regeln,",
            "       (SELECT COUNT(*) FROM ctx_user_extract_stop_entities s WHERE s.ese_policy_name = p.epl_name) AS stopp",
            "  FROM ctx_user_extract_policies p",
            " ORDER BY p.epl_name;");

        // ------------------------------------------------------------ Dictionary
        st(DICT, "Tabellen des Schemas", "Mit Zeilenzahl aus der letzten Statistik",
            "SELECT table_name, num_rows, last_analyzed",
            "  FROM user_tables",
            " ORDER BY table_name;");
        st(DICT, "Spalten einer Tabelle", "Name, Datentyp, Pflicht",
            "SELECT column_id, column_name, data_type, data_length, data_precision, data_scale, nullable",
            "  FROM user_tab_columns",
            " WHERE table_name = 'TABELLE'",
            " ORDER BY column_id;");
        st(DICT, "Constraints einer Tabelle", "Mit den beteiligten Spalten",
            "SELECT c.constraint_name, c.constraint_type, cc.column_name, c.status",
            "  FROM user_constraints c",
            "  JOIN user_cons_columns cc ON cc.constraint_name = c.constraint_name",
            " WHERE c.table_name = 'TABELLE'",
            " ORDER BY c.constraint_name, cc.position;");
        st(DICT, "Indizes einer Tabelle", "Mit den Spalten in ihrer Reihenfolge",
            "SELECT i.index_name, i.uniqueness, ic.column_position, ic.column_name",
            "  FROM user_indexes i",
            "  JOIN user_ind_columns ic ON ic.index_name = i.index_name",
            " WHERE i.table_name = 'TABELLE'",
            " ORDER BY i.index_name, ic.column_position;");
        st(DICT, "Ungültige Objekte", "Objekte des eigenen Schemas, die nicht VALID sind",
            "SELECT object_type, object_name, status",
            "  FROM user_objects",
            " WHERE status <> 'VALID'",
            " ORDER BY object_type, object_name;");
        st(DICT, "Größte Segmente", "Die 20 größten Tabellen und Indizes des eigenen Schemas",
            "SELECT segment_name, segment_type, ROUND(bytes / 1024 / 1024, 1) AS mb",
            "  FROM user_segments",
            " ORDER BY bytes DESC",
            " FETCH FIRST 20 ROWS ONLY;");
        st(DICT, "Quelltext durchsuchen", "Fundstellen in Packages, Prozeduren, Funktionen und Triggern",
            "SELECT name, type, line, text",
            "  FROM user_source",
            " WHERE UPPER(text) LIKE '%SUCHTEXT%'",
            " ORDER BY name, type, line;");
        st(DICT, "Abhängigkeiten", "Was verwendet dieses Objekt?",
            "SELECT name, type, referenced_name, referenced_type",
            "  FROM user_dependencies",
            " WHERE referenced_name = 'OBJEKT'",
            " ORDER BY name;");
        st(DICT, "Spatial-Metadaten", "Eingetragene Geometriespalten mit SRID",
            "SELECT table_name, column_name, srid",
            "  FROM user_sdo_geom_metadata",
            " ORDER BY table_name, column_name;");
        st(DICT, "Sitzungen", "Angemeldete Benutzer; braucht Leserecht auf V$SESSION",
            "SELECT sid, serial#, username, status, program, logon_time",
            "  FROM v$session",
            " WHERE type = 'USER'",
            " ORDER BY logon_time;");

        // ------------------------------------------------------------ Verwaltung (Daniels eigene Prozeduren)
        // Text wie von Daniel geschickt (auch die Einrückung); nur das „/“ dahinter, damit der Block im Skript endet
        st(ADMIN, "manage_user (Schema anlegen)",
            "Eigene Prozedur: Schema mit Passwort anlegen – Oracle 21c, Dienst PDBORCL, Rolle DB_CONNECT",
            "BEGIN",
            "    -- Oracle21C",
            "\t-- Servicename: \"PDBORCL\"",
            "    -- ROLE: \"DB_CONNECT\"",
            "\t-- Schema anlegen (Schemaname, Password)",
            "\t\tmanage_user('', '');",
            "END;",
            "/");
    }
}
