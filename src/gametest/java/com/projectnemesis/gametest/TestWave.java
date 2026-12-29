package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;

/**
 * Something huge from another mod that rolls over the land and hurts everything on it. Like the real ones it is only a point
 * without a solid body. The tests move it, because it starts far away from every player.
 */
public final class TestWave extends Entity {
    /** To both sides of its way. */
    static final double LANE = 120.0;
    /** This far below the ground nothing happens. */
    private static final double DEEP = 3.0;

    private static EntityType<TestWave> type;

    private Vec3 speed = Vec3.ZERO;
    private int age;

    private TestWave(EntityType<? extends TestWave> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.noCulling = true;
        this.setNoGravity(true);
    }

    @Mod.EventBusSubscriber(modid = ProjectNemesis.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    static final class Registration {
        private Registration() {
        }

        @SubscribeEvent
        static void onRegister(RegisterEvent event) {
            event.register(ForgeRegistries.Keys.ENTITY_TYPES, helper -> {
                type = EntityType.Builder.<TestWave>of(TestWave::new, MobCategory.MISC).sized(4.0F, 4.0F).build("projectnemesis:test_wave");
                helper.register(new ResourceLocation(ProjectNemesis.MOD_ID, "test_wave"), type);
            });
        }
    }

    /** Lets one start on land that stays loaded. */
    static TestWave start(Level level, Vec3 place, Vec3 speed) {
        TestWave wave = new TestWave(type, level);
        wave.setPos(place);
        wave.speed = speed;
        level.addFreshEntity(wave);
        return wave;
    }

    /** Blocks from its middle to somebody, along its way. */
    double ahead(Vec3 place) {
        Vec3 way = place.subtract(this.position());
        return (way.x * this.speed.x + way.z * this.speed.z) / this.speed.horizontalDistance();
    }

    double aside(Vec3 place) {
        Vec3 way = place.subtract(this.position());
        return Math.abs(way.x * this.speed.z - way.z * this.speed.x) / this.speed.horizontalDistance();
    }

    boolean covers(Vec3 place) {
        double ahead = this.ahead(place);
        return ahead > -30.0 && ahead < 50.0 && this.aside(place) < LANE;
    }

    void roll() {
        this.age++;
        this.setPos(this.position().add(this.speed));
        if (this.age % 10 == 0) {
            AABB everywhere = this.getBoundingBox().inflate(150.0, 60.0, 150.0);
            for (LivingEntity victim : this.level().getEntitiesOfClass(LivingEntity.class, everywhere, entity -> entity.isAlive() && this.covers(entity.position()))) {
                if (victim.getY() > this.getY() - DEEP) {
                    victim.hurt(this.damageSources().drown(), 4.0F);
                }
            }
        }
    }

    @Override
    public void tick() {
    }

    @Override
    protected void defineSynchedData() {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return new ClientboundAddEntityPacket(this);
    }
}
