package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DeviceStoreTest {

    private static final class Memory implements DeviceStore.Storage {
        String value = "";
        @Override public String read() { return value; }
        @Override public void write(String next) { value = next; }
    }

    @Test
    public void oneDevicePerHostAndKindWithoutOverwritingOthers() {
        Memory memory = new Memory();
        DeviceStore store = new DeviceStore(memory);
        DeviceStore.Entry living = store.upsert("192.168.1.10", "atv", "Living room", null);
        DeviceStore.Entry bedroom = store.upsert("192.168.1.11", "roku", "Bedroom", null);
        store.setRoom(living.id, "Downstairs");
        store.setIrProfile(living.id, "jvc_16bit_0x03");
        assertEquals(2, store.all().size());

        DeviceStore.Entry again = store.upsert("192.168.1.10", "atv", "Lounge", null);
        assertEquals(living.id, again.id);
        assertEquals("Lounge", again.name);
        assertEquals("Downstairs", again.room);
        assertEquals("jvc_16bit_0x03", again.irProfileId);
        assertEquals("Bedroom", store.byId(bedroom.id).name);
    }

    @Test
    public void namesWithSeparatorsSurviveAReload() {
        Memory memory = new Memory();
        DeviceStore store = new DeviceStore(memory);
        DeviceStore.Entry entry = store.upsert("192.168.1.20", "vestel",
                "Kitchen / 2nd TV\t& upstairs", "JVC");
        store.setRoom(entry.id, "Room 1\ntwo");

        DeviceStore reopened = new DeviceStore(memory);
        DeviceStore.Entry loaded = reopened.byHost("192.168.1.20", "vestel");
        assertNotNull(loaded);
        assertEquals("Kitchen / 2nd TV\t& upstairs", loaded.name);
        assertEquals("Room 1\ntwo", loaded.room);
        assertEquals("JVC", loaded.brand);
    }

    @Test
    public void corruptLinesAreSkippedWithoutLosingValidDevices() {
        Memory memory = new Memory();
        DeviceStore store = new DeviceStore(memory);
        store.upsert("192.168.1.30", "firetv", "Fire TV", null);
        memory.value = "bad-line-without-fields\n" + memory.value;
        DeviceStore reopened = new DeviceStore(memory);
        assertEquals(1, reopened.all().size());
        assertNotNull(reopened.byHost("192.168.1.30", "firetv"));
    }

    @Test
    public void removeOnlyDeletesTheRequestedDevice() {
        Memory memory = new Memory();
        DeviceStore store = new DeviceStore(memory);
        DeviceStore.Entry first = store.upsert("192.168.1.40", "atv", "One", null);
        store.upsert("192.168.1.41", "atv", "Two", null);
        store.remove(first.id);
        assertNull(store.byId(first.id));
        assertEquals(1, store.all().size());
        assertTrue(store.all().get(0).title().equals("Two"));
    }
}
