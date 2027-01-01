package com.projectnemesis.client.director;

import com.projectnemesis.client.RivalSkins;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.director.Sighting;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.networking.DirectorStatePacket;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.squad.Route;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Everything that is drawn over the world: who is where, how he is doing, where he is going, treasures and bases. */
final class Overlay {
    private static final int SHADE = 0x90000000;
    private static final int GOLD = 0xFFD700;
    private static final int ENEMY = 0xFF4040;
    private static final double FAR_AWAY = 70.0;
    /** What he does is written smaller than his name. */
    private static final float SMALL = 0.75F;

    /** Something on the screen that can be clicked. */
    record Sign(@Nullable UUID nemesis, @Nullable UUID treasure, float left, float top, float right, float bottom) {
    }

    private static List<Sign> signs = List.of();

    private Overlay() {
    }

    static List<Sign> signs() {
        return signs;
    }

    // ------------------------------------------------------------------ Names and colors

    static Component nameOf(UUID id) {
        Appearance appearance = RivalSkins.of(id);
        Component styled = appearance == null ? null : appearance.styledName();
        return styled == null ? Component.literal(Rival.DEFAULT_NAME) : styled;
    }

    @Nullable
    static CompoundTag about(UUID id) {
        for (Tag entry : DirectorClient.overview().getList("Nemesis", Tag.TAG_COMPOUND)) {
            if (entry instanceof CompoundTag tag && tag.hasUUID("Id") && tag.getUUID("Id").equals(id)) {
                return tag;
            }
        }
        return null;
    }

    static int teamOf(UUID id) {
        CompoundTag tag = about(id);
        return tag == null ? 0 : tag.getInt("Team");
    }

    static int colorOf(int team) {
        for (Tag entry : DirectorClient.overview().getList("Teams", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) entry;
            if (tag.getInt("Id") == team) {
                ChatFormatting color = ChatFormatting.getByName(tag.getString("Color"));
                return color == null || color.getColor() == null ? 0xFFFFFF : color.getColor();
            }
        }
        return 0xFFFFFF;
    }

    static Component activity(Sighting one) {
        Hunter.Activity[] all = Hunter.Activity.values();
        String key = !one.alive() ? "dead" : all[Mth.clamp(one.activity(), 0, all.length - 1)].name().toLowerCase(Locale.ROOT);
        return Component.translatable("activity.projectnemesis." + key);
    }

    // ------------------------------------------------------------------ Ways

    static Vec3 above(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5);
    }

    static boolean isHere(Route route) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level != null && route.dimension() == minecraft.level.dimension();
    }

    /** The places he walks through from here until his goal, as far as anybody knows. */
    static List<Vec3> way(Sighting one, Vec3 from) {
        List<Vec3> way = new ArrayList<>();
        way.add(from.add(0.0, 0.15, 0.0));
        if (one.goal() != null) {
            one.path().forEach(pos -> way.add(above(pos)));
            Vec3 goal = above(one.goal());
            if (way.get(way.size() - 1).distanceToSqr(goal) > 1.0) {
                way.add(goal);
            }
        }
        return way;
    }

    private static void drawWay(GuiGraphics graphics, Sighting one, Vec3 from, int color, boolean chosen) {
        WorldView view = DirectorClient.VIEW;
        List<Vec3> way = way(one, from);
        int shade = (chosen ? 0xE0000000 : 0x70000000) | color;
        for (int i = 1; i < way.size(); i++) {
            view.line(graphics, way.get(i - 1), way.get(i), shade, chosen ? 2.0F : 1.0F);
        }
        if (way.size() > 1) {
            sign(graphics, view.project(way.get(way.size() - 1)), chosen ? 3.0F : 2.0F, shade);
        }
        if (one.fighting() && one.target() != null) {
            view.line(graphics, from.add(0.0, 1.2, 0.0), one.target().add(0.0, 1.2, 0.0), (chosen ? 0xC0000000 : 0x60000000) | ENEMY, chosen ? 1.5F : 0.8F);
        }
        if (one.route() != null && isHere(one.route())) {
            drawRoute(graphics, one.route(), one.step(), shade, chosen);
        }
    }

    private static void drawRoute(GuiGraphics graphics, Route route, int step, int color, boolean chosen) {
        WorldView view = DirectorClient.VIEW;
        List<BlockPos> points = route.points();
        for (int i = 1; i < points.size(); i++) {
            boolean past = i <= step && route.end() != Route.End.LOOP;
            dashes(graphics, above(points.get(i - 1)), above(points.get(i)), past ? color & 0x50FFFFFF : color, chosen ? 1.5F : 0.8F);
        }
        if (route.end() == Route.End.LOOP && points.size() > 1) {
            dashes(graphics, above(points.get(points.size() - 1)), above(points.get(0)), color, chosen ? 1.5F : 0.8F);
        }
        if (!chosen) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        for (int i = 0; i < points.size(); i++) {
            WorldView.Spot spot = view.project(above(points.get(i)));
            if (spot != null) {
                sign(graphics, spot, 5.5F, i == step ? 0xFFFFFFFF : color | 0xFF000000);
                sign(graphics, spot, 4.5F, 0xFF202028);
                String number = Integer.toString(i + 1);
                graphics.drawString(font, number, Math.round(spot.x() - font.width(number) * 0.5F + 0.5F), Math.round(spot.y() - 3.5F), i == step ? 0xFFFFFF : color & 0xFFFFFF, false);
            }
        }
    }

    private static void dashes(GuiGraphics graphics, Vec3 from, Vec3 to, int color, float width) {
        double length = from.distanceTo(to);
        int pieces = Math.max(1, Math.min(60, (int) Math.round(length / 1.2)));
        for (int i = 0; i < pieces; i++) {
            DirectorClient.VIEW.line(graphics, from.lerp(to, i / (double) pieces), from.lerp(to, (i + 0.55) / pieces), color, width);
        }
    }

    private static void sign(GuiGraphics graphics, @Nullable WorldView.Spot spot, float size, int color) {
        if (spot != null) {
            graphics.fill(Math.round(spot.x() - size), Math.round(spot.y() - size), Math.round(spot.x() + size), Math.round(spot.y() + size), color);
        }
    }

    // ------------------------------------------------------------------ Everything together

    /**
     * @param chosen  those who are selected
     * @param allWays also shows where all the others are going
     */
    static void draw(GuiGraphics graphics, float partialTick, Collection<UUID> chosen, boolean allWays) {
        DirectorStatePacket state = DirectorClient.state();
        List<Sign> found = new ArrayList<>();
        for (DirectorStatePacket.Mark mark : state.marks()) {
            drawMark(graphics, mark, found);
        }
        for (Sighting one : state.everybody()) {
            if (one.here() && one.alive() && !one.id().equals(state.watching()) && (allWays || chosen.contains(one.id()))) {
                drawWay(graphics, one, DirectorClient.place(one, partialTick), colorOf(teamOf(one.id())), chosen.contains(one.id()));
            }
        }
        for (Sighting one : state.everybody()) {
            if (one.here() && one.alive() && !one.id().equals(state.watching())) {
                drawPerson(graphics, one, partialTick, chosen.contains(one.id()), found);
            }
        }
        signs = found;
    }

    private static void drawPerson(GuiGraphics graphics, Sighting one, float partialTick, boolean chosen, List<Sign> found) {
        Player body = DirectorClient.body(one.id());
        double height = body == null ? 1.8 : body.getBbHeight();
        Vec3 place = DirectorClient.place(one, partialTick);
        int color = colorOf(teamOf(one.id()));
        if (chosen) {
            double half = body == null ? 0.3 : body.getBbWidth() * 0.5;
            DirectorClient.VIEW.box(graphics, new AABB(place.x - half, place.y, place.z - half, place.x + half, place.y + height, place.z + half).inflate(0.06), 0xB0000000 | color, 1.0F);
        }
        WorldView.Spot spot = DirectorClient.VIEW.project(place.add(0.0, height + Math.max(0.45, height * 0.25), 0.0));
        if (spot == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        boolean far = spot.depth() > FAR_AWAY && !chosen;
        String name = nameOf(one.id()).getString();
        String doing = activity(one).getString();
        int width = far ? font.width(name) : Math.max(font.width(name), chosen ? Math.round(font.width(doing) * SMALL) : 0);
        int left = Math.round(spot.x() - width * 0.5F) - 2;
        int top = Math.round(spot.y()) - (chosen ? 22 : 14);
        int bottom = Math.round(spot.y());
        graphics.fill(left, top, left + width + 4, bottom, SHADE);
        graphics.drawString(font, name, Math.round(spot.x() - font.width(name) * 0.5F), top + 2, one.awake() ? color : 0x909090, false);
        if (chosen) {
            graphics.pose().pushPose();
            graphics.pose().translate(spot.x() - font.width(doing) * 0.5F * SMALL, top + 12.0F, 0.0F);
            graphics.pose().scale(SMALL, SMALL, 1.0F);
            graphics.drawString(font, doing, 0, 0, 0xC0C0C0, false);
            graphics.pose().popPose();
        }
        float share = Mth.clamp(one.health() / Math.max(1.0F, one.most()), 0.0F, 1.0F);
        graphics.fill(left, bottom - 2, left + width + 4, bottom, 0xFF402020);
        graphics.fill(left, bottom - 2, left + Math.round((width + 4) * share), bottom, one.awake() ? 0xFF50D050 : 0xFF808080);
        found.add(new Sign(one.id(), null, left, top, left + width + 4, bottom));
    }

    private static void drawMark(GuiGraphics graphics, DirectorStatePacket.Mark mark, List<Sign> found) {
        WorldView.Spot spot = DirectorClient.VIEW.project(mark.place().add(0.0, mark.id() == null ? 0.3 : 1.1, 0.0));
        if (spot == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        int color = mark.team() == 0 ? GOLD : colorOf(mark.team());
        String text = Component.translatable(mark.id() == null ? "gui.projectnemesis.director.base" : mark.away() ? "gui.projectnemesis.director.treasure_away"
                : "gui.projectnemesis.director.treasure").getString();
        int width = font.width(text);
        int left = Math.round(spot.x() - width * 0.5F) - 2;
        int top = Math.round(spot.y()) - 12;
        graphics.fill(left, top, left + width + 4, top + 12, SHADE);
        graphics.fill(left, top + 11, left + width + 4, top + 12, 0xFF000000 | (mark.id() == null ? color : GOLD));
        graphics.drawString(font, text, left + 2, top + 2, color, false);
        if (mark.id() != null) {
            found.add(new Sign(null, mark.id(), left, top, left + width + 4, top + 12));
            if (!mark.away()) {
                DirectorClient.VIEW.box(graphics, new AABB(BlockPos.containing(mark.place())).inflate(0.02), 0xC0000000 | GOLD, 1.0F);
            }
        }
    }
}
