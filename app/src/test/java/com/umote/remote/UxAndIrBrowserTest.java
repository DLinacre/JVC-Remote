package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.UniversalIrDatabase;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;
import java.util.List;

public class UxAndIrBrowserTest {

    @BeforeClass
    public static void loadUniversalCatalog() throws Exception {
        File asset = new File("app/src/main/assets/" + UniversalIrDatabase.ASSET);
        if (!asset.isFile()) {
            asset = new File("../app/src/main/assets/" + UniversalIrDatabase.ASSET);
        }
        if (asset.isFile()) {
            try (FileInputStream fis = new FileInputStream(asset)) {
                IrCodeDatabase.loadUniversal(fis);
            }
        }
    }

    @Test
    public void textInputValidatorEnforcesProtocolSpecificCharacterAndLengthConstraints() {
        assertTrue(TextInputValidator.validate("atv", "Hello World 123").valid);
        assertFalse(TextInputValidator.validate("atv", "").valid);
        assertFalse(TextInputValidator.validate("atv", "Line1\nLine2").valid);

        assertTrue(TextInputValidator.validate("roku", "Breaking Bad").valid);
        assertFalse("Roku ECP must reject non-ASCII characters honestly",
                TextInputValidator.validate("roku", "Caf\u00e9").valid);

        assertTrue(TextInputValidator.validate("firetv", "Planet Earth 2").valid);
        assertFalse("Fire TV ADB must reject shell metacharacters",
                TextInputValidator.validate("firetv", "rm -rf $(whoami)").valid);
        assertFalse("Fire TV ADB must reject non-ASCII characters",
                TextInputValidator.validate("firetv", "\u00a350").valid);

        assertTrue(TextInputValidator.validate("samsung", "Tizen Search \u20ac").valid);
        assertTrue(TextInputValidator.validate("lg", "webOS Search").valid);
        assertTrue(TextInputValidator.validate("sony", "Bravia Search").valid);

        assertFalse("Vestel has no text input API",
                TextInputValidator.validate("vestel", "test").valid);
        assertFalse("IR has no text input API",
                TextInputValidator.validate("ir", "test").valid);
    }

    @Test
    public void remoteLayoutModeOnlyOffersTouchpadWhenRealPointerSupportExists() {
        NetworkController.Capabilities atvCaps =
                ManufacturerSupport.capabilitiesFor("atv", true, false, false);
        List<RemoteLayoutMode> atvModes = RemoteLayoutMode.availableModes(true, atvCaps);
        assertFalse("Android TV must not offer fake touchpad mode",
                atvModes.contains(RemoteLayoutMode.TOUCHPAD));
        assertTrue(atvModes.contains(RemoteLayoutMode.KEYBOARD));

        NetworkController.Capabilities lgNoPtr =
                ManufacturerSupport.capabilitiesFor("lg", true, false, false);
        assertFalse(RemoteLayoutMode.availableModes(true, lgNoPtr).contains(RemoteLayoutMode.TOUCHPAD));

        NetworkController.Capabilities lgWithPtr =
                ManufacturerSupport.capabilitiesFor("lg", true, true, false);
        assertTrue("LG webOS with active pointer socket must offer touchpad mode",
                RemoteLayoutMode.availableModes(true, lgWithPtr).contains(RemoteLayoutMode.TOUCHPAD));

        NetworkController.Capabilities irCaps =
                ManufacturerSupport.capabilitiesFor("ir", false, false, false);
        List<RemoteLayoutMode> irModes = RemoteLayoutMode.availableModes(false, irCaps);
        assertFalse(irModes.contains(RemoteLayoutMode.TOUCHPAD));
        assertFalse(irModes.contains(RemoteLayoutMode.KEYBOARD));
        assertTrue(irModes.contains(RemoteLayoutMode.STANDARD));
        assertTrue(irModes.contains(RemoteLayoutMode.COMPACT));
        assertTrue(irModes.contains(RemoteLayoutMode.NUMPAD));
        assertTrue(irModes.contains(RemoteLayoutMode.MEDIA));
    }

    @Test
    public void macroStoreAndRecentActionsPersistValidateAndFlagDisruptiveMacros() {
        final String[] mem = {null};
        DeviceStore.Storage storage = new DeviceStore.Storage() {
            @Override public String read() { return mem[0]; }
            @Override public void write(String value) { mem[0] = value; }
        };
        MacroStore store = new MacroStore(storage);
        assertEquals(4, store.all().size());

        MacroStore.Macro added = store.add("Cinema Mode", Arrays.asList(
                new MacroStore.Step("source", 500),
                new MacroStore.Step("down", 300),
                new MacroStore.Step("ok", 250)));
        assertTrue(added.isDisruptive());
        assertTrue(added.previewText().contains("1. Source (500 ms)"));
        assertTrue(added.previewText().contains("3. OK"));

        List<String> missingOnRoku = added.unsupportedActions(
                action -> RokuClient.supportedKeyActions().contains(action));
        assertEquals(Arrays.asList("source"), missingOnRoku);

        MacroStore reloaded = new MacroStore(storage);
        assertEquals(5, reloaded.all().size());

        final String[] recMem = {""};
        final String[] favMem = {""};
        RecentActionsStore recents = new RecentActionsStore(
                new DeviceStore.Storage() {
                    @Override public String read() { return recMem[0]; }
                    @Override public void write(String v) { recMem[0] = v; }
                },
                new DeviceStore.Storage() {
                    @Override public String read() { return favMem[0]; }
                    @Override public void write(String v) { favMem[0] = v; }
                });
        recents.recordAction("vol_up");
        recents.recordAction("mute");
        recents.recordAction("vol_up");
        assertEquals(Arrays.asList("vol_up", "mute"), recents.recentActions());
        assertTrue(recents.toggleFavourite("mute"));
        assertTrue(recents.isFavourite("mute"));
    }

    @Test
    public void allFourThemesSatisfyWcagContrastRequirements() {
        for (ThemeManager.Theme theme : ThemeManager.Theme.values()) {
            double primaryVsBg = ThemeManager.contrastRatio(theme.primaryTextColor, theme.backgroundColor);
            double primaryVsSurface = ThemeManager.contrastRatio(theme.primaryTextColor, theme.surfaceColor);
            double secondaryVsSurface = ThemeManager.contrastRatio(theme.secondaryTextColor, theme.surfaceColor);

            assertTrue(theme.label + " primary text vs background must be >= 7.0:1 (got " + primaryVsBg + ")",
                    primaryVsBg >= 7.0);
            assertTrue(theme.label + " primary text vs surface must be >= 7.0:1 (got " + primaryVsSurface + ")",
                    primaryVsSurface >= 7.0);
            assertTrue(theme.label + " secondary text vs surface must be >= 4.5:1 (got " + secondaryVsSurface + ")",
                    secondaryVsSurface >= 4.5);
        }
    }

    @Test
    public void voiceInputHelperResolvesCommandsTextAndConfirmsDisruptivePower() {
        VoiceInputHelper.VoiceResolution vol = VoiceInputHelper.resolve("Volume Up");
        assertEquals(VoiceInputHelper.IntentKind.REMOTE_ACTION, vol.kind);
        assertEquals("vol_up", vol.actionOrText);
        assertFalse(vol.requiresConfirmation);

        VoiceInputHelper.VoiceResolution power = VoiceInputHelper.resolve("Turn off TV");
        assertEquals(VoiceInputHelper.IntentKind.REMOTE_ACTION, power.kind);
        assertEquals("power", power.actionOrText);
        assertTrue("Spoken power command must require confirmation", power.requiresConfirmation);

        VoiceInputHelper.VoiceResolution typed = VoiceInputHelper.resolve("Type Stranger Things");
        assertEquals(VoiceInputHelper.IntentKind.TEXT_ENTRY, typed.kind);
        assertEquals("Stranger Things", typed.actionOrText);

        VoiceInputHelper.VoiceResolution stremio = VoiceInputHelper.resolve("Open Stremio");
        assertEquals(VoiceInputHelper.IntentKind.REMOTE_ACTION, stremio.kind);
        assertEquals("stremio", stremio.actionOrText);
        assertFalse(stremio.requiresConfirmation);

        VoiceInputHelper.VoiceResolution smarttube = VoiceInputHelper.resolve("Launch SmartTube");
        assertEquals(VoiceInputHelper.IntentKind.REMOTE_ACTION, smarttube.kind);
        assertEquals("smarttube", smarttube.actionOrText);
        assertFalse(smarttube.requiresConfirmation);
    }

    @Test
    public void irBrowserFilterSearchesFiltersDetectsMixedProtocolsAndInspectsWaveforms() {
        assertEquals(397, IrCodeDatabase.universal().size());
        List<IrProfile> all = IrCodeDatabase.available();
        assertEquals(402, all.size());

        List<IrProfile> mixed = IrBrowserFilter.filter(
                all, "", IrBrowserFilter.ControlFilter.ALL, IrBrowserFilter.ProtocolFamilyFilter.MIXED);
        assertFalse("Should detect mixed-protocol or multi-address maps in the catalogue",
                mixed.isEmpty());

        IrProfile rmtJr01 = IrCodeDatabase.byId("jvc_16bit_0x03");
        assertNotNull(rmtJr01);
        assertTrue("JVC RMT-JR01 uses multiple custom addresses (0x03, 0x0F, 0x23)",
                IrBrowserFilter.isMixedProtocol(rmtJr01));

        String waveform = IrBrowserFilter.inspectKeyWaveform(rmtJr01, "vol_up");
        assertTrue(waveform.contains("Protocol: JVC_16BIT"));
        assertTrue(waveform.contains("37900 Hz"));
        assertTrue(waveform.contains("Address / Custom Code: 0x03"));
        assertTrue(waveform.contains("Pulse Timings (µs): ["));

        // Verify Samsung UE40J5... search and featured sorting
        List<IrProfile> ue40j5 = IrBrowserFilter.filter(
                all, "UE40J5", IrBrowserFilter.ControlFilter.ALL, IrBrowserFilter.ProtocolFamilyFilter.ALL);
        assertFalse("Searching UE40J5 must return Samsung J-Series universal maps", ue40j5.isEmpty());
        List<IrProfile> sortedSamsung = IrBrowserFilter.sortForBrand(ue40j5);
        assertTrue(IrBrowserFilter.displayTitle(sortedSamsung.get(0)).contains("UE40J5"));

        // Verify Amazon & Toshiba Fire TV model code translation, Stremio & SmartTube app shortcuts, and key coverage
        assertEquals("Amazon Fire TV Cube (3rd Gen)", FireTvClient.friendlyModelName("AFTGAZL"));
        assertEquals("Toshiba Fire TV Edition", FireTvClient.friendlyModelName("AFTTB"));
        assertEquals("Toshiba 4K Fire TV Edition", FireTvClient.friendlyModelName("AFTEAMR311"));
        assertTrue(RemoteActions.isAppShortcut("stremio"));
        assertTrue(RemoteActions.isAppShortcut("smarttube"));
        assertEquals("Stremio", RemoteActions.label("stremio"));
        assertEquals("SmartTube", RemoteActions.label("smarttube"));
        NetworkController.Capabilities fireCaps = ManufacturerSupport.capabilitiesFor("firetv", false, false, false);
        assertTrue(fireCaps.supportsApp("stremio"));
        assertTrue(fireCaps.supportsApp("smarttube"));
        assertTrue(FireTvClient.keycodes().containsKey("exit"));
        assertTrue(FireTvClient.keycodes().containsKey("vol_up"));
        assertTrue(FireTvClient.keycodes().containsKey("source"));
        assertTrue(FireTvClient.keycodes().containsKey("ch_up"));
        assertEquals(Integer.valueOf(130), FireTvClient.keycodes().get("record"));
        for (String action : RemoteActions.MAIN) {
            if (!RemoteActions.isAppShortcut(action)) {
                assertTrue("FireTvClient missing keycode for " + action,
                        FireTvClient.keycodes().containsKey(action));
            }
        }
    }

    @Test
    public void diagnosticsBuilderRedactsPsksTokensClientKeysAndPrivateKeys() {
        String raw = "Host: 192.168.1.50\n"
                + "X-Auth-PSK: mySuperSecretPsk999\n"
                + "{\"client-key\":\"lgSecretKey123\",\"token\":\"samToken456\"}\n"
                + "wss://192.168.1.50:8002/api/v2/?name=VS1Nb3Rl&token=samQueryToken789\n"
                + "-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSj\n-----END PRIVATE KEY-----";
        String redacted = DiagnosticsBuilder.redactSecrets(raw, "customSecretABC");
        assertFalse(redacted.contains("mySuperSecretPsk999"));
        assertFalse(redacted.contains("lgSecretKey123"));
        assertFalse(redacted.contains("samToken456"));
        assertFalse(redacted.contains("samQueryToken789"));
        assertFalse(redacted.contains("MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSj"));
        assertTrue(redacted.contains("[REDACTED]"));
        assertTrue(redacted.contains("[REDACTED PRIVATE KEY]"));
    }

    @Test
    public void deviceStoreFavouritesPersistAndSortAheadOfNonFavourites() {
        final String[] mem = {""};
        DeviceStore store = new DeviceStore(new DeviceStore.Storage() {
            @Override public String read() { return mem[0]; }
            @Override public void write(String value) { mem[0] = value; }
        });
        DeviceStore.Entry first = store.upsert("192.168.1.10", "samsung", "Bedroom Samsung", "Samsung");
        DeviceStore.Entry second = store.upsert("192.168.1.11", "lg", "Lounge LG", "LG");
        store.toggleFavourite(first.id);

        DeviceStore reopened = new DeviceStore(new DeviceStore.Storage() {
            @Override public String read() { return mem[0]; }
            @Override public void write(String value) { mem[0] = value; }
        });
        List<DeviceStore.Entry> list = reopened.all();
        assertEquals(2, list.size());
        assertEquals("Favourite TV must sort first", first.id, list.get(0).id);
        assertTrue(list.get(0).favourite);
        assertFalse(list.get(1).favourite);
    }
}
