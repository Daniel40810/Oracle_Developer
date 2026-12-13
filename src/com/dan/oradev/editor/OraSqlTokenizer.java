package com.dan.oradev.editor;

import com.dan.fcodeeditor.FSyntaxTokenizer;
import com.dan.fcodeeditor.FToken;
import com.dan.fcodeeditor.FTokenType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tokenizer für Oracle-SQL und PL/SQL. Er erfüllt den {@link FSyntaxTokenizer}-
 * Vertrag von FStyle, kennt aber zusätzlich, was dem {@code FSqlTokenizer}
 * fehlt: {@code q'[…]'}-Zeichenketten, Bezeichner in Anführungszeichen,
 * Bind-Variablen ({@code :name}) und die PL/SQL-Schlüsselwörter.
 *
 * <p>Tokenarten: KEYWORD, STRING, NUMBER, COMMENT, OPERATOR, PUNCTUATION,
 * KEY (Bind-Variable) und CUSTOM (eingebaute Funktionen, Pakete und eigene
 * Bezeichner aus {@link #setCustomWords}). Einfacher Text ergibt kein Token.</p>
 */
public final class OraSqlTokenizer implements FSyntaxTokenizer {

    private static final Set<String> KEYWORDS = words(
            "ACCESS ADD ALL ALTER AND ANY AS ASC AUDIT BETWEEN BY CHAR CHECK CLUSTER COLUMN COMMENT COMPRESS CONNECT "
            + "CREATE CURRENT DATE DECIMAL DEFAULT DELETE DESC DISTINCT DROP ELSE EXCLUSIVE EXISTS FILE FLOAT FOR FROM "
            + "GRANT GROUP HAVING IDENTIFIED IMMEDIATE IN INCREMENT INDEX INITIAL INSERT INTEGER INTERSECT INTO IS "
            + "LEVEL LIKE LOCK LONG MAXEXTENTS MINUS MODE MODIFY NOAUDIT NOCOMPRESS NOT NOWAIT NULL NUMBER OF OFFLINE "
            + "ON ONLINE OPTION OR ORDER PCTFREE PRIOR PUBLIC RAW RENAME RESOURCE REVOKE ROW ROWID ROWNUM ROWS SELECT "
            + "SESSION SET SHARE SIZE SMALLINT START SUCCESSFUL SYNONYM SYSDATE TABLE THEN TO TRIGGER UID UNION UNIQUE "
            + "UPDATE USER VALIDATE VALUES VARCHAR VARCHAR2 VIEW WHENEVER WHERE WITH "
            + "MERGE USING MATCHED JOIN INNER OUTER LEFT RIGHT FULL CROSS NATURAL FETCH FIRST NEXT ONLY OFFSET PERCENT "
            + "TIES CASE WHEN END OVER PARTITION RANGE UNBOUNDED PRECEDING FOLLOWING NULLS LAST PIVOT UNPIVOT "
            + "CONSTRAINT PRIMARY FOREIGN KEY REFERENCES CASCADE ENABLE DISABLE NOVALIDATE SEQUENCE NOCACHE CACHE "
            + "CYCLE NOCYCLE MINVALUE MAXVALUE TABLESPACE TEMPORARY GLOBAL PRESERVE COMMIT ROLLBACK SAVEPOINT TRUNCATE "
            + "PURGE REPLACE FORCE MATERIALIZED REFRESH COMPLETE FAST DEMAND EXPLAIN PLAN ANALYZE STATISTICS CLOB BLOB "
            + "NCLOB NVARCHAR2 NCHAR TIMESTAMP INTERVAL ZONE LOCAL TIME YEAR MONTH DAY HOUR MINUTE SECOND BINARY_FLOAT "
            + "BINARY_DOUBLE BOOLEAN RETURNING BULK COLLECT FORALL SAVE EXCEPTIONS LIMIT "
            + "BEGIN DECLARE EXCEPTION IF ELSIF LOOP WHILE EXIT CONTINUE RETURN RETURNS FUNCTION PROCEDURE PACKAGE BODY "
            + "TYPE SUBTYPE RECORD OBJECT VARRAY CURSOR OPEN CLOSE GOTO RAISE PRAGMA AUTONOMOUS_TRANSACTION "
            + "EXCEPTION_INIT OTHERS OUT NOCOPY CONSTANT PIPELINED PIPE DETERMINISTIC RESULT_CACHE AUTHID DEFINER "
            + "CURRENT_USER EXECUTE BEFORE AFTER INSTEAD EACH REFERENCING NEW OLD INSERTING UPDATING DELETING TRUE "
            + "FALSE REVERSE REF ROWTYPE BINARY_INTEGER PLS_INTEGER NATURALN POSITIVE SQLCODE SQLERRM EDITIONABLE "
            + "NONEDITIONABLE LANGUAGE CALL GRANT ANALYTIC WITHIN LATERAL APPLY CONNECT_BY_ROOT SIBLINGS NOCYCLE");

    private static final Set<String> BUILTINS = words(
            "NVL NVL2 COALESCE DECODE TO_CHAR TO_DATE TO_NUMBER TO_TIMESTAMP TO_CLOB TRUNC ROUND FLOOR CEIL MOD ABS "
            + "SUBSTR INSTR LENGTH UPPER LOWER INITCAP TRIM LTRIM RTRIM LPAD RPAD REGEXP_LIKE REGEXP_REPLACE "
            + "REGEXP_SUBSTR REGEXP_INSTR REGEXP_COUNT LISTAGG COUNT SUM AVG MIN MAX STDDEV VARIANCE ROW_NUMBER RANK "
            + "DENSE_RANK LAG LEAD FIRST_VALUE LAST_VALUE NTILE GREATEST LEAST ADD_MONTHS MONTHS_BETWEEN LAST_DAY "
            + "NEXT_DAY EXTRACT SYSTIMESTAMP CURRENT_DATE CURRENT_TIMESTAMP SYS_CONTEXT SYS_GUID USERENV CAST "
            + "NULLIF JSON_VALUE JSON_QUERY JSON_TABLE JSON_OBJECT JSON_ARRAYAGG XMLAGG XMLELEMENT "
            + "DBMS_OUTPUT DBMS_METADATA DBMS_XPLAN DBMS_STATS DBMS_LOB DBMS_SQL DBMS_SCHEDULER DBMS_UTILITY "
            + "UTL_FILE UTL_RAW RAISE_APPLICATION_ERROR DUAL NEXTVAL CURRVAL "
            + "SDO_GEOMETRY SDO_POINT_TYPE SDO_ELEM_INFO_ARRAY SDO_ORDINATE_ARRAY SDO_GEOM SDO_UTIL SDO_CS "
            + "SDO_FILTER SDO_RELATE SDO_WITHIN_DISTANCE SDO_NN SDO_NN_DISTANCE SDO_ANYINTERACT SDO_INSIDE "
            + "SDO_CONTAINS SDO_OVERLAPS SDO_TOUCH SDO_EQUAL SDO_JOIN SDO_AGGR_UNION SDO_AGGR_MBR SDO_GEORASTER MDSYS "
            + "CONTAINS SCORE CATSEARCH MATCHES MATCH_SCORE JSON_TEXTCONTAINS CTXSYS CTX_DDL CTX_DOC CTX_QUERY "
            + "CTX_REPORT CTX_THES CTX_OUTPUT CTX_CLS CTX_ENTITY CTX_ANL");

    private volatile Set<String> customWords = new HashSet<String>();

    private static Set<String> words(String list) {
        return new HashSet<String>(Arrays.asList(list.trim().split("\\s+")));
    }

    /** Eigene Bezeichner (Tabellen, Schemata …), die als CUSTOM hervorgehoben werden. */
    public void setCustomWords(Collection<String> names) {
        Set<String> set = new HashSet<String>();
        if (names != null) {
            for (String n : names) {
                if (n != null && !n.isEmpty()) {
                    set.add(n.toUpperCase(Locale.ROOT));
                }
            }
        }
        customWords = set;
    }

    public static boolean isKeyword(String word) {
        return word != null && KEYWORDS.contains(word.toUpperCase(Locale.ROOT));
    }

    @Override
    public List<FToken> tokenize(String text) {
        List<FToken> out = new ArrayList<FToken>();
        String s = text == null ? "" : text;
        Set<String> custom = customWords;
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '-' && i + 1 < n && s.charAt(i + 1) == '-') {
                int e = s.indexOf('\n', i);
                e = e < 0 ? n : e;
                out.add(new FToken(i, e, FTokenType.COMMENT));
                i = e;
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int e = s.indexOf("*/", i + 2);
                e = e < 0 ? n : e + 2;
                out.add(new FToken(i, e, FTokenType.COMMENT));
                i = e;
            } else if (c == '\'') {
                int e = endOfString(s, i);
                out.add(new FToken(i, e, FTokenType.STRING));
                i = e;
            } else if ((c == 'q' || c == 'Q' || ((c == 'n' || c == 'N') && i + 1 < n
                    && (s.charAt(i + 1) == 'q' || s.charAt(i + 1) == 'Q'))) && isQuoteStart(s, i)) {
                int q = (c == 'q' || c == 'Q') ? i + 1 : i + 2;
                char open = s.charAt(q + 1);
                char close = open == '[' ? ']' : open == '{' ? '}' : open == '(' ? ')' : open == '<' ? '>' : open;
                int e = s.indexOf(close + "'", q + 2);
                e = e < 0 ? n : e + 2;
                out.add(new FToken(i, e, FTokenType.STRING));
                i = e;
            } else if (c == '"') {
                int e = s.indexOf('"', i + 1);
                e = e < 0 ? n : e + 1;
                out.add(new FToken(i, e, FTokenType.CUSTOM));
                i = e;
            } else if (c == ':' && i + 1 < n && (Character.isLetter(s.charAt(i + 1)) || Character.isDigit(s.charAt(i + 1)))
                    && (i == 0 || s.charAt(i - 1) != ':')) {
                int e = i + 1;
                while (e < n && isWordChar(s.charAt(e))) {
                    e++;
                }
                out.add(new FToken(i, e, FTokenType.KEY));
                i = e;
            } else if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(s.charAt(i + 1)))) {
                int e = i + 1;
                while (e < n && (Character.isDigit(s.charAt(e)) || s.charAt(e) == '.'
                        || ((s.charAt(e) == 'e' || s.charAt(e) == 'E') && e + 1 < n
                        && (Character.isDigit(s.charAt(e + 1)) || s.charAt(e + 1) == '-' || s.charAt(e + 1) == '+')))) {
                    e++;
                }
                out.add(new FToken(i, e, FTokenType.NUMBER));
                i = e;
            } else if (Character.isLetter(c) || c == '_') {
                int e = i + 1;
                while (e < n && isWordChar(s.charAt(e))) {
                    e++;
                }
                String word = s.substring(i, e).toUpperCase(Locale.ROOT);
                if (KEYWORDS.contains(word)) {
                    out.add(new FToken(i, e, FTokenType.KEYWORD));
                } else if (BUILTINS.contains(word) || custom.contains(word)) {
                    out.add(new FToken(i, e, FTokenType.CUSTOM));
                }
                i = e;
            } else if ("(),;.".indexOf(c) >= 0) {
                out.add(new FToken(i, i + 1, FTokenType.PUNCTUATION));
                i++;
            } else if ("=<>!+-*/|%@^:".indexOf(c) >= 0) {
                int e = i + 1;
                while (e < n && "=<>!|:".indexOf(s.charAt(e)) >= 0 && e - i < 2) {
                    e++;
                }
                out.add(new FToken(i, e, FTokenType.OPERATOR));
                i = e;
            } else {
                i++;
            }
        }
        return out;
    }

    private static boolean isQuoteStart(String s, int i) {
        char c = s.charAt(i);
        int q = (c == 'q' || c == 'Q') ? i + 1 : i + 2;
        if (q + 1 >= s.length() || s.charAt(q) != '\'') {
            return false;
        }
        return i == 0 || !isWordChar(s.charAt(i - 1));
    }

    private static int endOfString(String s, int i) {
        int n = s.length();
        int p = i + 1;
        while (p < n) {
            if (s.charAt(p) == '\'') {
                if (p + 1 < n && s.charAt(p + 1) == '\'') {
                    p += 2;
                    continue;
                }
                return p + 1;
            }
            p++;
        }
        return n;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '#';
    }
}
