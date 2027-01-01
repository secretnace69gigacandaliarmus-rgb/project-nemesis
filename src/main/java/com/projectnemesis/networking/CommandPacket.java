package com.projectnemesis.networking;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.customization.CommanderItem;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.hunt.Spots;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.Supplier;

/** Client to server: something was clicked in the screen of the commander tool. */
public record CommandPacket(Action action, CompoundTag data) {
    public enum Action {
        /** Open the screen, for example with the key. */
        OPEN,
        /** Sent again and again while the screen is open. */
        REFRESH,
        ORDER,
        /** Forget the order that was only for one of them. */
        FOLLOW,
        WAKE,
        EQUIP,
        JOIN,
        NEW_TEAM,
        REMOVE_TEAM,
        RENAME,
        PAINT,
        BASE,
        SPLIT,
        SUMMON,
        CALL,
        SEND_AWAY,
        EDIT,
        UNMARK,
        GIVE_TREASURE,
        START,
        STOP,
        /** Whom clicks with the tool are meant for. */
        CHOOSE,
        KIT_NEW,
        KIT_EDIT,
        KIT_COPY,
        KIT_DELETE,
        /** What one of them has with him right now. */
        INVENTORY
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeEnum(this.action);
        buffer.writeNbt(this.data);
    }

    public static CommandPacket decode(FriendlyByteBuf buffer) {
        Action action = buffer.readEnum(Action.class);
        CompoundTag tag = buffer.readNbt();
        return new CommandPacket(action, tag == null ? new CompoundTag() : tag);
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        if (player != null) {
            this.carryOut(player);
        }
    }

    /** Does what this player has asked for, if he may ask for it. */
    public void carryOut(ServerPlayer player) {
        if (!CommanderItem.mayCommand(player)) {
            if (this.action != Action.REFRESH) {
                CommanderItem.refuse(player);
            }
            return;
        }
        if (this.action == Action.OPEN) {
            ModNetwork.sendToPlayer(player, CommanderPacket.open(player, CommanderItem.groupOf(player)));
            return;
        }
        this.carryOut(player, Squads.get(player.server));
        if (this.action != Action.EDIT && this.action != Action.KIT_NEW && this.action != Action.KIT_EDIT && this.action != Action.INVENTORY) {
            ModNetwork.sendToPlayer(player, CommanderPacket.refresh(player));
        }
    }

    private void carryOut(ServerPlayer player, Squads squads) {
        Rivals rivals = squads.rivals();
        Group group = Group.read(this.data.getString("Group"));
        Squad squad = squads.byId(this.data.getInt("Team"));
        Rival rival = this.data.hasUUID("Nemesis") ? rivals.byId(this.data.getUUID("Nemesis")) : null;
        switch (this.action) {
            case ORDER -> this.order(player, squads, group);
            case WAKE -> squads.wake(group, this.data.getBoolean("On"));
            case EQUIP -> this.equip(player, squads, group);
            case KIT_NEW, KIT_EDIT, KIT_COPY, KIT_DELETE, INVENTORY -> {
                if (GearMenu.mayEdit(player)) {
                    this.kits(player, rivals, rival);
                } else {
                    CommanderItem.refuse(player);
                }
            }
            case JOIN -> {
                if (rival != null) {
                    squads.join(rival, squad);
                } else if (this.data.hasUUID("Player")) {
                    ServerPlayer other = player.server.getPlayerList().getPlayer(this.data.getUUID("Player"));
                    if (other != null && !(other instanceof NemesisPlayer)) {
                        squads.join(other, squad);
                    } else {
                        squads.leave(this.data.getUUID("Player"));
                    }
                }
            }
            case NEW_TEAM -> {
                if (squads.create() == null) {
                    tell(player, "message.projectnemesis.team.too_many", ChatFormatting.RED, Squad.COLORS.size());
                }
            }
            case SPLIT -> squads.split(Math.max(2, Math.min(Squad.COLORS.size(), this.data.getInt("Count"))));
            case SUMMON -> this.summon(player, squads, squad);
            case STOP -> squads.stopMatch();
            case START -> {
                Component problem = Match.start(squads, Match.Rules.load(this.data.getCompound("Rules")), player);
                if (problem != null) {
                    player.sendSystemMessage(problem.copy().withStyle(ChatFormatting.RED));
                }
            }
            case CHOOSE -> CommanderItem.choose(player, group);
            case UNMARK, GIVE_TREASURE -> {
                Treasure treasure = this.data.hasUUID("Treasure") ? squads.treasures().byId(this.data.getUUID("Treasure")) : null;
                if (treasure != null && this.action == Action.UNMARK) {
                    squads.treasures().unmark(treasure);
                } else if (treasure != null) {
                    squads.treasures().give(treasure, squad);
                }
            }
            case REMOVE_TEAM, RENAME, PAINT, BASE -> {
                if (squad != null) {
                    this.change(player, squads, squad);
                }
            }
            case FOLLOW -> {
                if (rival != null) {
                    rival.order(null);
                    squads.changed();
                }
            }
            case CALL, SEND_AWAY, EDIT -> {
                if (rival != null) {
                    this.care(player, rivals, rival);
                }
            }
            case OPEN, REFRESH -> { }
        }
    }

    /** @see GearChoice */
    private void equip(ServerPlayer player, Squads squads, Group group) {
        if (this.data.getBoolean("LikeTeam")) {
            squads.equip(group, null);
            return;
        }
        Loadout loadout = Loadout.byName(this.data.getString("Loadout"));
        GearKit kit = loadout == Loadout.KIT ? Kits.get().byName(this.data.getString("Kit")) : null;
        if (loadout == Loadout.KIT && kit == null) {
            tell(player, "message.projectnemesis.kit.none", ChatFormatting.RED);
            return;
        }
        squads.equip(group, kit != null ? GearChoice.of(kit) : loadout == Loadout.LIKE_ME ? new GearChoice(loadout, "", StarterGear.like(player)) : GearChoice.of(loadout));
    }

    private void kits(ServerPlayer player, Rivals rivals, @Nullable Rival rival) {
        Kits kits = Kits.get();
        GearKit kit = kits.byName(this.data.getString("Kit"));
        switch (this.action) {
            case KIT_NEW -> ModNetwork.sendToPlayer(player, new GearPacket(kits.freeName("Kit"), false, null, new ListTag()));
            case KIT_EDIT -> {
                if (kit != null) {
                    ModNetwork.sendToPlayer(player, new GearPacket(kit.name(), true, null, kit.items()));
                }
            }
            case KIT_COPY -> {
                if (kit != null && !kits.put(new GearKit(kits.freeName(kit.name()), kit.items().copy()))) {
                    tell(player, "message.projectnemesis.kit.too_many", ChatFormatting.RED, Kits.MOST);
                }
            }
            case KIT_DELETE -> {
                if (kit != null) {
                    kits.remove(kit.name());
                }
            }
            case INVENTORY -> {
                NemesisPlayer body = rival == null ? null : rivals.body(rival);
                if (body != null) {
                    ModNetwork.sendToPlayer(player, new GearPacket(rival.name(), true, rival.id(), StarterGear.capture(body.getInventory())));
                } else {
                    tell(player, "message.projectnemesis.not_now", ChatFormatting.RED);
                }
            }
            default -> { }
        }
    }

    private void order(ServerPlayer player, Squads squads, Group group) {
        Duty duty = Duty.byName(this.data.getString("Duty"));
        UUID target = this.data.hasUUID("Target") ? this.data.getUUID("Target") : null;
        Order order = complete(player, squads, duty, target);
        if (order == null) {
            tell(player, "message.projectnemesis.order.no_target", ChatFormatting.RED);
            return;
        }
        squads.command(group, order);
    }

    /** Adds what is missing: the name of the target, and the place for those who stay where they are. */
    @Nullable
    public static Order complete(ServerPlayer player, Squads squads, Duty duty, @Nullable UUID target) {
        if (duty == Duty.GUARD && target == null) {
            target = player.getUUID();
        }
        if (target == null) {
            return duty == Duty.ATTACK ? null : Order.of(duty);
        }
        if (duty == Duty.TREASURES) {
            return Order.of(duty);
        }
        if (duty.aboutTreasure()) {
            Treasure treasure = squads.treasures().byId(target);
            return treasure == null ? null : Order.about(duty, target, treasure.name().getString());
        }
        LivingEntity being = squads.find(target);
        return being == null ? null : Order.about(duty, being);
    }

    private void summon(ServerPlayer player, Squads squads, @Nullable Squad squad) {
        Vec3 look = player.getLookAngle().multiply(1.0, 0.0, 1.0);
        Vec3 ahead = player.position().add(look.lengthSqr() < 1.0E-3 ? new Vec3(3.0, 0.0, 0.0) : look.normalize().scale(4.0));
        BlockPos spot = Rivals.placeNear(player.serverLevel(), BlockPos.containing(ahead), player.getRandom(), 2);
        NemesisPlayer body = squads.rivals().summon(player.serverLevel(), Spots.footing(player.level(), spot), player);
        if (body == null) {
            tell(player, "message.projectnemesis.too_many", ChatFormatting.RED);
        } else if (squad != null) {
            squads.join(body.rival(), squad);
            squads.rivals().equip(body);
        }
    }

    private void change(ServerPlayer player, Squads squads, Squad squad) {
        switch (this.action) {
            case REMOVE_TEAM -> squads.remove(squad);
            case RENAME -> squads.rename(squad, net.minecraft.SharedConstants.filterText(this.data.getString("Name")));
            case PAINT -> {
                ChatFormatting color = ChatFormatting.getByName(this.data.getString("Color"));
                if (color != null) {
                    squads.paint(squad, color);
                }
            }
            case BASE -> squads.base(squad, this.data.getBoolean("Remove") ? null : GlobalPos.of(player.level().dimension(), player.blockPosition()));
            default -> { }
        }
    }

    private void care(ServerPlayer player, Rivals rivals, Rival rival) {
        switch (this.action) {
            case CALL -> {
                BlockPos spot = Rivals.placeNear(player.serverLevel(), player.blockPosition(), player.getRandom(), 3);
                if (rivals.call(rival, player.serverLevel(), Spots.footing(player.level(), spot)) == null) {
                    tell(player, "message.projectnemesis.not_now", ChatFormatting.RED);
                }
            }
            case SEND_AWAY -> rivals.dismiss(rival);
            case EDIT -> {
                if (GearMenu.mayEdit(player)) {
                    ModNetwork.sendToPlayer(player, OpenEditorPacket.of(rival, player.server));
                } else {
                    CommanderItem.refuse(player);
                }
            }
            default -> { }
        }
    }

    private static void tell(ServerPlayer player, String key, ChatFormatting color, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withStyle(color), true);
    }
}
