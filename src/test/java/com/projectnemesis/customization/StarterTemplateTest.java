package com.projectnemesis.customization;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Worlds from version 0.1.0 have a template with another layout. */
class StarterTemplateTest {
    private static CompoundTag item(String id) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putByte("Count", (byte) 1);
        return tag;
    }

    private static CompoundTag worn(String slot, String id) {
        CompoundTag tag = item(id);
        tag.putString("Slot", slot);
        return tag;
    }

    private static CompoundTag carried(int slot, String id) {
        CompoundTag tag = item(id);
        tag.putByte("Slot", (byte) slot);
        return tag;
    }

    @Test
    void gearFromTheFirstVersionMovesIntoTheInventoryOfAPlayer() {
        ListTag worn = new ListTag();
        worn.add(worn("mainhand", "minecraft:iron_axe"));
        worn.add(worn("offhand", "minecraft:shield"));
        worn.add(worn("head", "minecraft:iron_helmet"));
        worn.add(worn("feet", "minecraft:golden_boots"));
        worn.add(worn("tail", "minecraft:bone"));
        ListTag bag = new ListTag();
        bag.add(carried(3, "minecraft:arrow"));
        ListTag gear = StarterTemplate.migrate(worn, bag);
        int[] slots = {0, 150, 103, 100, 12};
        String[] ids = {"iron_axe", "shield", "iron_helmet", "golden_boots", "arrow"};
        assertEquals(slots.length, gear.size());
        for (int i = 0; i < slots.length; i++) {
            assertEquals(slots[i], gear.getCompound(i).getByte("Slot") & 255);
            assertEquals("minecraft:" + ids[i], gear.getCompound(i).getString("id"));
        }
    }

    @Test
    void anEmptyTemplateMeansGearLikeThePlayer() {
        assertNull(StarterTemplate.migrate(new ListTag(), new ListTag()));
    }
}
