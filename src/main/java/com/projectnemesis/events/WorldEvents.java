package com.projectnemesis.events;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.commands.NemesisCommand;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import com.projectnemesis.squad.Treasures;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingUseTotemEvent;
import net.minecraftforge.event.entity.living.ShieldBlockEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.MissingMappingsEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Set;

/** What happens in the world and concerns him. */
@Mod.EventBusSubscriber(modid = ProjectNemesis.MOD_ID)
public final class WorldEvents {
    private static final double HEARS_SHOTS_SQR = 40.0 * 40.0;
    private static boolean pvpBorrowed;

    private WorldEvents() {
    }

    // ------------------------------------------------------------------ Server

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            if (pvpBorrowed) {
                pvpBorrowed = false;
                event.getServer().setPvpAllowed(false);
            }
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
    public static void onServerStarting(ServerStartingEvent event) {
        // Somebody may have copied new kits into the folder in the meantime
        Kits.get().read();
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
            Squads.get(player.server).loggedIn(player);
            Rivals.get(player.server).directors().loggedIn(player);
        }
    }

    /** Happens before his file is written, so he is not a spectator forever. */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof NemesisPlayer)) {
            Rivals.get(player.server).directors().loggedOut(player);
        }
    }

    /** Somebody has made him stronger or weaker than other players. That counts for his sword, his arrows and everything else. */
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (event.getSource().getEntity() instanceof NemesisPlayer nemesis && event.getEntity() != nemesis && nemesis.rival().physique().strength() != 1.0F) {
            event.setAmount(event.getAmount() * nemesis.rival().physique().strength());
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
        if (event.getEntity() instanceof ServerPlayer victim && !(victim instanceof NemesisPlayer) && event.getAmount() > 0.0F
                && event.getSource().getEntity() instanceof LivingEntity attacker && attacker != victim) {
            // Whoever attacks a player has to deal with the friends of that player as well
            for (ServerPlayer player : victim.serverLevel().players()) {
                if (player instanceof NemesisPlayer friend && friend.isAlliedTo(victim) && friend.distanceToSqr(victim) < HEARS_SHOTS_SQR) {
                    friend.nemesisBrain().mission().grudge(attacker);
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level) {
            LivingEntity victim = event.getEntity();
            Entity killer = event.getSource().getEntity() != null ? event.getSource().getEntity() : victim.getKillCredit();
            Squads.get(level.getServer()).died(victim, killer);
        }
    }

    /**
     * "pvp=false" protects people from each other. He is an opponent the server owner has let in, so his arrows and bullets
     * count like those of any monster. The setting is back before anybody else gets a turn.
     */
    public static void allowHarm(MinecraftServer server) {
        if (!server.isPvpAllowed()) {
            server.setPvpAllowed(true);
            pvpBorrowed = true;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onImpact(ProjectileImpactEvent event) {
        if (event.getProjectile().getOwner() instanceof NemesisPlayer nemesis) {
            allowHarm(nemesis.server);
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

    /** A monster that came with a wave, and its land was unloaded in the meantime. If the game is over, it does not come back. */
    @SubscribeEvent
    public static void onReturn(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && Match.cameWithAGame(event.getEntity()) && event.getLevel() instanceof ServerLevel level && level.getServer().overworld() != null
                && !Squads.get(level.getServer()).mayBeThere(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** He sees who shoots in his surroundings, and how fast. */
    @SubscribeEvent
    public static void onShot(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && Treasures.isLeftover(event.getEntity())) {
            event.setCanceled(true);
            return;
        }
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

    // ------------------------------------------------------------------ Treasures

    /** Whoever breaks a treasure has it in his hands afterwards. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getPlayer() instanceof ServerPlayer player) {
            Treasures treasures = Squads.get(level.getServer()).treasures();
            Treasure treasure = treasures.at(level, event.getPos());
            if (treasure != null && (player instanceof NemesisPlayer || treasures.broken(treasure, player))) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Set<BlockPos> places = Squads.get(level.getServer()).treasures().places(level);
            if (!places.isEmpty()) {
                event.getAffectedBlocks().removeIf(places::contains);
            }
        }
    }

    @SubscribeEvent
    public static void onPiston(PistonEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Set<BlockPos> places = Squads.get(level.getServer()).treasures().places(level);
            PistonStructureResolver moved = places.isEmpty() ? null : event.getStructureHelper();
            if (moved != null && moved.resolve() && (moved.getToPush().stream().anyMatch(places::contains) || moved.getToDestroy().stream().anyMatch(places::contains))) {
                event.setCanceled(true);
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
            event.setDisplayname(name(nemesis, event.getDisplayname()));
        }
    }

    @SubscribeEvent
    public static void onTabListName(PlayerEvent.TabListNameFormat event) {
        if (event.getEntity() instanceof NemesisPlayer nemesis) {
            event.setDisplayName(name(nemesis, nemesis.getName()));
        }
    }

    private static Component name(NemesisPlayer nemesis, Component otherwise) {
        Component styled = nemesis.rival().appearance().styledName();
        Component name = styled == null ? otherwise : styled;
        return Squads.get(nemesis.server).awake(nemesis.rival()) ? name : Appearance.off(name);
    }
}
