package com.projectnemesis.kit;

import io.netty.handler.codec.DecoderException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.zip.GZIPInputStream;

/**
 * A starter kit somebody has put together: a name and the things in it, stored like an inventory of a player in his file
 * (36 places, armor from 100, second hand 150).
 */
public record GearKit(String name, ListTag items) {
    public static final int MAX_NAME = 24;
    /** More than this the game does not allow a client to send at once. */
    public static final int MOST_TO_SERVER = 30_000;
    private static final int MOST_PACKED = 900_000;
    private static final long MOST_UNPACKED = 8L * 1024 * 1024;

    /** What a name may look like: nothing invisible, no line breaks, not too long. */
    public static String clean(String name) {
        String plain = net.minecraft.SharedConstants.filterText(name).strip();
        return plain.length() > MAX_NAME ? plain.substring(0, MAX_NAME).strip() : plain;
    }

    /** What stands for it in a list: the weapon, otherwise whatever comes first. */
    public ItemStack icon() {
        ItemStack first = ItemStack.EMPTY;
        for (Tag entry : this.items) {
            CompoundTag tag = (CompoundTag) entry;
            ItemStack stack = ItemStack.of(tag.copy());
            if (stack.isEmpty()) {
                continue;
            }
            if (tag.getByte("Slot") == 0) {
                return stack;
            }
            first = first.isEmpty() ? stack : first;
        }
        return first;
    }

    // ------------------------------------------------------------------ Between client and server

    /** Compressed, because things with many enchantments or with something inside take a lot of space. */
    public static byte[] pack(ListTag items) {
        CompoundTag tag = new CompoundTag();
        tag.put("Items", items);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            NbtIo.writeCompressed(tag, out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void write(FriendlyByteBuf buffer, ListTag items) {
        buffer.writeByteArray(pack(items));
    }

    /** Nobody can fill the memory of the other side with a small package that becomes huge. */
    public static ListTag read(FriendlyByteBuf buffer) {
        byte[] packed = buffer.readByteArray(MOST_PACKED);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new ByteArrayInputStream(packed))))) {
            return NbtIo.read(in, new NbtAccounter(MOST_UNPACKED)).getList("Items", Tag.TAG_COMPOUND);
        } catch (IOException | RuntimeException e) {
            throw new DecoderException("These are no items", e);
        }
    }

    // ------------------------------------------------------------------ Files

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", this.name);
        tag.put("Items", this.items);
        return tag;
    }

    public static GearKit load(CompoundTag tag) {
        return new GearKit(clean(tag.getString("Name")), tag.getList("Items", Tag.TAG_COMPOUND));
    }
}
