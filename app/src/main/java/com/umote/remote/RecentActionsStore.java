package com.umote.remote;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tracks recently executed remote actions and user-pinned favourite actions so
 * frequently used keys can be triggered in one tap.
 */
public final class RecentActionsStore {

    public static final int MAX_RECENT = 8;
    private static final String PREFS = "umote_recent_actions";
    private static final String KEY_RECENT = "recent_v1";
    private static final String KEY_FAV = "fav_v1";

    private final DeviceStore.Storage recentStorage;
    private final DeviceStore.Storage favStorage;
    private final List<String> recents = new ArrayList<>();
    private final Set<String> favourites = new LinkedHashSet<>();

    public RecentActionsStore(Context context) {
        final SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.recentStorage = new DeviceStore.Storage() {
            @Override public String read() { return prefs.getString(KEY_RECENT, ""); }
            @Override public void write(String value) { prefs.edit().putString(KEY_RECENT, value).apply(); }
        };
        this.favStorage = new DeviceStore.Storage() {
            @Override public String read() { return prefs.getString(KEY_FAV, ""); }
            @Override public void write(String value) { prefs.edit().putString(KEY_FAV, value).apply(); }
        };
        reload();
    }

    public RecentActionsStore(DeviceStore.Storage recentStorage, DeviceStore.Storage favStorage) {
        this.recentStorage = recentStorage;
        this.favStorage = favStorage;
        reload();
    }

    public synchronized void recordAction(String action) {
        if (action == null || action.trim().isEmpty()) return;
        String clean = action.trim();
        recents.remove(clean);
        recents.add(0, clean);
        while (recents.size() > MAX_RECENT) {
            recents.remove(recents.size() - 1);
        }
        saveRecents();
    }

    public synchronized List<String> recentActions() {
        return Collections.unmodifiableList(new ArrayList<>(recents));
    }

    public synchronized List<String> favouriteActions() {
        return Collections.unmodifiableList(new ArrayList<>(favourites));
    }

    public synchronized boolean isFavourite(String action) {
        return action != null && favourites.contains(action.trim());
    }

    public synchronized boolean toggleFavourite(String action) {
        if (action == null || action.trim().isEmpty()) return false;
        String clean = action.trim();
        boolean added;
        if (favourites.contains(clean)) {
            favourites.remove(clean);
            added = false;
        } else {
            favourites.add(clean);
            added = true;
        }
        saveFavourites();
        return added;
    }

    private void reload() {
        recents.clear();
        String rRaw = recentStorage.read();
        if (rRaw != null && !rRaw.isEmpty()) {
            for (String item : rRaw.split(",", -1)) {
                String t = item.trim();
                if (!t.isEmpty() && !recents.contains(t) && recents.size() < MAX_RECENT) {
                    recents.add(t);
                }
            }
        }
        favourites.clear();
        String fRaw = favStorage.read();
        if (fRaw != null && !fRaw.isEmpty()) {
            for (String item : fRaw.split(",", -1)) {
                String t = item.trim();
                if (!t.isEmpty()) {
                    favourites.add(t);
                }
            }
        }
    }

    private void saveRecents() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < recents.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(recents.get(i));
        }
        recentStorage.write(sb.toString());
    }

    private void saveFavourites() {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (String fav : favourites) {
            if (i++ > 0) sb.append(',');
            sb.append(fav);
        }
        favStorage.write(sb.toString());
    }
}
