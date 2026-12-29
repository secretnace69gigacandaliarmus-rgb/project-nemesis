package com.projectnemesis.squad;

import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * What somebody has been told to do.
 *
 * @param target whom or what it is about: the person to guard, the mob to attack, the treasure. Null for "anyone"
 * @param name   what that one is called, for texts while he is not around
 * @param place  where it was given. Whoever has nothing to do stays around there
 * @param then   what comes afterwards if the order can be finished, null for what they do otherwise
 */
public record Order(Duty duty, @Nullable UUID target, String name, @Nullable GlobalPos place, @Nullable Order then) {
    public static final Order HUNT = new Order(Duty.HUNT, null, "", null, null);
    private static final int MAX_DEPTH = 4;

    public static Order of(Duty duty) {
        return new Order(duty, null, "", null, null);
    }

    public static Order about(Duty duty, Entity target) {
        return new Order(duty, target.getUUID(), target.getName().getString(), null, null);
    }

    public static Order about(Duty duty, UUID target, String name) {
        return new Order(duty, target, name, null, null);
    }

    public Order at(@Nullable GlobalPos place) {
        return new Order(this.duty, this.target, this.name, place, this.then);
    }

    /** Only an attack ever ends. Afterwards they go on with what they did before. */
    public Order after(Order before) {
        if (this.duty != Duty.ATTACK) {
            return this;
        }
        Order next = before.duty == Duty.ATTACK ? before.then : before;
        return new Order(this.duty, this.target, this.name, this.place, next);
    }

    public Order next() {
        return this.then == null ? HUNT : this.then;
    }

    public boolean isAbout(@Nullable UUID id) {
        return id != null && id.equals(this.target);
    }

    /** Whether two of them work on the same thing, even if they belong to different teams. */
    public boolean sameGoal(Order other) {
        return this.duty == other.duty && this.target != null && this.target.equals(other.target) && this.duty != Duty.STEAL && this.duty != Duty.HUNT;
    }

    /** For the screen and the commands, for example "Bodyguard of Alex". */
    public Component describe() {
        return this.name.isEmpty() ? Component.translatable(this.duty.key())
                : Component.translatable(this.duty.key() + ".of", this.name);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Duty", this.duty.name());
        if (this.target != null) {
            tag.putUUID("Target", this.target);
        }
        tag.putString("Name", this.name);
        if (this.place != null) {
            GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, this.place).result().ifPresent(place -> tag.put("Place", place));
        }
        if (this.then != null) {
            tag.put("Then", this.then.save());
        }
        return tag;
    }

    public static Order load(CompoundTag tag) {
        return load(tag, 0);
    }

    private static Order load(CompoundTag tag, int depth) {
        GlobalPos place = tag.contains("Place") ? GlobalPos.CODEC.parse(NbtOps.INSTANCE, tag.get("Place")).result().orElse(null) : null;
        Order then = tag.contains("Then") && depth < MAX_DEPTH ? load(tag.getCompound("Then"), depth + 1) : null;
        return new Order(Duty.byName(tag.getString("Duty")), tag.hasUUID("Target") ? tag.getUUID("Target") : null, tag.getString("Name"), place, then);
    }
}
