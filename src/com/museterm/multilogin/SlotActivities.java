package com.museterm.multilogin;

/**
 * Dispatcher + 12 dedicated Activity classes, each mapped in AndroidManifest.xml
 * to its own Linux process (:slot_1 .. :slot_12) with an isolated Chromium
 * WebView data directory suffix.
 */
public final class SlotActivities {

    private SlotActivities() {
    }

    public static Class<? extends BaseSlotActivity> forSlot(int slot) {
        switch (slot) {
            case 1: return Slot1.class;
            case 2: return Slot2.class;
            case 3: return Slot3.class;
            case 4: return Slot4.class;
            case 5: return Slot5.class;
            case 6: return Slot6.class;
            case 7: return Slot7.class;
            case 8: return Slot8.class;
            case 9: return Slot9.class;
            case 10: return Slot10.class;
            case 11: return Slot11.class;
            case 12: return Slot12.class;
            default: return Slot1.class;
        }
    }

    public static class Slot1 extends BaseSlotActivity { @Override protected int slotNumber() { return 1; } }
    public static class Slot2 extends BaseSlotActivity { @Override protected int slotNumber() { return 2; } }
    public static class Slot3 extends BaseSlotActivity { @Override protected int slotNumber() { return 3; } }
    public static class Slot4 extends BaseSlotActivity { @Override protected int slotNumber() { return 4; } }
    public static class Slot5 extends BaseSlotActivity { @Override protected int slotNumber() { return 5; } }
    public static class Slot6 extends BaseSlotActivity { @Override protected int slotNumber() { return 6; } }
    public static class Slot7 extends BaseSlotActivity { @Override protected int slotNumber() { return 7; } }
    public static class Slot8 extends BaseSlotActivity { @Override protected int slotNumber() { return 8; } }
    public static class Slot9 extends BaseSlotActivity { @Override protected int slotNumber() { return 9; } }
    public static class Slot10 extends BaseSlotActivity { @Override protected int slotNumber() { return 10; } }
    public static class Slot11 extends BaseSlotActivity { @Override protected int slotNumber() { return 11; } }
    public static class Slot12 extends BaseSlotActivity { @Override protected int slotNumber() { return 12; } }
}
