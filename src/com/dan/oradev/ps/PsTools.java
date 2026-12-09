package com.dan.oradev.ps;

/**
 * Die PowerShell-Befehle der Brücke. Der Text läuft in jeder neuen Sitzung
 * einmal und legt die Funktionen dort an:
 *
 * <ul>
 *   <li>{@code Invoke-OraSql} (kurz {@code sql}): eine Anweisung auf der offenen
 *       Verbindung ausführen; Abfragen liefern Objekte mit einer Eigenschaft je Spalte</li>
 *   <li>{@code Out-OraGrid}: Objekte aus der Pipeline in die Ergebnisfläche legen</li>
 *   <li>{@code Get-OraGrid}: das Ergebnis aus der Ergebnisfläche als Objekte holen</li>
 *   <li>{@code Get-OraConnection}: womit die Sitzung gerade verbunden ist</li>
 * </ul>
 *
 * <p>Die Funktionen schreiben ihre Anfrage als Protokollzeile auf die
 * Standardausgabe und warten auf die Antwortzeilen, die das Startskript in
 * {@code $oradevBridge} ablegt. Geschrieben für Windows PowerShell 5.1 und
 * PowerShell 7.</p>
 */
final class PsTools {

    private PsTools() { }

    static final String SCRIPT = """
            $global:oradevUtf8 = New-Object System.Text.UTF8Encoding($false)
            $global:oradevCulture = [System.Globalization.CultureInfo]::InvariantCulture

            function global:oradevB64([string]$text) {
                if ($null -eq $text) { $text = '' }
                return [Convert]::ToBase64String($global:oradevUtf8.GetBytes($text))
            }

            function global:oradevIsNumber($value) {
                return ($value -is [int] -or $value -is [long] -or $value -is [double] -or $value -is [decimal] -or $value -is [single] -or $value -is [int16] -or $value -is [byte] -or $value -is [uint32] -or $value -is [uint64] -or $value -is [uint16] -or $value -is [sbyte])
            }

            function global:oradevValue($value) {
                if ($null -eq $value -or $value -is [System.DBNull]) { return 'Z -' }
                if ($value -is [bool]) {
                    if ($value) { return 'N ' + (oradevB64 '1') }
                    return 'N ' + (oradevB64 '0')
                }
                if ($value -is [datetime]) { return 'D ' + (oradevB64 $value.ToString('yyyy-MM-dd HH:mm:ss.fff', $global:oradevCulture)) }
                if (oradevIsNumber $value) { return 'N ' + (oradevB64 ([string]::Format($global:oradevCulture, '{0}', $value))) }
                return 'S ' + (oradevB64 ([string]$value))
            }

            function global:oradevNext {
                $bridge = $global:oradevBridge
                if ($null -eq $bridge) { throw 'Diese Sitzung hat keine Verbindung zu Oracle Developer.' }
                $bridge['seq'] = [int]$bridge['seq'] + 1
                $bridge['inbox'].Clear()
                $bridge['waiting'] = $true
                return [string]$bridge['seq']
            }

            function global:oradevSend([string]$type, [string]$req, [string]$payload) {
                [Console]::Out.WriteLine('#~oradev~# ' + $type + ' ' + $req + ' ' + (oradevB64 $payload))
            }

            function global:oradevWait([string]$req) {
                $bridge = $global:oradevBridge
                $inbox = $bridge['inbox']
                $utf8 = $global:oradevUtf8
                $ci = $global:oradevCulture
                $nsI = [System.Globalization.NumberStyles]::Integer
                $nsF = [System.Globalization.NumberStyles]::Float
                $names = $null
                $types = $null
                $finished = $false
                try {
                    while ($true) {
                        if ($inbox.Count -eq 0) {
                            Start-Sleep -Milliseconds 5
                            continue
                        }
                        $f = ([string]$inbox.Dequeue()).Split(' ')
                        if ($f.Length -lt 3 -or $f[1] -ne $req) { continue }
                        $kind = $f[2]
                        $text = ''
                        if ($f.Length -gt 3 -and $f[3].Length -gt 0) { $text = $utf8.GetString([Convert]::FromBase64String($f[3])) }
                        if ($kind -ceq 'Z') {
                            $finished = $true
                            break
                        }
                        if ($kind -ceq 'E') {
                            $finished = $true
                            throw $text
                        }
                        if ($kind -ceq 'I') {
                            Write-Host $text
                            continue
                        }
                        if ($kind -ceq 'W') {
                            Write-Warning $text
                            continue
                        }
                        if ($kind -ceq 'C') {
                            $names = New-Object 'System.Collections.Generic.List[string]'
                            $types = New-Object 'System.Collections.Generic.List[string]'
                            foreach ($c in $text.Split("`n")) {
                                $p = $c.Split("`t")
                                if ($p.Length -ge 2) {
                                    $names.Add($p[0])
                                    $types.Add($p[1])
                                }
                            }
                            continue
                        }
                        if ($kind -ceq 'R' -and $null -ne $names) {
                            foreach ($row in $text.Split([char]30)) {
                                if ($row.Length -eq 0) { continue }
                                $cells = $row.Split([char]31)
                                $o = [ordered]@{}
                                for ($i = 0; $i -lt $names.Count; $i++) {
                                    $val = $null
                                    $cell = 'N'
                                    if ($i -lt $cells.Length) { $cell = $cells[$i] }
                                    if ($cell -cne 'N' -and $cell.Length -gt 0) {
                                        $s = $cell.Substring(1)
                                        $t = $types[$i]
                                        if ($t -ceq 'N') {
                                            $i32 = 0
                                            $i64 = [long]0
                                            $dec = [decimal]0
                                            $dbl = [double]0
                                            if ([int]::TryParse($s, $nsI, $ci, [ref]$i32)) { $val = $i32 }
                                            elseif ([long]::TryParse($s, $nsI, $ci, [ref]$i64)) { $val = $i64 }
                                            elseif ([decimal]::TryParse($s, $nsF, $ci, [ref]$dec)) { $val = $dec }
                                            elseif ([double]::TryParse($s, $nsF, $ci, [ref]$dbl)) { $val = $dbl }
                                            else { $val = $s }
                                        } elseif ($t -ceq 'D') {
                                            try { $val = [datetime]::ParseExact($s, 'yyyy-MM-dd HH:mm:ss.fff', $ci) } catch { $val = $s }
                                        } else {
                                            $val = $s
                                        }
                                    }
                                    $o[$names[$i]] = $val
                                }
                                [pscustomobject]$o
                            }
                        }
                    }
                } finally {
                    $bridge['waiting'] = $false
                    if (-not $finished) { oradevSend 'DROP' $req '' }
                }
            }

            function global:Invoke-OraSql {
                [CmdletBinding()]
                param(
                    [Parameter(Mandatory = $true, Position = 0)][string]$Sql,
                    [Parameter(Position = 1)][System.Collections.IDictionary]$Bind,
                    [int]$MaxRows = 0
                )
                try {
                    $req = oradevNext
                    $lines = New-Object 'System.Collections.Generic.List[string]'
                    $lines.Add('M ' + $MaxRows)
                    if ($null -ne $Bind) {
                        foreach ($key in $Bind.Keys) { $lines.Add('B ' + (oradevB64 ([string]$key)) + ' ' + (oradevValue $Bind[$key])) }
                    }
                    $lines.Add('S ' + (oradevB64 $Sql))
                    oradevSend 'SQL' $req ($lines -join "`n")
                    oradevWait $req
                } catch {
                    $PSCmdlet.ThrowTerminatingError((New-Object System.Management.Automation.ErrorRecord((New-Object System.Exception([string]$_.Exception.Message)), 'OraDev', [System.Management.Automation.ErrorCategory]::InvalidOperation, $null)))
                }
            }

            function global:Get-OraGrid {
                [CmdletBinding()]
                param([int]$Token = 0)
                try {
                    $req = oradevNext
                    oradevSend 'GRID' $req ([string]$Token)
                    oradevWait $req
                } catch {
                    $PSCmdlet.ThrowTerminatingError((New-Object System.Management.Automation.ErrorRecord((New-Object System.Exception([string]$_.Exception.Message)), 'OraDev', [System.Management.Automation.ErrorCategory]::InvalidOperation, $null)))
                }
            }

            function global:Get-OraConnection {
                [CmdletBinding()]
                param()
                try {
                    $req = oradevNext
                    oradevSend 'CONN' $req ''
                    oradevWait $req
                } catch {
                    $PSCmdlet.ThrowTerminatingError((New-Object System.Management.Automation.ErrorRecord((New-Object System.Exception([string]$_.Exception.Message)), 'OraDev', [System.Management.Automation.ErrorCategory]::InvalidOperation, $null)))
                }
            }

            function global:Out-OraGrid {
                [CmdletBinding()]
                param(
                    [Parameter(ValueFromPipeline = $true)]$InputObject,
                    [Parameter(Position = 0)][string]$Title = 'PowerShell'
                )
                begin {
                    $items = New-Object 'System.Collections.Generic.List[object]'
                }
                process {
                    foreach ($x in @($InputObject)) {
                        if ($null -ne $x -and $items.Count -lt 100000) { $items.Add($x) }
                    }
                }
                end {
                    try {
                        $ci = $global:oradevCulture
                        $us = [string][char]31
                        $rsep = [string][char]30
                        $names = New-Object 'System.Collections.Generic.List[string]'
                        $types = New-Object 'System.Collections.Generic.List[string]'
                        $plain = $false
                        $dict = $false
                        if ($items.Count -gt 0) {
                            $first = $items[0]
                            if ($first -is [string] -or $first -is [System.ValueType]) {
                                $plain = $true
                                $names.Add('Wert')
                            } elseif ($first -is [System.Collections.IDictionary]) {
                                $dict = $true
                                foreach ($k in $first.Keys) { if ($names.Count -lt 60) { $names.Add([string]$k) } }
                            } else {
                                foreach ($p in $first.PSObject.Properties) { if ($names.Count -lt 60) { $names.Add([string]$p.Name) } }
                            }
                        }
                        foreach ($n in $names) { $types.Add('') }
                        $req = oradevNext
                        $rows = New-Object 'System.Collections.Generic.List[string]'
                        foreach ($item in $items) {
                            $cells = New-Object 'System.Collections.Generic.List[string]'
                            for ($i = 0; $i -lt $names.Count; $i++) {
                                $v = $null
                                $name = $names[$i]
                                if ($plain) { $v = $item }
                                elseif ($dict) { try { $v = $item[$name] } catch { $v = $null } }
                                else { try { $v = $item.$name } catch { $v = $null } }
                                if ($null -eq $v) {
                                    $cells.Add('N')
                                    continue
                                }
                                $t = 'S'
                                $s = ''
                                if ($v -is [datetime]) {
                                    $t = 'D'
                                    $s = $v.ToString('yyyy-MM-dd HH:mm:ss.fff', $ci)
                                } elseif (oradevIsNumber $v) {
                                    $t = 'N'
                                    $s = [string]::Format($ci, '{0}', $v)
                                } else {
                                    $s = [string]$v
                                }
                                if ($types[$i] -eq '') { $types[$i] = $t } elseif ($types[$i] -ne $t) { $types[$i] = 'S' }
                                $cells.Add('V' + $s.Replace($us, ' ').Replace($rsep, ' '))
                            }
                            $rows.Add($cells -join $us)
                            if ($rows.Count -ge 500) {
                                oradevSend 'SHOW' $req ("R`n" + ($rows -join $rsep))
                                $rows.Clear()
                            }
                        }
                        if ($rows.Count -gt 0) { oradevSend 'SHOW' $req ("R`n" + ($rows -join $rsep)) }
                        $head = New-Object 'System.Collections.Generic.List[string]'
                        $head.Add($Title.Replace("`n", ' '))
                        for ($i = 0; $i -lt $names.Count; $i++) {
                            $t = $types[$i]
                            if ($t -eq '') { $t = 'S' }
                            $head.Add($names[$i].Replace("`t", ' ').Replace("`n", ' ') + "`t" + $t)
                        }
                        oradevSend 'SHOW' $req ("C`n" + ($head -join "`n"))
                        oradevSend 'SHOW' $req 'Z'
                        oradevWait $req
                    } catch {
                        $PSCmdlet.ThrowTerminatingError((New-Object System.Management.Automation.ErrorRecord((New-Object System.Exception([string]$_.Exception.Message)), 'OraDev', [System.Management.Automation.ErrorCategory]::InvalidOperation, $null)))
                    }
                }
            }

            Set-Alias -Name sql -Value Invoke-OraSql -Scope Global -Force
            """;
}
