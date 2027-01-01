package com.projectnemesis.squad;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.hunt.Spots;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * All treasures of a world. They cannot get lost: whoever carries one drops it when he dies, and after a while it is back
 * at its place.
 */
public final class Treasures {
    public static final int MOST = 16;
    /** Marks the floating copy of the block, so none of them stays behind after a crash. */
    private static final String FLOATING = ProjectNemesis.MOD_ID + "_treasure";
    /** This close he can work on it. */
    public static final double REACH = 2.6;
    /** Ticks a thief needs. */
    private static final int WORK = 60;
    private static final int LIES_FOR = 20 * 30;
    private static final double TOUCH = 1.6;
    private static final double AT_BASE = 3.5;

    private final MinecraftServer server;
    private final Squads squads;
    private final List<Treasure> treasures = new ArrayList<>();

    Treasures(MinecraftServer server, Squads squads) {
        this.server = server;
        this.squads = squads;
    }

    public List<Treasure> all() {
        return Collections.unmodifiableList(this.treasures);
    }

    @Nullable
    public Treasure byId(@Nullable UUID id) {
        return this.treasures.stream().filter(treasure -> treasure.id().equals(id)).findFirst().orElse(null);
    }

    @Nullable
    public Treasure at(ServerLevel level, BlockPos pos) {
        for (Treasure treasure : this.treasures) {
            if (treasure.state == Treasure.State.HOME && treasure.home.pos().equals(pos) && treasure.home.dimension() == level.dimension()) {
                return treasure;
            }
        }
        return null;
    }

    /** Where they stand in this dimension. */
    public Set<BlockPos> places(ServerLevel level) {
        if (this.treasures.isEmpty()) {
            return Set.of();
        }
        Set<BlockPos> places = new HashSet<>();
        for (Treasure treasure : this.treasures) {
            if (treasure.state == Treasure.State.HOME && treasure.home.dimension() == level.dimension()) {
                places.add(treasure.home.pos());
            }
        }
        return places;
    }

    /** The one an order is about, or the closest that fits. */
    @Nullable
    public Treasure nearest(Entity to, Predicate<Treasure> which) {
        return this.treasures.stream().filter(which).min(Comparator.comparingDouble(treasure -> {
            Vec3 place = this.position(treasure);
            return this.level(treasure) == to.level() && place != null ? place.distanceToSqr(to.position()) : 1.0E12;
        })).orElse(null);
    }

    /** Where it is at the moment. */
    @Nullable
    public Vec3 position(Treasure treasure) {
        return switch (treasure.state) {
            case HOME -> Vec3.atCenterOf(treasure.home.pos());
            case DROPPED -> treasure.spot;
            case CARRIED -> {
                LivingEntity carrier = this.squads.find(treasure.carrier);
                yield carrier == null ? null : carrier.position();
            }
        };
    }

    @Nullable
    public ServerLevel level(Treasure treasure) {
        return switch (treasure.state) {
            case HOME -> this.server.getLevel(treasure.home.dimension());
            case DROPPED -> treasure.lies == null ? null : this.server.getLevel(treasure.lies.dimension());
            case CARRIED -> {
                LivingEntity carrier = this.squads.find(treasure.carrier);
                yield carrier != null && carrier.level() instanceof ServerLevel level ? level : null;
            }
        };
    }

    // ------------------------------------------------------------------ Marking

    /** @return null if this block can be a treasure, otherwise the reason why not */
    @Nullable
    public Component objection(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.getDestroySpeed(level, pos) < 0.0F) {
            return Component.translatable("message.projectnemesis.treasure.impossible");
        }
        boolean half = state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) || state.hasProperty(BlockStateProperties.BED_PART)
                || state.hasProperty(BlockStateProperties.CHEST_TYPE) && state.getValue(BlockStateProperties.CHEST_TYPE) != ChestType.SINGLE;
        if (half) {
            return Component.translatable("message.projectnemesis.treasure.half");
        }
        return this.treasures.size() >= MOST ? Component.translatable("message.projectnemesis.treasure.too_many", MOST) : null;
    }

    /** @param squad the team it belongs to, or null */
    public Treasure mark(ServerLevel level, BlockPos pos, @Nullable ServerPlayer by, @Nullable Squad squad) {
        Treasure treasure = new Treasure(UUID.randomUUID(), by == null ? null : by.getUUID(), GlobalPos.of(level.dimension(), pos.immutable()), level.getBlockState(pos));
        treasure.squad = squad == null ? 0 : squad.id();
        this.treasures.add(treasure);
        this.sparkle(level, Vec3.atCenterOf(pos));
        this.squads.changed();
        return treasure;
    }

    /** From now on it is an ordinary block again. If it is on its way, it comes home first. */
    public void unmark(Treasure treasure) {
        this.bringHome(treasure);
        this.treasures.remove(treasure);
        this.squads.changed();
    }

    public void give(Treasure treasure, @Nullable Squad squad) {
        treasure.squad = squad == null ? 0 : squad.id();
        treasure.keeper = null;
        this.squads.changed();
    }

    // ------------------------------------------------------------------ Sides

    /** Whether somebody belongs to those who watch over it. */
    public boolean protects(LivingEntity who, Treasure treasure) {
        Squad his = this.squads.ofAnyone(who);
        int squad = his == null ? 0 : his.id();
        if (squad != 0 && squad == treasure.squad || who.getUUID().equals(treasure.keeper)) {
            return true;
        }
        Match match = this.squads.match();
        if (squad != 0 && match != null && match.watchesOver(squad, treasure)) {
            return true;
        }
        Order order = who instanceof NemesisPlayer nemesis ? this.squads.orderOf(nemesis.rival()) : his == null ? null : his.order();
        if (order == null || order.duty() != Duty.PROTECT) {
            return false;
        }
        if (order.target() != null) {
            return order.isAbout(treasure.id());
        }
        // "Any of them" does not mean those of the other teams, unless there is nothing else
        return treasure.squad == 0 || this.treasures.stream().allMatch(other -> other.squad != 0 && other.squad != squad);
    }

    /**
     * Something of his own team that is not at its place at the moment. As long as this is the case, whatever they steal in a
     * game does not count. Null if everything is fine.
     */
    @Nullable
    public Treasure missing(LivingEntity who) {
        Squad squad = this.squads.ofAnyone(who);
        return squad == null ? null : this.treasures.stream().filter(treasure -> treasure.squad == squad.id() && treasure.state != Treasure.State.HOME).findFirst().orElse(null);
    }

    /** Whether a carrier could finish now. Without a game everybody takes what he can get. */
    public boolean counts(LivingEntity carrier) {
        Match match = this.squads.match();
        return match == null || !match.plays(carrier.getUUID()) || this.missing(carrier) == null;
    }

    /** Whether somebody is on the side of the last thief. */
    private boolean isThief(LivingEntity who, Treasure treasure) {
        if (who.getUUID().equals(treasure.thief)) {
            return true;
        }
        Squad squad = this.squads.ofAnyone(who);
        return squad != null && squad.id() == treasure.thiefSquad;
    }

    private boolean mayTakePart(LivingEntity who) {
        return who.isAlive() && !(who instanceof ServerPlayer player && (player.isCreative() || player.isSpectator()))
                && !(who instanceof NemesisPlayer nemesis && !this.squads.awake(nemesis.rival()));
    }

    /** Where a carrier has to go: to the base of his team, to their own treasure, or in a game to where he has started. Null if he only has to get far away. */
    @Nullable
    public GlobalPos goal(LivingEntity carrier, Treasure treasure) {
        Squad squad = this.squads.ofAnyone(carrier);
        if (squad == null) {
            return null;
        }
        if (squad.base() != null && farEnough(squad.base(), treasure)) {
            return squad.base();
        }
        GlobalPos own = this.treasures.stream().filter(other -> other.squad == squad.id() && other != treasure).map(Treasure::home)
                .filter(home -> farEnough(home, treasure)).findFirst().orElse(null);
        if (own != null) {
            return own;
        }
        Match match = this.squads.match();
        GlobalPos start = match == null ? null : match.startOf(carrier.getUUID());
        return start != null && farEnough(start, treasure) ? start : null;
    }

    private static boolean farEnough(GlobalPos place, Treasure treasure) {
        return place.dimension() != treasure.home.dimension() || !place.pos().closerThan(treasure.home.pos(), 6.0);
    }

    // ------------------------------------------------------------------ Stealing

    /** A Nemesis works on it for one tick. Several of them are not faster, and as long as a guard stands next to it nobody gets anywhere. */
    public void work(Treasure treasure, NemesisPlayer thief) {
        int now = this.server.getTickCount();
        // Nobody gets anywhere while somebody hits him
        if (treasure.state != Treasure.State.HOME || treasure.workedAt == now || thief.hurtTime > 0 || this.guarded(treasure, thief)) {
            return;
        }
        treasure.work = now - treasure.workedAt > 40 ? 1 : treasure.work + 1;
        treasure.workedAt = now;
        BlockPos pos = treasure.home.pos();
        thief.serverLevel().destroyBlockProgress(thief.getId(), pos, Math.min(9, treasure.work * 10 / WORK));
        if (treasure.work >= WORK) {
            thief.serverLevel().destroyBlockProgress(thief.getId(), pos, -1);
            this.take(treasure, thief);
        }
    }

    private boolean guarded(Treasure treasure, LivingEntity thief) {
        Vec3 center = Vec3.atCenterOf(treasure.home.pos());
        return thief.level().players().stream().anyMatch(other -> other != thief && this.mayTakePart(other)
                && other.position().distanceToSqr(center) < REACH * REACH && this.protects(other, treasure));
    }

    /** A player wants to break the block. @return false if it stays an ordinary block and simply breaks */
    public boolean broken(Treasure treasure, ServerPlayer player) {
        if (player.isCreative()) {
            this.treasures.remove(treasure);
            this.squads.changed();
            player.displayClientMessage(Component.translatable("message.projectnemesis.treasure.unmarked").withStyle(ChatFormatting.YELLOW), true);
            return false;
        }
        if (this.protects(player, treasure)) {
            player.displayClientMessage(Component.translatable("message.projectnemesis.treasure.own").withStyle(ChatFormatting.RED), true);
        } else {
            this.take(treasure, player);
        }
        return true;
    }

    private void take(Treasure treasure, LivingEntity thief) {
        ServerLevel level = (ServerLevel) thief.level();
        if (treasure.state == Treasure.State.HOME) {
            BlockPos pos = treasure.home.pos();
            BlockEntity inside = level.getBlockEntity(pos);
            treasure.contents = inside == null ? null : inside.saveWithoutMetadata();
            // Without this a chest would throw everything on the ground
            level.removeBlockEntity(pos);
            level.levelEvent(2001, pos, Block.getId(treasure.block));
            level.removeBlock(pos, false);
        }
        this.removeDisplay(treasure);
        Squad squad = this.squads.ofAnyone(thief);
        treasure.state = Treasure.State.CARRIED;
        treasure.carrier = thief.getUUID();
        treasure.thief = thief.getUUID();
        treasure.thiefSquad = squad == null ? 0 : squad.id();
        treasure.work = 0;
        treasure.lies = null;
        this.squads.captain().hurry();
        this.tell("taken", ChatFormatting.GOLD, thief.getDisplayName(), treasure.name());
        level.playSound(null, thief.blockPosition(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.PLAYERS, 1.5F, 0.7F);
        if (thief instanceof ServerPlayer player && !(player instanceof NemesisPlayer)) {
            GlobalPos goal = this.goal(player, treasure);
            player.displayClientMessage(goal == null ? Component.translatable("message.projectnemesis.treasure.run_away", NemesisConfig.TREASURE_DISTANCE.get())
                    : Component.translatable("message.projectnemesis.treasure.run_home", goal.pos().toShortString()), true);
        }
        this.squads.changed();
    }

    private void drop(Treasure treasure, ServerLevel level, Vec3 place) {
        this.removeDisplay(treasure);
        treasure.state = Treasure.State.DROPPED;
        treasure.carrier = null;
        BlockPos pos = BlockPos.containing(place);
        for (int i = 0; i < 24 && pos.getY() > level.getMinBuildHeight() && level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty(); i++) {
            pos = pos.below();
        }
        treasure.spot = new Vec3(place.x, pos.getY(), place.z);
        treasure.lies = GlobalPos.of(level.dimension(), pos);
        treasure.lyingFor = pos.getY() <= level.getMinBuildHeight() ? LIES_FOR : 0;
        this.squads.captain().hurry();
        this.tell("dropped", ChatFormatting.YELLOW, treasure.name());
        this.squads.changed();
    }

    /** Puts the block back where it belongs, with everything in it. */
    void bringHome(Treasure treasure) {
        this.removeDisplay(treasure);
        if (treasure.state == Treasure.State.HOME) {
            return;
        }
        this.unglow(treasure);
        ServerLevel level = this.server.getLevel(treasure.home.dimension());
        if (level != null) {
            this.place(level, treasure.home.pos(), treasure);
            this.sparkle(level, Vec3.atCenterOf(treasure.home.pos()));
        }
        treasure.state = Treasure.State.HOME;
        treasure.carrier = null;
        treasure.thief = null;
        treasure.thiefSquad = 0;
        treasure.lies = null;
        treasure.work = 0;
        this.squads.captain().hurry();
        this.squads.changed();
    }

    private void place(ServerLevel level, BlockPos pos, Treasure treasure) {
        BlockState there = level.getBlockState(pos);
        if (!there.isAir() && !there.canBeReplaced()) {
            level.destroyBlock(pos, true);
        }
        level.setBlock(pos, treasure.block, Block.UPDATE_ALL);
        BlockEntity inside = level.getBlockEntity(pos);
        if (inside != null && treasure.contents != null) {
            inside.load(treasure.contents);
            inside.setChanged();
            level.sendBlockUpdated(pos, treasure.block, treasure.block, Block.UPDATE_ALL);
        }
    }

    /** The thief has got away with it. In a game this is a point, otherwise the treasure has a new home from now on. */
    private void stolen(Treasure treasure, LivingEntity thief) {
        ServerLevel level = (ServerLevel) thief.level();
        Squad squad = this.squads.ofAnyone(thief);
        this.tell("stolen", ChatFormatting.GOLD, squad == null ? thief.getDisplayName() : squad.displayName(), treasure.name());
        level.playSound(null, thief.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1.0F, 1.0F);
        this.unglow(treasure);
        Match match = this.squads.match();
        if (match != null && match.stole(thief)) {
            this.bringHome(treasure);
            return;
        }
        this.removeDisplay(treasure);
        GlobalPos base = this.goal(thief, treasure);
        BlockPos spot = this.room(level, base != null ? base.pos() : thief.blockPosition());
        treasure.home = GlobalPos.of(level.dimension(), spot);
        this.place(level, spot, treasure);
        treasure.state = Treasure.State.HOME;
        treasure.carrier = null;
        treasure.squad = squad == null ? 0 : squad.id();
        treasure.keeper = squad == null ? thief.getUUID() : null;
        this.squads.captain().hurry();
        this.sparkle(level, Vec3.atCenterOf(spot));
        this.squads.changed();
    }

    /** A free place for the block, here or next to it, and never in the place of another treasure. */
    private BlockPos room(ServerLevel level, BlockPos wanted) {
        Set<BlockPos> taken = this.places(level);
        for (BlockPos spot : Spots.around(level, wanted, 4.0)) {
            if (!taken.contains(spot) && level.getBlockState(spot).canBeReplaced() && level.getEntitiesOfClass(LivingEntity.class, new AABB(spot)).isEmpty()) {
                return spot;
            }
        }
        BlockPos spot = wanted;
        for (int i = 0; i < 4 && !level.getBlockState(spot).canBeReplaced(); i++) {
            spot = spot.above();
        }
        return spot.immutable();
    }

    void died(LivingEntity victim) {
        for (Treasure treasure : this.treasures) {
            if (treasure.state == Treasure.State.CARRIED && victim.getUUID().equals(treasure.carrier)) {
                this.drop(treasure, (ServerLevel) victim.level(), victim.position());
            }
        }
    }

    // ------------------------------------------------------------------ Every tick

    void tick() {
        for (Treasure treasure : List.copyOf(this.treasures)) {
            switch (treasure.state) {
                case HOME -> this.watchOver(treasure);
                case CARRIED -> this.follow(treasure);
                case DROPPED -> this.lie(treasure);
            }
        }
    }

    /** Explosions, floods and other mods may destroy the block. A treasure comes back, but not what was inside. */
    private void watchOver(Treasure treasure) {
        if (this.server.getTickCount() % 20 != 0) {
            return;
        }
        ServerLevel level = this.server.getLevel(treasure.home.dimension());
        BlockPos pos = treasure.home.pos();
        if (level == null || !level.isLoaded(pos)) {
            return;
        }
        if (!level.getBlockState(pos).is(treasure.block.getBlock())) {
            treasure.contents = null;
            this.place(level, pos, treasure);
        }
        if (this.server.getTickCount() % 60 == 0) {
            Vec3 center = Vec3.atCenterOf(pos);
            level.sendParticles(ParticleTypes.WAX_ON, center.x, center.y, center.z, 4, 0.4, 0.4, 0.4, 0.0);
        }
    }

    private void follow(Treasure treasure) {
        LivingEntity carrier = this.squads.find(treasure.carrier);
        if (carrier == null || carrier.isRemoved()) {
            // He has left the game
            this.bringHome(treasure);
            this.tell("back", ChatFormatting.GREEN, treasure.name());
            return;
        }
        ServerLevel level = (ServerLevel) carrier.level();
        if (!this.mayTakePart(carrier)) {
            this.drop(treasure, level, carrier.position());
            return;
        }
        if (this.server.getTickCount() % 20 == 0) {
            // Everybody can see who has it
            carrier.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0, false, false));
        }
        if (this.display(treasure, level) == null) {
            Entity shown = this.show(treasure, level, carrier.position(), 0.75F);
            if (shown != null && shown.startRiding(carrier, true) && carrier instanceof ServerPlayer player) {
                // The game does not tell a player what sits on his own head
                player.connection.send(new ClientboundSetPassengersPacket(player));
            }
        }
        GlobalPos goal = this.goal(carrier, treasure);
        boolean home = goal == null ? treasure.farFromHome(GlobalPos.of(level.dimension(), carrier.blockPosition()), NemesisConfig.TREASURE_DISTANCE.get()) && carrier.onGround()
                : goal.dimension() == level.dimension() && goal.pos().closerToCenterThan(carrier.position(), AT_BASE);
        if (home && this.counts(carrier)) {
            this.stolen(treasure, carrier);
        } else if (home && this.server.getTickCount() % 40 == 0 && carrier instanceof ServerPlayer player) {
            player.displayClientMessage(Component.translatable("message.projectnemesis.treasure.own_first").withStyle(ChatFormatting.YELLOW), true);
        }
    }

    private void lie(Treasure treasure) {
        ServerLevel level = treasure.lies == null ? null : this.server.getLevel(treasure.lies.dimension());
        if (level == null || ++treasure.lyingFor > LIES_FOR) {
            this.bringHome(treasure);
            this.tell("back", ChatFormatting.GREEN, treasure.name());
            return;
        }
        if (this.display(treasure, level) == null) {
            this.show(treasure, level, treasure.spot, 0.15F);
        }
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceToSqr(treasure.spot) < TOUCH * TOUCH && this.mayTakePart(player) && treasure.lyingFor > 10) {
                if (this.isThief(player, treasure) && !this.protects(player, treasure)) {
                    this.take(treasure, player);
                } else {
                    this.bringHome(treasure);
                    this.tell("returned", ChatFormatting.GREEN, player.getDisplayName(), treasure.name());
                }
                return;
            }
        }
    }

    // ------------------------------------------------------------------ What everybody sees

    private void tell(String key, ChatFormatting color, Object... args) {
        this.server.getPlayerList().broadcastSystemMessage(Component.translatable("message.projectnemesis.treasure." + key, args).withStyle(color), false);
    }

    private void sparkle(ServerLevel level, Vec3 at) {
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, at.x, at.y, at.z, 20, 0.6, 0.6, 0.6, 0.0);
    }

    private void unglow(Treasure treasure) {
        LivingEntity carrier = this.squads.find(treasure.carrier);
        if (carrier != null) {
            carrier.removeEffect(MobEffects.GLOWING);
        }
    }

    @Nullable
    private Entity display(Treasure treasure, ServerLevel level) {
        Entity shown = treasure.display == null ? null : level.getEntity(treasure.display);
        return shown == null || shown.isRemoved() || treasure.state == Treasure.State.CARRIED && !shown.isPassenger() ? null : shown;
    }

    /** A small copy of the block, floating at this height. */
    @Nullable
    private Entity show(Treasure treasure, ServerLevel level, Vec3 at, float height) {
        this.removeDisplay(treasure);
        Display.BlockDisplay display = EntityType.BLOCK_DISPLAY.create(level);
        if (display == null) {
            return null;
        }
        CompoundTag tag = display.saveWithoutId(new CompoundTag());
        tag.put("block_state", NbtUtils.writeBlockState(treasure.block));
        CompoundTag shape = new CompoundTag();
        shape.put("translation", floats(-0.25F, height, -0.25F));
        shape.put("scale", floats(0.5F, 0.5F, 0.5F));
        shape.put("left_rotation", floats(0.0F, 0.0F, 0.0F, 1.0F));
        shape.put("right_rotation", floats(0.0F, 0.0F, 0.0F, 1.0F));
        tag.put("transformation", shape);
        tag.putBoolean("Glowing", true);
        tag.putInt("glow_color_override", 0xFFD700);
        display.load(tag);
        display.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        display.addTag(FLOATING);
        level.addFreshEntity(display);
        treasure.display = display.getUUID();
        return display;
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float value : values) {
            list.add(FloatTag.valueOf(value));
        }
        return list;
    }

    private void removeDisplay(Treasure treasure) {
        if (treasure.display == null) {
            return;
        }
        for (ServerLevel level : this.server.getAllLevels()) {
            Entity shown = level.getEntity(treasure.display);
            if (shown != null) {
                shown.discard();
            }
        }
        treasure.display = null;
    }

    /** One that was saved with the world, although it should only be there while somebody carries the treasure. */
    public static boolean isLeftover(Entity entity) {
        return entity instanceof Display && entity.getTags().contains(FLOATING);
    }

    void stop() {
        for (Treasure treasure : this.treasures) {
            this.bringHome(treasure);
        }
    }

    // ------------------------------------------------------------------ Saving

    ListTag save() {
        ListTag list = new ListTag();
        this.treasures.forEach(treasure -> list.add(treasure.save()));
        return list;
    }

    void load(ListTag list) {
        for (Tag entry : list) {
            try {
                Treasure treasure = Treasure.load((CompoundTag) entry);
                if (treasure != null) {
                    this.treasures.add(treasure);
                }
            } catch (RuntimeException e) {
                ProjectNemesis.LOGGER.error("Skipping a damaged treasure", e);
            }
        }
    }
}
