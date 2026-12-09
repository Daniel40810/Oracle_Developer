package com.dan.oradev.conn;

import java.util.HashMap;
import java.util.Map;

/** Merkt Passwörter nur für den laufenden Programmlauf (Rückfall ohne DPAPI, Tests). */
public final class MemoryPasswordVault implements PasswordVault {

    private final Map<String, char[]> map = new HashMap<String, char[]>();

    @Override
    public boolean isPersistent() {
        return false;
    }

    @Override
    public synchronized void store(String profileId, char[] password) {
        map.put(profileId, password.clone());
    }

    @Override
    public synchronized char[] load(String profileId) {
        char[] pw = map.get(profileId);
        return pw == null ? null : pw.clone();
    }

    @Override
    public synchronized void remove(String profileId) {
        map.remove(profileId);
    }
}
