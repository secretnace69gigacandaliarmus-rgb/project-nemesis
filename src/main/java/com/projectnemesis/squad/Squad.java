package com.projectnemesis.squad;

import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** A team: several Nemesis and, if they like, real players. The Nemesis know themselves to which team they belong. */
public final class Squad {
    public static final int MAX_NAME = 20;
    /** Colors that are easy to tell apart. There are not more teams than this. */
    public static final List<ChatFormatting> COLORS = List.of(ChatFormatting.RED, ChatFormatting.BLUE, ChatFormatting.GREEN, ChatFormatting.YELLOW,
            ChatFormatting.AQUA, ChatFormatting.LIGHT_PURPLE, ChatFormatting.GOLD, ChatFormatting.WHITE);

    private final int id;
    private String name = "";
    private ChatFormatting color;
    private Order order;
    private Loadout loadout = Loadout.OWN;
    /** For {@link Loadout#LIKE_ME}: what that one was carrying. */
    @Nullable
    private ListTag gear;
    @Nullable
    private GlobalPos base;
    /** Real players who belong to it, with their names. */
    private final Map<UUID, String> players = new LinkedHashMap<>();
    /** Scoreboard teams these players were in before. They get back there when they leave. */
    private final Map<UUID, String> former = new LinkedHashMap<>();

    Squad(int id, ChatFormatting color, Order order) {
        this.id = id;
        this.color = color;
        this.order = order;
    }

    public int id() {
        return this.id;
    }

    /** What somebody has typed in, empty if it is simply called by its color. */
    public String ownName() {
        return this.name;
    }

    void rename(String name) {
        String clean = name.strip();
        this.name = clean.length() > MAX_NAME ? clean.substring(0, MAX_NAME) : clean;
    }

    public ChatFormatting color() {
        return this.color;
    }

    void paint(ChatFormatting color) {
        this.color = COLORS.contains(color) ? color : this.color;
    }

    public MutableComponent plainName() {
        return this.name.isEmpty() ? Component.translatable("color.projectnemesis." + this.color.getName().toLowerCase(Locale.ROOT)) : Component.literal(this.name);
    }

    public MutableComponent displayName() {
        return this.plainName().withStyle(this.color);
    }

    public Order order() {
        return this.order;
    }

    void order(Order order) {
        this.order = order;
    }

    public Loadout loadout() {
        return this.loadout;
    }

    @Nullable
    public ListTag gear() {
        return this.gear;
    }

    void loadout(Loadout loadout, @Nullable ListTag gear) {
        this.loadout = loadout;
        this.gear = gear;
    }

    /** Where they bring what they have stolen, and where they come back after they have died. */
    @Nullable
    public GlobalPos base() {
        return this.base;
    }

    void base(@Nullable GlobalPos base) {
        this.base = base;
    }

    public Map<UUID, String> players() {
        return this.players;
    }

    Map<UUID, String> former() {
        return this.former;
    }

    /** Name of the team on the scoreboard of the game. */
    String scoreboardName() {
        return "nemesis_" + this.id;
    }

    // ------------------------------------------------------------------ Saving

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Id", this.id);
        tag.putString("Name", this.name);
        tag.putString("Color", this.color.getName());
        tag.put("Order", this.order.save());
        tag.putString("Loadout", this.loadout.name());
        if (this.gear != null) {
            tag.put("Gear", this.gear);
        }
        if (this.base != null) {
            GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, this.base).result().ifPresent(place -> tag.put("Base", place));
        }
        ListTag list = new ListTag();
        this.players.forEach((id, player) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Id", id);
            entry.putString("Name", player);
            if (this.former.containsKey(id)) {
                entry.putString("Former", this.former.get(id));
            }
            list.add(entry);
        });
        tag.put("Players", list);
        return tag;
    }

    static Squad load(CompoundTag tag) {
        ChatFormatting color = ChatFormatting.getByName(tag.getString("Color"));
        Squad squad = new Squad(tag.getInt("Id"), color == null || !COLORS.contains(color) ? COLORS.get(0) : color, Order.load(tag.getCompound("Order")));
        squad.rename(tag.getString("Name"));
        squad.loadout = Loadout.byName(tag.getString("Loadout"));
        squad.gear = tag.contains("Gear", Tag.TAG_LIST) ? tag.getList("Gear", Tag.TAG_COMPOUND) : null;
        squad.base = tag.contains("Base") ? GlobalPos.CODEC.parse(NbtOps.INSTANCE, tag.get("Base")).result().orElse(null) : null;
        for (Tag entry : tag.getList("Players", Tag.TAG_COMPOUND)) {
            CompoundTag player = (CompoundTag) entry;
            if (player.hasUUID("Id")) {
                squad.players.put(player.getUUID("Id"), player.getString("Name"));
                if (player.contains("Former")) {
                    squad.former.put(player.getUUID("Id"), player.getString("Former"));
                }
            }
        }
        return squad;
    }
}
