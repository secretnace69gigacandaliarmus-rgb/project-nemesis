package com.projectnemesis.customization;

import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Stores items together with their slot. Entries that make no sense are skipped, so damaged data never stops the loading. */
public final class GearTags {
    private static final String SLOT = "Slot";

    private GearTags() {
    }

    public static ListTag saveBag(Container bag) {
        ListTag list = new ListTag();
        for (int i = 0; i < bag.getContainerSize(); i++) {
            ItemStack stack = bag.getItem(i);
            if (!stack.isEmpty()) {
                CompoundTag entry = stack.save(new CompoundTag());
                entry.putByte(SLOT, (byte) i);
                list.add(entry);
            }
        }
        return list;
    }

    public static void loadBag(Container bag, ListTag list) {
        bag.clearContent();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int slot = entry.getByte(SLOT);
            if (entry.contains(SLOT, Tag.TAG_ANY_NUMERIC) && slot >= 0 && slot < bag.getContainerSize()) {
                bag.setItem(slot, ItemStack.of(entry.copy()));
            }
        }
    }

    public static ListTag saveWorn(NemesisEntity nemesis) {
        ListTag list = new ListTag();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = nemesis.getItemBySlot(slot);
            if (!stack.isEmpty()) {
                CompoundTag entry = stack.save(new CompoundTag());
                entry.putString(SLOT, slot.getName());
                list.add(entry);
            }
        }
        return list;
    }

    public static void loadWorn(NemesisEntity nemesis, ListTag list) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (slot.getName().equals(entry.getString(SLOT))) {
                    nemesis.setGear(slot, ItemStack.of(entry.copy()));
                }
            }
        }
    }
}
