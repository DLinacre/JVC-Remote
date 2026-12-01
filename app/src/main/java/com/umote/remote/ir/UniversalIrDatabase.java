package com.umote.remote.ir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the generated universal database (assets/universal_ir.tsv).
 *
 * Every remote is a Flipper-IRDB community map. The loader keeps the source
 * protocol and address/command per key, so a map that mixes protocols (for
 * example an LG TV with NEC and SIRC20 sections) is represented faithfully
 * instead of being forced into one protocol.
 */
public final class UniversalIrDatabase {

    public static final String ASSET = "universal_ir.tsv";
    private static final int MAX_REMOTES = 5_000;
    private static final int MAX_KEYS = 100_000;

    private UniversalIrDatabase() { }

    public static final class Loaded {
        public final List<IrProfile> profiles;
        public final int skippedRows;

        Loaded(List<IrProfile> profiles, int skippedRows) {
            this.profiles = Collections.unmodifiableList(profiles);
            this.skippedRows = skippedRows;
        }
    }

    public static Loaded load(InputStream input) throws IOException {
        if (input == null) throw new IOException("universal IR asset is missing");
        Map<String, RemoteBuilder> remotes = new LinkedHashMap<>();
        int skipped = 0;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                String[] columns = line.split("\t", -1);
                try {
                    if ("P".equals(columns[0]) || "R".equals(columns[0])) {
                        if (columns.length < 7) { skipped++; continue; }
                        String id = columns[1].trim();
                        if (id.isEmpty() || remotes.containsKey(id)) { skipped++; continue; }
                        if (remotes.size() >= MAX_REMOTES) break;
                        remotes.put(id, new RemoteBuilder(id, columns[2].trim(),
                                columns[3].trim(), columns[4].trim(), columns[5].trim(),
                                parseInt(columns[6], 0)));
                    } else if ("K".equals(columns[0])) {
                        RemoteBuilder remote = remotes.get(columns[1].trim());
                        if (remote == null || columns.length < 9) { skipped++; continue; }
                        if (remote.commands.size() >= MAX_KEYS) { skipped++; continue; }
                        if (remote.addKey(columns[2].trim(), columns[3].trim(),
                                columns[4].trim(), parseUnsignedHex(columns[5]),
                                parseUnsignedHex(columns[6]), parseInt(columns[7], 0),
                                columns[8].trim())) {
                            // accepted
                        } else {
                            skipped++;
                        }
                    } else {
                        skipped++;
                    }
                } catch (RuntimeException e) {
                    skipped++;
                }
            }
        }

        List<IrProfile> profiles = new ArrayList<>();
        for (RemoteBuilder remote : remotes.values()) {
            IrProfile profile = remote.build();
            if (profile != null) profiles.add(profile);
        }
        return new Loaded(profiles, skipped);
    }

    private static int parseInt(String text, int fallback) {
        if (text == null || text.trim().isEmpty()) return fallback;
        return Integer.parseInt(text.trim());
    }

    private static long parseUnsignedHex(String text) {
        String value = text.trim();
        if (value.startsWith("0x") || value.startsWith("0X")) value = value.substring(2);
        if (value.isEmpty()) return 0L;
        return Long.parseLong(value, 16);
    }

    private static final class RemoteBuilder {
        final String id;
        final String brand;
        final String model;
        final String label;
        final String source;
        final int declaredKeys;
        final Map<String, Integer> commands = new LinkedHashMap<>();
        final Map<String, Integer> addresses = new LinkedHashMap<>();
        final Map<String, String> evidence = new LinkedHashMap<>();
        final Map<String, IrProfile.Protocol> protocols = new LinkedHashMap<>();
        final Map<String, Integer> carriers = new LinkedHashMap<>();
        final Map<String, String> labels = new LinkedHashMap<>();
        final Map<String, int[]> timings = new LinkedHashMap<>();

        RemoteBuilder(String id, String brand, String model, String label, String source,
                      int declaredKeys) {
            this.id = id;
            this.brand = brand;
            this.model = model;
            this.label = label;
            this.source = source;
            this.declaredKeys = declaredKeys;
        }

        boolean addKey(String action, String displayLabel, String protocolName,
                       long address, long command, int frequency, String raw) {
            if (action.isEmpty() || commands.containsKey(action)) return false;
            IrProfile.Protocol protocol;
            switch (protocolName) {
                case "NEC": protocol = IrProfile.Protocol.NEC; break;
                case "NECext": protocol = IrProfile.Protocol.NECEXT; break;
                case "NEC42": protocol = IrProfile.Protocol.NEC42; break;
                case "NEC42ext": protocol = IrProfile.Protocol.NEC42EXT; break;
                case "Samsung32": protocol = IrProfile.Protocol.SAMSUNG32_FLIPPER; break;
                case "RC5": protocol = IrProfile.Protocol.RC5_FLIPPER; break;
                case "RC5X": protocol = IrProfile.Protocol.RC5X_FLIPPER; break;
                case "RC6": protocol = IrProfile.Protocol.RC6; break;
                case "SIRC": protocol = IrProfile.Protocol.SIRC; break;
                case "SIRC15": protocol = IrProfile.Protocol.SIRC15; break;
                case "SIRC20": protocol = IrProfile.Protocol.SIRC20; break;
                case "Kaseikyo": protocol = IrProfile.Protocol.KASEIKYO; break;
                case "RCA": protocol = IrProfile.Protocol.RCA; break;
                case "Pioneer": protocol = IrProfile.Protocol.PIONEER; break;
                case "JVC": protocol = IrProfile.Protocol.JVC_FLIPPER; break;
                case "RAW": protocol = IrProfile.Protocol.RAW; break;
                default: return false;
            }

            if (protocol == IrProfile.Protocol.RAW) {
                int[] pattern = parseTimings(raw);
                if (pattern == null) return false;
                commands.put(action, 0);
                addresses.put(action, 0);
                protocols.put(action, protocol);
                carriers.put(action, frequency > 0 ? frequency : RawProtocol.DEFAULT_CARRIER);
                timings.put(action, pattern);
                labels.put(action, displayLabel);
                evidence.put(action, "Flipper-IRDB raw timing · not physically tested");
                return true;
            }

            if (!fits(protocol, address, command)) return false;
            commands.put(action, (int) command);
            addresses.put(action, (int) address);
            protocols.put(action, protocol);
            carriers.put(action, carrierFor(protocol));
            labels.put(action, displayLabel);
            evidence.put(action, "Flipper-IRDB parsed " + protocolName + " · not physically tested");
            return true;
        }

        IrProfile build() {
            if (commands.isEmpty()) return null;
            String firstAction = commands.keySet().iterator().next();
            IrProfile.Protocol defaultProtocol = protocols.get(firstAction);
            int defaultCarrier = carriers.containsKey(firstAction)
                    ? carriers.get(firstAction)
                    : carrierFor(defaultProtocol);
            // Keep only genuine per-key overrides to keep profiles compact.
            Map<String, IrProfile.Protocol> protocolOverrides = new LinkedHashMap<>();
            Map<String, Integer> carrierOverrides = new LinkedHashMap<>();
            Map<String, int[]> rawTimings = new LinkedHashMap<>();
            for (String action : commands.keySet()) {
                IrProfile.Protocol protocol = protocols.get(action);
                if (protocol != defaultProtocol) protocolOverrides.put(action, protocol);
                Integer carrier = carriers.get(action);
                if (carrier != null && carrier != defaultCarrier) carrierOverrides.put(action, carrier);
                if (protocol == IrProfile.Protocol.RAW) rawTimings.put(action, timings.get(action));
            }
            String display = label.isEmpty() ? (brand + " " + model).trim() : label;
            String notes = "Community map from Flipper-IRDB (" + brand + " " + model + "). "
                    + "Parsed protocol data is encoded by this app's unit-tested encoders; "
                    + "raw entries are replayed as recorded. Not captured or tested on a physical TV "
                    + "for U-Mote, so a successful send proves only that Android accepted the pattern.";
            int defaultAddress = addresses.containsKey(firstAction)
                    ? addresses.get(firstAction) : 0;
            return new IrProfile(id, display, defaultProtocol, defaultCarrier,
                    defaultAddress,
                    commands, addresses, evidence, protocolOverrides, carrierOverrides,
                    labels, rawTimings, IrProfile.Status.SOURCED_IMPLEMENTED_TESTED,
                    source + " (Flipper-IRDB, CC0-1.0)", notes, null);
        }
    }

    private static int carrierFor(IrProfile.Protocol protocol) {
        switch (protocol) {
            case RC5: case RC5_FLIPPER: case RC5X_FLIPPER: case RC6:
                return 36000;
            case SIRC: case SIRC15: case SIRC20: case PIONEER:
                return 40000;
            default:
                return 38000;
        }
    }

    private static boolean fits(IrProfile.Protocol protocol, long address, long command) {
        if (address < 0 || command < 0) {
            // Only Kaseikyo has a 32-bit address and may exceed Integer.MAX_VALUE.
            return protocol == IrProfile.Protocol.KASEIKYO && address <= 0xFFFFFFFFL;
        }
        switch (protocol) {
            case NEC: return address <= 0xFF && command <= 0xFF;
            case NECEXT: return address <= 0xFFFF && command <= 0xFFFF;
            case NEC42: return address <= 0x1FFF && command <= 0xFF;
            case NEC42EXT: return address <= 0x3FFFFFF && command <= 0xFFFF;
            case SAMSUNG32_FLIPPER: return address <= 0xFF && command <= 0xFF;
            case RC5_FLIPPER: return address <= 0x1F && command <= 0x7F;
            case RC5X_FLIPPER: return address <= 0x1F && command <= 0x7F;
            case RC6: return address <= 0xFF && command <= 0xFF;
            case SIRC: return address <= 0x1F && command <= 0x7F;
            case SIRC15: return address <= 0xFF && command <= 0x7F;
            case SIRC20: return address <= 0x1FFF && command <= 0x7F;
            case KASEIKYO: return address <= 0xFFFFFFFFL && command <= 0xFFFF;
            case RCA: return address <= 0xF && command <= 0xFF;
            case PIONEER: return address <= 0xFF && command <= 0xFF;
            case JVC_FLIPPER: return address <= 0xFF && command <= 0xFF;
            default: return false;
        }
    }

    private static int[] parseTimings(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String[] parts = raw.split(",");
        if (parts.length < 2 || parts.length > 10_000) return null;
        int[] values = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                values[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        try {
            return RawProtocol.encode(values);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

}
