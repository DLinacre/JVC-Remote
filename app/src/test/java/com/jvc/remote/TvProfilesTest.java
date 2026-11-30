package com.jvc.remote;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class TvProfilesTest {

    private static TvProfiles.Profile p(String host, String kind, String name, String mac, long now) {
        return new TvProfiles.Profile(host, kind, name, mac, now);
    }

    @Test
    public void roundTripThroughJson() {
        List<TvProfiles.Profile> in = Arrays.asList(
                p("192.168.1.10", "atv", "Lounge", null, 1000L),
                p("192.168.1.11", "vestel", null, "AA:BB:CC:DD:EE:FF", 2000L));
        List<TvProfiles.Profile> out = TvProfiles.parse(TvProfiles.serialize(in));
        assertEquals(2, out.size());
        assertEquals("Lounge", out.get(0).displayName());
        assertEquals("192.168.1.11", out.get(1).displayName());
        assertEquals("AA:BB:CC:DD:EE:FF", out.get(1).mac);
        assertEquals(1000L, out.get(0).lastSeen);
    }

    @Test
    public void malformedJsonYieldsEmptyList() {
        assertTrue(TvProfiles.parse(null).isEmpty());
        assertTrue(TvProfiles.parse("").isEmpty());
        assertTrue(TvProfiles.parse("{not json").isEmpty());
        assertTrue(TvProfiles.parse("[{\"kind\":\"atv\"}]").isEmpty()); // no host — skipped
    }

    @Test
    public void upsertMovesMostRecentFirstAndUpdates() {
        List<TvProfiles.Profile> one = TvProfiles.upsert(TvProfiles.parse(null),
                "192.168.1.10", "atv", "Lounge", null, 1000L);
        List<TvProfiles.Profile> two = TvProfiles.upsert(one, "192.168.1.20", "vestel", null, null, 2000L);
        assertEquals("192.168.1.20", two.get(0).host);
        List<TvProfiles.Profile> three = TvProfiles.upsert(two, "192.168.1.10", "atv", "Cinema", null, 3000L);
        assertEquals("192.168.1.10", three.get(0).host);
        assertEquals("Cinema", three.get(0).name);
        assertEquals(2, three.size());
    }

    @Test
    public void upsertKeepsLastKnownNameAndMacWhenMissing() {
        List<TvProfiles.Profile> one = TvProfiles.upsert(TvProfiles.parse(null),
                "192.168.1.10", "vestel", "Lounge", "AA:BB:CC:DD:EE:FF", 1000L);
        List<TvProfiles.Profile> two = TvProfiles.upsert(one, "192.168.1.10", "vestel", null, null, 2000L);
        assertEquals("Lounge", two.get(0).name);
        assertEquals("AA:BB:CC:DD:EE:FF", two.get(0).mac);
    }

    @Test
    public void upsertRejectsBadMac() {
        List<TvProfiles.Profile> one = TvProfiles.upsert(TvProfiles.parse(null),
                "192.168.1.10", "vestel", null, "not-a-mac", 1000L);
        assertNull(one.get(0).mac);
    }

    @Test
    public void upsertCapsAtMax() {
        List<TvProfiles.Profile> list = TvProfiles.parse(null);
        for (int i = 0; i < TvProfiles.MAX + 3; i++) {
            list = TvProfiles.upsert(list, "10.0.0." + i, "atv", null, null, i * 1000L);
        }
        assertEquals(TvProfiles.MAX, list.size());
    }

    @Test
    public void removeDeletesOnlyMatchingHost() {
        List<TvProfiles.Profile> list = TvProfiles.parse(null);
        list = TvProfiles.upsert(list, "10.0.0.1", "atv", null, null, 1000L);
        list = TvProfiles.upsert(list, "10.0.0.2", "vestel", null, null, 2000L);
        List<TvProfiles.Profile> updated = TvProfiles.remove(list, "10.0.0.1");
        assertEquals(1, updated.size());
        assertEquals("10.0.0.2", updated.get(0).host);
    }
}
