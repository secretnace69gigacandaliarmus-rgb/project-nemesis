package com.projectnemesis.hunt;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.rival.PortalMemory;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;

/**
 * Follows his prey into another dimension. He uses the portal his prey has used, or one he finds nearby. If there is none
 * he makes his own way there, which takes him about as long as a player needs to build a portal.
 */
final class Traveler {
    private static final int OWN_WAY_TICKS = 20 * 45;
    private static final double MAX_DETOUR = 400.0;

    private final NemesisPlayer player;
    private final Navigator navigator;
    private int searching;
    @Nullable
    private BlockPos portal;
    private int lookAgain;

    Traveler(NemesisPlayer player, Navigator navigator) {
        this.player = player;
        this.navigator = navigator;
    }

    void arrived() {
        this.searching = 0;
        this.portal = null;
    }

    void follow(ServerLevel destination, LivingEntity prey) {
        this.searching++;
        if (this.lookAgain-- <= 0) {
            this.lookAgain = 200;
            this.portal = this.findPortal(destination);
        }
        if (this.portal != null) {
            double distance = Math.sqrt(this.player.blockPosition().distSqr(this.portal));
            // Inside a portal it takes four seconds, like for every player
            if (distance < 1.3) {
                this.player.legs().walk(this.player.getYRot(), false, false, true);
                if (!this.player.blockPosition().equals(this.portal)) {
                    this.navigator.goTo(this.portal, 0.4, false, false);
                }
            } else {
                this.navigator.goTo(this.portal, 0.4, true, false);
            }
            if (this.navigator.failures() < 6 && this.searching < 20 * 600) {
                return;
            }
        }
        if (this.portal == null || this.navigator.failures() >= 6) {
            this.player.legs().stand();
            if (this.searching > OWN_WAY_TICKS) {
                this.goOwnWay(destination, prey);
            }
        }
    }

    @Nullable
    private BlockPos findPortal(ServerLevel destination) {
        ServerLevel here = this.player.serverLevel();
        PortalMemory.Portal known = Rivals.get(this.player.server).portals()
                .nearest(here.dimension(), destination.dimension(), this.player.blockPosition(), MAX_DETOUR);
        if (known != null) {
            return known.pos();
        }
        boolean nether = destination.dimension() == Level.NETHER || here.dimension() == Level.NETHER && destination.dimension() == Level.OVERWORLD;
        if (!nether) {
            return null;
        }
        return here.getPoiManager().findClosest(type -> type.is(PoiTypes.NETHER_PORTAL), this.player.blockPosition(), 96, PoiManager.Occupancy.ANY)
                .orElse(null);
    }

    private void goOwnWay(ServerLevel destination, LivingEntity prey) {
        this.searching = 0;
        this.navigator.stop();
        boolean vanilla = destination.dimension() == Level.NETHER || this.player.level().dimension() == Level.NETHER
                || destination.dimension() == Level.END && this.player.level().dimension() == Level.OVERWORLD;
        boolean fromEnd = this.player.level().dimension() == Level.END;
        if (vanilla && !fromEnd) {
            // Remembers the place as the entrance, the game then builds the portal on the other side
            this.player.handleInsidePortal(this.player.blockPosition());
            this.player.changeDimension(destination);
            return;
        }
        BlockPos spot = fromEnd ? destination.getSharedSpawnPos() : Rivals.placeNear(destination, prey.blockPosition(), this.player.getRandom(), 90);
        BlockPos top = destination.dimensionType().hasCeiling() ? spot : destination.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spot);
        this.player.teleportTo(destination, top.getX() + 0.5, top.getY(), top.getZ() + 0.5, this.player.getYRot(), 0.0F);
    }
}
