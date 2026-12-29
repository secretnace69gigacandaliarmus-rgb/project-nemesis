package com.projectnemesis.client.screen;

import com.mojang.authlib.GameProfile;
import com.projectnemesis.client.RivalSkins;
import com.projectnemesis.customization.Appearance;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;

import javax.annotation.Nullable;
import java.util.UUID;

/** A player who only exists inside the editor and shows how the changes will look. */
public final class PreviewPlayer extends RemotePlayer {
    private Appearance appearance;

    PreviewPlayer(ClientLevel level, Appearance appearance) {
        super(level, new GameProfile(UUID.randomUUID(), "Nemesis"));
        this.appearance = appearance;
    }

    void show(Appearance appearance) {
        this.appearance = appearance;
    }

    /** Holds and wears the same as the real one, if he is around. */
    void dressLike(@Nullable Player real) {
        if (real != null) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                this.setItemSlot(slot, real.getItemBySlot(slot).copy());
            }
        }
    }

    @Override
    public boolean isSkinLoaded() {
        return true;
    }

    @Override
    public ResourceLocation getSkinTextureLocation() {
        return RivalSkins.look(this.appearance).texture();
    }

    @Override
    public String getModelName() {
        return RivalSkins.look(this.appearance).model();
    }

    @Override
    public boolean isModelPartShown(PlayerModelPart part) {
        return true;
    }

    @Override
    public boolean shouldShowName() {
        return false;
    }
}
