package com.jvc.remote;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.Assert.*;

/** The Android TV Remote v2 wire codec — every frame the TV sees passes through here. */
public class ProtobufTest {

    @Test
    public void varintRoundTrip() {
        long[] values = {0, 1, 127, 128, 300, 16383, 16384, 268435455L, Integer.MAX_VALUE, Long.MAX_VALUE};
        for (long v : values) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            Protobuf.writeTag(out, 1, 0);   // field 1, wire type 0 (varint)
            out.write(Protobuf.varint(v), 0, Protobuf.varint(v).length);
            Protobuf.Reader r = new Protobuf.Reader(out.toByteArray());
            assertTrue(r.next());
            assertEquals(1, r.fieldNumber);
            assertEquals(v, r.readVarint());
            assertFalse(r.next());
        }
    }

    @Test
    public void varintSmallValuesUseOneByte() {
        assertArrayEquals(new byte[]{0x00}, Protobuf.varint(0));
        assertArrayEquals(new byte[]{0x7F}, Protobuf.varint(127));
        assertArrayEquals(new byte[]{(byte) 0x80, 0x01}, Protobuf.varint(128));
    }

    @Test
    public void frameAddsVarintPrefix() {
        byte[] framed = Protobuf.frame(new byte[]{0x0A, 0x0B, 0x0C});
        assertEquals(4, framed.length);
        assertEquals(3, framed[0]);
        assertEquals(0x0A, framed[1] & 0xFF);
    }

    @Test
    public void readerReadsEmbeddedMessage() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Protobuf.writeStringField(out, 1, "hello");
        byte[] bytes = out.toByteArray();
        Protobuf.Reader r = new Protobuf.Reader(bytes);
        assertTrue(r.next());
        assertEquals(1, r.fieldNumber);
        assertEquals("hello", r.readString());
    }

    @Test
    public void frameSplitterHandlesPartialAndMultipleFrames() {
        byte[] f1 = Protobuf.frame(new byte[]{0x01});
        byte[] f2 = Protobuf.frame(new byte[]{0x02, 0x03});
        Protobuf.FrameSplitter splitter = new Protobuf.FrameSplitter();

        List<byte[]> first = splitter.feed(f1, 0, 1); // varint byte only
        assertEquals(0, first.size());
        List<byte[]> second = splitter.feed(f1, 1, f1.length - 1); // rest of f1
        assertEquals(1, second.size());

        byte[] both = new byte[f1.length + f2.length];
        System.arraycopy(f1, 0, both, 0, f1.length);
        System.arraycopy(f2, 0, both, f1.length, f2.length);
        List<byte[]> third = new Protobuf.FrameSplitter().feed(both, 0, both.length);
        assertEquals(2, third.size());
        assertArrayEquals(new byte[]{0x02, 0x03}, third.get(1));
    }

    @Test
    public void skipHandlesAllWireTypes() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Protobuf.writeTag(out, 1, 1);          // 64-bit
        out.write(new byte[]{0, 0, 0, 0, 0, 0, 0, 0}, 0, 8);
        Protobuf.writeBoolField(out, 2, true); // varint
        Protobuf.writeTag(out, 3, 5);          // 32-bit
        out.write(new byte[]{1, 2, 3, 4}, 0, 4);
        Protobuf.Reader r = new Protobuf.Reader(out.toByteArray());
        assertTrue(r.next()); r.skip();
        assertTrue(r.next()); r.skip();
        assertTrue(r.next()); r.skip();
        assertFalse(r.next());
    }
}
