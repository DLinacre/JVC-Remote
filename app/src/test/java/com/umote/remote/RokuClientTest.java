package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

public class RokuClientTest {

    @Test
    public void removedFakeMappingsAreNotSupported() {
        RokuClient client = new RokuClient("127.0.0.1");
        assertFalse(client.supports("stop"));
        assertFalse(client.supports("source"));
        assertFalse(client.supports("hdmi"));
        assertFalse(client.supports("num_1"));
        assertTrue(client.supports("play_pause")); // Play is Roku's only pause-capable key
        assertTrue(client.supports("play"));
        assertTrue(client.supports("home"));
        assertTrue(client.supports("back"));
    }

    @Test
    public void volumeKeysAreOnlyOfferedForTvs() {
        RokuClient client = new RokuClient("127.0.0.1");
        assertFalse("a Roku player has no ECP volume keys", client.supports("vol_up"));
    }

    @Test
    public void literalKeysArePercentEncoded() {
        assertEquals("Lit_%20", RokuClient.literalKey(' '));
        assertEquals("Lit_!", RokuClient.literalKey('!'));
        assertEquals("Lit_%23", RokuClient.literalKey('#'));
        assertEquals("Lit_a", RokuClient.literalKey('a'));
        assertEquals("Lit_7", RokuClient.literalKey('7'));
        assertNull(RokuClient.literalKey('\n'));
        assertNull(RokuClient.literalKey('\u00e9'));
    }

    @Test
    public void appsUseIdsReportedByTheDevice() {
        Map<String, String> apps = new LinkedHashMap<>();
        RokuClient.parseApps("<apps><app id=\"12\" type=\"appl\" version=\"1.0\">Netflix</app>"
                + "<app id=\"837\" type=\"appl\">YouTube</app></apps>", apps);
        assertEquals("12", apps.get("netflix"));
        assertEquals("837", apps.get("youtube"));
    }

    @Test
    public void malformedAppListIsIgnored() {
        Map<String, String> apps = new LinkedHashMap<>();
        RokuClient.parseApps("<apps><app id=\"12\">Netflix</apps>", apps);
        assertTrue(apps.isEmpty());
    }
}
