package com.projectnemesis.customization;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.rival.Rival;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.List;

/**
 * How every new Nemesis of this world starts: name, skin and starter gear.
 * Stored with the world in {@code data/projectnemesis_starter.dat}.
 */
public final class StarterTemplate extends SavedData {
    private static final String FILE = ProjectNemesis.MOD_ID + "_starter";
    private static final int DATA_VERSION = 2;

    private Appearance appearance = Appearance.DEFAULT;
    @Nullable
    private ListTag gear;

    public static StarterTemplate get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(StarterTemplate::load, StarterTemplate::new, FILE);
    }

    /** From now on, every new Nemesis starts like this one. */
    public void capture(Rival rival) {
        this.appearance = rival.appearance();
        this.gear = rival.gear() == null ? null : rival.gear().copy();
        this.setDirty();
    }

    public Appearance appearance() {
        return this.appearance;
    }

    /** Null if a new one brings the same gear as his prey. */
    @Nullable
    public ListTag gear() {
        return this.gear == null ? null : this.gear.copy();
    }

    private static StarterTemplate load(CompoundTag tag) {
        StarterTemplate template = new StarterTemplate();
        template.appearance = Appearance.load(tag.getCompound("Appearance"));
        if (tag.getInt("DataVersion") < 2) {
            template.gear = migrate(tag.getList("Worn", Tag.TAG_COMPOUND), tag.getList("Bag", Tag.TAG_COMPOUND));
        } else if (tag.contains("Gear", Tag.TAG_LIST)) {
            template.gear = tag.getList("Gear", Tag.TAG_COMPOUND);
        }
        return template;
    }

    /** Version 1 kept worn things under the name of their slot and had a bag. Now he has the inventory of a player. */
    @Nullable
    static ListTag migrate(ListTag worn, ListTag bag) {
        if (worn.isEmpty() && bag.isEmpty()) {
            return null;
        }
        List<String> armor = List.of("feet", "legs", "chest", "head");
        ListTag gear = new ListTag();
        for (Tag entry : worn) {
            CompoundTag item = ((CompoundTag) entry).copy();
            String slot = item.getString("Slot");
            int number = slot.equals("mainhand") ? 0 : slot.equals("offhand") ? 150 : armor.contains(slot) ? 100 + armor.indexOf(slot) : -1;
            if (number >= 0) {
                item.putByte("Slot", (byte) number);
                gear.add(item);
            }
        }
        for (Tag entry : bag) {
            CompoundTag item = ((CompoundTag) entry).copy();
            item.putByte("Slot", (byte) (9 + (item.getByte("Slot") & 31)));
            gear.add(item);
        }
        return gear;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("DataVersion", DATA_VERSION);
        tag.put("Appearance", this.appearance.save());
        if (this.gear != null) {
            tag.put("Gear", this.gear);
        }
        return tag;
    }
}
