package com.dan.oradev.conn;

import com.dan.oradev.store.AppPaths;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * Passwort-Ablage über die Windows-DPAPI. Verschlüsselt wird mit PowerShells
 * {@code ConvertFrom-SecureString}; die Daten sind damit an das Windows-Konto
 * auf diesem Rechner gebunden und liegen in {@code vault.properties}.
 *
 * <p>Das Passwort geht Base64-kodiert über die Standardeingabe an PowerShell,
 * nie über die Kommandozeile, und ist damit nicht in der Prozessliste sichtbar.</p>
 */
public final class DpapiPasswordVault implements PasswordVault {

    /** System-Property für ein abweichendes PowerShell-Programm (Tests, pwsh). */
    public static final String PROP_POWERSHELL = "oradev.powershell";

    private static final String PROTECT =
            "$b=[Console]::In.ReadLine();"
            + "$p=[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b));"
            + "$s=ConvertTo-SecureString $p -AsPlainText -Force;"
            + "ConvertFrom-SecureString $s";

    private static final String UNPROTECT =
            "$e=[Console]::In.ReadLine();"
            + "$s=ConvertTo-SecureString $e;"
            + "$h=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($s);"
            + "$p=[Runtime.InteropServices.Marshal]::PtrToStringBSTR($h);"
            + "[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($h);"
            + "[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($p))";

    private final File file;

    public DpapiPasswordVault() {
        this(AppPaths.file("vault.properties"));
    }

    public DpapiPasswordVault(File file) {
        this.file = file;
    }

    /** DPAPI gibt es nur unter Windows (oder wenn ein PowerShell-Programm vorgegeben ist). */
    public static boolean isSupported() {
        return System.getProperty(PROP_POWERSHELL) != null
                || System.getProperty("os.name", "").toLowerCase().startsWith("windows");
    }

    @Override
    public boolean isPersistent() {
        return true;
    }

    @Override
    public synchronized void store(String profileId, char[] password) throws Exception {
        byte[] utf8 = toUtf8(password);
        String protectedText;
        try {
            protectedText = runPowerShell(PROTECT, Base64.getEncoder().encodeToString(utf8));
        } finally {
            Arrays.fill(utf8, (byte) 0);
        }
        Properties p = read();
        p.setProperty(profileId, protectedText);
        write(p);
    }

    @Override
    public synchronized char[] load(String profileId) throws Exception {
        String protectedText = read().getProperty(profileId);
        if (protectedText == null || protectedText.isEmpty()) {
            return null;
        }
        String b64 = runPowerShell(UNPROTECT, protectedText);
        byte[] utf8 = Base64.getDecoder().decode(b64);
        try {
            CharBuffer cb = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(utf8));
            char[] out = new char[cb.remaining()];
            cb.get(out);
            return out;
        } finally {
            Arrays.fill(utf8, (byte) 0);
        }
    }

    @Override
    public synchronized void remove(String profileId) throws Exception {
        Properties p = read();
        if (p.remove(profileId) != null) {
            write(p);
        }
    }

    private static byte[] toUtf8(char[] chars) {
        ByteBuffer bb = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars));
        byte[] out = new byte[bb.remaining()];
        bb.get(out);
        return out;
    }

    private static String runPowerShell(String script, String stdinLine) throws Exception {
        String exe = System.getProperty(PROP_POWERSHELL, "powershell.exe");
        ProcessBuilder pb = new ProcessBuilder(exe, "-NoProfile", "-NonInteractive", "-Command", script);
        pb.redirectErrorStream(false);
        Process proc = pb.start();
        try (OutputStream in = proc.getOutputStream()) {
            in.write((stdinLine + "\n").getBytes(StandardCharsets.US_ASCII));
        }
        String out = readAll(proc.getInputStream());
        String err = readAll(proc.getErrorStream());
        if (!proc.waitFor(20, TimeUnit.SECONDS)) {
            proc.destroyForcibly();
            throw new IOException("PowerShell antwortet nicht");
        }
        out = out.trim();
        if (proc.exitValue() != 0 || out.isEmpty()) {
            throw new IOException("DPAPI-Aufruf fehlgeschlagen: " + firstLine(err));
        }
        return out;
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static String firstLine(String s) {
        String t = s == null ? "" : s.trim();
        int nl = t.indexOf('\n');
        return nl < 0 ? t : t.substring(0, nl).trim();
    }

    private Properties read() throws IOException {
        Properties p = new Properties();
        if (file.isFile()) {
            try (InputStream in = new FileInputStream(file)) {
                p.load(in);
            }
        }
        return p;
    }

    private void write(Properties p) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            p.store(out, "Oracle_Developer: DPAPI-geschuetzte Passwoerter");
        }
    }
}
