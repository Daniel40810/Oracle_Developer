package com.dan.oradev;

import com.dan.oradev.app.AppIcon;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

import javax.imageio.ImageIO;

/**
 * Schreibt das Programmsymbol aus {@link AppIcon} als
 * {@code packaging/OracleDeveloper.ico} (Größen 16 bis 256). Das Ant-Ziel
 * {@code exe} gibt die Datei an jpackage, damit {@code OracleDeveloper.exe}
 * das Symbol trägt. Daneben entsteht je Entwurf eine Datei
 * {@code OracleDeveloper_<Entwurf>.ico}. Nur nötig, wenn sich das Symbol
 * ändert: in {@code AppIcon} den Entwurf wählen oder ändern, diese Klasse
 * laufen lassen (Umschalt+F6), dann das Ziel {@code exe} neu bauen.
 */
public final class AppIconExport {

    private static final int[] SIZES = {16, 24, 32, 48, 64, 128, 256};

    private AppIconExport() { }

    /** Schreibt eine ICO-Datei mit PNG-Bildern; Windows liest dieses Format seit Vista. */
    static void writeIco(File file, int[] sizes, AppIcon.Style style) throws IOException {
        byte[][] png = new byte[sizes.length][];
        for (int i = 0; i < sizes.length; i++) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(AppIcon.paint(sizes[i], style), "png", bos);
            png[i] = bos.toByteArray();
        }
        File dir = file.getAbsoluteFile().getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Ordner lässt sich nicht anlegen: " + dir);
        }
        try (OutputStream os = new FileOutputStream(file); DataOutputStream out = new DataOutputStream(os)) {
            le16(out, 0);
            le16(out, 1);
            le16(out, sizes.length);
            int offset = 6 + 16 * sizes.length;
            for (int i = 0; i < sizes.length; i++) {
                out.writeByte(sizes[i] >= 256 ? 0 : sizes[i]);
                out.writeByte(sizes[i] >= 256 ? 0 : sizes[i]);
                out.writeByte(0);
                out.writeByte(0);
                le16(out, 1);
                le16(out, 32);
                le32(out, png[i].length);
                le32(out, offset);
                offset += png[i].length;
            }
            for (byte[] p : png) {
                out.write(p);
            }
        }
    }

    private static void le16(DataOutputStream out, int v) throws IOException {
        out.writeByte(v & 0xFF);
        out.writeByte(v >> 8 & 0xFF);
    }

    private static void le32(DataOutputStream out, int v) throws IOException {
        le16(out, v & 0xFFFF);
        le16(out, v >> 16 & 0xFFFF);
    }

    public static void main(String[] args) throws IOException {
        File out = new File(args.length > 0 ? args[0] : "packaging/OracleDeveloper.ico");
        writeIco(out, SIZES, AppIcon.DEFAULT);
        System.out.println("Programmsymbol (" + AppIcon.DEFAULT + ") geschrieben: " + out.getAbsolutePath());
        // Alle Entwürfe daneben, damit sich das Symbol der .exe auch durch Umkopieren wechseln lässt
        File dir = out.getAbsoluteFile().getParentFile();
        for (AppIcon.Style style : AppIcon.Style.values()) {
            String name = style.name().charAt(0) + style.name().substring(1).toLowerCase(java.util.Locale.ROOT);
            File f = new File(dir, "OracleDeveloper_" + name + ".ico");
            writeIco(f, SIZES, style);
            System.out.println("Entwurf " + style + ": " + f.getAbsolutePath());
        }
    }
}
