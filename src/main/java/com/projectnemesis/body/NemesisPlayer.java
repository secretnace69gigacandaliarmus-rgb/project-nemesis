package com.projectnemesis.body;

import com.mojang.authlib.GameProfile;
import com.projectnemesis.brain.NemesisBrain;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.ITeleporter;

import javax.annotation.Nullable;

/**
 * The body of Nemesis: a real player on the server, only without a computer behind him. Size, speed, health, hunger,
 * reach, sounds and every rule are those of a player, because he is one. What a client would normally do, pressing keys and
 * moving the mouse, is done by {@link Legs} and {@link Hands}, and the {@link NemesisBrain} decides what to press.
 */
public class NemesisPlayer extends ServerPlayer {
    private static final byte ALL_SKIN_LAYERS = 0x7F;

    private final Rival rival;
    private final Legs legs = new Legs(this);
    private final Hands hands = new Hands(this, this.legs);
    private final OwnChunks chunks = new OwnChunks(this);
    private final NemesisBrain brain;

    /** A speed the server has told him, for example after a hit. A client applies it before it moves again. */
    @Nullable
    private Vec3 toldSpeed;
    private boolean firstPush;
    private float healthBefore;
    /** Somebody has his editor open. */
    @Nullable
    private Player editor;
    private int waitUntil;

    private NemesisPlayer(MinecraftServer server, ServerLevel level, GameProfile profile, Rival rival) {
        super(server, level, profile);
        this.rival = rival;
        this.brain = new NemesisBrain(this, rival);
    }

    /** Lets him join the game, like any other player. {@code place} is null if he returns to where he left. */
    public static NemesisPlayer join(MinecraftServer server, Rival rival, @Nullable ServerLevel level, @Nullable Vec3 place) {
        SilentConnection connection = new SilentConnection();
        NemesisPlayer player = new NemesisPlayer(server, level == null ? server.overworld() : level,
                new GameProfile(rival.id(), rival.profileName(server)), rival);
        if (place != null) {
            player.moveTo(place.x, place.y, place.z, player.getYRot(), 0.0F);
        }
        connection.belongsTo(player);
        // He collects experience, not advancements. Otherwise the chat would be full of them.
        player.getAdvancements().stopListening();
        server.getPlayerList().placeNewPlayer(connection, player);
        player.setGameMode(GameType.SURVIVAL);
        if (player.isDeadOrDying()) {
            // The world was closed right after his death
            player.setHealth(player.getMaxHealth());
            player.deathTime = 0;
            player.getInventory().clearContent();
        }
        player.entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, ALL_SKIN_LAYERS);
        if (level != null && place != null) {
            player.teleportTo(level, place.x, place.y, place.z, player.getYRot(), 0.0F);
        }
        player.settle();
        return player;
    }

    /** Leaves the game. His inventory and position are saved like those of any player. */
    public void leave() {
        this.brain.close();
        this.chunks.release();
        this.stopRiding();
        this.server.getPlayerList().remove(this);
    }

    public Rival rival() {
        return this.rival;
    }

    public NemesisBrain nemesisBrain() {
        return this.brain;
    }

    public Legs legs() {
        return this.legs;
    }

    public Hands hands() {
        return this.hands;
    }

    // ------------------------------------------------------------------ Life

    @Override
    public void tick() {
        this.settle();
        if (this.toldSpeed != null) {
            this.setDeltaMovement(this.toldSpeed);
            this.toldSpeed = null;
        }
        if (!this.isAlive()) {
            this.legs.stand();
        } else if (this.editor != null && (this.tickCount < this.waitUntil || this.editor.containerMenu instanceof GearMenu)) {
            this.legs.stand();
            this.hands.stopUsing();
            this.legs.look(this.editor.getEyePosition(), 15.0F);
            this.brain.pause();
        } else {
            this.editor = null;
            this.brain.tick();
        }
        super.tick();
        // For real players the connection calls this. It moves the body, eats, heals and so on.
        this.doTick();
        this.hands.afterMove();
        if (this.tickCount % 1200 == 0) {
            // He never sleeps. Without this, phantoms would come every night because of him.
            this.resetStat(Stats.CUSTOM.get(Stats.TIME_SINCE_REST));
        }
    }

    /** Stands still for a moment, because somebody is changing his gear or his skin. */
    public void waitFor(Player player) {
        this.editor = player;
        this.waitUntil = this.tickCount + 45;
    }

    /** Keeps his surroundings loaded, called every tick by {@link Rivals}. */
    public void loadSurroundings() {
        this.chunks.follow();
    }

    /** Finishes a change of dimension. A real client answers with a message when it has loaded the new world. */
    private void settle() {
        if (this.isChangingDimension()) {
            this.hasChangedDimension();
        }
    }

    /** Falling hurts him. For real players this happens when their movement arrives. */
    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {
        this.doCheckFallDamage(0.0, y, 0.0, onGround);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        Vec3 before = this.getDeltaMovement();
        boolean marked = this.hurtMarked;
        this.hurtMarked = false;
        this.firstPush = true;
        this.healthBefore = this.getHealth() + this.getAbsorptionAmount();
        boolean hurt = super.hurt(source, amount);
        this.firstPush = false;
        if (!this.hurtMarked) {
            // The server would not have told a client about a new speed, for example because a shield took the hit
            this.setDeltaMovement(before);
        }
        this.hurtMarked |= marked;
        this.brain.wasHurt(source, amount, hurt, this.healthBefore - this.getHealth() - this.getAbsorptionAmount());
        return hurt;
    }

    /** What the last blow could take from him at most. */
    public float healthBefore() {
        return this.healthBefore;
    }

    /** The server does not know how fast a real player was running, so a hit replaces his speed instead of changing it. */
    @Override
    public void knockback(double strength, double x, double z) {
        if (this.firstPush) {
            this.firstPush = false;
            Vec3 speed = this.getDeltaMovement();
            this.setDeltaMovement(0.0, speed.y, 0.0);
        }
        super.knockback(strength, x, z);
    }

    void serverSetSpeed(Vec3 speed) {
        this.toldSpeed = speed;
    }

    /** A server operator used /kick. While the server shuts down everybody gets the same message, then nothing happens. */
    void kicked() {
        if (this.server.isRunning()) {
            this.server.execute(() -> Rivals.get(this.server).dismiss(this.rival));
        }
    }

    @Override
    public void die(DamageSource source) {
        this.brain.aboutToDie();
        super.die(source);
        if (this.isDeadOrDying()) {
            this.brain.died(source);
            Rivals.get(this.server).died(this.rival, source);
        }
    }

    // ------------------------------------------------------------------ Dimensions

    @Nullable
    @Override
    public Entity changeDimension(ServerLevel destination, ITeleporter teleporter) {
        if (this.level().dimension() == Level.END && destination.dimension() == Level.OVERWORLD) {
            // A real player sees the credits here and is replaced by a new one. He just steps out at the world spawn.
            BlockPos spawn = destination.getSharedSpawnPos();
            this.teleportTo(destination, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, this.getYRot(), 0.0F);
            return this;
        }
        Entity result = super.changeDimension(destination, teleporter);
        this.settle();
        return result;
    }

    // ------------------------------------------------------------------ Friends and enemies

    /** Whether hitting this would have any effect. */
    public boolean canFight(LivingEntity other) {
        return other.isAlive() && other != this && !(other instanceof NemesisPlayer) && !other.isSpectator() && !other.isInvulnerable()
                && !(other instanceof Player player && player.getAbilities().invulnerable);
    }

    /** Several Nemesis are on the same side, unless a scoreboard team says otherwise. */
    @Override
    public boolean isAlliedTo(Entity other) {
        return super.isAlliedTo(other) || other instanceof NemesisPlayer && this.getTeam() == null && other.getTeam() == null;
    }

    /** Players can always hurt him, even where fighting between players is switched off. */
    @Override
    public boolean canHarmPlayer(Player other) {
        return !(other instanceof NemesisPlayer);
    }
}
