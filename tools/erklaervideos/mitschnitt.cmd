@echo off
rem Oracle_Developer: Mitschnitt fuer die Erklaervideos E01 bis E03. Fuer E04 bis E07 gibt es mitschnitt_staffel2.cmd,
rem fuer E08 bis E10 mitschnitt_staffel3.cmd.
rem Aufruf: tools\erklaervideos\mitschnitt.cmd      (Doppelklick genuegt)
rem Ablauf: 1 Programm und Mitschnitt nach %TEMP%\oradev-mitschnitt-klassen uebersetzen (src und build bleiben, wie sie sind)
rem         2 Oracle_Developer startet mit einem eigenen, leeren Datenordner und verbindet sich mit dem Profil fuer CTX_DEMO;
rem           ist kein Passwort gemerkt, fragt es danach. Danach laeuft alles von selbst.
rem         3 Ergebnis: tools\erklaervideos\daten\mitschnitt.jsonl (Fragen an die Datenbank und ihre Antworten, kein Passwort)
rem           und daten\kacheln (die Kartenkacheln aus daten\kacheln.txt, (c) OpenStreetMap contributors)
rem Gelesen wird nur: Was nicht SELECT, WITH oder das Abholen von DBMS_OUTPUT ist, erreicht die Datenbank nicht.
rem Einzige Ausnahme sind die Ausfuehrungsplaene im dritten Lauf, siehe mitschnitt_staffel3.cmd.
rem Gesucht wird das JDK so: %JDK%, %JAVA_HOME%, NetBeans-Plattform JDK_21, Suchpfad, %ProgramFiles%.
setlocal EnableExtensions
for %%i in ("%~dp0..\..") do set "PROJ=%%~fi"
set "KL=%TEMP%\oradev-mitschnitt-klassen"
set "DATEN=%PROJ%\tools\erklaervideos\daten"
set "ZIEL=%DATEN%\mitschnitt.jsonl"
set "DAUER=etwa fuenf Minuten"
if "%~1"=="staffel2" set "ZIEL=%DATEN%\mitschnitt_staffel2.jsonl"
if "%~1"=="staffel2" set "DAUER=wenige Minuten, die meiste Zeit fuer die Kartenkacheln"
if "%~1"=="staffel3" set "ZIEL=%DATEN%\mitschnitt_staffel3.jsonl"
if "%~1"=="staffel3" set "DAUER=fuenf bis zehn Minuten; unterwegs verbindet es sich auch mit ORADEV_MON"
cd /d "%PROJ%"

call :jdk
if not defined JDKDIR (
  echo Kein JDK gefunden. Abhilfe: vor dem Aufruf  set JDK=C:\Pfad\zum\jdk-21  setzen.
  pause
  exit /b 3
)
echo JDK: %JDKDIR%

echo Uebersetzen ...
if exist "%KL%" rmdir /s /q "%KL%"
mkdir "%KL%"
"%JDKDIR%\bin\javac.exe" -encoding UTF-8 -nowarn -sourcepath "src;tools\erklaervideos\java" -cp "lib\*" -d "%KL%" "tools\erklaervideos\java\com\dan\oradev\film\Mitschnitt.java"
if errorlevel 1 (
  echo Das Uebersetzen ist gescheitert.
  pause
  exit /b 1
)

echo Oracle_Developer startet und verbindet sich mit CTX_DEMO. Der Rest laeuft von selbst. Dauer: %DAUER%.
echo Bitte warten, bis unten rechts "Fertig" steht. Dann das Programm schliessen.
"%JDKDIR%\bin\java.exe" -cp "%KL%;%PROJ%\lib\*" com.dan.oradev.film.Mitschnitt "%DATEN%" %~1
rmdir /s /q "%KL%"

echo.
if exist "%ZIEL%" (
  for %%f in ("%ZIEL%") do echo Mitschnitt: %%~ff, %%~zf Bytes, %%~tf
) else (
  echo Kein Mitschnitt entstanden: Es war kein CTX_DEMO verbunden.
)
pause
exit /b 0

:jdk
set "JDKDIR="
if defined JDK if exist "%JDK%\bin\javac.exe" set "JDKDIR=%JDK%"
if not defined JDKDIR if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" set "JDKDIR=%JAVA_HOME%"
if not defined JDKDIR call :netbeans
if not defined JDKDIR for /f "delims=" %%p in ('where javac 2^>nul') do if not defined JDKDIR for %%q in ("%%~dpp..") do set "JDKDIR=%%~fq"
if not defined JDKDIR for /d %%d in ("%ProgramFiles%\Java\jdk-21*" "%ProgramFiles%\Eclipse Adoptium\jdk-21*" "%ProgramFiles%\Zulu\zulu-21*" "%ProgramFiles%\Microsoft\jdk-21*" "%ProgramFiles%\Java\jdk*") do if not defined JDKDIR if exist "%%~d\bin\javac.exe" set "JDKDIR=%%~d"
goto :eof

:netbeans
rem Die Plattform JDK_21 steht in der build.properties von NetBeans (Pfad in nbproject\private\private.properties)
set "NBP="
for /f "tokens=1,* delims==" %%a in ('findstr /b /c:"user.properties.file=" "%PROJ%\nbproject\private\private.properties" 2^>nul') do set "NBP=%%b"
if not defined NBP goto :eof
set "NBP=%NBP:\\=\%"
set "NBP=%NBP:\:=:%"
if not exist "%NBP%" goto :eof
set "NBJ="
for /f "tokens=1,* delims==" %%a in ('findstr /b /c:"platforms.JDK_21.home=" "%NBP%" 2^>nul') do set "NBJ=%%b"
if not defined NBJ goto :eof
set "NBJ=%NBJ:\\=\%"
set "NBJ=%NBJ:\:=:%"
if exist "%NBJ%\bin\javac.exe" set "JDKDIR=%NBJ%"
goto :eof
