package com.projectnemesis.customization;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * How every new Nemesis of this world starts: name, skin and starter gear.
 * Stored with the world in {@code data/projectnemesis_starter.dat}.
 */
public final class StarterTemplate extends SavedData {
    private static final String FILE = ProjectNemesis.MOD_ID + "_starter";
    private static final int DATA_VERSION = 1;

    private Appearance appearance = Appearance.DEFAULT;
    private ListTag worn = new ListTag();
    private ListTag bag = new ListTag();

    public static StarterTemplate get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(StarterTemplate::load, StarterTemplate::new, FILE);
    }

    /** From now on, every new Nemesis starts like this one is right now. */
    public void capture(NemesisEntity nemesis) {
        this.appearance = nemesis.getAppearance();
        this.worn = GearTags.saveWorn(nemesis);
        this.bag = GearTags.saveBag(nemesis.getBag());
        this.setDirty();
    }

    public void applyTo(NemesisEntity nemesis) {
        nemesis.setAppearance(this.appearance);
        GearTags.loadWorn(nemesis, this.worn);
        GearTags.loadBag(nemesis.getBag(), this.bag);
    }

    private static StarterTemplate load(CompoundTag tag) {
        StarterTemplate template = new StarterTemplate();
        template.appearance = Appearance.load(tag.getCompound("Appearance"));
        template.worn = tag.getList("Worn", Tag.TAG_COMPOUND);
        template.bag = tag.getList("Bag", Tag.TAG_COMPOUND);
        return template;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("DataVersion", DATA_VERSION);
        tag.put("Appearance", this.appearance.save());
        tag.put("Worn", this.worn);
        tag.put("Bag", this.bag);
        return tag;
    }
}
