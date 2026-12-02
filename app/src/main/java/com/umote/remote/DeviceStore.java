package com.umote.remote;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Small, private library of televisions the user has connected.
 *
 * One line per device, tab-separated, every field URL-encoded so a TV name such
 * as "Kitchen / 2nd TV" cannot corrupt the file. Records are keyed by a stable
 * UUID; a reconnect updates only the matching record, so connecting to the
 * bedroom TV can never overwrite the living-room TV's name, room or profile.
 */
final class DeviceStore {

    static final class Entry {
        final String id;
        String name;
        String brand;
        String kind;
        String host;
        String room;
        String irProfileId;
        long lastConnected;
        boolean favourite;

        Entry(String id, String name, String brand, String kind, String host,
              String room, String irProfileId, long lastConnected) {
            this(id, name, brand, kind, host, room, irProfileId, lastConnected, false);
        }

        Entry(String id, String name, String brand, String kind, String host,
              String room, String irProfileId, long lastConnected, boolean favourite) {
            this.id = id;
            this.name = name;
            this.brand = brand;
            this.kind = kind;
            this.host = host;
            this.room = room;
            this.irProfileId = irProfileId;
            this.lastConnected = lastConnected;
            this.favourite = favourite;
        }

        String title() {
            if (name != null && !name.isEmpty()) return name;
            if (brand != null && !brand.isEmpty()) return brand;
            return kindLabel();
        }

        String kindLabel() {
            switch (kind == null ? "" : kind) {
                case "atv": return "Android TV / Google TV";
                case "roku": return "Roku";
                case "vestel": return "Vestel-built Smart TV";
                case "firetv": return "Amazon Fire TV";
                case "samsung": return "Samsung Smart TV (Tizen)";
                case "lg": return "LG webOS Smart TV";
                case "sony": return "Sony BRAVIA TV";
                default: return "TV";
            }
        }

        String subtitle() {
            StringBuilder text = new StringBuilder();
            if (favourite) text.append("\u2605 ");
            if (room != null && !room.isEmpty()) text.append(room).append(" · ");
            text.append(kindLabel());
            if (host != null) text.append(" · ").append(host);
            return text.toString();
        }
    }

    private static final String PREFS = "umote_devices";
    private static final String KEY = "library_v1";
    private static final String FIELD_SEP = "\t";
    private static final int FIELDS = 8;

    interface Storage {
        String read();
        void write(String value);
    }

    private final Storage storage;
    private final List<Entry> entries = new ArrayList<>();

    DeviceStore(Context context) {
        this(new Storage() {
            private final SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE);

            @Override
            public String read() {
                return prefs.getString(KEY, "");
            }

            @Override
            public void write(String value) {
                prefs.edit().putString(KEY, value).apply();
            }
        });
    }

    /** Visible for tests: the library is plain text and needs no Android framework. */
    DeviceStore(Storage storage) {
        this.storage = storage;
        reload();
    }

    synchronized List<Entry> all() {
        List<Entry> copy = new ArrayList<>(entries);
        Collections.sort(copy, (a, b) -> {
            if (a.favourite != b.favourite) {
                return a.favourite ? -1 : 1;
            }
            return Long.compare(b.lastConnected, a.lastConnected);
        });
        return copy;
    }

    synchronized boolean toggleFavourite(String id) {
        Entry e = byId(id);
        if (e == null) return false;
        e.favourite = !e.favourite;
        save();
        return e.favourite;
    }

    synchronized void setFavourite(String id, boolean favourite) {
        Entry e = byId(id);
        if (e == null) return;
        e.favourite = favourite;
        save();
    }

    synchronized Entry byHost(String host, String kind) {
        for (Entry e : entries) {
            if (e.host != null && e.host.equals(host)
                    && (kind == null || kind.equals(e.kind))) return e;
        }
        return null;
    }

    synchronized Entry byId(String id) {
        for (Entry e : entries) {
            if (e.id.equals(id)) return e;
        }
        return null;
    }

    /** Add or update one device; never touches other records. */
    synchronized Entry upsert(String host, String kind, String name, String brand) {
        Entry existing = byHost(host, kind);
        long now = System.currentTimeMillis();
        if (existing == null) {
            existing = new Entry(java.util.UUID.randomUUID().toString(), clean(name), clean(brand),
                    kind, host, null, null, now);
            entries.add(existing);
        } else {
            if (name != null && !name.trim().isEmpty()) existing.name = clean(name);
            if (brand != null && !brand.trim().isEmpty()) existing.brand = clean(brand);
            existing.lastConnected = now;
        }
        save();
        return existing;
    }

    synchronized void rename(String id, String name) {
        Entry e = byId(id);
        if (e == null) return;
        e.name = clean(name);
        save();
    }

    synchronized void setRoom(String id, String room) {
        Entry e = byId(id);
        if (e == null) return;
        e.room = clean(room);
        save();
    }

    synchronized void setIrProfile(String id, String profileId) {
        Entry e = byId(id);
        if (e == null) return;
        e.irProfileId = clean(profileId);
        save();
    }

    synchronized void remove(String id) {
        entries.removeIf(e -> e.id.equals(id));
        save();
    }

    private void reload() {
        entries.clear();
        String raw = storage.read();
        if (raw == null || raw.isEmpty()) return;
        for (String line : raw.split("\n", -1)) {
            if (line.isEmpty()) continue;
            String[] parts = line.split(FIELD_SEP, -1);
            if (parts.length != FIELDS && parts.length != FIELDS + 1) continue; // corrupt line is skipped, not guessed
            try {
                long last = 0;
                try {
                    last = Long.parseLong(decode(parts[7]));
                } catch (NumberFormatException ignored) { }
                boolean fav = parts.length > 8 && "1".equals(decode(parts[8]));
                entries.add(new Entry(decode(parts[0]), decode(parts[1]), decode(parts[2]),
                        decode(parts[3]), decode(parts[4]), decode(parts[5]),
                        decode(parts[6]), last, fav));
            } catch (RuntimeException ignored) {
                // keep the rest of the library usable
            }
        }
    }

    private void save() {
        StringBuilder out = new StringBuilder();
        for (Entry e : entries) {
            out.append(encode(e.id)).append(FIELD_SEP)
                    .append(encode(e.name)).append(FIELD_SEP)
                    .append(encode(e.brand)).append(FIELD_SEP)
                    .append(encode(e.kind)).append(FIELD_SEP)
                    .append(encode(e.host)).append(FIELD_SEP)
                    .append(encode(e.room)).append(FIELD_SEP)
                    .append(encode(e.irProfileId)).append(FIELD_SEP)
                    .append(encode(Long.toString(e.lastConnected)));
            if (e.favourite) {
                out.append(FIELD_SEP).append("1");
            }
            out.append('\n');
        }
        storage.write(out.toString());
    }

    private static String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String encode(String value) {
        if (value == null) return "";
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    private static String decode(String value) {
        if (value == null || value.isEmpty()) return null;
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }
}
