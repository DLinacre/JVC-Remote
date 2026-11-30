package com.jvc.remote.ir;

import org.junit.Test;

import static org.junit.Assert.*;

/** Dispatcher behaviour: never a silent fall-through to the wrong encoder. */
public class IrProtocolsTest {

    @Test
    public void jvc16BitDispatchesToJvcEncoder() {
        IrProfile tv = IrCodeDatabase.byId("jvc_16bit_0x03");
        assertArrayEquals(JvcProtocol.encode(0x03, 0x17),
                IrProtocols.encode(tv, 0x17));
    }

    @Test
    public void rc5DispatchesToRc5Encoder() {
        IrProfile tv = IrCodeDatabase.byId("jvc_rc5_4k");
        assertArrayEquals(Rc5Protocol.encode(0x01, 0x0C),
                IrProtocols.encode(tv, 0x0C));
    }

    @Test
    public void samsung32DispatchesToSamsungEncoder() {
        IrProfile tv = IrCodeDatabase.byId("jvc_samsung32_49hw97u");
        assertArrayEquals(Samsung32Protocol.encode(0x0E, 0x0C),
                IrProtocols.encode(tv, 0x0C));
    }

    @Test
    public void protocolNamesAreHonest() {
        assertEquals(JvcProtocol.NAME, IrProtocols.protocolName(IrCodeDatabase.byId("jvc_16bit_0x03")));
        assertEquals(Rc5Protocol.NAME, IrProtocols.protocolName(IrCodeDatabase.byId("jvc_rc5_4k")));
        assertEquals(Samsung32Protocol.NAME, IrProtocols.protocolName(IrCodeDatabase.byId("jvc_samsung32_49hw97u")));
    }
}
