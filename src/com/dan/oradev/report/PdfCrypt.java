package com.dan.oradev.report;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Kennwortschutz für {@link PdfDoc} nach ISO 32000-2 (Standard Security Handler, V 5, R 6): AES-256 für Inhalte und
 * Zeichenketten, der Schlüssel aus dem Kennwort mit dem Verfahren 2.B. Gängige Betrachter öffnen das (Acrobat ab X,
 * Edge, Chrome, Firefox). Ein Besitzerkennwort gibt es nicht: Es wird zufällig gesetzt und nirgends aufgehoben.
 */
final class PdfCrypt {

    /** Eintrag im Katalog: Die Verschlüsselung geht über PDF 1.7 hinaus. */
    static final String EXTENSION = "/Extensions << /ADBE << /BaseVersion /1.7 /ExtensionLevel 8 >> >>";

    /** Alles erlaubt; wer das Kennwort hat, darf drucken und kopieren. */
    private static final int PERMISSIONS = -4;

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private final SecureRandom random = new SecureRandom();
    private final byte[] fileKey = bytes(32);
    private final byte[] u;
    private final byte[] ue;
    private final byte[] o;
    private final byte[] oe;
    private final byte[] perms;

    PdfCrypt(char[] password) {
        byte[] pw = prepare(new String(password));
        byte[] owner = bytes(32);
        try {
            byte[] uv = bytes(8);
            byte[] uk = bytes(8);
            u = join(hash(pw, uv, new byte[0]), uv, uk);
            ue = cbc(hash(pw, uk, new byte[0]), new byte[16], fileKey, false);
            byte[] ov = bytes(8);
            byte[] ok = bytes(8);
            o = join(hash(owner, ov, u), ov, ok);
            oe = cbc(hash(owner, ok, u), new byte[16], fileKey, false);
            byte[] p = new byte[16];
            for (int i = 0; i < 8; i++) {
                p[i] = (byte) (i < 4 ? PERMISSIONS >> (8 * i) : 0xFF);
            }
            p[8] = 'T';
            p[9] = 'a';
            p[10] = 'd';
            p[11] = 'b';
            System.arraycopy(bytes(4), 0, p, 12, 4);
            Cipher ecb = Cipher.getInstance("AES/ECB/NoPadding");
            ecb.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(fileKey, "AES"));
            perms = ecb.doFinal(p);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("AES-256 fehlt in dieser Java-Laufzeit", ex);
        } finally {
            Arrays.fill(pw, (byte) 0);
        }
    }

    /** Das Encrypt-Objekt. */
    String dictionary() {
        return "<< /Filter /Standard /V 5 /R 6 /Length 256 /P " + PERMISSIONS + " /EncryptMetadata true"
                + " /CF << /StdCF << /CFM /AESV3 /AuthEvent /DocOpen /Length 32 >> >> /StmF /StdCF /StrF /StdCF"
                + " /U <" + hex(u) + "> /UE <" + hex(ue) + "> /O <" + hex(o) + "> /OE <" + hex(oe) + "> /Perms <" + hex(perms) + "> >>";
    }

    /** Verschlüsselt einen Inhalt: 16 Bytes Startwert, dann AES-256 im CBC-Verfahren. */
    byte[] encrypt(byte[] data) {
        byte[] iv = bytes(16);
        try {
            return join(iv, cbc(fileKey, iv, data, true));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Verschlüsselt jede Zeichenkette in einem Objekt ({@code (…)} und {@code <…>}); der Rest bleibt. */
    String strings(String body) {
        StringBuilder sb = new StringBuilder(body.length() + 64);
        int n = body.length();
        int i = 0;
        while (i < n) {
            char c = body.charAt(i);
            if (c == '<' && i + 1 < n && body.charAt(i + 1) == '<' || c == '>' && i + 1 < n && body.charAt(i + 1) == '>') {
                sb.append(c).append(c);
                i += 2;
            } else if (c == '<') {
                int e = body.indexOf('>', i);
                sb.append('<').append(hex(encrypt(unhex(body.substring(i + 1, e))))).append('>');
                i = e + 1;
            } else if (c == '(') {
                ByteArrayOutputStream raw = new ByteArrayOutputStream();
                i = literal(body, i + 1, raw);
                sb.append('<').append(hex(encrypt(raw.toByteArray()))).append('>');
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    /** Liest ein Literal ab hinter der Klammer; liefert die Stelle hinter der schließenden. */
    private static int literal(String s, int i, ByteArrayOutputStream out) {
        int depth = 1;
        while (true) {
            char c = s.charAt(i++);
            if (c == '\\') {
                char e = s.charAt(i++);
                if (e >= '0' && e <= '7') {
                    int v = e - '0';
                    for (int k = 0; k < 2 && s.charAt(i) >= '0' && s.charAt(i) <= '7'; k++) {
                        v = v * 8 + s.charAt(i++) - '0';
                    }
                    out.write(v);
                } else {
                    out.write(e);
                }
                continue;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                return i;
            }
            out.write(c);
        }
    }

    // ------------------------------------------------------------------ Verfahren 2.B

    private static byte[] hash(byte[] password, byte[] salt, byte[] udata) throws GeneralSecurityException {
        byte[] k = MessageDigest.getInstance("SHA-256").digest(join(password, salt, udata));
        int round = 0;
        while (true) {
            byte[] one = join(password, k, udata);
            byte[] k1 = new byte[one.length * 64];
            for (int i = 0; i < 64; i++) {
                System.arraycopy(one, 0, k1, i * one.length, one.length);
            }
            byte[] e = cbc(Arrays.copyOf(k, 16), Arrays.copyOfRange(k, 16, 32), k1, false);
            int mod = 0;
            for (int i = 0; i < 16; i++) {
                mod += e[i] & 0xFF; // 256 ist kongruent 1 modulo 3
            }
            k = MessageDigest.getInstance(mod % 3 == 0 ? "SHA-256" : mod % 3 == 1 ? "SHA-384" : "SHA-512").digest(e);
            round++;
            if (round >= 64 && (e[e.length - 1] & 0xFF) <= round - 32) {
                return Arrays.copyOf(k, 32);
            }
        }
    }

    private static byte[] cbc(byte[] key, byte[] iv, byte[] data, boolean padding) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance(padding ? "AES/CBC/PKCS5Padding" : "AES/CBC/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return c.doFinal(data);
    }

    /** Kennwort als UTF-8, vereinheitlicht (NFKC), höchstens 127 Bytes. */
    static byte[] prepare(String password) {
        byte[] b = Normalizer.normalize(password, Normalizer.Form.NFKC).getBytes(StandardCharsets.UTF_8);
        return b.length <= 127 ? b : Arrays.copyOf(b, 127);
    }

    // ------------------------------------------------------------------ Hilfen

    private byte[] bytes(int n) {
        byte[] b = new byte[n];
        random.nextBytes(b);
        return b;
    }

    private static byte[] join(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    static String hex(byte[] b) {
        char[] c = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) {
            c[2 * i] = HEX[(b[i] >> 4) & 0xF];
            c[2 * i + 1] = HEX[b[i] & 0xF];
        }
        return new String(c);
    }

    private static byte[] unhex(String s) {
        String t = s.toUpperCase(Locale.ROOT);
        byte[] b = new byte[t.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(t.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }
}
