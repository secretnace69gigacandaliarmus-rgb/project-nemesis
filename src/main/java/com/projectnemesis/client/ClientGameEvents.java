package com.projectnemesis.client;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.client.screen.PreviewPlayer;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.networking.CommandPacket;
import com.projectnemesis.networking.ModNetwork;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.Event;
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

    @SubscribeEvent
    public static void onNameTag(RenderNameTagEvent event) {
        if (event.getEntity() instanceof PreviewPlayer) {
            // The editor writes the name itself
            event.setResult(Event.Result.DENY);
        } else if (event.getEntity() instanceof AbstractClientPlayer player) {
            Appearance appearance = RivalSkins.of(player.getUUID());
            if (appearance != null && !appearance.nameVisible()) {
                event.setResult(Event.Result.DENY);
            }
        }
    }
}
