package com.projectnemesis.client;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.client.director.DirectorClient;
import com.projectnemesis.client.screen.PreviewPlayer;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.networking.CommandPacket;
import com.projectnemesis.networking.ModNetwork;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Skin and name of a Nemesis on this client. */
@Mod.EventBusSubscriber(modid = ProjectNemesis.MOD_ID, value = Dist.CLIENT)
public final class ClientGameEvents {
    private ClientGameEvents() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            RivalSkins.tick();
            while (ClientModEvents.COMMANDER.consumeClick()) {
                ModNetwork.sendToServer(new CommandPacket(CommandPacket.Action.OPEN, new CompoundTag()));
            }
        }
    }

    @SubscribeEvent
    public static void onLeave(ClientPlayerNetworkEvent.LoggingOut event) {
        RivalSkins.forgetAll();
    }

    @SubscribeEvent
    public static void onNameFormat(PlayerEvent.NameFormat event) {
        if (event.getEntity() instanceof AbstractClientPlayer player) {
            Appearance appearance = RivalSkins.of(player.getUUID());
            Component styled = appearance == null ? null : appearance.styledName();
            if (styled != null) {
                event.setDisplayname(styled);
            }
            if (RivalSkins.isOff(player.getUUID())) {
                event.setDisplayname(Appearance.off(event.getDisplayname()));
            }
        }
    }

    /** How large he is on this client. Everything that depends on it, like whether a hit counts, asks the server anyway. */
    @SuppressWarnings("removal")
    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        if (event.getEntity() instanceof AbstractClientPlayer player && !(player instanceof PreviewPlayer)) {
            float size = RivalSkins.sizeOf(player.getUUID());
            if (size != 1.0F) {
                event.setNewSize(event.getNewSize().scale(size));
                event.setNewEyeHeight(event.getNewEyeHeight() * size);
            }
        }
    }

    /** When he appears on this client, his body does not know yet whose it is. */
    @SubscribeEvent
    public static void onAppear(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof AbstractClientPlayer player && RivalSkins.sizeOf(player.getUUID()) != 1.0F) {
            player.refreshDimensions();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDraw(RenderPlayerEvent.Pre event) {
        float size = scaleOf(event.getEntity());
        if (size != 1.0F && !event.isCanceled()) {
            event.getPoseStack().pushPose();
            event.getPoseStack().scale(size, size, size);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrawn(RenderPlayerEvent.Post event) {
        if (scaleOf(event.getEntity()) != 1.0F) {
            event.getPoseStack().popPose();
        }
    }

    private static float scaleOf(Player player) {
        return player instanceof PreviewPlayer ? 1.0F : RivalSkins.sizeOf(player.getUUID());
    }

    @SubscribeEvent
    public static void onNameTag(RenderNameTagEvent event) {
        if (event.getEntity() instanceof PreviewPlayer) {
            // The editor writes the name itself
            event.setResult(Event.Result.DENY);
        } else if (event.getEntity() instanceof AbstractClientPlayer player) {
            Appearance appearance = RivalSkins.of(player.getUUID());
            if (appearance != null && !appearance.nameVisible() || DirectorClient.isActive() && appearance != null) {
                // In director mode there are larger signs above them
                event.setResult(Event.Result.DENY);
            } else if (scaleOf(player) != 1.0F && event.getResult() != Event.Result.DENY) {
                // The height of his head counts already, so the name would be too high up, and as large as he is
                float size = scaleOf(player);
                event.setResult(Event.Result.DENY);
                NameTags.draw(player, event.getContent(), event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(), size);
            }
        }
    }
}
