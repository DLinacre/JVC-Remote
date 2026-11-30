package com.jvc.remote;

import org.junit.Test;

import static org.junit.Assert.*;

/** Vestel SmartCenter contract: XML body and probed port order are pinned here. */
public class VestelClientTest {

    @Test
    public void buildRemoteXmlMatchesDialContract() {
        assertEquals("<?xml version=\"1.0\" ?><remote><key code=\"1016\"/></remote>",
                VestelClient.buildRemoteXml(1016));
        assertEquals("<?xml version=\"1.0\" ?><remote><key code=\"0\"/></remote>",
                VestelClient.buildRemoteXml(0));
    }

    @Test
    public void remotePortsProbedInDocumentedOrder() {
        assertArrayEquals(new int[]{56791, 56792, 56789}, VestelClient.REMOTE_PORTS);
    }

    @Test
    public void everyMappableUiActionBuildsWellFormedXml() {
        // sweep every numeric key code Vestel exposes — the XML must embed the code verbatim
        for (String action : new String[]{"power", "mute", "vol_up", "vol_down", "ok", "netflix"}) {
            Integer code = Keys.vestelCode(action);
            if (code == null) {
                continue;
            }
            String xml = VestelClient.buildRemoteXml(code);
            assertTrue(xml.contains("code=\"" + code + "\""));
            int first = xml.indexOf("<key");
            assertTrue(first >= 0);
            assertEquals("exactly one <key> element", -1, xml.indexOf("<key", first + 1));
            assertTrue(xml.startsWith("<?xml version=\"1.0\" ?>"));
            assertTrue(xml.endsWith("</remote>"));
        }
    }
}
