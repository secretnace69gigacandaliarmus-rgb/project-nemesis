package com.projectnemesis.client;

import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.customization.Appearance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Dresses him. For the game he is an ordinary player, so his skin goes where the skins of all players are kept, and
 * everything that draws players draws him as well, for example the faces in the player list.
 */
public final class RivalSkins {
    /** What he looks like if nobody has chosen a skin. */
    private static final ResourceLocation OWN_SKIN = ProjectNemesis.id("textures/entity/nemesis.png");
    private static final String WIDE = "default";
    private static final String SLIM = "slim";

    /** Found by their type, because their names differ between the development environment and the released game. */
    private static final Field TEXTURES = field(Map.class);
    private static final Field MODEL = field(String.class);
    private static final Field ASKED = field(boolean.class);

    private static final Map<UUID, Appearance> KNOWN = new HashMap<>();
    private static final Set<UUID> SWITCHED_OFF = new HashSet<>();
    /** Only those who are not as large as a player. */
    private static final Map<UUID, Float> SIZES = new HashMap<>();

    /** A finished skin: the picture and the kind of arms. */
    public record Look(ResourceLocation texture, boolean slim) {
        public String model() {
            return this.slim ? SLIM : WIDE;
        }
    }

    private RivalSkins() {
    }

    @Nullable
    private static Field field(Class<?> type) {
        for (Field field : PlayerInfo.class.getDeclaredFields()) {
            if (field.getType() == type && !Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                return field;
            }
        }
        ProjectNemesis.LOGGER.warn("PlayerInfo has no {}, custom skins will not be shown", type.getSimpleName());
        return null;
    }

    /** The server tells how somebody looks. */
    public static void learn(UUID id, Appearance appearance, boolean off, float size) {
        KNOWN.put(id, appearance);
        if (size == 1.0F) {
            SIZES.remove(id);
        } else {
            SIZES.put(id, size);
        }
        if (off) {
            SWITCHED_OFF.add(id);
        } else {
            SWITCHED_OFF.remove(id);
        }
        Minecraft minecraft = Minecraft.getInstance();
        Player body = minecraft.level == null ? null : minecraft.level.getPlayerByUUID(id);
        if (body != null) {
            body.refreshDisplayName();
            body.refreshDimensions();
        }
    }

    @Nullable
    public static Appearance of(UUID id) {
        return KNOWN.get(id);
    }

    public static boolean isOff(UUID id) {
        return SWITCHED_OFF.contains(id);
    }

    /** 1 for everybody who is as large as a player. */
    public static float sizeOf(UUID id) {
        return SIZES.isEmpty() ? 1.0F : SIZES.getOrDefault(id, 1.0F);
    }

    public static void forgetAll() {
        KNOWN.clear();
        SWITCHED_OFF.clear();
        SIZES.clear();
    }

    public static Look look(Appearance appearance) {
        SkinLoader.Skin skin = SkinLoader.get(appearance.skin());
        if (skin == null) {
            return new Look(OWN_SKIN, appearance.arms() == Appearance.Arms.SLIM);
        }
        return new Look(skin.state() == SkinLoader.State.READY ? skin.texture() : OWN_SKIN, skin.isSlim(appearance.arms()));
    }

    /** Puts the right skins in place. Loading takes a moment, so this looks again every tick. */
    @SuppressWarnings("unchecked")
    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (KNOWN.isEmpty() || minecraft.getConnection() == null || TEXTURES == null || MODEL == null || ASKED == null) {
            return;
        }
        KNOWN.forEach((id, appearance) -> {
            PlayerInfo info = minecraft.getConnection().getPlayerInfo(id);
            if (info == null) {
                return;
            }
            Look look = look(appearance);
            try {
                Map<MinecraftProfileTexture.Type, ResourceLocation> textures = (Map<MinecraftProfileTexture.Type, ResourceLocation>) TEXTURES.get(info);
                if (!look.texture.equals(textures.get(MinecraftProfileTexture.Type.SKIN)) || !look.model().equals(MODEL.get(info))) {
                    // Otherwise the game would ask Mojang for the skin of a player who does not exist
                    ASKED.setBoolean(info, true);
                    textures.put(MinecraftProfileTexture.Type.SKIN, look.texture);
                    MODEL.set(info, look.model());
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
