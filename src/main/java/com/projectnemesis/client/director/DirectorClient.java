package com.projectnemesis.client.director;

import com.mojang.blaze3d.platform.InputConstants;
import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.client.ClientModEvents;
import com.projectnemesis.director.Sighting;
import com.projectnemesis.networking.CommandPacket;
import com.projectnemesis.networking.DirectorPacket;
import com.projectnemesis.networking.DirectorStatePacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.networking.WatchPacket;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The director mode on this client: what the server has told, and the two ways to use it. Usually there is a mouse pointer and
 * a menu around the world. With a key he flies and looks around like an ordinary spectator.
 */
@Mod.EventBusSubscriber(modid = ProjectNemesis.MOD_ID, value = Dist.CLIENT)
public final class DirectorClient {
    private static final int REFRESH_TICKS = 10;
    private static final float USUAL_SPEED = 0.05F;
    private static final float FASTEST = 0.25F;

    static final WorldView VIEW = new WorldView();

    private static DirectorStatePacket state = DirectorStatePacket.OVER;
    private static CompoundTag overview = new CompoundTag();
    @Nullable
    private static DirectorScreen screen;
    /** He flies like a spectator, without a mouse pointer. */
    private static boolean flying;
    @Nullable
    private static WatchPacket watch;
    private static List<ItemStack> belt = List.of();
    private static int age;

    private DirectorClient() {
    }

    // ------------------------------------------------------------------ News from the server

    public static boolean isActive() {
        return state.active();
    }

    public static DirectorStatePacket state() {
        return state;
    }

    /** Teams, orders, kits and everything else the commander tool shows as well. */
    public static CompoundTag overview() {
        return overview;
    }

    public static void receive(DirectorStatePacket packet) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean before = state.active();
        UUID watched = state.watching();
        state = packet;
        if (minecraft.player == null) {
            return;
        }
        if (packet.active() && !before) {
            flying = false;
            screen = new DirectorScreen();
            minecraft.player.getAbilities().setFlyingSpeed(USUAL_SPEED * 1.4F);
            minecraft.setScreen(screen);
        } else if (!packet.active() && before) {
            end(minecraft);
        } else if (watched != null && !watched.equals(packet.watching())) {
            watch = null;
            belt = List.of();
            if (packet.watching() == null) {
                minecraft.options.setCameraType(CameraType.FIRST_PERSON);
            }
        }
        if (screen != null && !Objects.equals(watched, packet.watching())) {
            screen.changed();
        }
    }

    private static void end(Minecraft minecraft) {
        flying = false;
        screen = null;
        watch = null;
        belt = List.of();
        minecraft.options.setCameraType(CameraType.FIRST_PERSON);
        if (minecraft.player != null) {
            minecraft.player.getAbilities().setFlyingSpeed(USUAL_SPEED);
        }
        if (minecraft.screen instanceof DirectorScreen) {
            minecraft.setScreen(null);
        }
    }

    public static void receive(WatchPacket packet) {
        watch = packet;
        belt = packet.belt() != null ? packet.belt() : belt;
    }

    public static void learn(CompoundTag news) {
        overview = news;
        if (screen != null) {
            screen.changed();
        }
    }

    /** What he sees on his own screen, null while nobody looks through his eyes. */
    @Nullable
    static WatchPacket watch() {
        return state.watching() == null ? null : watch;
    }

    static List<ItemStack> belt() {
        return belt;
    }

    @Nullable
    static Sighting sighting(@Nullable UUID id) {
        for (Sighting one : state.everybody()) {
            if (one.id().equals(id)) {
                return one;
            }
        }
        return null;
    }

    /** His body on this client, null if it is too far away. */
    @Nullable
    static Player body(UUID id) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level == null ? null : minecraft.level.getPlayerByUUID(id);
    }

    /** Where he is in this frame. The body on this client moves smoothly, the messages of the server do not. */
    static Vec3 place(Sighting one, float partialTick) {
        Entity body = body(one.id());
        return body == null ? one.place() : body.getPosition(partialTick);
    }

    // ------------------------------------------------------------------ Requests

    public static void send(DirectorPacket.Action action, CompoundTag data) {
        ModNetwork.sendToServer(new DirectorPacket(action, data));
    }

    public static void toggle() {
        send(DirectorPacket.Action.TOGGLE, new CompoundTag());
    }

    // ------------------------------------------------------------------ Two ways to use it

    public static boolean isFlying() {
        return flying;
    }

    static void fly(boolean now) {
        flying = now;
        Minecraft minecraft = Minecraft.getInstance();
        if (now && minecraft.screen == screen) {
            minecraft.setScreen(null);
        } else if (!now && minecraft.screen == null && screen != null) {
            minecraft.setScreen(screen);
        }
    }

    /** How fast he flies, in steps. */
    static float changeSpeed(double steps) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return 0.0F;
        }
        float speed = (float) Math.max(0.01, Math.min(FASTEST, player.getAbilities().getFlyingSpeed() * Math.pow(1.2, steps)));
        player.getAbilities().setFlyingSpeed(speed);
        return speed / USUAL_SPEED;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || minecraft.player == null) {
            return;
        }
        while (ClientModEvents.DIRECTOR.consumeClick()) {
            toggle();
        }
        if (!state.active() || screen == null) {
            return;
        }
        HisView.tick();
        if (minecraft.screen == null && !flying) {
            // Something else was open in between: the chat, the menu of the game, another screen of this mod
            minecraft.setScreen(screen);
        }
        if (++age % REFRESH_TICKS == 0 && (minecraft.screen == screen || flying)) {
            ModNetwork.sendToServer(new CommandPacket(CommandPacket.Action.REFRESH, new CompoundTag()));
        }
    }

    @SubscribeEvent
    public static void onLeave(ClientPlayerNetworkEvent.LoggingOut event) {
        if (state.active()) {
            state = DirectorStatePacket.OVER;
            end(Minecraft.getInstance());
        }
        overview = new CompoundTag();
    }

    // ------------------------------------------------------------------ Keys and mouse

    private static boolean isDown(KeyMapping key) {
        InputConstants.Key bound = key.getKey();
        return bound.getType() == InputConstants.Type.KEYSYM && bound.getValue() != InputConstants.UNKNOWN.getValue()
                && InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(), bound.getValue());
    }

    /** With a screen open the game ignores the keys for walking. Here he can fly all the same. */
    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!state.active() || screen == null || minecraft.screen != screen || !(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        Input input = event.getInput();
        boolean free = !screen.isTyping() && state.watching() == null;
        input.up = free && isDown(minecraft.options.keyUp);
        input.down = free && isDown(minecraft.options.keyDown);
        input.left = free && isDown(minecraft.options.keyLeft);
        input.right = free && isDown(minecraft.options.keyRight);
        input.jumping = free && isDown(minecraft.options.keyJump);
        input.shiftKeyDown = free && isDown(minecraft.options.keyShift);
        input.forwardImpulse = input.up == input.down ? 0.0F : input.up ? 1.0F : -1.0F;
        input.leftImpulse = input.left == input.right ? 0.0F : input.left ? 1.0F : -1.0F;
        player.setSprinting(free && isDown(minecraft.options.keySprint) && input.forwardImpulse > 0.0F);
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (state.active() && flying && minecraft.screen == null && event.getAction() == GLFW.GLFW_PRESS && event.getKey() == GLFW.GLFW_KEY_F) {
            fly(false);
        }
    }

    /** While he flies, a click chooses whoever is in the middle of the screen, instead of what a spectator would do. */
    @SubscribeEvent
    public static void onClick(InputEvent.MouseButton.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!state.active() || !flying || minecraft.screen != null || screen == null || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        event.setCanceled(true);
        int button = event.getButton();
        double x = minecraft.getWindow().getGuiScaledWidth() * 0.5;
        double y = minecraft.getWindow().getGuiScaledHeight() * 0.5;
        Target target = Target.find(x, y, List.of());
        fly(false);
        screen.clickedWhileFlying(target, button);
    }

    // ------------------------------------------------------------------ Drawing

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (state.active() && event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            VIEW.remember(event);
        }
    }

    /** Otherwise the chat would lie below the list on the left. */
    @SubscribeEvent
    public static void onChat(CustomizeGuiOverlayEvent.Chat event) {
        if (state.active() && screen != null && Minecraft.getInstance().screen == screen) {
            event.setPosX(event.getPosX() + screen.leftSide());
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Pre event) {
        if (state.active()) {
            HisView.drawHand(event.getGuiGraphics(), event.getPartialTick());
            if (flying && screen != null) {
                screen.drawWhileFlying(event.getGuiGraphics(), event.getPartialTick());
            }
        }
    }
}
