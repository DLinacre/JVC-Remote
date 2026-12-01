package com.umote.remote.ir;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

/** JVC protocol regression tests: official spec plus independent Flipper-IRDB raw capture. */
public class JvcProtocolTest {

    @Test
    public void encodedTransmissionHasCorrect69SegmentStructure() {
        int[] pattern = JvcProtocol.encode(0x03, 0x1E);
        // word 1: 2 header + 32 bit timings + trailing mark; gap; word 2: 32 timings + mark.
        assertEquals(69, pattern.length);
        assertEquals(8440, pattern[0]);
        assertEquals(4220, pattern[1]);
        assertEquals(527, pattern[34]);
        assertEquals(22683, pattern[35]);
        assertEquals(527, pattern[36]);
        assertEquals(527, pattern[68]);
    }

    @Test
    public void repeatWordHasNoSecondHeader() {
        int[] pattern = JvcProtocol.encode(0x03, 0x1E);
        // The second word begins with the first custom-code bit, not an 8.44 ms header.
        assertEquals(527, pattern[36]);
        assertEquals(1_583, pattern[37]); // bit 0 of custom code 0x03 is one
        assertNotEquals(JvcProtocol.HEADER_MARK, pattern[36]);
        assertNotEquals(JvcProtocol.HEADER_SPACE, pattern[37]);
    }

    @Test
    public void customCodePrecedesDataCodeAndBothAreLsbFirst() {
        int[] frame = JvcProtocol.encodeFrame(0x03, 0x1E);
        assertEquals(35, frame.length);
        assertByteBits(frame, 2, 0x03);
        assertByteBits(frame, 18, 0x1E);
    }

    @Test
    public void publishedGapFormulaCountsOnesAcrossBothBytes() {
        // popcount(0x1E)=4 and popcount(0x03)=2.
        assertEquals(6, Integer.bitCount(0x1E) + Integer.bitCount(0x03));
        assertEquals(22_683, JvcProtocol.wordGapForOneBits(6));
        assertEquals(22_683, JvcProtocol.encode(0x03, 0x1E)[35]);
        assertEquals(29_013, JvcProtocol.wordGapForOneBits(0));
        assertEquals(12_133, JvcProtocol.wordGapForOneBits(16));
    }

    @Test
    public void gapCountIncludesAllBitsInCustomAndDataBytes() {
        int[] pattern = JvcProtocol.encode(0xff, 0x00);
        assertEquals(JvcProtocol.wordGapForOneBits(8), pattern[35]);
        assertEquals(20_573, pattern[35]);
        assertEquals(JvcProtocol.wordGapForOneBits(16), JvcProtocol.encode(0xff, 0xff)[35]);
    }

    @Test
    public void generatedPatternPassesPublishedJvcTimingValidation() {
        assertNull(JvcProtocol.validatePattern(JvcProtocol.encode(0x03, 0x1E)));
    }

    @Test
    public void validatorRejectsWrongFrameSizeAndSecondHeader() {
        int[] pattern = JvcProtocol.encode(0x03, 0x1E);
        assertNotNull(JvcProtocol.validatePattern(new int[71]));
        int[] withSecondHeader = pattern.clone();
        withSecondHeader[36] = JvcProtocol.HEADER_MARK;
        withSecondHeader[37] = JvcProtocol.HEADER_SPACE;
        assertNotNull(JvcProtocol.validatePattern(withSecondHeader));
    }

    @Test
    public void validatorRejectsIntervalOutsidePublishedTolerance() {
        int[] badZero = JvcProtocol.encode(0x03, 0x1E);
        badZero[3] = 600; // interval 527 + 600 is outside 1055 +/- 60
        assertNotNull(JvcProtocol.validatePattern(badZero));
        int[] badOne = JvcProtocol.encode(0x03, 0x1E);
        badOne[5] = 1700; // interval 527 + 1700 is outside 2110 +/- 100
        assertNotNull(JvcProtocol.validatePattern(badOne));
    }

    @Test
    public void officialCarrierAndTimingConstantsAreUsed() {
        assertEquals(37_900, JvcProtocol.CARRIER);
        assertEquals(8_440, JvcProtocol.HEADER_MARK);
        assertEquals(4_220, JvcProtocol.HEADER_SPACE);
        assertEquals(527, JvcProtocol.BIT_MARK);
        assertEquals(528, JvcProtocol.ZERO_SPACE);
        assertEquals(1_583, JvcProtocol.ONE_SPACE);
    }

    @Test
    public void flipperRmtJr01VolumeUpCaptureIsIndependentRegressionFixture() throws Exception {
        String capture = readFixture("JVC_RMT-JR01_Vol_up.ir");
        assertTrue(capture.contains("Flipper-IRDB"));
        assertTrue(capture.contains("name: Vol_up"));
        String dataLine = null;
        for (String line : capture.split("\\n")) {
            if (line.startsWith("data:")) dataLine = line.substring("data:".length()).trim();
        }
        assertNotNull("raw capture data line", dataLine);
        String[] words = dataLine.split("\\s+");
        assertEquals("two words and one gap must produce 69 durations", 69, words.length);
        int[] raw = new int[words.length];
        for (int i = 0; i < words.length; i++) raw[i] = Integer.parseInt(words[i]);

        assertTrue("captured carrier is within JVC's 37.9 kHz +/- 0.4 kHz",
                Math.abs(38_000 - JvcProtocol.CARRIER) <= JvcProtocol.CARRIER_TOLERANCE);
        assertWithin(raw[0], 8_440, 100); // capture tolerances; spec lists nominal header
        assertWithin(raw[1], 4_220, 100);
        assertWithin(raw[35], 22_683, JvcProtocol.GAP_TOLERANCE);
        assertEquals("captured gap remains independent, not replaced with generated value", 22_529, raw[35]);

        for (int i = 0; i < 16; i++) {
            assertWithin(raw[2 + i * 2], 527, JvcProtocol.MARK_TOLERANCE);
            assertWithin(raw[36 + i * 2], 527, JvcProtocol.MARK_TOLERANCE);
            assertTrue(isSpecifiedBitInterval(raw[2 + i * 2], raw[3 + i * 2]));
            assertTrue(isSpecifiedBitInterval(raw[36 + i * 2], raw[37 + i * 2]));
        }
        assertWithin(raw[34], 527, JvcProtocol.MARK_TOLERANCE);
        assertWithin(raw[68], 527, JvcProtocol.MARK_TOLERANCE);

        // Capture sends custom byte 0x03 first, then Volume Up data byte 0x1E, LSB-first.
        assertEquals(0x03, decodeByte(raw, 2));
        assertEquals(0x1E, decodeByte(raw, 18));
        for (int i = 0; i < 16; i++) {
            assertEquals("repeat data bit " + i,
                    isOneBit(raw[2 + i * 2], raw[3 + i * 2]),
                    isOneBit(raw[36 + i * 2], raw[37 + i * 2]));
        }
        long dataCycle = 0;
        for (int i = 0; i < 16; i++) dataCycle += raw[2 + i * 2] + raw[3 + i * 2];
        dataCycle += raw[34] + raw[35];
        assertTrue("captured word cycle must be within JVC's 46.42 ms +/- 2 ms",
                Math.abs(dataCycle - 46_420) <= 2_000);
    }

    @Test
    public void addressAndCommandOutOfRangeAreRejected() {
        try { JvcProtocol.encode(256, 0x17); fail("expected invalid custom-code rejection"); }
        catch (IllegalArgumentException expected) { }
        try { JvcProtocol.encode(0x03, -1); fail("expected invalid data-code rejection"); }
        catch (IllegalArgumentException expected) { }
    }

    @Test
    public void invalidGapOneBitCountIsRejected() {
        try { JvcProtocol.wordGapForOneBits(17); fail("expected bit count validation"); }
        catch (IllegalArgumentException expected) { }
    }

    @Test
    public void deterministicEncoding() {
        assertArrayEquals(JvcProtocol.encode(0x03, 0x1E), JvcProtocol.encode(0x03, 0x1E));
    }

    private static void assertByteBits(int[] frame, int offset, int value) {
        for (int bit = 0; bit < 8; bit++) {
            assertEquals(JvcProtocol.BIT_MARK, frame[offset + bit * 2]);
            boolean one = ((value >>> bit) & 1) != 0;
            assertEquals(one ? JvcProtocol.ONE_SPACE : JvcProtocol.ZERO_SPACE, frame[offset + bit * 2 + 1]);
        }
    }

    private static int decodeByte(int[] raw, int offset) {
        int value = 0;
        for (int bit = 0; bit < 8; bit++) {
            int interval = raw[offset + bit * 2] + raw[offset + bit * 2 + 1];
            if (Math.abs(interval - JvcProtocol.ONE_INTERVAL) <= JvcProtocol.ONE_INTERVAL_TOLERANCE) {
                value |= 1 << bit;
            }
        }
        return value;
    }

    private static boolean isSpecifiedBitInterval(int mark, int space) {
        int interval = mark + space;
        return Math.abs(interval - JvcProtocol.ZERO_INTERVAL) <= JvcProtocol.ZERO_INTERVAL_TOLERANCE
                || Math.abs(interval - JvcProtocol.ONE_INTERVAL) <= JvcProtocol.ONE_INTERVAL_TOLERANCE;
    }

    private static boolean isOneBit(int mark, int space) {
        return Math.abs(mark + space - JvcProtocol.ONE_INTERVAL) <= JvcProtocol.ONE_INTERVAL_TOLERANCE;
    }

    private static void assertWithin(int actual, int nominal, int tolerance) {
        assertTrue(actual + " should be within " + nominal + " +/- " + tolerance,
                Math.abs(actual - nominal) <= tolerance);
    }

    private static String readFixture(String name) throws Exception {
        InputStream stream = JvcProtocolTest.class.getResourceAsStream(name);
        assertNotNull("Missing independent capture fixture " + name, stream);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) out.append(line).append('\n');
            return out.toString();
        }
    }
}
