package com.projectnemesis.customization;

import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Name and skin of a Nemesis, as set in the editor. Every instance is valid: the constructor repairs whatever a client,
 * a command or a damaged save file hands in.
 *
 * @param name        empty for the default name
 * @param color       color of the name as {@code #RRGGBB}
 * @param nameVisible whether the name floats above his head
 * @param skin        see {@link SkinSource}, empty for his own skin
 */
public record Appearance(String name, String color, boolean nameVisible, String skin, Arms arms) {
    /** Skins come with wide (Steve) or slim (Alex) arms. */
    public enum Arms {
        AUTO, WIDE, SLIM;

        public static Arms byId(int id) {
            return id >= 0 && id < values().length ? values()[id] : AUTO;
        }
    }

    public static final int MAX_NAME_LENGTH = 48;
    public static final String DEFAULT_COLOR = "#FFFFFF";
    public static final Appearance DEFAULT = new Appearance("", DEFAULT_COLOR, true, "", Arms.AUTO);

    public Appearance {
        name = SharedConstants.filterText(name).strip();
        if (name.length() > MAX_NAME_LENGTH) {
            name = name.substring(0, MAX_NAME_LENGTH).strip();
        }
        TextColor parsed = parseColor(color);
        color = parsed == null ? DEFAULT_COLOR : toHex(parsed);
        skin = SkinSource.parse(skin).text();
    }

    /** The name of one who is switched off. */
    public static Component off(Component name) {
        return Component.empty().append(name).append(Component.translatable("gui.projectnemesis.off").withStyle(ChatFormatting.GRAY));
    }

    /** The name in its color, or null for the default name. White means no color at all, so menus stay readable. */
    @Nullable
    public Component styledName() {
        if (this.name.isEmpty()) {
            return null;
        }
        MutableComponent component = Component.literal(this.name);
        return this.color.equals(DEFAULT_COLOR) ? component : component.withStyle(style -> style.withColor(parseColor(this.color)));
    }

    /**
     * Accepts {@code #F55}, {@code #FF5555}, both also without the hash sign, and color names such as {@code gold}.
     *
     * @return null if the text is not a color
     */
    @Nullable
    public static TextColor parseColor(String text) {
        String color = text.strip().toLowerCase(Locale.ROOT);
        String digits = color.startsWith("#") ? color.substring(1) : color;
        if (digits.matches("[0-9a-f]{3}")) {
            digits = digits.replaceAll("(.)", "$1$1");
        }
        if (digits.matches("[0-9a-f]{6}")) {
            return TextColor.fromRgb(Integer.parseInt(digits, 16));
        }
        return color.startsWith("#") ? null : TextColor.parseColor(color);
    }

    public static String toHex(TextColor color) {
        return String.format(Locale.ROOT, "#%06X", color.getValue());
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", this.name);
        tag.putString("Color", this.color);
        tag.putBoolean("NameVisible", this.nameVisible);
        tag.putString("Skin", this.skin);
        tag.putByte("Arms", (byte) this.arms.ordinal());
        return tag;
    }

    public static Appearance load(CompoundTag tag) {
        return new Appearance(tag.getString("Name"), tag.getString("Color"), !tag.contains("NameVisible") || tag.getBoolean("NameVisible"),
                tag.getString("Skin"), Arms.byId(tag.getByte("Arms")));
    }
}
