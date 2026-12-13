# Claude-Info ALDI

*Steckbrief einer Oracle-Datenbank für Claude · erstellt 13.12.2026 23:11:07 mit Oracle_Developer*

Diese Datei beschreibt das Oracle-Schema ALDI für Claude: Umgebung, Rechte, Tabellen, Beziehungen, Code und Besonderheiten, dazu im Anhang die DDL. Erstellt von Oracle_Developer; gelesen wurde nur das Data Dictionary. Die Markdown-Datei ist maßgeblich (UTF-8, nichts gekürzt); das PDF gleichen Namens zeigt denselben Inhalt zum Ansehen.

## 1 Steckbrief

- **Schema:** ALDI (eigenes Schema der Anmeldung)
- **Verbindung:** Profil „ALDI“ · localhost:1521/PDBORCL
- **Angemeldet als:** ALDI
- **Datenbank:** DB_NAME PDBORCL · Container PDBORCL · Dienst pdborcl · Instanz orcl
- **Oracle:** Oracle Database 21c Enterprise Edition · 21.3.0.0.0
- **Zeichensatz:** AL32UTF8 (NCHAR AL16UTF16) · Längensemantik BYTE
- **Inhalt:** 4 Tabellen, 5 Views, 3 Sequenzen, 3 Trigger, 6 Indizes
- **Daten aus Tabellen:** keine – Zeilenzahlen stammen aus der Optimizer-Statistik
- **PL/SQL:** Spezifikationen und Trigger vollständig, Bodies nur mit Zeilenzahl
- **Erstellt:** 13.12.2026 23:11:07 mit Oracle_Developer · 65 Anweisungen, 3,1 s · nur gelesen
- **Umfang:** ca. 5.600 Tokens (Markdown)

### Hinweise für Claude

- ✓ Rechte: alle üblichen CREATE-Rechte vorhanden (TABLE, VIEW, SEQUENCE, TRIGGER, PROCEDURE, TYPE, MATERIALIZED VIEW, SYNONYM, JOB).
- ✓ Quota auf USERS: unbegrenzt.
- ⚠ DBA_-Sichten nicht lesbar (DBA_OBJECTS, DBA_TABLES, DBA_USERS, DBA_SEGMENTS, DBA_SYS_PRIVS, DBA_REGISTRY) – in Skripten USER_/ALL_-Sichten verwenden.
- ⚠ V$-Sichten nicht lesbar (V$SESSION, V$PARAMETER, V$DATABASE, V$SQL).
- ⚠ Oracle Text ist installiert, CTX_DDL aber nicht aufrufbar (Rolle CTXAPP fehlt): Präferenzen und Section Groups lassen sich nicht anlegen.
- ⚠ Weitreichende Rechte, die über ein Anwendungsschema hinausgehen – direkt: CREATE ANY TRIGGER, CREATE ANY TYPE; über Rolle DB_CONNECT: ALTER ANY MATERIALIZED VIEW, ALTER ANY SEQUENCE, CREATE ANY SEQUENCE, CREATE USER, MANAGE SCHEDULER, SET CONTAINER. Skripte nicht darauf bauen: in einer anderen Umgebung fehlen sie meist.
- ⚠ Quota auch auf SYSAUX unbegrenzt, SYSTEM unbegrenzt: dort gehören keine Anwendungsobjekte hin – in DDL keinen dieser Tablespaces angeben (Standard ist USERS).
- Zeichensatz AL32UTF8 mit Längensemantik BYTE: VARCHAR2(50) fasst 50 Bytes, Umlaute brauchen zwei – für Texte VARCHAR2(n CHAR) schreiben. Im Schema: 0 Textspalten mit CHAR, 9 mit BYTE.
- MAX_STRING_SIZE = STANDARD: VARCHAR2 höchstens 4000 Bytes, längere Texte als CLOB.
- NLS: Die Sitzung von Oracle_Developer weicht von der Datenbank ab (Datum DD.MM.RR statt DD-MON-RR, Zeitstempel DD.MM.RR HH24:MI:SSXFF statt DD-MON-RR HH.MI.SSXFF AM, Dezimalkomma statt Dezimalpunkt, Sprache GERMAN statt AMERICAN, Gebiet GERMANY statt AMERICA, Sortierung GERMAN statt BINARY); jeder Client bringt eigene Werte mit (JDBC nach der Java-Locale). Datum und Zahlen darum nie implizit umwandeln: DATE '2026-01-31', TIMESTAMP '2026-01-31 12:00:00', TO_DATE/TO_CHAR mit Formatmaske, TO_NUMBER mit NLS-Parameter. ORDER BY über Text hängt an NLS_SORT – wo die Reihenfolge zählt, NLSSORT ausdrücklich angeben.
- Oracle 21: kein BOOLEAN als Spaltentyp (erst ab 23ai); JSON als eigener Datentyp verfügbar; Identity-Spalten und DEFAULT seq.NEXTVAL möglich.
- Autoinkrement über Sequence + Trigger bei 3 Tabellen (z. B. LIST_ITEMS.ITEM_ID aus SQ_LIST_ITEMS über TRG_LIST_ITEMS); keine Identity-Spalten.
- Namen: Sequenzen SQ_<TABELLE> (3 von 3), Trigger TRG_<TABELLE> (3 von 3).
- Constraints ohne eigene Namen: alle 11 tragen Systemnamen (SYS_C…). Diese Namen sind in jeder Datenbank andere – in Skripten Constraints nicht über den Namen ansprechen; neue Constraints mit Namen anlegen (CONSTRAINT <name> PRIMARY KEY …).
- Spalten, die in vielen Tabellen vorkommen: NOTES (2 von 4).
- Kommentare: 0 von 4 Tabellen, 0 von 26 Spalten (0 %).
- Fremdschlüssel ohne Index auf der Kindspalte: LIST_ITEMS(LIST_ID), LIST_ITEMS(PRODUCT_ID), PRODUCTS(CATEGORY_ID).
- Aus den Tabellen wurde nichts gelesen; Werte und Codelisten sind daher nicht bekannt.

## 2 Umgebung

- **Version:** Oracle Database 21c Enterprise Edition · 21.3.0.0.0
- **Zeit der Datenbank:** 2026-12-13 23:11:07 · Sitzung Europe/Berlin · Datenbank Europe/Berlin

### Installierte Komponenten

- JServer JAVA Virtual Machine Release 21.0.0.0.0 - Production
- OLAP Analytic Workspace Release 21.0.0.0.0 - Production
- Oracle APEX Release 24.2.0 - Production
- Oracle Database Catalog Views Release 21.0.0.0.0 - Production
- Oracle Database Java Packages Release 21.0.0.0.0 - Production
- Oracle Database Packages and Types Release 21.0.0.0.0 - Production
- Oracle Database Vault Release 21.0.0.0.0 - Production
- Oracle Label Security Release 21.0.0.0.0 - Production
- Oracle Locator Release 21.0.0.0.0 - Production
- Oracle Multimedia Release 21.0.0.0.0 - Production
- Oracle OLAP API Release 21.0.0.0.0 - Production
- Oracle Text Release 21.0.0.0.0 - Production
- Oracle Workspace Manager Release 21.0.0.0.0 - Production
- Oracle XDK Release 21.0.0.0.0 - Production
- Oracle XML Database Release 21.0.0.0.0 - Production
- Spatial Release 21.0.0.0.0 - Production

### NLS

| Parameter | Datenbank | Sitzung (Oracle_Developer) |
|---|---|---|
| NLS_CHARACTERSET | AL32UTF8 |  |
| NLS_COMP | BINARY | BINARY |
| NLS_DATE_FORMAT | DD-MON-RR | DD.MM.RR |
| NLS_LANGUAGE | AMERICAN | GERMAN |
| NLS_LENGTH_SEMANTICS | BYTE | BYTE |
| NLS_NCHAR_CHARACTERSET | AL16UTF16 |  |
| NLS_NUMERIC_CHARACTERS | ., | ,. |
| NLS_RDBMS_VERSION | 21.0.0.0.0 |  |
| NLS_SORT | BINARY | GERMAN |
| NLS_TERRITORY | AMERICA | GERMANY |
| NLS_TIMESTAMP_FORMAT | DD-MON-RR HH.MI.SSXFF AM | DD.MM.RR HH24:MI:SSXFF |

### Parameter

| Parameter | Wert |
|---|---|
| max_string_size | STANDARD (erkannt) |

> V$PARAMETER nicht lesbar (ORA-00942: Tabelle oder View nicht vorhanden); MAX_STRING_SIZE wurde mit einem CAST geprüft.

## 3 Rechte

- **Benutzer:** ALDI · OPEN · angelegt 2026-07-02
- **Tablespaces:** Standard USERS · temporär TEMP

### Kann-Liste

| Recht | vorhanden | Herkunft |
|---|---|---|
| CREATE SESSION | ja | über Rolle |
| CREATE TABLE | ja | über Rolle |
| CREATE VIEW | ja | über Rolle |
| CREATE SEQUENCE | ja | über Rolle |
| CREATE TRIGGER | ja | direkt |
| CREATE PROCEDURE | ja | über Rolle |
| CREATE TYPE | ja | direkt |
| CREATE MATERIALIZED VIEW | ja | über Rolle |
| CREATE SYNONYM | ja | über Rolle |
| CREATE JOB | ja | über Rolle |
| CREATE DATABASE LINK | ja | über Rolle |
| UNLIMITED TABLESPACE | nein |  |
| SELECT ANY DICTIONARY | nein |  |
| READ ANY TABLE | nein |  |
| SELECT ANY TABLE | nein |  |
| Rolle CONNECT | nein |  |
| Rolle RESOURCE | nein |  |
| Rolle CTXAPP | nein |  |
| Rolle SELECT_CATALOG_ROLE | nein |  |
| Rolle DBA | nein |  |

### Rollen

| Rolle | aktiv | Admin | Standard |
|---|---|---|---|
| DB_CONNECT | ja | nein | ja |

### Systemrechte

| Recht (direkt vergeben) | Admin |
|---|---|
| CREATE ANY TRIGGER | nein |
| CREATE ANY TYPE | nein |
| CREATE TRIGGER | nein |
| CREATE TYPE | nein |

Über Rollen wirksam (18): ALTER ANY MATERIALIZED VIEW, ALTER ANY SEQUENCE, CREATE ANY SEQUENCE, CREATE CLUSTER, CREATE DATABASE LINK, CREATE INDEXTYPE, CREATE JOB, CREATE MATERIALIZED VIEW, CREATE OPERATOR, CREATE PROCEDURE, CREATE SEQUENCE, CREATE SESSION, CREATE SYNONYM, CREATE TABLE, CREATE USER, CREATE VIEW, MANAGE SCHEDULER, SET CONTAINER.

### Objektrechte erhalten

> keine direkt erhaltenen Objektrechte

### Objektrechte vergeben

| Objekt | an | Rechte | weitergebbar |
|---|---|---|---|
| ALDI | PUBLIC | INHERIT PRIVILEGES | nein |

### Quotas

| Tablespace | belegt | Grenze |
|---|---|---|
| SYSAUX | 0,00 MB | unbegrenzt |
| SYSTEM | 0,00 MB | unbegrenzt |
| USERS | 0,62 MB | unbegrenzt |

### Directories

> keine sichtbaren Directories

### Aufrufbare Pakete

| Paket | aufrufbar |
|---|---|
| CTXSYS.CTX_DDL | nein |
| CTXSYS.CTX_DOC | ja |
| CTXSYS.CTX_QUERY | ja |
| CTXSYS.CTX_CLS | ja |
| CTXSYS.CTX_ENTITY | nein |
| MDSYS.SDO_GEOM | ja |
| MDSYS.SDO_UTIL | ja |
| MDSYS.SDO_CS | ja |
| MDSYS.SDO_GEOR | ja |
| SYS.DBMS_LOB | ja |
| SYS.DBMS_SQL | ja |
| SYS.DBMS_STATS | ja |
| SYS.DBMS_METADATA | ja |
| SYS.DBMS_SCHEDULER | ja |
| SYS.DBMS_LOCK | nein |
| SYS.DBMS_CRYPTO | nein |
| SYS.UTL_FILE | ja |
| SYS.UTL_HTTP | ja |
| SYS.UTL_SMTP | ja |
| SYS.DBMS_XMLGEN | ja |
| SYS.DBMS_REDEFINITION | nein |
| SYS.DBMS_AQADM | nein |

### Lesbare Sichten

> Gilt für den angemeldeten Benutzer: Darf er diese Sichten abfragen?

| Sicht | lesbar |
|---|---|
| DBA_OBJECTS | nein (ORA-00942) |
| DBA_TABLES | nein (ORA-00942) |
| DBA_USERS | nein (ORA-00942) |
| DBA_SEGMENTS | nein (ORA-00942) |
| DBA_SYS_PRIVS | nein (ORA-00942) |
| DBA_REGISTRY | nein (ORA-00942) |
| V$SESSION | nein (ORA-00942) |
| V$PARAMETER | nein (ORA-00942) |
| V$DATABASE | nein (ORA-00942) |
| V$SQL | nein (ORA-00942) |
| CTXSYS.CTX_INDEXES | nein (ORA-00942) |
| MDSYS.CS_SRS | ja |

## 4 Objekte im Überblick

| Objektart | Anzahl | ungültig |
|---|---:|---:|
| INDEX | 6 |  |
| SEQUENCE | 3 |  |
| TABLE | 4 |  |
| TRIGGER | 3 |  |
| VIEW | 5 |  |

### Belegter Platz

Zusammen 0,62 MB in 10 Segmenten; die größten:

| Segment | Größe |
|---|---:|
| ITEM_CATEGORIES (TABLE) | 0,06 MB |
| LIST_ITEMS (TABLE) | 0,06 MB |
| PRODUCTS (TABLE) | 0,06 MB |
| SHOPPING_LISTS (TABLE) | 0,06 MB |
| SYS_C0014868 (INDEX) | 0,06 MB |
| SYS_C0014869 (INDEX) | 0,06 MB |
| SYS_C0014872 (INDEX) | 0,06 MB |
| SYS_C0014873 (INDEX) | 0,06 MB |
| SYS_C0014876 (INDEX) | 0,06 MB |
| SYS_C0014881 (INDEX) | 0,06 MB |

## 5 Tabellen

Übersicht (Zeilen laut Statistik):

| Tabelle | Zeilen | Spalten | Primärschlüssel | Kommentar |
|---|---:|---:|---|---|
| ITEM_CATEGORIES | 10 | 3 | CATEGORY_ID |  |
| LIST_ITEMS | 18 | 10 | ITEM_ID |  |
| PRODUCTS | 31 | 7 | PRODUCT_ID |  |
| SHOPPING_LISTS | 5 | 6 | LIST_ID |  |

### ITEM_CATEGORIES

> Zeilen: 10 (Statistik 2026-07-03 06:00) · Größe: 0,06 MB

| Spalte | Typ | NULL | Vorgabe | Kommentar |
|---|---|---|---|---|
| CATEGORY_ID | NUMBER | nein |  |  |
| CATEGORY_NAME | VARCHAR2(50 BYTE) | nein |  |  |
| DISPLAY_ORDER | NUMBER | ja | 10 |  |

| Constraint | Art | Spalten | Verweis / Bedingung | Zustand |
|---|---|---|---|---|
| SYS_C0014868 | Primärschlüssel | CATEGORY_ID |  |  |
| SYS_C0014869 | Eindeutig | CATEGORY_NAME |  |  |

| Index | Art | Spalten | Hinweis |
|---|---|---|---|
| SYS_C0014868 | eindeutig | CATEGORY_ID | für SYS_C0014868 |
| SYS_C0014869 | eindeutig | CATEGORY_NAME | für SYS_C0014869 |

### LIST_ITEMS

> Zeilen: 18 (Statistik 2026-07-03 06:00) · Größe: 0,06 MB · Autoinkrement: ITEM_ID aus SQ_LIST_ITEMS über Trigger TRG_LIST_ITEMS

| Spalte | Typ | NULL | Vorgabe | Kommentar |
|---|---|---|---|---|
| ITEM_ID | NUMBER | nein |  |  |
| LIST_ID | NUMBER | nein |  |  |
| PRODUCT_ID | NUMBER | nein |  |  |
| QUANTITY | NUMBER | nein |  |  |
| UNIT | VARCHAR2(20 BYTE) | ja |  |  |
| UNIT_PRICE | NUMBER(8,2) | ja |  |  |
| TOTAL_PRICE | NUMBER(8,2) | ja |  |  |
| PURCHASED | CHAR(1 BYTE) | ja | 'N' |  |
| NOTES | VARCHAR2(500 BYTE) | ja |  |  |
| ADDED_DATE | TIMESTAMP(6) | ja | SYSDATE |  |

| Constraint | Art | Spalten | Verweis / Bedingung | Zustand |
|---|---|---|---|---|
| SYS_C0014881 | Primärschlüssel | ITEM_ID |  |  |
| SYS_C0014882 | Fremdschlüssel | LIST_ID | SHOPPING_LISTS(LIST_ID) |  |
| SYS_C0014883 | Fremdschlüssel | PRODUCT_ID | PRODUCTS(PRODUCT_ID) |  |
| SYS_C0014880 | Check | PURCHASED | PURCHASED IN ('Y', 'N') |  |

| Index | Art | Spalten | Hinweis |
|---|---|---|---|
| SYS_C0014881 | eindeutig | ITEM_ID | für SYS_C0014881 |

- Trigger TRG_LIST_ITEMS (BEFORE EACH ROW, INSERT); Text in Kapitel 7

### PRODUCTS

> Zeilen: 31 (Statistik 2026-07-03 06:00) · Größe: 0,06 MB · Autoinkrement: PRODUCT_ID aus SQ_PRODUCTS über Trigger TRG_PRODUCTS

| Spalte | Typ | NULL | Vorgabe | Kommentar |
|---|---|---|---|---|
| PRODUCT_ID | NUMBER | nein |  |  |
| PRODUCT_NAME | VARCHAR2(100 BYTE) | nein |  |  |
| CATEGORY_ID | NUMBER | nein |  |  |
| DEFAULT_UNIT | VARCHAR2(20 BYTE) | ja |  |  |
| CURRENT_PRICE | NUMBER(8,2) | ja |  |  |
| NOTES | VARCHAR2(500 BYTE) | ja |  |  |
| LAST_UPDATED | TIMESTAMP(6) | ja | SYSDATE |  |

| Constraint | Art | Spalten | Verweis / Bedingung | Zustand |
|---|---|---|---|---|
| SYS_C0014872 | Primärschlüssel | PRODUCT_ID |  |  |
| SYS_C0014873 | Eindeutig | PRODUCT_NAME |  |  |
| SYS_C0014874 | Fremdschlüssel | CATEGORY_ID | ITEM_CATEGORIES(CATEGORY_ID) |  |

| Index | Art | Spalten | Hinweis |
|---|---|---|---|
| SYS_C0014872 | eindeutig | PRODUCT_ID | für SYS_C0014872 |
| SYS_C0014873 | eindeutig | PRODUCT_NAME | für SYS_C0014873 |

- Trigger TRG_PRODUCTS (BEFORE EACH ROW, INSERT); Text in Kapitel 7

### SHOPPING_LISTS

> Zeilen: 5 (Statistik 2026-07-03 06:00) · Größe: 0,06 MB · Autoinkrement: LIST_ID aus SQ_SHOPPING_LISTS über Trigger TRG_SHOPPING_LISTS

| Spalte | Typ | NULL | Vorgabe | Kommentar |
|---|---|---|---|---|
| LIST_ID | NUMBER | nein |  |  |
| LIST_NAME | VARCHAR2(100 BYTE) | ja |  |  |
| SHOPPING_DATE | DATE | ja | TRUNC(SYSDATE) |  |
| CREATED_DATE | TIMESTAMP(6) | ja | SYSDATE |  |
| COMPLETED_DATE | TIMESTAMP(6) | ja |  |  |
| STATUS | VARCHAR2(20 BYTE) | ja | 'ACTIVE' |  |

| Constraint | Art | Spalten | Verweis / Bedingung | Zustand |
|---|---|---|---|---|
| SYS_C0014876 | Primärschlüssel | LIST_ID |  |  |
| SYS_C0014875 | Check | STATUS | STATUS IN ('ACTIVE', 'COMPLETED', 'ARCHIVED') |  |

| Index | Art | Spalten | Hinweis |
|---|---|---|---|
| SYS_C0014876 | eindeutig | LIST_ID | für SYS_C0014876 |

- Trigger TRG_SHOPPING_LISTS (BEFORE EACH ROW, INSERT); Text in Kapitel 7

## 6 Beziehungen

| Kind (Spalten) | Eltern (Spalten) | Constraint | ON DELETE | Index auf Kind |
|---|---|---|---|---|
| LIST_ITEMS(LIST_ID) | SHOPPING_LISTS(LIST_ID) | SYS_C0014882 | NO ACTION | nein |
| LIST_ITEMS(PRODUCT_ID) | PRODUCTS(PRODUCT_ID) | SYS_C0014883 | NO ACTION | nein |
| PRODUCTS(CATEGORY_ID) | ITEM_CATEGORIES(CATEGORY_ID) | SYS_C0014874 | NO ACTION | nein |

## 7 Views, Code und weitere Objekte

### Views

#### DISPLAY_ORDER

> Spalten: CATEGORY_ID NUMBER, CATEGORY_NAME VARCHAR2(50 BYTE), DISPLAY_ORDER NUMBER

```sql
CREATE OR REPLACE VIEW DISPLAY_ORDER AS
SELECT "CATEGORY_ID","CATEGORY_NAME","DISPLAY_ORDER" FROM ITEM_CATEGORIES ORDER BY DISPLAY_ORDER;
```

#### LIST_ITEM

> Spalten: PRODUCT_NAME VARCHAR2(100 BYTE), SHOPPING_DATE DATE, QUANTITY NUMBER, UNIT_PRICE NUMBER(8,2), TOTAL_PRICE NUMBER(8,2)

```sql
CREATE OR REPLACE VIEW LIST_ITEM AS
SELECT 
    p.PRODUCT_NAME,
    sl.SHOPPING_DATE,
    li.QUANTITY,
    li.UNIT_PRICE,
    li.TOTAL_PRICE
FROM LIST_ITEMS li
JOIN PRODUCTS p ON li.PRODUCT_ID = p.PRODUCT_ID
JOIN SHOPPING_LISTS sl ON li.LIST_ID = sl.LIST_ID
WHERE p.PRODUCT_NAME = 'Kaffee'
ORDER BY sl.SHOPPING_DATE;
```

#### PRODUCT_COUNT

> Spalten: PRODUCT_COUNT NUMBER

```sql
CREATE OR REPLACE VIEW PRODUCT_COUNT AS
SELECT COUNT(*) AS PRODUCT_COUNT FROM PRODUCTS;
```

#### SHOPPING_DATE

> Spalten: LIST_ID NUMBER, LIST_NAME VARCHAR2(100 BYTE), SHOPPING_DATE DATE, STATUS VARCHAR2(20 BYTE)

```sql
CREATE OR REPLACE VIEW SHOPPING_DATE AS
SELECT LIST_ID, LIST_NAME, SHOPPING_DATE, STATUS FROM SHOPPING_LISTS ORDER BY SHOPPING_DATE;
```

#### SHOPPING_LIST

> Spalten: LIST_NAME VARCHAR2(100 BYTE), CATEGORY_NAME VARCHAR2(50 BYTE), PRODUCT_NAME VARCHAR2(100 BYTE), QUANTITY NUMBER, UNIT VARCHAR2(20 BYTE), UNIT_PRICE NUMBER(8,2), TOTAL_PRICE NUMBER(8,2), PURCHASED CHAR(1 BYTE)

```sql
CREATE OR REPLACE VIEW SHOPPING_LIST AS
SELECT 
    sl.LIST_NAME,
    ic.CATEGORY_NAME,
    p.PRODUCT_NAME,
    li.QUANTITY,
    li.UNIT,
    li.UNIT_PRICE,
    li.TOTAL_PRICE,
    li.PURCHASED
FROM LIST_ITEMS li
JOIN SHOPPING_LISTS sl ON li.LIST_ID = sl.LIST_ID
JOIN PRODUCTS p ON li.PRODUCT_ID = p.PRODUCT_ID
JOIN ITEM_CATEGORIES ic ON p.CATEGORY_ID = ic.CATEGORY_ID
ORDER BY sl.SHOPPING_DATE DESC, ic.DISPLAY_ORDER;
```

### Sequenzen

| Sequence | nächster Wert ab | Schritt | Cache | Bereich | Zyklus | gehört zu |
|---|---:|---:|---:|---|---|---|
| SQ_LIST_ITEMS | 61 | 1 | 20 | 1 … Standard | nein | LIST_ITEMS.ITEM_ID (Trigger TRG_LIST_ITEMS) |
| SQ_PRODUCTS | 221 | 1 | 20 | 1 … Standard | nein | PRODUCTS.PRODUCT_ID (Trigger TRG_PRODUCTS) |
| SQ_SHOPPING_LISTS | 41 | 1 | 20 | 1 … Standard | nein | SHOPPING_LISTS.LIST_ID (Trigger TRG_SHOPPING_LISTS) |

### PL/SQL

> Keine Packages, Prozeduren oder Funktionen.

### Trigger

#### TRG_LIST_ITEMS (LIST_ITEMS)

> BEFORE EACH ROW · INSERT · TABLE · ENABLED

```sql
CREATE OR REPLACE TRIGGER TRG_LIST_ITEMS
BEFORE INSERT ON LIST_ITEMS
FOR EACH ROW
BEGIN
    IF :NEW.ITEM_ID IS NULL THEN
        :NEW.ITEM_ID := SQ_LIST_ITEMS.NEXTVAL;
    END IF;
    -- Auto-Berechnung von TOTAL_PRICE
    :NEW.TOTAL_PRICE := :NEW.QUANTITY * :NEW.UNIT_PRICE;
END;
/
```

#### TRG_PRODUCTS (PRODUCTS)

> BEFORE EACH ROW · INSERT · TABLE · ENABLED

```sql
CREATE OR REPLACE TRIGGER TRG_PRODUCTS
BEFORE INSERT ON PRODUCTS
FOR EACH ROW
BEGIN
    IF :NEW.PRODUCT_ID IS NULL THEN
        :NEW.PRODUCT_ID := SQ_PRODUCTS.NEXTVAL;
    END IF;
END;
/
```

#### TRG_SHOPPING_LISTS (SHOPPING_LISTS)

> BEFORE EACH ROW · INSERT · TABLE · ENABLED

```sql
CREATE OR REPLACE TRIGGER TRG_SHOPPING_LISTS
BEFORE INSERT ON SHOPPING_LISTS
FOR EACH ROW
BEGIN
    IF :NEW.LIST_ID IS NULL THEN
        :NEW.LIST_ID := SQ_SHOPPING_LISTS.NEXTVAL;
    END IF;
END;
/
```

## 8 Spatial

> Keine Geometriespalten.

## 9 Oracle Text und JSON

### Oracle Text

> Keine Text-Indizes.

### JSON

> Keine JSON-Spalten.

## Anhang A: DDL

> Bereinigt über DBMS_METADATA (ohne Speicher-, Segment- und Tablespace-Angaben, ohne Schemanamen), dazu die Indizes, die nicht zu einem Constraint gehören, und die Kommentare. Views, Trigger und PL/SQL stehen in Kapitel 7.

> Gelesen: Massenabruf (DBMS_METADATA.OPEN/FETCH_DDL).

### Tabellen

#### ITEM_CATEGORIES

```sql
CREATE TABLE "ITEM_CATEGORIES"
   (	"CATEGORY_ID" NUMBER,
	"CATEGORY_NAME" VARCHAR2(50) NOT NULL ENABLE,
	"DISPLAY_ORDER" NUMBER DEFAULT 10,
	 PRIMARY KEY ("CATEGORY_ID")
  USING INDEX  ENABLE,
	 UNIQUE ("CATEGORY_NAME")
  USING INDEX  ENABLE
   ) ;
```

#### LIST_ITEMS

```sql
CREATE TABLE "LIST_ITEMS"
   (	"ITEM_ID" NUMBER,
	"LIST_ID" NUMBER NOT NULL ENABLE,
	"PRODUCT_ID" NUMBER NOT NULL ENABLE,
	"QUANTITY" NUMBER NOT NULL ENABLE,
	"UNIT" VARCHAR2(20),
	"UNIT_PRICE" NUMBER(8,2),
	"TOTAL_PRICE" NUMBER(8,2),
	"PURCHASED" CHAR(1) DEFAULT 'N',
	"NOTES" VARCHAR2(500),
	"ADDED_DATE" TIMESTAMP (6) DEFAULT SYSDATE,
	 CHECK (PURCHASED IN ('Y', 'N')) ENABLE,
	 PRIMARY KEY ("ITEM_ID")
  USING INDEX  ENABLE,
	 FOREIGN KEY ("LIST_ID")
	  REFERENCES "SHOPPING_LISTS" ("LIST_ID") ENABLE,
	 FOREIGN KEY ("PRODUCT_ID")
	  REFERENCES "PRODUCTS" ("PRODUCT_ID") ENABLE
   ) ;
```

#### PRODUCTS

```sql
CREATE TABLE "PRODUCTS"
   (	"PRODUCT_ID" NUMBER,
	"PRODUCT_NAME" VARCHAR2(100) NOT NULL ENABLE,
	"CATEGORY_ID" NUMBER NOT NULL ENABLE,
	"DEFAULT_UNIT" VARCHAR2(20),
	"CURRENT_PRICE" NUMBER(8,2),
	"NOTES" VARCHAR2(500),
	"LAST_UPDATED" TIMESTAMP (6) DEFAULT SYSDATE,
	 PRIMARY KEY ("PRODUCT_ID")
  USING INDEX  ENABLE,
	 UNIQUE ("PRODUCT_NAME")
  USING INDEX  ENABLE,
	 FOREIGN KEY ("CATEGORY_ID")
	  REFERENCES "ITEM_CATEGORIES" ("CATEGORY_ID") ENABLE
   ) ;
```

#### SHOPPING_LISTS

```sql
CREATE TABLE "SHOPPING_LISTS"
   (	"LIST_ID" NUMBER,
	"LIST_NAME" VARCHAR2(100),
	"SHOPPING_DATE" DATE DEFAULT TRUNC(SYSDATE),
	"CREATED_DATE" TIMESTAMP (6) DEFAULT SYSDATE,
	"COMPLETED_DATE" TIMESTAMP (6),
	"STATUS" VARCHAR2(20) DEFAULT 'ACTIVE',
	 CHECK (STATUS IN ('ACTIVE', 'COMPLETED', 'ARCHIVED')) ENABLE,
	 PRIMARY KEY ("LIST_ID")
  USING INDEX  ENABLE
   ) ;
```

### Sequenzen

```sql
CREATE SEQUENCE SQ_LIST_ITEMS START WITH 61 INCREMENT BY 1 CACHE 20;
CREATE SEQUENCE SQ_PRODUCTS START WITH 221 INCREMENT BY 1 CACHE 20;
CREATE SEQUENCE SQ_SHOPPING_LISTS START WITH 41 INCREMENT BY 1 CACHE 20;
```

