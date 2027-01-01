package com.projectnemesis.client.director;

import com.projectnemesis.director.Sighting;
import com.projectnemesis.networking.DirectorStatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

/** Lets the test with the real client press the buttons of the director mode and click at places of the world. */
public final class DirectorProbe {
    private DirectorProbe() {
    }

    private static Minecraft game() {
        return Minecraft.getInstance();
    }

    public static boolean isOpen() {
        return game().screen instanceof DirectorScreen;
    }

    private static DirectorScreen screen() {
        return (DirectorScreen) game().screen;
    }

    public static DirectorStatePacket state() {
        return DirectorClient.state();
    }

    @Nullable
    public static Sighting sighting(UUID id) {
        return DirectorClient.sighting(id);
    }

    public static Set<UUID> chosen() {
        return screen().chosen();
    }

    /** The lines of the menu that is open at the moment. */
    public static List<String> menu() {
        return screen().popup() == null ? List.of() : screen().popup().texts().stream().map(Component::getString).toList();
    }

    /** Chooses a line of this menu by its text. */
    public static void choose(Component line) {
        int index = menu().indexOf(line.getString());
        if (index < 0) {
            throw new IllegalStateException("There is no line " + line.getString() + " in " + menu());
        }
        Popup popup = screen().popup();
        key(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE);
        popup.choose(index);
    }

    public static boolean hasBelt() {
        return DirectorClient.watch() != null && !DirectorClient.belt().isEmpty();
    }

    /** Presses whatever has this label, a button or the middle of a slider. */
    public static void press(String key) {
        press(key, 0.5);
    }

    /** @param share how far to the right, from 0 to 1 */
    public static void press(String key, double share) {
        for (GuiEventListener child : List.copyOf(game().screen.children())) {
            if (child instanceof Flat flat && flat.getMessage().getContents() instanceof TranslatableContents label && label.getKey().equals("gui.projectnemesis.director." + key)) {
                double x = flat.getX() + 2.5 + (flat.getWidth() - 5) * share;
                double y = flat.getY() + flat.getHeight() * 0.5;
                flat.mouseClicked(x, y, 0);
                flat.mouseReleased(x, y, 0);
                return;
            }
        }
        throw new IllegalStateException("There is no button " + key);
    }

    /** Where a place of the world is on the screen. */
    public static WorldView.Spot spot(Vec3 place) {
        WorldView.Spot spot = DirectorClient.VIEW.project(place);
        if (spot == null) {
            throw new IllegalStateException(place + " cannot be seen");
        }
        return spot;
    }

    /** A click of the mouse, straight through the screen. */
    public static void click(Vec3 place, int button) {
        WorldView.Spot spot = spot(place);
        screen().mouseClicked(spot.x(), spot.y(), button);
        screen().mouseReleased(spot.x(), spot.y(), button);
    }

    /** Takes something with the left button and lets go of it at another place. */
    public static void drag(Vec3 from, Vec3 to) {
        WorldView.Spot start = spot(from);
        WorldView.Spot end = spot(to);
        screen().mouseClicked(start.x(), start.y(), 0);
        screen().mouseDragged(end.x(), end.y(), 0, end.x() - start.x(), end.y() - start.y());
        screen().mouseReleased(end.x(), end.y(), 0);
    }

    /** What a click at this place would mean. */
    public static String at(Vec3 place, List<UUID> paths) {
        WorldView.Spot spot = spot(place);
        return Target.find(spot.x(), spot.y(), paths).toString();
    }

    public static Vec3 above(BlockPos pos) {
        return Overlay.above(pos);
    }

    public static void key(int key) {
        Screen open = game().screen;
        open.keyPressed(key, 0, 0);
        open.keyReleased(key, 0, 0);
    }

    public static void fly(boolean now) {
        DirectorClient.fly(now);
    }

    /** Labels that are wider than their button. */
    public static List<String> tooWide(BiFunction<String, Object[], String> translate) {
        List<String> found = new ArrayList<>();
        for (GuiEventListener child : game().screen.children()) {
            if (child instanceof AbstractWidget widget && child instanceof Flat
                    && widget.getMessage().getContents() instanceof TranslatableContents label) {
                String text = translate.apply(label.getKey(), label.getArgs());
                int room = child instanceof Flat.Slide ? widget.getWidth() - 40 : widget.getWidth() - 4;
                if (text != null && game().font.width(text) > room) {
                    found.add(text);
                }
            }
        }
        return found;
    }
}
