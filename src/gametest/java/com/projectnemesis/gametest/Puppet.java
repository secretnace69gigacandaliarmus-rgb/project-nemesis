package com.projectnemesis.gametest;

import com.mojang.authlib.GameProfile;
import com.projectnemesis.body.Hands;
import com.projectnemesis.body.Legs;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Aim;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Human;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Rules;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.fight.Steering;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.fight.Surroundings;
import com.projectnemesis.brain.fight.Traits;
import com.projectnemesis.brain.fight.Watcher;
import com.projectnemesis.brain.sense.StateReader;
import com.projectnemesis.brain.sense.Surveyor;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * Plays the part of a human in the tests: a player on a real server who fights in a certain style, moves by the physics of
 * the game and is a normal player for everybody else.
 */
final class Puppet extends ServerPlayer {
    private static int count;

    private final Legs legs = new Legs(this);
    private final Hands hands = new Hands(this, this.legs);
    private final Human human = new Human();
    private final Random random = new Random(42 + count);
    private final StateReader mine = new StateReader();
    private final StateReader his = new StateReader();
    private final FighterState me = new FighterState();
    private final FighterState foe = new FighterState();
    private final Watcher view = new Watcher();
    private final Kit foeKit = new Kit();
    private final Traits traits = new Traits();
    private final Situation situation = new Situation();
    private final Surroundings around = new Surroundings();
    private final Choice choice = new Choice();
    private final Aim aim = new Aim();
    private final Steering steering = new Steering();
    private Style style;
    private NemesisPlayer opponent;
    private Vec3 toldSpeed;
    private int clock;

    private Puppet(ServerLevel level, String name) {
        super(level.getServer(), level, new GameProfile(UUIDUtil.createOfflinePlayerUUID(name), name));
    }

    static Puppet join(ServerLevel level, Vec3 place, Style style) {
        return join(level, place, style, "Puppet" + count++);
    }

    static Puppet join(ServerLevel level, Vec3 place, Style style, String name) {
        Puppet puppet = new Puppet(level, name);
        puppet.style = style;
        puppet.human.start(style, puppet.random);
        puppet.aim.speed = style.turnSpeed;
        puppet.aim.jitter = style.jitter;
        puppet.view.delay = style.delay;
        Connection connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {
                if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.getId() == puppet.getId()) {
                    puppet.toldSpeed = new Vec3(motion.getXa() / 8000.0, motion.getYa() / 8000.0, motion.getZa() / 8000.0);
                }
            }

            @Override
            public void send(Packet<?> packet) {
                this.send(packet, null);
            }
        };
        new EmbeddedChannel(connection);
        puppet.moveTo(place.x, place.y, place.z, 0.0F, 0.0F);
        level.getServer().getPlayerList().placeNewPlayer(connection, puppet);
        puppet.setGameMode(GameType.SURVIVAL);
        puppet.teleportTo(level, place.x, place.y, place.z, 0.0F, 0.0F);
        puppet.setHealth(puppet.getMaxHealth());
        return puppet;
    }

    /** From now on he fights this one. Null means that he only stands there. */
    void fight(NemesisPlayer opponent) {
        this.opponent = opponent;
        this.clock = 0;
    }

    Hands hands() {
        return this.hands;
    }

    @Override
    public void tick() {
        if (this.isChangingDimension()) {
            this.hasChangedDimension();
        }
        if (this.toldSpeed != null) {
            this.setDeltaMovement(this.toldSpeed);
            this.toldSpeed = null;
        }
        if (this.isAlive() && this.opponent != null && this.opponent.isAlive() && this.opponent.level() == this.level()) {
            this.play();
        } else {
            this.legs.stand();
        }
        super.tick();
        this.doTick();
    }

    private void play() {
        this.mine.read(this, this.me, true);
        this.his.read(this.opponent, this.foe, false);
        StateReader.lookAt(this.opponent, this.foeKit);
        if (this.clock == 0) {
            this.view.reset(this.me, this.foe);
        }
        this.view.tick(this.me, this.foe);
        if (this.clock++ % Rules.DECISION_TICKS == 0) {
            this.traits.describePlayer(this.foeKit, this.opponent.getMaxHealth());
            this.view.look(this.situation, this.me, this.hands.backpack().kit(), this.foeKit, this.traits, true);
            double dx = this.foe.x - this.me.x;
            double dz = this.foe.z - this.me.z;
            double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
            new Surveyor(this.level()).look(this, dx / length, dz / length, this.around);
            this.around.sight = Surveyor.sees(this, this.opponent);
            Surveyor.projectiles(this, this.around);
            this.situation.around.set(this.around);
            this.situation.lastMove = this.choice.move;
            this.situation.lastHand = this.choice.hand;
            this.situation.findOptions();
            this.human.decide(this.situation, this.choice);
        }
        boolean shooting = this.choice.hand == Hand.DRAW || this.choice.hand == Hand.SHOOT;
        this.aim.target(this.me, this.view.seen(), shooting ? this.style.delay : Math.max(0, this.style.delay - Rules.SEEN_DELAY),
                this.hands.backpack().kit(), shooting);
        this.steering.steer(this.choice.move, this.aim.yaw, this.aim.pitch, this.me.yaw, this.around, this.legs.canSprint());
        this.aim.turn(this.me, this.steering.lookYaw, this.steering.lookPitch, this.random);
        this.legs.face(this.me.yaw, this.me.pitch);
        this.hands.fight(this.choice.hand, this.opponent, null, this.me, this.foe);
        boolean walks = this.steering.forward != 0 || this.steering.left != 0;
        this.legs.steer(this.steering, this.choice.jump == 1 || walks && this.horizontalCollision && this.onGround() || this.isInWater());
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {
        this.doCheckFallDamage(0.0, y, 0.0, onGround);
    }
}
