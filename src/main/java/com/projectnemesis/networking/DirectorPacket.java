package com.projectnemesis.networking;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.customization.CommanderItem;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.director.Directors;
import com.projectnemesis.hunt.Spots;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.rival.Physique;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Route;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.Supplier;

/** Client to server: something was done in director mode. Orders, teams and games go the same way as from the commander tool. */
public record DirectorPacket(Action action, CompoundTag data) {
    public enum Action {
        /** In if he is outside, out if he is inside. */
        TOGGLE,
        LEAVE,
        /** Look through the eyes of this one, or of nobody. */
        WATCH,
        /** Bring me to him. */
        FLY_TO,
        /** A new one, right here. */
        PLACE,
        /** This one, right here. */
        PUT,
        ROUTE,
        PHYSIQUE,
        VITALS,
        CHARACTER,
        TREASURE,
        BASE
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeEnum(this.action);
        buffer.writeNbt(this.data);
    }

    public static DirectorPacket decode(FriendlyByteBuf buffer) {
        Action action = buffer.readEnum(Action.class);
        CompoundTag tag = buffer.readNbt();
        return new DirectorPacket(action, tag == null ? new CompoundTag() : tag);
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        if (player != null) {
            this.carryOut(player);
        }
    }

    /** Does what this player has asked for, if he may ask for it. */
    public void carryOut(ServerPlayer player) {
        Rivals rivals = Rivals.get(player.server);
        Directors directors = rivals.directors();
        if (this.action == Action.LEAVE || this.action == Action.TOGGLE && directors.directs(player)) {
            if (directors.directs(player)) {
                directors.leave(player);
            }
            return;
        }
        if (!GearMenu.mayEdit(player)) {
            CommanderItem.refuse(player);
            return;
        }
        if (this.action == Action.TOGGLE) {
            directors.enter(player);
            ModNetwork.sendToPlayer(player, CommanderPacket.refresh(player));
            return;
        }
        Rival rival = this.data.hasUUID("Nemesis") ? rivals.byId(this.data.getUUID("Nemesis")) : null;
        BlockPos pos = this.data.contains("Pos") ? this.place(player.serverLevel()) : null;
        switch (this.action) {
            case WATCH -> directors.watch(player, rival == null ? null : rival.id());
            case PLACE -> {
                if (pos != null) {
                    this.placeNew(player, rivals, pos);
                }
            }
            case TREASURE -> {
                if (pos != null) {
                    this.treasure(player, rivals.squads(), pos);
                }
            }
            case BASE -> {
                Squad squad = rivals.squads().byId(this.data.getInt("Team"));
                if (squad != null) {
                    rivals.squads().base(squad, pos == null ? null : GlobalPos.of(player.level().dimension(), pos));
                }
            }
            default -> {
                if (rival != null) {
                    this.change(player, rivals, rival, pos);
                }
            }
        }
        if (this.action != Action.WATCH && this.action != Action.FLY_TO) {
            ModNetwork.sendToPlayer(player, CommanderPacket.refresh(player));
        }
    }

    /** Only places inside of the world, and only land that is there already. */
    @Nullable
    private BlockPos place(ServerLevel level) {
        BlockPos pos = BlockPos.of(this.data.getLong("Pos"));
        return Level.isInSpawnableBounds(pos) && level.isLoaded(pos) ? pos : null;
    }

    private void change(ServerPlayer player, Rivals rivals, Rival rival, @Nullable BlockPos pos) {
        NemesisPlayer body = rivals.body(rival);
        switch (this.action) {
            case FLY_TO -> {
                if (body != null) {
                    rivals.directors().flyTo(player, body);
                }
            }
            case PUT -> {
                if (pos != null && rivals.call(rival, player.serverLevel(), Spots.footing(player.level(), pos)) == null) {
                    tell(player, "message.projectnemesis.not_now");
                }
            }
            case ROUTE -> {
                Route route = this.data.contains("Route") ? Route.load(this.data.getCompound("Route")) : null;
                boolean good = route == null || route.points().stream().allMatch(Level::isInSpawnableBounds);
                rival.setRoute(good ? route : null, this.data.getInt("Step"));
                if (body != null) {
                    body.nemesisBrain().hunter().navigator().startOver();
                }
                rivals.squads().changed();
            }
            case PHYSIQUE -> rivals.shape(rival, Physique.load(this.data.getCompound("Physique")));
            case VITALS -> {
                if (body != null && body.isAlive()) {
                    if (this.data.contains("Health") && Float.isFinite(this.data.getFloat("Health"))) {
                        body.setHealth(Mth.clamp(this.data.getFloat("Health"), 0.5F, body.getMaxHealth()));
                    }
                    if (this.data.contains("Food")) {
                        body.getFoodData().setFoodLevel(Mth.clamp(this.data.getInt("Food"), 0, 20));
                    }
                }
            }
            case CHARACTER -> {
                rival.setPersonality(Personality.byName(this.data.getString("Character")));
                rivals.setDirty();
            }
            default -> { }
        }
    }

    private void placeNew(ServerPlayer player, Rivals rivals, BlockPos pos) {
        Squads squads = rivals.squads();
        NemesisPlayer body = rivals.place(player.serverLevel(), Spots.footing(player.level(), pos));
        if (body == null) {
            tell(player, "message.projectnemesis.too_many");
            return;
        }
        body.setYRot(player.getYRot() + 180.0F);
        squads.join(body.rival(), squads.byId(this.data.getInt("Team")));
        GearKit kit = Kits.get().byName(this.data.getString("Kit"));
        squads.equip(Group.of(body.rival()), kit == null ? null : GearChoice.of(kit));
        if (this.data.getBoolean("Asleep")) {
            squads.wake(Group.of(body.rival()), false);
        } else if (!body.rival().awake()) {
            squads.wake(Group.of(body.rival()), true);
        }
    }

    /** Makes a block a treasure, or an ordinary block again. */
    private void treasure(ServerPlayer player, Squads squads, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        Squad squad = squads.byId(this.data.getInt("Team"));
        Treasure there = squads.treasures().at(level, pos);
        if (there != null) {
            squads.treasures().unmark(there);
            return;
        }
        Component objection = squads.treasures().objection(level, pos);
        if (objection != null) {
            player.displayClientMessage(objection.copy().withStyle(ChatFormatting.RED), true);
            return;
        }
        squads.treasures().mark(level, pos, player, squad);
    }

    private static void tell(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.RED), true);
    }

    /** Something about one of them. */
    public static CompoundTag about(UUID nemesis) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Nemesis", nemesis);
        return tag;
    }
}
