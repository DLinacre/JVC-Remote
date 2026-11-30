package com.jvc.remote;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Saved television profiles — multiple remembered TVs, most recent first.
 *
 * Stored as JSON in SharedPreferences ("tv_profiles"). No network, no
 * account. The most recent profile (last successful connect) is listed
 * first; the list is capped at {@link #MAX}. Entries are only written on a
 * genuinely successful connect/pair — never speculatively.
 */
final class TvProfiles {

    static final int MAX = 8;

    static final class Profile {
        final String host;
        final String kind;      // "vestel" | "atv"
        final String name;      // may be null
        final String mac;       // may be null
        final long lastSeen;    // millis

        Profile(String host, String kind, String name, String mac, long lastSeen) {
            this.host = host;
            this.kind = kind;
            this.name = name;
            this.mac = mac;
            this.lastSeen = lastSeen;
        }

        String displayName() {
            return name != null && !name.isEmpty() ? name : host;
        }

        String kindLabel() {
            return "atv".equals(kind) ? "Android TV" : "JVC Smart TV (DIAL)";
        }
    }

    private TvProfiles() {}

    /** Parse the stored JSON. Malformed data returns an empty list — never throws. */
    static List<Profile> parse(String json) {
        List<Profile> out = new ArrayList<>();
        if (json == null || json.isEmpty()) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String host = o.optString("host", null);
                String kind = o.optString("kind", null);
                if (host == null || host.isEmpty() || kind == null) {
                    continue;
                }
                String name = o.optString("name", null);
                if (name != null && name.isEmpty()) {
                    name = null;
                }
                String mac = o.optString("mac", null);
                if (mac != null && (mac.isEmpty() || !WakeOnLan.isValidMac(mac))) {
                    mac = null;
                }
                out.add(new Profile(host, kind, name, mac, o.optLong("lastSeen", 0L)));
            }
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
        return out;
    }

    static String serialize(List<Profile> profiles) {
        JSONArray arr = new JSONArray();
        for (Profile p : profiles) {
            JSONObject o = new JSONObject();
            try {
                o.put("host", p.host);
                o.put("kind", p.kind);
                if (p.name != null) {
                    o.put("name", p.name);
                }
                if (p.mac != null) {
                    o.put("mac", p.mac);
                }
                o.put("lastSeen", p.lastSeen);
                arr.put(o);
            } catch (Exception ignored) {
                // skip the entry rather than fail the save
            }
        }
        return arr.toString();
    }

    /** Insert or refresh a profile; most recent first; capped at MAX. Never throws. */
    static List<Profile> upsert(List<Profile> existing, String host, String kind, String name, String mac, long now) {
        List<Profile> out = new ArrayList<>();
        for (Profile p : existing) {
            if (!p.host.equals(host)) {
                out.add(p);
            }
        }
        String resolvedName = name;
        String resolvedMac = mac;
        for (Profile p : existing) { // keep last-known name/mac when the new observation lacks them
            if (p.host.equals(host)) {
                if (resolvedName == null || resolvedName.isEmpty()) {
                    resolvedName = p.name;
                }
                if (resolvedMac == null || resolvedMac.isEmpty()) {
                    resolvedMac = p.mac;
                }
            }
        }
        if (resolvedMac != null && !WakeOnLan.isValidMac(resolvedMac)) {
            resolvedMac = null; // never store an unusable MAC (Wake-on-LAN would silently fail)
        }
        out.add(0, new Profile(host, kind, resolvedName, resolvedMac, now));
        if (out.size() > MAX) {
            out = new ArrayList<>(out.subList(0, MAX));
        }
        return out;
    }

    static List<Profile> remove(List<Profile> existing, String host) {
        List<Profile> out = new ArrayList<>();
        for (Profile p : existing) {
            if (!p.host.equals(host)) {
                out.add(p);
            }
        }
        return out;
    }
}
