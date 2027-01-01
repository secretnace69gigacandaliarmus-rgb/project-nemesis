package com.projectnemesis.networking;

import com.projectnemesis.body.Legs;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.client.director.DirectorClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client, every tick for whoever looks through his eyes: everything a player sees on his own screen, and which keys
 * he presses.
 *
 * @param keys   see {@link Legs}
 * @param target whom he has in mind, the number of an entity, or -1
 * @param chance how sure he is to win this fight, below zero if there is none
 * @param belt   the nine things in his hotbar and the one in his second hand, null if nothing has changed
 */
public record WatchPacket(int keys, int selected, float health, float most, float extra, int food, int air, int target, float chance, @Nullable List<ItemStack> belt) {
    /** What this client knows already. */
    public static final class Memory {
        private List<ItemStack> belt = List.of();

        public void clear() {
            this.belt = List.of();
        }
    }

    public static WatchPacket of(NemesisPlayer body, Memory memory) {
        Inventory inventory = body.getInventory();
        List<ItemStack> belt = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            belt.add(inventory.getItem(i));
        }
        belt.add(body.getOffhandItem());
        boolean same = memory.belt.size() == belt.size();
        for (int i = 0; same && i < belt.size(); i++) {
            same = ItemStack.matches(belt.get(i), memory.belt.get(i));
        }
        if (!same) {
            memory.belt = belt.stream().map(ItemStack::copy).toList();
        }
        LivingEntity target = body.nemesisBrain().target() != null ? body.nemesisBrain().target() : body.nemesisBrain().prey();
        int keys = body.legs().keys() | (body.swinging && body.swingingArm == InteractionHand.MAIN_HAND && body.swingTime < 3 ? Legs.ATTACK : 0) | (body.isUsingItem() ? Legs.USE : 0);
        return new WatchPacket(keys, inventory.selected, body.getHealth(), body.getMaxHealth(), body.getAbsorptionAmount(), body.getFoodData().getFoodLevel(), body.getAirSupply(),
                target == null ? -1 : target.getId(), body.nemesisBrain().isFighting() ? body.nemesisBrain().expectation() : -1.0F, same ? null : memory.belt);
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(this.keys);
        buffer.writeByte(this.selected);
        buffer.writeFloat(this.health);
        buffer.writeFloat(this.most);
        buffer.writeFloat(this.extra);
        buffer.writeByte(this.food);
        buffer.writeShort(this.air);
        buffer.writeVarInt(this.target);
        buffer.writeFloat(this.chance);
        buffer.writeNullable(this.belt, (out, belt) -> out.writeCollection(belt, FriendlyByteBuf::writeItem));
    }

    public static WatchPacket decode(FriendlyByteBuf buffer) {
        return new WatchPacket(buffer.readVarInt(), buffer.readByte(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readByte(), buffer.readShort(),
                buffer.readVarInt(), buffer.readFloat(), buffer.readNullable(in -> in.readList(FriendlyByteBuf::readItem)));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> DirectorClient.receive(this));
    }
}
