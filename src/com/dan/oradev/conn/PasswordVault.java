package com.dan.oradev.conn;

/** Ablage für gemerkte Passwörter, je Profil-Id. */
public interface PasswordVault {

    /** {@code true}, wenn Passwörter den Programmlauf überdauern. */
    boolean isPersistent();

    void store(String profileId, char[] password) throws Exception;

    /** Gemerktes Passwort oder {@code null}. */
    char[] load(String profileId) throws Exception;

    void remove(String profileId) throws Exception;
}
