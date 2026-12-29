package com.projectnemesis.events;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.commands.NemesisCommand;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingUseTotemEvent;
import net.minecraftforge.event.entity.living.ShieldBlockEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.MissingMappingsEvent;

import javax.annotation.Nullable;
import java.util.List;

/** What happens in the world and concerns him. */
@Mod.EventBusSubscriber(modid = ProjectNemesis.MOD_ID)
public final class WorldEvents {
    private static final double HEARS_SHOTS_SQR = 40.0 * 40.0;

    private WorldEvents() {
    }

    // ------------------------------------------------------------------ Server

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            Rivals.get(event.getServer()).tick();
        }
    }

    /** Worlds from version 0.1.0 remember a mob and four sounds that do not exist anymore. */
    @SubscribeEvent
    public static void onMissingEntries(MissingMappingsEvent event) {
        event.getMappings(ForgeRegistries.Keys.ENTITY_TYPES, ProjectNemesis.MOD_ID).forEach(MissingMappingsEvent.Mapping::ignore);
        event.getMappings(ForgeRegistries.Keys.SOUND_EVENTS, ProjectNemesis.MOD_ID).forEach(MissingMappingsEvent.Mapping::ignore);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        Rivals.get(event.getServer()).stop();
    }

    @SubscribeEvent
    public static void onSave(LevelEvent.Save event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD && level.getServer().isRunning()) {
            Rivals.get(level.getServer()).saveMemories(false);
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        NemesisCommand.register(event.getDispatcher());
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof NemesisPlayer)) {
            ModNetwork.tellAbout(player);
        }
    }

    /** He never sleeps, so without this no night could be skipped while he is around. */
    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || level.getGameTime() % 5 != 0) {
            return;
        }
        List<ServerPlayer> all = level.players();
        if (all.stream().noneMatch(player -> player instanceof NemesisPlayer)) {
            return;
        }
        List<ServerPlayer> real = all.stream().filter(player -> !(player instanceof NemesisPlayer) && !player.isSpectator()).toList();
        long asleep = real.stream().filter(ServerPlayer::isSleepingLongEnough).count();
        int percentage = level.getGameRules().getInt(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE);
        if (asleep == 0 || asleep * 100 < (long) real.size() * percentage) {
            return;
        }
        if (level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
            long tomorrow = level.getDayTime() + 24000L;
            level.setDayTime(net.minecraftforge.event.ForgeEventFactory.onSleepFinished(level, tomorrow - tomorrow % 24000L, level.getDayTime()));
        }
        real.stream().filter(LivingEntity::isSleeping).toList().forEach(player -> player.stopSleepInBed(false, false));
        if (level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE) && level.isRaining()) {
            level.setWeatherParameters(6000, 0, false, false);
        }
    }

    // ------------------------------------------------------------------ Fights

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent event) {
        if (event.getSource().getEntity() instanceof NemesisPlayer nemesis && event.getEntity() != nemesis && event.getAmount() > 0.0F) {
            nemesis.nemesisBrain().didDamage(event.getEntity(), event.getAmount());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onShieldBlock(ShieldBlockEvent event) {
        if (event.getDamageSource().getDirectEntity() instanceof NemesisPlayer nemesis) {
            nemesis.nemesisBrain().wasBlocked(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onTotem(LivingUseTotemEvent event) {
        if (event.getSource().getEntity() instanceof NemesisPlayer nemesis) {
            nemesis.nemesisBrain().sawTotem(event.getEntity());
        }
    }

    /** He sees who shoots in his surroundings, and how fast. */
    @SubscribeEvent
    public static void onShot(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof Projectile shot && event.getLevel() instanceof ServerLevel level && !event.loadedFromDisk()
                && shot.getOwner() instanceof LivingEntity shooter && !(shooter instanceof NemesisPlayer)) {
            for (ServerPlayer player : level.players()) {
                if (player instanceof NemesisPlayer nemesis && nemesis.distanceToSqr(shooter) < HEARS_SHOTS_SQR) {
                    nemesis.nemesisBrain().sawShot(shooter, shot);
                }
            }
        }
    }

    // ------------------------------------------------------------------ Belongings

    /** He takes what helps him and leaves the rest where it lies, also the things of somebody he has just beaten. */
    @SubscribeEvent
    public static void onPickup(EntityItemPickupEvent event) {
        if (event.getEntity() instanceof NemesisPlayer nemesis && !nemesis.hands().backpack().wants(event.getItem().getItem())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof NemesisPlayer) {
            if (NemesisConfig.STARTER_GEAR_DROPS.get()) {
                event.getDrops().forEach(item -> StarterGear.unmark(item.getItem()));
            } else {
                event.getDrops().removeIf(item -> StarterGear.isMarked(item.getItem()));
            }
        }
    }

    // ------------------------------------------------------------------ Dimensions and names

    @SubscribeEvent
    public static void onTravel(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof NemesisPlayer)) {
            BlockPos portal = portalAt(player);
            if (portal != null) {
                Rivals.get(player.server).portals().add(player.level().dimension(), portal, event.getDimension());
            }
        }
    }

    /** The portal somebody is standing in, null if a command has moved him. Portals of other mods count as well. */
    @Nullable
    private static BlockPos portalAt(ServerPlayer player) {
        return BlockPos.betweenClosedStream(player.getBoundingBox().inflate(0.4)).filter(pos -> {
            BlockState state = player.level().getBlockState(pos);
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
            return state.is(BlockTags.PORTALS) || id != null && id.getPath().contains("portal");
        }).map(BlockPos::immutable).findFirst().orElse(null);
    }

    @SubscribeEvent
    public static void onNameFormat(PlayerEvent.NameFormat event) {
        if (event.getEntity() instanceof NemesisPlayer nemesis) {
            event.setDisplayname(name(nemesis.rival().appearance(), event.getDisplayname()));
        }
    }

    @SubscribeEvent
    public static void onTabListName(PlayerEvent.TabListNameFormat event) {
        if (event.getEntity() instanceof NemesisPlayer nemesis) {
            event.setDisplayName(name(nemesis.rival().appearance(), nemesis.getName()));
        }
    }

    private static Component name(Appearance appearance, Component otherwise) {
        Component styled = appearance.styledName();
        return styled == null ? otherwise : styled;
    }
}
