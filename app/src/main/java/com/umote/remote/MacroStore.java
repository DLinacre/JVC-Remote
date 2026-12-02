package com.umote.remote;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Stores multi-step command macros composed exclusively of real U-Mote remote
 * actions, with step previews, capability validation against the active
 * controller/IR profile, and disruptive-action confirmation checks.
 */
public final class MacroStore {

    public static final int MIN_DELAY_MS = 150;
    public static final int MAX_DELAY_MS = 5000;
    public static final int DEFAULT_DELAY_MS = 350;

    private static final Set<String> DISRUPTIVE_ACTIONS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("power", "sleep", "record", "source", "exit")));

    public interface ActionSupportCheck {
        boolean supports(String action);
    }

    public static final class Step {
        public final String action;
        public final int delayMs;

        public Step(String action, int delayMs) {
            if (action == null || action.trim().isEmpty()) {
                throw new IllegalArgumentException("Macro step action is required");
            }
            this.action = action.trim();
            this.delayMs = Math.max(MIN_DELAY_MS, Math.min(MAX_DELAY_MS, delayMs));
        }
    }

    public static final class Macro {
        public final String id;
        public final String name;
        public final List<Step> steps;

        public Macro(String id, String name, List<Step> steps) {
            this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
            this.name = name == null || name.trim().isEmpty() ? "Macro" : name.trim();
            this.steps = Collections.unmodifiableList(new ArrayList<>(steps));
        }

        /** True when any step can power off, switch input, exit, or start recording. */
        public boolean isDisruptive() {
            for (Step s : steps) {
                if (DISRUPTIVE_ACTIONS.contains(s.action)) {
                    return true;
                }
            }
            return false;
        }

        /** Human-readable preview of every step and delay shown before execution. */
        public String previewText() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < steps.size(); i++) {
                Step s = steps.get(i);
                if (i > 0) sb.append(" \u2192 ");
                sb.append(i + 1).append(". ").append(Keys.label(s.action));
                if (i < steps.size() - 1) {
                    sb.append(" (").append(s.delayMs).append(" ms)");
                }
            }
            return sb.toString();
        }

        /** Returns any actions in this macro that the active TV/IR profile does not support. */
        public List<String> unsupportedActions(ActionSupportCheck check) {
            if (check == null) return Collections.emptyList();
            List<String> missing = new ArrayList<>();
            for (Step s : steps) {
                if (!check.supports(s.action) && !missing.contains(s.action)) {
                    missing.add(s.action);
                }
            }
            return missing;
        }
    }

    private static final String PREFS = "umote_macros";
    private static final String KEY = "macros_v1";

    private final DeviceStore.Storage storage;
    private final List<Macro> macros = new ArrayList<>();

    public MacroStore(Context context) {
        this(new DeviceStore.Storage() {
            private final SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE);

            @Override
            public String read() {
                return prefs.getString(KEY, null);
            }

            @Override
            public void write(String value) {
                prefs.edit().putString(KEY, value).apply();
            }
        });
    }

    public MacroStore(DeviceStore.Storage storage) {
        this.storage = storage;
        reload();
    }

    public synchronized List<Macro> all() {
        return Collections.unmodifiableList(new ArrayList<>(macros));
    }

    public synchronized Macro add(String name, List<Step> steps) {
        if (steps == null || steps.isEmpty()) {
            throw new IllegalArgumentException("Macro must have at least one step");
        }
        Macro m = new Macro(UUID.randomUUID().toString(), name, steps);
        macros.add(m);
        save();
        return m;
    }

    public synchronized void remove(String id) {
        macros.removeIf(m -> m.id.equals(id));
        save();
    }

    private void reload() {
        macros.clear();
        String raw = storage.read();
        if (raw == null) {
            seedDefaults();
            return;
        }
        if (raw.isEmpty()) return;
        for (String line : raw.split("\n", -1)) {
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length < 3) continue;
            String id = decode(parts[0]);
            String name = decode(parts[1]);
            List<Step> steps = new ArrayList<>();
            for (String token : parts[2].split(",", -1)) {
                if (token.isEmpty()) continue;
                int colon = token.indexOf(':');
                String action = colon > 0 ? decode(token.substring(0, colon)) : decode(token);
                int delay = DEFAULT_DELAY_MS;
                if (colon > 0) {
                    try {
                        delay = Integer.parseInt(token.substring(colon + 1));
                    } catch (NumberFormatException ignored) { }
                }
                if (action != null && !action.isEmpty()) {
                    steps.add(new Step(action, delay));
                }
            }
            if (!steps.isEmpty()) {
                macros.add(new Macro(id, name, steps));
            }
        }
    }

    private void seedDefaults() {
        macros.add(new Macro("default_subtitles", "Toggle Subtitles",
                Collections.singletonList(new Step("subtitle", 300))));
        macros.add(new Macro("default_next_input", "Cycle Input Source",
                Arrays.asList(
                        new Step("source", 600),
                        new Step("down", 350),
                        new Step("ok", 300))));
        macros.add(new Macro("default_quiet_vol", "Lower Volume x3",
                Arrays.asList(
                        new Step("vol_down", 250),
                        new Step("vol_down", 250),
                        new Step("vol_down", 250))));
        macros.add(new Macro("default_power_off", "Sleep & Power Off",
                Arrays.asList(
                        new Step("mute", 300),
                        new Step("power", 400))));
        save();
    }

    private void save() {
        StringBuilder out = new StringBuilder();
        for (Macro m : macros) {
            out.append(encode(m.id)).append('\t')
                    .append(encode(m.name)).append('\t');
            for (int i = 0; i < m.steps.size(); i++) {
                if (i > 0) out.append(',');
                Step s = m.steps.get(i);
                out.append(encode(s.action)).append(':').append(s.delayMs);
            }
            out.append('\n');
        }
        storage.write(out.toString());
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
        if (value == null || value.isEmpty()) return "";
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }
}
