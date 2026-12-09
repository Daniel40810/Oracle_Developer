package com.dan.oradev.snip;

import java.util.ArrayList;
import java.util.List;

/**
 * Die mitgelieferten PowerShell-Bausteine: die Sprachgerüste, wie die
 * PowerShell ISE sie unter Strg+J anbietet (if, foreach, function,
 * try/catch …), die Befehle der Brücke zur Datenbank und Rezepte für Oracle
 * am Rechner. Was etwas verändert, trägt -WhatIf und läuft erst nach dem Entfernen.
 */
final class PsSnippets {

    static final String LANGUAGE = "Sprache";
    static final String DATA = "Daten und Text";
    static final String DATABASE = "Datenbank";
    static final String ORACLE = "Oracle am Rechner";
    static final String SYSTEM = "Dateien und System";

    private PsSnippets() { }

    private static final List<Snippet> LIST = new ArrayList<Snippet>();

    private static void ps(String category, String name, String description, String... lines) {
        LIST.add(new Snippet(name, category, Snippet.Language.POWERSHELL, description, String.join("\n", lines) + "\n", null));
    }

    static List<Snippet> all() {
        return new ArrayList<Snippet>(LIST);
    }

    static {
        // ------------------------------------------------------------ Sprache (wie in der ISE)
        ps(LANGUAGE, "Kommentarblock", "Mehrzeiliger Kommentar",
            "<#",
            "    Kommentar",
            "#>");
        ps(LANGUAGE, "if", "Bedingung",
            "if ($x -gt $y) {",
            "    ",
            "}");
        ps(LANGUAGE, "if-else", "Bedingung mit Sonst-Zweig",
            "if ($x -lt $y) {",
            "    ",
            "} else {",
            "    ",
            "}");
        ps(LANGUAGE, "if-elseif-else", "Mehrere Bedingungen nacheinander",
            "if ($x -lt $y) {",
            "    ",
            "} elseif ($x -eq $y) {",
            "    ",
            "} else {",
            "    ",
            "}");
        ps(LANGUAGE, "switch", "Verzweigung nach Wert",
            "switch ($x) {",
            "    'wert1' { }",
            "    { $_ -in 'A', 'B', 'C' } { }",
            "    default { }",
            "}");
        ps(LANGUAGE, "for", "Zählschleife",
            "for ($i = 1; $i -lt 99; $i++) {",
            "    ",
            "}");
        ps(LANGUAGE, "foreach", "Jedes Element einer Sammlung",
            "foreach ($item in $collection) {",
            "    ",
            "}");
        ps(LANGUAGE, "ForEach-Object", "Jedes Element in der Pipeline",
            "$collection | ForEach-Object {",
            "    $_",
            "}");
        ps(LANGUAGE, "while", "Solange die Bedingung gilt",
            "while ($x -gt 0) {",
            "    ",
            "}");
        ps(LANGUAGE, "do-while", "Mindestens einmal, dann solange die Bedingung gilt",
            "do {",
            "    ",
            "} while ($x -gt 0)");
        ps(LANGUAGE, "do-until", "Mindestens einmal, dann bis die Bedingung gilt",
            "do {",
            "    ",
            "} until ($x -gt 0)");
        ps(LANGUAGE, "function", "Einfache Funktion",
            "function MyFunction ($param1, $param2) {",
            "    ",
            "}");
        ps(LANGUAGE, "Funktion mit Parametern", "Gerüst mit param-Block und Pflichtparameter",
            "function Get-Beispiel {",
            "    param(",
            "        [Parameter(Mandatory = $true)] [string] $Name,",
            "        [int] $Anzahl = 1",
            "    )",
            "    1..$Anzahl | ForEach-Object { \"$Name $_\" }",
            "}",
            "Get-Beispiel -Name 'Test' -Anzahl 3");
        ps(LANGUAGE, "Cmdlet (erweiterte Funktion)", "Mit Hilfe, CmdletBinding und Pipeline-Eingabe",
            "<#",
            ".SYNOPSIS",
            "    Kurzbeschreibung",
            ".DESCRIPTION",
            "    Lange Beschreibung",
            ".EXAMPLE",
            "    Verb-Noun -Param1 'Wert'",
            "#>",
            "function Verb-Noun {",
            "    [CmdletBinding()]",
            "    [OutputType([string])]",
            "    param(",
            "        # Hilfe zu Param1",
            "        [Parameter(Mandatory = $true, ValueFromPipeline = $true, Position = 0)]",
            "        [string] $Param1,",
            "",
            "        # Hilfe zu Param2",
            "        [int] $Param2 = 0",
            "    )",
            "    begin {",
            "    }",
            "    process {",
            "        $Param1",
            "    }",
            "    end {",
            "    }",
            "}");
        ps(LANGUAGE, "Cmdlet (erweiterte Funktion) – vollständig", "Dazu ShouldProcess (-WhatIf, -Confirm), Prüfungen und Parametersätze",
            "<#",
            ".SYNOPSIS",
            "    Kurzbeschreibung",
            ".DESCRIPTION",
            "    Lange Beschreibung",
            ".PARAMETER Name",
            "    Was der Parameter bedeutet",
            ".EXAMPLE",
            "    Verb-Noun -Name 'Wert' -WhatIf",
            ".OUTPUTS",
            "    Was die Funktion liefert",
            ".NOTES",
            "    Allgemeine Hinweise",
            "#>",
            "function Verb-Noun {",
            "    [CmdletBinding(DefaultParameterSetName = 'NachName', SupportsShouldProcess = $true, ConfirmImpact = 'Medium')]",
            "    [OutputType([string])]",
            "    param(",
            "        [Parameter(Mandatory = $true, ValueFromPipeline = $true, ValueFromPipelineByPropertyName = $true,",
            "                   Position = 0, ParameterSetName = 'NachName')]",
            "        [ValidateNotNullOrEmpty()]",
            "        [Alias('n')]",
            "        [string] $Name,",
            "",
            "        [Parameter(ParameterSetName = 'NachNummer')]",
            "        [ValidateRange(0, 100)]",
            "        [int] $Nummer,",
            "",
            "        [ValidateSet('klein', 'mittel', 'groß')]",
            "        [string] $Groesse = 'mittel'",
            "    )",
            "    begin {",
            "    }",
            "    process {",
            "        if ($PSCmdlet.ShouldProcess($Name, 'Vorgang')) {",
            "            ",
            "        }",
            "    }",
            "    end {",
            "    }",
            "}");
        ps(LANGUAGE, "param-Block", "Parameter eines Skripts, ganz oben in der Datei",
            "param(",
            "    [Parameter(Mandatory = $true)] [string] $Pfad,",
            "    [int] $Anzahl = 10,",
            "    [switch] $Ausfuehrlich",
            ")");
        ps(LANGUAGE, "try-catch-finally", "Fehler abfangen; -ErrorAction Stop macht Fehler abfangbar",
            "try {",
            "    1 / 0",
            "} catch [DivideByZeroException] {",
            "    Write-Host 'Division durch null'",
            "} catch [System.Net.WebException], [System.Exception] {",
            "    Write-Host \"Anderer Fehler: $($_.Exception.Message)\"",
            "} finally {",
            "    Write-Host 'Aufräumen'",
            "}");
        ps(LANGUAGE, "try-finally", "Aufräumen, auch wenn ein Fehler kommt",
            "try {",
            "    ",
            "} finally {",
            "    ",
            "}");
        ps(LANGUAGE, "throw", "Eigenen Fehler auslösen",
            "throw \"Meldung: $wert\"");
        ps(LANGUAGE, "Klasse", "class mit Eigenschaften, Konstruktor und Methode",
            "class Punkt {",
            "    [double] $X",
            "    [double] $Y",
            "",
            "    Punkt([double] $x, [double] $y) {",
            "        $this.X = $x",
            "        $this.Y = $y",
            "    }",
            "",
            "    [double] Abstand([Punkt] $anderer) {",
            "        return [math]::Sqrt([math]::Pow($this.X - $anderer.X, 2) + [math]::Pow($this.Y - $anderer.Y, 2))",
            "    }",
            "}",
            "$p = [Punkt]::new(1, 2)");
        ps(LANGUAGE, "enum", "Aufzählung",
            "enum Status {",
            "    Neu",
            "    Aktiv",
            "    Alt",
            "}");
        ps(LANGUAGE, "Region", "Abschnitt zum Einklappen und Wiederfinden",
            "#region Name",
            "",
            "#endregion");

        // ------------------------------------------------------------ Daten und Text
        ps(DATA, "Hashtabelle", "Schlüssel und Werte; [ordered] behält die Reihenfolge",
            "$tabelle = [ordered]@{",
            "    Name = 'Wert'",
            "    Zahl = 42",
            "}",
            "$tabelle['Name']");
        ps(DATA, "PSCustomObject", "Eigenes Objekt mit Eigenschaften",
            "$objekt = [pscustomobject]@{",
            "    Name = 'Wert'",
            "    Zahl = 42",
            "}");
        ps(DATA, "Array und Liste", "Festes Array; Liste, wenn viel angehängt wird",
            "$array = @('eins', 'zwei', 'drei')",
            "$liste = [System.Collections.Generic.List[string]]::new()",
            "$liste.Add('vier')");
        ps(DATA, "Here-String", "Mehrzeiliger Text; mit doppelten Anführungszeichen werden Variablen ersetzt",
            "$text = @\"",
            "Zeile 1 mit $variable",
            "Zeile 2",
            "\"@");
        ps(DATA, "Text formatieren", "Platzhalter mit Format: Zahl mit zwei Stellen, Datum",
            "'{0}: {1:N2} am {2:dd.MM.yyyy}' -f $name, $betrag, (Get-Date)");
        ps(DATA, "Filtern, sortieren, auswählen", "Die drei häufigsten Schritte einer Pipeline",
            "$collection |",
            "    Where-Object { $_.Eigenschaft -gt 10 } |",
            "    Sort-Object Eigenschaft -Descending |",
            "    Select-Object -First 10 Name, Eigenschaft");
        ps(DATA, "Gruppieren und zählen", "Anzahl je Wert einer Eigenschaft",
            "$collection |",
            "    Group-Object Eigenschaft |",
            "    Sort-Object Count -Descending |",
            "    Select-Object Count, Name");
        ps(DATA, "Splatting", "Viele Parameter als Hashtabelle übergeben",
            "$parameter = @{",
            "    Path        = 'C:\\pfad'",
            "    Filter      = '*.sql'",
            "    Recurse     = $true",
            "    ErrorAction = 'Stop'",
            "}",
            "Get-ChildItem @parameter");
        ps(DATA, "JSON lesen und schreiben", "Datei in Objekte und zurück",
            "$daten = Get-Content -Path 'C:\\pfad\\datei.json' -Raw -Encoding UTF8 | ConvertFrom-Json",
            "$daten | ConvertTo-Json -Depth 5 | Set-Content -Path 'C:\\pfad\\neu.json' -Encoding UTF8 -WhatIf");
        ps(DATA, "CSV lesen und filtern", "Semikolon-getrennte Datei einlesen, filtern, anzeigen",
            "$zeilen = Import-Csv -Path 'C:\\pfad\\datei.csv' -Delimiter ';' -Encoding UTF8",
            "$zeilen |",
            "    Where-Object { $_.Spalte -like '*wert*' } |",
            "    Format-Table -AutoSize");
        ps(DATA, "Datum und Zeit", "Heute, rechnen, formatieren, Text in Datum",
            "$jetzt = Get-Date",
            "$jetzt.AddDays(-7).ToString('dd.MM.yyyy HH:mm')",
            "[datetime]::ParseExact('31.01.2026', 'dd.MM.yyyy', $null)");

        // ------------------------------------------------------------ Datenbank (Brücke)
        ps(DATABASE, "SQL in PowerShell", "Abfrage auf der offenen Verbindung; jede Zeile ist ein Objekt",
            "# sql ist die Kurzform von Invoke-OraSql. Es läuft in der Sitzung und Transaktion der Worksheets.",
            "$tabellen = sql 'SELECT table_name, num_rows, last_analyzed FROM user_tables ORDER BY table_name'",
            "$tabellen | Where-Object { $_.NUM_ROWS -gt 1000 } | Format-Table -AutoSize");
        ps(DATABASE, "SQL mit Bindevariablen", "Werte aus PowerShell sicher übergeben statt sie in den Text zu kleben",
            "$muster = 'A%'",
            "sql 'SELECT object_name, object_type, status FROM user_objects WHERE object_name LIKE :muster AND created > :seit' `",
            "    -Bind @{ muster = $muster; seit = (Get-Date).AddYears(-1) } |",
            "    Format-Table -AutoSize");
        ps(DATABASE, "Abfrage als CSV speichern", "Ergebnis einer Abfrage in eine Datei für Excel",
            "sql 'SELECT * FROM user_tables' |",
            "    Export-Csv -Path \"$HOME\\tabellen.csv\" -Delimiter ';' -Encoding UTF8 -NoTypeInformation",
            "Get-Item \"$HOME\\tabellen.csv\"");
        ps(DATABASE, "PowerShell-Objekte in die Ergebnisfläche", "Out-OraGrid zeigt Objekte dort, wo sonst Abfrageergebnisse stehen",
            "Get-Service -Name 'Oracle*' |",
            "    Select-Object Name, DisplayName, Status, StartType |",
            "    Out-OraGrid 'Oracle-Dienste'");
        ps(DATABASE, "Ergebnis aus der Ergebnisfläche holen", "Das sichtbare Ergebnis als Objekte; der Knopf „PowerShell“ unter dem Ergebnis legt es in $ergebnis",
            "$zeilen = @(Get-OraGrid)",
            "\"$($zeilen.Count) Zeilen\"",
            "$zeilen | Select-Object -First 5 | Format-List");
        ps(DATABASE, "Womit bin ich verbunden?", "Verbindung, Schema, Version und ob eine Transaktion offen ist",
            "Get-OraConnection | Format-List");
        ps(DATABASE, "Je Zeile eine Anweisung", "Über ein Abfrageergebnis laufen und je Zeile etwas ausführen",
            "foreach ($t in sql 'SELECT table_name FROM user_tables ORDER BY table_name') {",
            "    $n = (sql \"SELECT COUNT(*) AS n FROM $($t.TABLE_NAME)\").N",
            "    '{0,-30} {1,10:N0}' -f $t.TABLE_NAME, $n",
            "}");

        // ------------------------------------------------------------ Oracle am Rechner
        ps(ORACLE, "Oracle-Dienste anzeigen", "Windows-Dienste, deren Name mit Oracle beginnt",
            "Get-Service -Name 'Oracle*' |",
            "    Sort-Object Status, Name |",
            "    Format-Table Status, Name, DisplayName -AutoSize");
        ps(ORACLE, "Oracle-Dienst neu starten", "Braucht Administratorrechte; -WhatIf zeigt nur, was geschähe",
            "# -WhatIf entfernen, damit der Dienst wirklich neu startet (PowerShell als Administrator).",
            "Restart-Service -Name 'OracleServiceORCL' -WhatIf");
        ps(ORACLE, "Listener-Status", "lsnrctl status; $null davor verhindert, dass das Programm auf Eingaben wartet",
            "$null | lsnrctl status");
        ps(ORACLE, "tnsping", "Erreichbarkeit eines TNS-Eintrags prüfen",
            "$null | tnsping PDBORCL");
        ps(ORACLE, "Oracle-Umgebungsvariablen", "ORACLE_*, TNS_ADMIN und NLS_LANG dieser Sitzung",
            "Get-ChildItem Env: |",
            "    Where-Object { $_.Name -like 'ORACLE*' -or $_.Name -in 'TNS_ADMIN', 'NLS_LANG' } |",
            "    Format-Table Name, Value -AutoSize");
        ps(ORACLE, "Alert-Log: letzte Zeilen", "Pfad an die eigene Installation anpassen",
            "$log = 'C:\\Oracle\\diag\\rdbms\\orcl\\orcl\\trace\\alert_orcl.log'   # Pfad anpassen",
            "Get-Content -Path $log -Tail 40");
        ps(ORACLE, "SQL-Datei mit sqlplus ausführen", "Ohne Eingabe gestartet, damit sqlplus nicht auf ein Passwort wartet",
            "$anmeldung = '/@PDBORCL'              # Anmeldung über Wallet; sonst anpassen",
            "$skript    = 'C:\\pfad\\skript.sql'     # Pfad anpassen",
            "$null | sqlplus -S -L $anmeldung \"@$skript\"");

        // ------------------------------------------------------------ Dateien und System
        ps(SYSTEM, "foreach über Dateien", "Gerüst: jede Datei eines Ordners bearbeiten",
            "foreach ($datei in Get-ChildItem -Path '.' -Filter '*.sql' -File) {",
            "    Write-Output $datei.FullName",
            "}");
        ps(SYSTEM, "Datei lesen und schreiben", "Text zeilenweise lesen, Text schreiben",
            "$zeilen = Get-Content -Path 'C:\\pfad\\datei.txt' -Encoding UTF8",
            "$zeilen | Set-Content -Path 'C:\\pfad\\kopie.txt' -Encoding UTF8 -WhatIf");
        ps(SYSTEM, "Gibt es die Datei?", "Test-Path mit Verzweigung",
            "if (Test-Path -Path 'C:\\pfad\\datei.txt') {",
            "    ",
            "} else {",
            "    Write-Warning 'Datei fehlt'",
            "}");
        ps(SYSTEM, "Text in Dateien suchen", "Fundstellen mit Datei und Zeilennummer",
            "Get-ChildItem -Path '.' -Filter '*.sql' -Recurse -File |",
            "    Select-String -Pattern 'suchtext' |",
            "    Select-Object Path, LineNumber, Line");
        ps(SYSTEM, "Freier Plattenplatz", "Alle Laufwerke mit freiem und belegtem Platz",
            "Get-PSDrive -PSProvider FileSystem |",
            "    Select-Object Name,",
            "        @{ n = 'Frei GB';   e = { [math]::Round($_.Free / 1GB, 1) } },",
            "        @{ n = 'Belegt GB'; e = { [math]::Round($_.Used / 1GB, 1) } }");
        ps(SYSTEM, "Größte Dateien eines Ordners", "Die 20 größten Dateien unterhalb des Ordners",
            "$ordner = '.'",
            "Get-ChildItem -Path $ordner -Recurse -File -ErrorAction SilentlyContinue |",
            "    Sort-Object Length -Descending |",
            "    Select-Object -First 20 @{ n = 'MB'; e = { [math]::Round($_.Length / 1MB, 1) } }, FullName");
        ps(SYSTEM, "Prozesse nach Arbeitsspeicher", "Die 15 Prozesse mit dem meisten Arbeitsspeicher",
            "Get-Process |",
            "    Sort-Object WorkingSet64 -Descending |",
            "    Select-Object -First 15 Name, Id, @{ n = 'MB'; e = { [math]::Round($_.WorkingSet64 / 1MB) } }");
        ps(SYSTEM, "Laufzeit messen", "Wie lange ein Block braucht",
            "$dauer = Measure-Command {",
            "    ",
            "}",
            "'{0:N1} s' -f $dauer.TotalSeconds");
    }
}
