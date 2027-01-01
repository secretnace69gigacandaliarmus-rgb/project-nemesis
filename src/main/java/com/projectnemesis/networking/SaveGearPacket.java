package com.projectnemesis.networking;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.customization.CommanderItem;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Loadout;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Client to server: what somebody has put together in the editor for starter kits and inventories.
 *
 * @param name    of the kit
 * @param before  what the kit was called until now, empty for a new one
 * @param nemesis who gets these things right now, null if it is a kit
 * @param keeps   he also brings them along when he comes back after his death
 */
public record SaveGearPacket(String name, String before, @Nullable UUID nemesis, boolean keeps, ListTag items) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUtf(this.name, 64);
        buffer.writeUtf(this.before, 64);
        buffer.writeNullable(this.nemesis, FriendlyByteBuf::writeUUID);
        buffer.writeBoolean(this.keeps);
        GearKit.write(buffer, this.items);
    }

    public static SaveGearPacket decode(FriendlyByteBuf buffer) {
        return new SaveGearPacket(buffer.readUtf(64), buffer.readUtf(64), buffer.readNullable(FriendlyByteBuf::readUUID), buffer.readBoolean(), GearKit.read(buffer));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        if (player != null) {
            this.carryOut(player);
        }
    }

    /** Whoever may put things into this editor can have every item of the game, so this is only for builders and admins. */
    public void carryOut(ServerPlayer player) {
        if (!GearMenu.mayEdit(player)) {
            CommanderItem.refuse(player);
            return;
        }
        ListTag things = StarterGear.check(this.items);
        if (this.nemesis != null) {
            this.hand(player, things);
        } else {
            this.save(player, things);
        }
        ModNetwork.sendToPlayer(player, CommanderPacket.refresh(player));
    }

    private void hand(ServerPlayer player, ListTag things) {
        Rivals rivals = Rivals.get(player.server);
        Rival rival = rivals.byId(this.nemesis);
        NemesisPlayer body = rival == null ? null : rivals.body(rival);
        if (rival == null || body == null && !this.keeps) {
            tell(player, ChatFormatting.RED, "message.projectnemesis.not_now");
            return;
        }
        if (this.keeps) {
            // From now on this is his own gear, whatever his team brings along
            rival.setGear(things);
            rival.choose(rivals.squads().gearOf(rival).loadout() == Loadout.OWN ? rival.choice() : GearChoice.OWN);
        }
        if (body != null) {
            StarterGear.replace(body, things);
        }
        rivals.squads().changed();
        tell(player, ChatFormatting.GREEN, "message.projectnemesis.gear_changed", Rivals.displayName(rival));
    }

    private void save(ServerPlayer player, ListTag things) {
        Kits kits = Kits.get();
        String wanted = GearKit.clean(this.name);
        boolean same = wanted.equalsIgnoreCase(this.before);
        String free = wanted.isEmpty() ? kits.freeName("Kit") : same ? wanted : kits.freeName(wanted);
        GearKit kit = new GearKit(free, things);
        if (!this.before.isEmpty()) {
            kits.remove(this.before);
        }
        if (!kits.put(kit)) {
            tell(player, ChatFormatting.RED, "message.projectnemesis.kit.too_many", Kits.MOST);
            return;
        }
        Rivals.get(player.server).squads().kitChanged(this.before.isEmpty() ? free : this.before, kit);
        tell(player, ChatFormatting.GREEN, "message.projectnemesis.kit.saved", kit.name());
    }

    private static void tell(ServerPlayer player, ChatFormatting color, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withStyle(color), true);
    }
}
