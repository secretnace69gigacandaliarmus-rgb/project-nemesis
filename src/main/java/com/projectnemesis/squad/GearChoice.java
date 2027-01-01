package com.projectnemesis.squad;

import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;

/**
 * What everybody, a team or a single one brings along.
 *
 * @param kit  the name of the starter kit for {@link Loadout#KIT}, otherwise empty
 * @param gear the things themselves: what somebody was carrying, or what was in the kit, in case somebody deletes it later
 */
public record GearChoice(Loadout loadout, String kit, @Nullable ListTag gear) {
    public static final GearChoice OWN = new GearChoice(Loadout.OWN, "", null);

    public static GearChoice of(Loadout loadout) {
        return new GearChoice(loadout, "", null);
    }

    public static GearChoice of(GearKit kit) {
        return new GearChoice(Loadout.KIT, kit.name(), kit.items());
    }

    /** The things of the kit as it is now, or as it was if it does not exist anymore. */
    @Nullable
    public ListTag things() {
        ListTag now = this.loadout == Loadout.KIT ? Kits.get().items(this.kit) : null;
        return now != null ? now : this.gear;
    }

    public Component describe() {
        return this.loadout == Loadout.KIT ? Component.literal(this.kit) : Component.translatable(this.loadout.key());
    }

    void save(CompoundTag tag) {
        tag.putString("Loadout", this.loadout.name());
        if (!this.kit.isEmpty()) {
            tag.putString("Kit", this.kit);
        }
        if (this.gear != null) {
            tag.put("Gear", this.gear);
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        this.save(tag);
        return tag;
    }

    public static GearChoice load(CompoundTag tag) {
        return new GearChoice(Loadout.byName(tag.getString("Loadout")), GearKit.clean(tag.getString("Kit")),
                tag.contains("Gear", Tag.TAG_LIST) ? tag.getList("Gear", Tag.TAG_COMPOUND) : null);
    }
}
