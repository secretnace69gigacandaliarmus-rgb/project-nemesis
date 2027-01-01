package com.projectnemesis.client.director;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.client.ClientModEvents;
import com.projectnemesis.client.RivalSkins;
import com.projectnemesis.client.screen.RowList;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.director.Sighting;
import com.projectnemesis.networking.CommandPacket;
import com.projectnemesis.networking.DirectorPacket;
import com.projectnemesis.networking.DirectorStatePacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.networking.WatchPacket;
import com.projectnemesis.rival.Physique;
import com.projectnemesis.squad.Captain;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Route;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * The menu around the world in director mode. On the left is who exists, on the right everything about those who are selected,
 * in between is the world with their names and ways. A click chooses somebody, the right button opens a menu with everything
 * that can be done there, and while it is held the mouse turns the view.
 */
public class DirectorScreen extends Screen {
    private static final int BAR = 18;
    private static final int LEFT = 124;
    private static final int RIGHT = 158;
    private static final int GAP = 3;
    private static final int LABEL = 0xA8A8B8;
    private static final int TEXT = 0xE8E8E8;
    /** The mouse may move so far between pressing and letting go of a button, and it still is a click. */
    private static final double CLICK = 3.0;
    private static final int SEND_EVERY = 120;

    enum Tool { SELECT, PLACE, ROUTE, TREASURE, BASE }

    private enum Tab {
        INFO(30), BODY(42), ORDERS(42), PATH(30);

        private final int width;

        Tab(int width) {
            this.width = width;
        }
    }

    // What somebody has chosen stays for the next time
    private static Tool tool = Tool.SELECT;
    private static Tab tab = Tab.INFO;
    private static boolean panels = true;
    /** The same while somebody looks through the eyes of one of them. Then the whole screen is for what he sees. */
    private static boolean panelsInHisView;
    private static boolean allWays = true;
    private static int team;
    private static String kit = "";
    private static boolean asleep;

    private final Set<UUID> chosen = new LinkedHashSet<>();
    /** An order that still needs somebody or something it is about. */
    @Nullable
    private Duty pending;
    @Nullable
    private Popup popup;
    private RowList people;
    private RowList points;
    private double scrolled;
    private String layout = "";

    private boolean looks;
    private boolean turns;
    private double pressedX;
    private double pressedY;
    /** A point of a path that is being moved: whose, which one, and whether it is a new one. */
    @Nullable
    private UUID movesFor;
    private int moves;
    private boolean movesNew;
    private boolean moved;
    /** A rectangle around several of them. */
    private boolean frames;
    private double mouseX;
    private double mouseY;

    private long sentAt;
    private Component note = Component.empty();
    private long noteUntil;

    DirectorScreen() {
        super(Component.translatable("gui.projectnemesis.director"));
    }

    static MutableComponent text(String key, Object... args) {
        return Component.translatable("gui.projectnemesis.director." + key, args);
    }

    // ------------------------------------------------------------------ Size of everything

    /** Everything is drawn a little smaller than usual, so there is room for the world. */
    private static void adjustScale() {
        Window window = Minecraft.getInstance().getWindow();
        int usual = window.calculateScale(Minecraft.getInstance().options.guiScale().get(), Minecraft.getInstance().isEnforceUnicode());
        int roomy = Math.min(window.getWidth() / 600, window.getHeight() / 336);
        window.setGuiScale(Mth.clamp(roomy, Math.min(2, usual), usual));
    }

    private static void usualScale() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getWindow().setGuiScale(minecraft.getWindow().calculateScale(minecraft.options.guiScale().get(), minecraft.isEnforceUnicode()));
    }

    @Override
    public void added() {
        adjustScale();
    }

    @Override
    public void removed() {
        this.stopTurning();
        this.looks = false;
        this.movesFor = null;
        this.frames = false;
        this.popup = null;
        usualScale();
    }

    @Override
    public void resize(Minecraft minecraft, int width, int height) {
        adjustScale();
        super.resize(minecraft, minecraft.getWindow().getGuiScaledWidth(), minecraft.getWindow().getGuiScaledHeight());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ Who is selected

    private List<Sighting> everybody() {
        return DirectorClient.state().everybody();
    }

    /** The one whose details are shown. */
    @Nullable
    UUID first() {
        UUID last = null;
        for (UUID id : this.chosen) {
            last = id;
        }
        return last;
    }

    void choose(@Nullable UUID id, boolean more) {
        boolean had = id != null && this.chosen.contains(id);
        if (!more) {
            this.chosen.clear();
        }
        if (id != null && (!more || !had)) {
            this.chosen.add(id);
        } else if (more) {
            this.chosen.remove(id);
        }
        this.rebuild();
    }

    private void chooseTeam(int team, boolean more) {
        if (!more) {
            this.chosen.clear();
        }
        this.everybody().stream().map(Sighting::id).filter(id -> Overlay.teamOf(id) == team).forEach(this.chosen::add);
        this.rebuild();
    }

    Set<UUID> chosen() {
        return this.chosen;
    }

    /** Who gets an order: a whole team if it is complete, otherwise each of them, and everybody if nobody is selected. */
    private List<Group> groups() {
        if (this.chosen.isEmpty()) {
            return List.of(Group.ALL);
        }
        int team = Overlay.teamOf(this.first());
        Set<UUID> members = new LinkedHashSet<>();
        this.everybody().stream().map(Sighting::id).filter(id -> Overlay.teamOf(id) == team).forEach(members::add);
        return team != 0 && members.size() > 1 && members.equals(this.chosen) ? List.of(Group.squad(team)) : this.chosen.stream().map(Group::one).toList();
    }

    private Component groupName() {
        return this.chosen.isEmpty() ? text("everybody") : this.chosen.size() == 1 ? Overlay.nameOf(this.first()) : text("several", this.chosen.size());
    }

    // ------------------------------------------------------------------ Requests

    private static void command(CommandPacket.Action action, Consumer<CompoundTag> fill) {
        CompoundTag tag = new CompoundTag();
        fill.accept(tag);
        ModNetwork.sendToServer(new CommandPacket(action, tag));
    }

    private static void direct(DirectorPacket.Action action, Consumer<CompoundTag> fill) {
        CompoundTag tag = new CompoundTag();
        fill.accept(tag);
        DirectorClient.send(action, tag);
    }

    private void order(Duty duty, @Nullable UUID target) {
        for (Group group : this.groups()) {
            command(CommandPacket.Action.ORDER, tag -> {
                tag.putString("Group", group.write());
                tag.putString("Duty", duty.name());
                if (target != null) {
                    tag.putUUID("Target", target);
                }
            });
        }
        this.pending = null;
        this.say(text("ordered", this.groupName(), Component.translatable(duty.key())));
    }

    private void wake(boolean on) {
        for (Group group : this.groups()) {
            command(CommandPacket.Action.WAKE, tag -> {
                tag.putString("Group", group.write());
                tag.putBoolean("On", on);
            });
        }
    }

    private void equip(Loadout loadout, String kit, boolean likeTeam) {
        for (Group group : this.groups()) {
            command(CommandPacket.Action.EQUIP, tag -> {
                tag.putString("Group", group.write());
                tag.putString("Loadout", loadout.name());
                tag.putString("Kit", kit);
                tag.putBoolean("LikeTeam", likeTeam);
            });
        }
    }

    void watch(@Nullable UUID id) {
        direct(DirectorPacket.Action.WATCH, tag -> {
            if (id != null) {
                tag.putUUID("Nemesis", id);
            }
        });
    }

    void flyTo(UUID id) {
        direct(DirectorPacket.Action.FLY_TO, tag -> tag.putUUID("Nemesis", id));
    }

    private void sendRoute(UUID id, @Nullable Route route, int step) {
        direct(DirectorPacket.Action.ROUTE, tag -> {
            tag.putUUID("Nemesis", id);
            if (route != null) {
                tag.put("Route", route.save());
                tag.putInt("Step", step);
            }
        });
    }

    /** Another point at the end of the way of everybody who is selected. Without one this begins a new one. */
    void addPoint(BlockPos pos) {
        for (UUID id : this.chosen) {
            Sighting one = DirectorClient.sighting(id);
            Route old = one == null || one.route() == null || !Overlay.isHere(one.route()) ? null : one.route();
            this.sendRoute(id, old != null ? old.with(pos) : this.fresh(List.of(pos), Route.End.CARRY_ON), old != null ? one.step() : 0);
        }
    }

    private Route fresh(List<BlockPos> points, Route.End end) {
        return new Route(Objects.requireNonNull(this.minecraft.level).dimension(), points, end, true);
    }

    /** Changes something about the body of everybody who is selected. */
    private void shape(UnaryOperator<Physique> change) {
        for (UUID id : this.chosen) {
            CompoundTag about = Overlay.about(id);
            if (about == null) {
                continue;
            }
            CompoundTag now = change.apply(Physique.load(about.getCompound("Physique"))).save();
            about.put("Physique", now);
            direct(DirectorPacket.Action.PHYSIQUE, tag -> {
                tag.putUUID("Nemesis", id);
                tag.put("Physique", now);
            });
        }
    }

    private void vitals(Consumer<CompoundTag> fill) {
        for (UUID id : this.chosen) {
            direct(DirectorPacket.Action.VITALS, tag -> {
                tag.putUUID("Nemesis", id);
                fill.accept(tag);
            });
        }
    }

    /** While a slider is moved it does not send every single step. */
    private boolean maySend() {
        long now = Util.getMillis();
        if (now - this.sentAt < SEND_EVERY) {
            return false;
        }
        this.sentAt = now;
        return true;
    }

    private void say(Component text) {
        this.note = text;
        this.noteUntil = Util.getMillis() + 3500L;
    }

    // ------------------------------------------------------------------ Widgets

    private Flat.Press press(int x, int y, int width, int height, Component label, @Nullable Component tip, BooleanSupplier on, Runnable action) {
        return this.addRenderableWidget(new Flat.Press(x, y, width, height, label, tip, on, action));
    }

    private Flat.Press press(int x, int y, int width, String key, Runnable action) {
        return this.press(x, y, width, 16, text(key), text(key + ".tooltip"), () -> false, action);
    }

    private void rebuild() {
        if (this.minecraft != null && this.minecraft.screen == this) {
            this.rebuildWidgets();
        }
    }

    /** News from the server. What is on the screen only changes if it has to, so nobody is interrupted. */
    void changed() {
        this.chosen.removeIf(id -> DirectorClient.sighting(id) == null);
        if (!this.layout().equals(this.layout)) {
            this.rebuild();
        } else if (this.people != null) {
            this.fillLists();
        }
    }

    private String layout() {
        CompoundTag overview = DirectorClient.overview();
        StringBuilder key = new StringBuilder().append(tool).append(tab).append(this.showsPanels()).append(team).append(kit).append(asleep).append(this.chosen).append(this.everybody().size())
                .append(overview.getBoolean("Paused")).append(DirectorClient.state().watching()).append(overview.contains("Match"));
        for (Tag entry : overview.getList("Teams", Tag.TAG_COMPOUND)) {
            key.append(((CompoundTag) entry).getInt("Id")).append(((CompoundTag) entry).getString("Name")).append(((CompoundTag) entry).getString("Color"));
        }
        UUID first = this.first();
        CompoundTag about = first == null ? null : Overlay.about(first);
        if (about != null) {
            key.append(about.getString("Order")).append(about.getInt("Team")).append(about.getString("Loadout")).append(about.getString("Kit")).append(about.getString("Character"))
                    .append(about.getBoolean("Awake")).append(about.getCompound("Physique").getBoolean("Immortal"));
        }
        Sighting one = DirectorClient.sighting(first);
        if (one != null && one.route() != null) {
            key.append(one.route());
        }
        return key.toString();
    }

    @Override
    protected void init() {
        this.scrolled = this.people == null ? this.scrolled : this.people.scroll();
        this.people = null;
        this.points = null;
        this.layout = this.layout();
        int x = GAP;
        for (Tool each : Tool.values()) {
            String key = "tool." + each.name().toLowerCase(Locale.ROOT);
            this.press(x, 1, 56, 16, text(key), text(key + ".tooltip"), () -> tool == each && this.pending == null, () -> this.take(each));
            x += 58;
        }
        int right = this.width - GAP;
        this.press(right - 50, 1, 50, "leave", DirectorClient::toggle);
        this.press(right - 116, 1, 64, "commander", () -> command(CommandPacket.Action.OPEN, tag -> { }));
        boolean paused = DirectorClient.overview().getBoolean("Paused");
        this.press(right - 168, 1, 50, paused ? "all_go" : "all_stop", () -> command(CommandPacket.Action.WAKE, tag -> {
            tag.putString("Group", Group.ALL.write());
            tag.putBoolean("On", paused);
        }));
        if (!this.showsPanels()) {
            return;
        }
        int height = this.height - BAR - 16 - GAP * 2;
        this.people = this.addRenderableWidget(new RowList(GAP, BAR + GAP, LEFT, height - 38, 20));
        int below = BAR + GAP + height - 34;
        this.press(GAP, below, 61, 16, text("ways"), text("ways.tooltip"), () -> allWays, () -> allWays = !allWays);
        this.press(GAP + 63, below, 61, "hide", () -> this.hide(true));
        this.press(GAP, below + 18, LEFT, "fly", () -> DirectorClient.fly(true));
        if (tool == Tool.PLACE) {
            this.initPlacing();
        } else if (tool == Tool.TREASURE || tool == Tool.BASE) {
            this.initTeams();
        } else if (!this.chosen.isEmpty()) {
            this.initDetails();
        }
        this.fillLists();
        this.people.scrollTo(this.scrolled);
    }

    private void hide(boolean now) {
        if (DirectorClient.state().watching() == null) {
            panels = !now;
        } else {
            panelsInHisView = !now;
        }
        this.rebuild();
    }

    boolean showsPanels() {
        return DirectorClient.state().watching() == null ? panels : panelsInHisView;
    }

    /** So much room the list on the left takes. */
    int leftSide() {
        return this.showsPanels() ? LEFT + GAP * 2 : 0;
    }

    void take(Tool wanted) {
        tool = wanted;
        this.pending = null;
        this.rebuild();
    }

    private int side() {
        return this.width - RIGHT - GAP;
    }

    private interface Chosen {
        void team(int team);
    }

    /** One button for every team, and one for "no team". */
    private int teamButtons(int y, int selected, Chosen action) {
        int x = this.side() + 4;
        int i = 0;
        List<CompoundTag> teams = new ArrayList<>();
        teams.add(new CompoundTag());
        DirectorClient.overview().getList("Teams", Tag.TAG_COMPOUND).forEach(entry -> teams.add((CompoundTag) entry));
        for (CompoundTag entry : teams) {
            int id = entry.getInt("Id");
            Component name = id == 0 ? text("no_team") : read(entry, "Name");
            this.press(x + i % 2 * 76, y + i / 2 * 18, 74, 16, name, null, () -> id == selected, () -> action.team(id));
            i++;
        }
        return y + (i + 1) / 2 * 18;
    }

    private void initTeams() {
        team = this.exists(team) ? team : 0;
        int y = this.teamButtons(BAR + GAP + 18, team, chosen -> {
            team = chosen;
            this.rebuild();
        });
        this.press(this.side() + 4, y + 2, RIGHT - 8, "new_team", () -> command(CommandPacket.Action.NEW_TEAM, tag -> { }));
    }

    private boolean exists(int team) {
        return DirectorClient.overview().getList("Teams", Tag.TAG_COMPOUND).stream().anyMatch(entry -> ((CompoundTag) entry).getInt("Id") == team);
    }

    private void initPlacing() {
        team = this.exists(team) ? team : 0;
        int y = this.teamButtons(BAR + GAP + 18, team, chosen -> {
            team = chosen;
            this.rebuild();
        });
        int x = this.side() + 4;
        this.press(x, y + 2, RIGHT - 8, "new_team", () -> command(CommandPacket.Action.NEW_TEAM, tag -> { }));
        y += 30;
        Component name = kit.isEmpty() ? text("gear_of_team") : Component.literal(kit);
        this.press(x, y, RIGHT - 8, 16, text("gear", name), text("gear.tooltip"), () -> false, () -> this.popup = this.kitMenu(this.side() - 20, 60, name1 -> {
            kit = name1;
            this.rebuild();
        }));
        this.press(x, y + 18, RIGHT - 8, 16, text(asleep ? "asleep" : "awake"), text("asleep.tooltip"), () -> asleep, () -> {
            asleep = !asleep;
            this.rebuild();
        });
    }

    private Popup kitMenu(double x, double y, Consumer<String> action) {
        Popup menu = new Popup(x, y, text("which_kit"));
        menu.add(text("gear_of_team"), kit.isEmpty(), () -> action.accept(""));
        for (Tag entry : DirectorClient.overview().getList("Kits", Tag.TAG_COMPOUND)) {
            String name = ((CompoundTag) entry).getString("Name");
            menu.add(Component.literal(name), name.equals(kit), () -> action.accept(name));
        }
        return menu;
    }

    // Details of whoever is selected

    private void initDetails() {
        int x = this.side();
        int y = BAR + GAP + 26;
        int at = x + 4;
        for (Tab each : Tab.values()) {
            String key = "tab." + each.name().toLowerCase(Locale.ROOT);
            this.press(at, y, each.width, 14, text(key), null, () -> tab == each, () -> {
                tab = each;
                this.rebuild();
            });
            at += each.width + 2;
        }
        y += 18;
        switch (tab) {
            case INFO -> this.initInfo(x + 4, this.height - 16 - GAP * 2 - 38);
            case BODY -> this.initBody(x + 4, y);
            case ORDERS -> this.initOrders(x + 4, y + 24);
            case PATH -> this.initPath(x + 4, y);
        }
    }

    private void initInfo(int x, int y) {
        UUID id = this.first();
        boolean watched = id.equals(DirectorClient.state().watching());
        this.press(x, y, 74, watched ? "own_view" : "his_view", () -> this.watch(watched ? null : id));
        this.press(x + 76, y, 74, "fly_to", () -> this.flyTo(id));
        CompoundTag about = Overlay.about(id);
        boolean awake = about == null || about.getBoolean("Awake");
        this.press(x, y + 18, 74, awake ? "switch_off" : "switch_on", () -> this.wake(!awake));
        this.press(x + 76, y + 18, 74, "send_away", this::sendAway);
    }

    private void sendAway() {
        for (UUID id : List.copyOf(this.chosen)) {
            command(CommandPacket.Action.SEND_AWAY, tag -> tag.putUUID("Nemesis", id));
        }
        this.choose(null, false);
    }

    private interface Value {
        double of(CompoundTag about, Physique physique);
    }

    private static double most(double share) {
        // Small changes matter as long as there is little of it
        return Math.round(Math.pow(Physique.MOST_HEALTH, share));
    }

    private static String number(double value) {
        return value >= 10.0 || value == Math.rint(value) ? String.format(Locale.ROOT, "%.0f", value) : String.format(Locale.ROOT, "%.2f", value);
    }

    private static double between(double share, double least, double most) {
        return least + (most - least) * share;
    }

    private static double shareOf(double value, double least, double most) {
        return (value - least) / (most - least);
    }

    /** 1 is in the middle, so it is easy to get back to it. */
    private static double factor(double share, double least, double most) {
        double value = share < 0.5 ? between(share * 2.0, least, 1.0) : between(share * 2.0 - 1.0, 1.0, most);
        return Math.abs(value - 1.0) < 0.04 ? 1.0 : Math.round(value * 20.0) / 20.0;
    }

    private static double factorShare(double value, double least, double most) {
        return value < 1.0 ? shareOf(value, least, 1.0) * 0.5 : 0.5 + shareOf(value, 1.0, most) * 0.5;
    }

    private void initBody(int x, int y) {
        this.bodySliders.clear();
        this.bodySlider(x, y, "health", (about, body) -> about.getFloat("Health") / Math.max(1.0, body.health()),
                share -> Component.literal(number(Math.max(0.5, share * this.physique().health()))), share -> this.vitals(tag -> tag.putFloat("Health", (float) Math.max(0.5, share * this.physique().health()))));
        this.bodySlider(x, y + 19, "most_health", (about, body) -> Math.log(body.health()) / Math.log(Physique.MOST_HEALTH), share -> Component.literal(number(most(share))),
                share -> this.shape(old -> new Physique((float) most(share), old.size(), old.speed(), old.strength(), old.immortal())));
        this.bodySlider(x, y + 38, "size", (about, body) -> factorShare(body.size(), Physique.SMALLEST, Physique.LARGEST),
                share -> Component.literal("x" + number(factor(share, Physique.SMALLEST, Physique.LARGEST))),
                share -> this.shape(old -> new Physique(old.health(), (float) factor(share, Physique.SMALLEST, Physique.LARGEST), old.speed(), old.strength(), old.immortal())));
        this.bodySlider(x, y + 57, "speed", (about, body) -> factorShare(body.speed(), Physique.SLOWEST, Physique.FASTEST),
                share -> Component.literal("x" + number(factor(share, Physique.SLOWEST, Physique.FASTEST))),
                share -> this.shape(old -> new Physique(old.health(), old.size(), (float) factor(share, Physique.SLOWEST, Physique.FASTEST), old.strength(), old.immortal())));
        this.bodySlider(x, y + 76, "strength", (about, body) -> factorShare(body.strength(), 0.0, Physique.STRONGEST),
                share -> Component.literal("x" + number(factor(share, 0.0, Physique.STRONGEST))),
                share -> this.shape(old -> new Physique(old.health(), old.size(), old.speed(), (float) factor(share, 0.0, Physique.STRONGEST), old.immortal())));
        this.bodySlider(x, y + 95, "food", (about, body) -> about.getInt("Food") / 20.0, share -> Component.literal(number(Math.round(share * 20.0))),
                share -> this.vitals(tag -> tag.putInt("Food", (int) Math.round(share * 20.0))));
        this.press(x, y + 116, 74, 16, text("immortal"), text("immortal.tooltip"), () -> this.physique().immortal(),
                () -> this.shape(old -> new Physique(old.health(), old.size(), old.speed(), old.strength(), !old.immortal())));
        this.press(x + 76, y + 116, 74, "normal", () -> {
            this.shape(old -> Physique.NORMAL);
            this.rebuild();
        });
    }

    /** What one slider shows, and how to find that out. */
    private record BodySlider(Flat.Slide slide, Value value, java.util.function.DoubleConsumer changed, double[] wanted) {
    }

    private final List<BodySlider> bodySliders = new ArrayList<>();

    private void bodySlider(int x, int y, String key, Value value, java.util.function.DoubleFunction<Component> text, java.util.function.DoubleConsumer changed) {
        CompoundTag about = Overlay.about(this.first());
        double now = about == null ? 0.0 : value.of(about, Physique.load(about.getCompound("Physique")));
        double[] wanted = {Double.NaN};
        Flat.Slide slide = new Flat.Slide(x, y, RIGHT - 8, 17, text(key), text(key + ".tooltip"), now, text, share -> {
            wanted[0] = share;
            if (this.maySend()) {
                wanted[0] = Double.NaN;
                changed.accept(share);
            }
        });
        this.bodySliders.add(new BodySlider(this.addRenderableWidget(slide), value, changed, wanted));
    }

    private Physique physique() {
        CompoundTag about = this.chosen.isEmpty() ? null : Overlay.about(this.first());
        return about == null ? Physique.NORMAL : Physique.load(about.getCompound("Physique"));
    }

    private void initOrders(int x, int y) {
        CompoundTag about = Overlay.about(this.first());
        if (about == null) {
            return;
        }
        int width = RIGHT - 8;
        this.press(x, y, width, "give_order", () -> this.popup = this.orderMenu(this.side() - 40, 50));
        y = this.teamButtons(y + 20, about.getInt("Team"), team -> this.chosen.forEach(id -> command(CommandPacket.Action.JOIN, tag -> {
            tag.putUUID("Nemesis", id);
            tag.putInt("Team", team);
        }))) + 3;
        Personality character = Personality.byName(about.getString("Character"));
        this.press(x, y, width, 16, text("character", Component.translatable("personality.projectnemesis." + character.name().toLowerCase(Locale.ROOT))), text("character.tooltip"), () -> false, () -> {
            String next = Personality.values()[(character.ordinal() + 1) % Personality.values().length].name();
            this.chosen.forEach(id -> direct(DirectorPacket.Action.CHARACTER, tag -> {
                tag.putUUID("Nemesis", id);
                tag.putString("Character", next);
            }));
        });
        Loadout loadout = Loadout.byName(about.getString("Loadout"));
        Component gear = loadout == Loadout.KIT ? Component.literal(about.getString("Kit")) : Component.translatable(loadout.key());
        this.press(x, y + 18, width, 16, text("gear", gear), text("gear.tooltip"), () -> false, () -> this.popup = this.gearMenu(this.side() - 40, 50, about));
        this.press(x, y + 36, 74, "inventory", () -> command(CommandPacket.Action.INVENTORY, tag -> tag.putUUID("Nemesis", this.first())));
        this.press(x + 76, y + 36, 74, "look", () -> command(CommandPacket.Action.EDIT, tag -> tag.putUUID("Nemesis", this.first())));
    }

    private Popup gearMenu(double x, double y, CompoundTag about) {
        Popup menu = new Popup(x, y, text("which_kit"));
        menu.add(text("gear_of_team"), !about.getBoolean("OwnGear"), () -> this.equip(Loadout.OWN, "", true));
        for (Tag entry : DirectorClient.overview().getList("Kits", Tag.TAG_COMPOUND)) {
            String name = ((CompoundTag) entry).getString("Name");
            menu.add(Component.literal(name), name.equals(about.getString("Kit")), () -> this.equip(Loadout.KIT, name, false));
        }
        for (Loadout loadout : Loadout.values()) {
            if (loadout != Loadout.KIT && loadout != Loadout.LIKE_ME) {
                menu.add(Component.translatable(loadout.key()), false, () -> this.equip(loadout, "", false));
            }
        }
        return menu;
    }

    private Popup orderMenu(double x, double y) {
        Popup menu = new Popup(x, y, text("order_for", this.groupName()));
        for (Duty duty : Duty.values()) {
            boolean asks = duty == Duty.ATTACK || duty == Duty.GUARD || duty == Duty.PROTECT || duty == Duty.STEAL;
            menu.add(asks ? text("order_about", Component.translatable(duty.key())) : Component.translatable(duty.key()), () -> {
                if (asks) {
                    this.pending = duty;
                } else {
                    this.order(duty, null);
                }
            });
        }
        if (!this.chosen.isEmpty()) {
            menu.add(text("like_team"), () -> this.chosen.forEach(id -> command(CommandPacket.Action.FOLLOW, tag -> tag.putUUID("Nemesis", id))));
        }
        return menu;
    }

    private void initPath(int x, int y) {
        Sighting one = DirectorClient.sighting(this.first());
        Route route = one == null ? null : one.route();
        this.press(x, y, 74, 16, text("draw"), text("draw.tooltip"), () -> tool == Tool.ROUTE, () -> this.take(tool == Tool.ROUTE ? Tool.SELECT : Tool.ROUTE));
        this.press(x + 76, y, 74, "clear_path", () -> this.chosen.forEach(id -> this.sendRoute(id, null, 0))).active = route != null;
        if (route == null) {
            return;
        }
        Route.End next = Route.End.values()[(route.end().ordinal() + 1) % Route.End.values().length];
        this.press(x, y + 18, RIGHT - 8, 16, text("path_end", Component.translatable(route.end().key())), text("path_end.tooltip"), () -> false,
                () -> this.sendRoute(one.id(), new Route(route.dimension(), route.points(), next, route.runs()), one.step()));
        this.press(x, y + 36, RIGHT - 8, 16, text(route.runs() ? "path_runs" : "path_walks"), text("path_runs.tooltip"), () -> false,
                () -> this.sendRoute(one.id(), new Route(route.dimension(), route.points(), route.end(), !route.runs()), one.step()));
        this.points = this.addRenderableWidget(new RowList(x, y + 56, RIGHT - 8, this.height - 16 - GAP * 2 - 4 - y - 56, 12));
    }

    /** Without this point. A way without any points is none. */
    private void removePoint(UUID id, int point) {
        Sighting one = DirectorClient.sighting(id);
        if (one == null || one.route() == null || point >= one.route().points().size()) {
            return;
        }
        List<BlockPos> left = new ArrayList<>(one.route().points());
        left.remove(point);
        this.sendRoute(id, left.isEmpty() ? null : new Route(one.route().dimension(), left, one.route().end(), one.route().runs()), one.step() > point ? one.step() - 1 : one.step());
    }

    // ------------------------------------------------------------------ Lists

    private void fillLists() {
        List<RowList.Row> rows = new ArrayList<>();
        ListTag teams = DirectorClient.overview().getList("Teams", Tag.TAG_COMPOUND);
        for (Tag entry : teams) {
            CompoundTag tag = (CompoundTag) entry;
            List<Sighting> members = this.everybody().stream().filter(one -> Overlay.teamOf(one.id()) == tag.getInt("Id")).toList();
            rows.add(new TeamRow(tag.getInt("Id"), read(tag, "Name"), members.size()));
            members.forEach(one -> rows.add(new PersonRow(one)));
        }
        List<Sighting> alone = this.everybody().stream().filter(one -> !this.exists(Overlay.teamOf(one.id()))).toList();
        if (!teams.isEmpty() && !alone.isEmpty()) {
            rows.add(new TeamRow(0, text("no_team"), alone.size()));
        }
        alone.forEach(one -> rows.add(new PersonRow(one)));
        this.people.fill(rows);
        Sighting one = DirectorClient.sighting(this.first());
        if (this.points != null && one != null && one.route() != null) {
            List<RowList.Row> places = new ArrayList<>();
            for (int i = 0; i < one.route().points().size(); i++) {
                places.add(new PointRow(one.id(), i, one.route().points().get(i), i == one.step()));
            }
            this.points.fill(places);
        }
    }

    static Component read(CompoundTag tag, String key) {
        try {
            Component component = Component.Serializer.fromJson(tag.getString(key));
            return component == null ? Component.empty() : component;
        } catch (RuntimeException e) {
            return Component.literal(tag.getString(key));
        }
    }

    private final class TeamRow implements RowList.Row {
        private final int id;
        private final Component name;
        private final int members;

        private TeamRow(int id, Component name, int members) {
            this.id = id;
            this.name = name;
            this.members = members;
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            int color = Overlay.colorOf(this.id);
            graphics.fill(x, y + 13, x + width, y + 14, 0xFF000000 | color);
            graphics.drawString(font, Flat.cut(font, this.name.getString() + " (" + this.members + ")", width), x, y + 4, color);
        }

        @Override
        public void click(int x, int width) {
            DirectorScreen.this.chooseTeam(this.id, hasShiftDown() || hasControlDown());
        }
    }

    private final class PersonRow implements RowList.Row {
        private final Sighting one;

        private PersonRow(Sighting one) {
            this.one = one;
        }

        @Override
        public boolean selected() {
            return DirectorScreen.this.chosen.contains(this.one.id());
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            Sighting now = DirectorClient.sighting(this.one.id());
            Sighting seen = now == null ? this.one : now;
            Appearance appearance = RivalSkins.of(seen.id());
            PlayerFaceRenderer.draw(graphics, RivalSkins.look(appearance == null ? Appearance.DEFAULT : appearance).texture(), x, y, 16);
            int room = width - 20 - (mouseX >= 0 ? 12 : 0);
            graphics.drawString(font, Flat.cut(font, Overlay.nameOf(seen.id()).getString(), room), x + 19, y, seen.awake() && seen.alive() ? 0xFFFFFF : 0x909090, false);
            graphics.pose().pushPose();
            graphics.pose().translate(x + 19, y + 9, 0.0F);
            graphics.pose().scale(0.75F, 0.75F, 1.0F);
            graphics.drawString(font, Flat.cut(font, Overlay.activity(seen).getString(), (int) ((width - 20) / 0.75F)), 0, 0, LABEL, false);
            graphics.pose().popPose();
            if (seen.alive()) {
                float share = Mth.clamp(seen.health() / Math.max(1.0F, seen.most()), 0.0F, 1.0F);
                graphics.fill(x + 19, y + 15, x + width, y + 16, 0xFF402020);
                graphics.fill(x + 19, y + 15, x + 19 + Math.round((width - 19) * share), y + 16, 0xFF50D050);
            }
            if (mouseX >= 0 && seen.alive()) {
                // Through his eyes
                boolean over = mouseX > width - 13;
                graphics.renderOutline(x + width - 11, y + 1, 11, 7, over ? 0xFFFFFFFF : 0xFFA0A0B0);
                graphics.fill(x + width - 7, y + 3, x + width - 4, y + 6, over ? 0xFFFFFFFF : 0xFFA0A0B0);
            }
        }

        @Override
        public void click(int x, int width) {
            UUID id = this.one.id();
            if (x > width - 13 && this.one.alive()) {
                DirectorScreen.this.watch(id.equals(DirectorClient.state().watching()) ? null : id);
                DirectorScreen.this.choose(id, false);
                return;
            }
            long now = Util.getMillis();
            boolean twice = id.equals(DirectorScreen.this.clicked) && now - DirectorScreen.this.clickedAt < 350L;
            DirectorScreen.this.clicked = id;
            DirectorScreen.this.clickedAt = now;
            if (twice) {
                DirectorScreen.this.flyTo(id);
            }
            DirectorScreen.this.choose(id, hasShiftDown() || hasControlDown());
        }
    }

    @Nullable
    private UUID clicked;
    private long clickedAt;

    private final class PointRow implements RowList.Row {
        private final UUID id;
        private final int index;
        private final BlockPos place;
        private final boolean next;

        private PointRow(UUID id, int index, BlockPos place, boolean next) {
            this.id = id;
            this.index = index;
            this.place = place;
            this.next = next;
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            graphics.drawString(font, (this.index + 1) + ".  " + this.place.toShortString(), x, y, this.next ? 0xFFFFFF : LABEL, false);
            graphics.drawString(font, "x", x + width - 6, y, mouseX > width - 12 ? 0xFF6060 : LABEL, false);
        }

        /** A click on the cross takes it away, a click on the rest makes him go there next. */
        @Override
        public void click(int x, int width) {
            if (x > width - 12) {
                DirectorScreen.this.removePoint(this.id, this.index);
                return;
            }
            Sighting one = DirectorClient.sighting(this.id);
            if (one != null && one.route() != null) {
                DirectorScreen.this.sendRoute(this.id, one.route(), this.index);
            }
        }
    }

    // ------------------------------------------------------------------ Mouse

    private boolean onPanel(double x, double y) {
        boolean right = this.showsPanels() && x >= this.side() && y >= BAR && y < this.sideBottom();
        return y < BAR || x < this.leftSide() && y < this.height - 16 || right;
    }

    private int sideBottom() {
        boolean shown = tool == Tool.PLACE || tool == Tool.TREASURE || tool == Tool.BASE || !this.chosen.isEmpty();
        return !shown ? BAR : this.height - 16 - GAP;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (this.popup != null) {
            Runnable action = this.popup.click(x, y);
            this.popup = null;
            if (action != null) {
                action.run();
            }
            return true;
        }
        if (super.mouseClicked(x, y, button) || this.onPanel(x, y)) {
            return true;
        }
        this.setFocused(null);
        this.pressedX = x;
        this.pressedY = y;
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            this.looks = true;
        } else if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            this.act(Target.find(x, y, this.chosen));
        }
        return true;
    }

    /** The left button in the world. What it does depends on the tool. */
    void act(Target target) {
        if (this.pending != null) {
            this.aim(target);
            return;
        }
        boolean paths = tool == Tool.SELECT || tool == Tool.ROUTE;
        if (paths && target.onPath()) {
            this.movesFor = target.nemesis();
            this.movesNew = target.point() < 0;
            this.moves = this.movesNew ? target.insert() : target.point();
            this.moved = false;
            return;
        }
        boolean more = hasShiftDown() || hasControlDown();
        switch (tool) {
            case SELECT -> {
                if (target.isSomebody()) {
                    this.choose(target.nemesis(), more);
                } else {
                    this.frames = true;
                }
            }
            case PLACE -> {
                if (target.stand() != null) {
                    BlockPos pos = target.stand();
                    direct(DirectorPacket.Action.PLACE, tag -> {
                        tag.putLong("Pos", pos.asLong());
                        tag.putInt("Team", team);
                        tag.putString("Kit", kit);
                        tag.putBoolean("Asleep", asleep);
                    });
                }
            }
            case ROUTE -> {
                if (this.chosen.isEmpty() || more && target.isSomebody()) {
                    this.choose(target.nemesis(), more);
                    this.say(this.chosen.isEmpty() ? text("choose_first") : text("now_points"));
                } else if (target.stand() != null) {
                    this.addPoint(target.stand());
                }
            }
            case TREASURE -> {
                DirectorStatePacket.Mark mark = target.mark();
                BlockPos block = mark != null ? BlockPos.containing(mark.place()) : target.block();
                if (block != null) {
                    direct(DirectorPacket.Action.TREASURE, tag -> {
                        tag.putLong("Pos", block.asLong());
                        tag.putInt("Team", team);
                    });
                }
            }
            case BASE -> {
                if (team == 0) {
                    this.say(text("base_needs_team"));
                } else if (target.stand() != null) {
                    this.setBase(team, target.stand());
                }
            }
        }
    }

    private void setBase(int team, BlockPos pos) {
        direct(DirectorPacket.Action.BASE, tag -> {
            tag.putInt("Team", team);
            tag.putLong("Pos", pos.asLong());
        });
    }

    /** The order that was chosen before is about this. */
    private void aim(Target target) {
        Duty duty = this.pending;
        UUID about = null;
        if (duty.aboutTreasure()) {
            about = target.mark() == null ? null : target.mark().id();
        } else if (target.isSomebody()) {
            about = target.nemesis();
        } else if (target.entity() != null && (duty == Duty.ATTACK || target.entity() instanceof Player)) {
            about = target.entity().getUUID();
        }
        if (about == null) {
            this.say(text(duty.aboutTreasure() ? "click_treasure" : "click_somebody"));
        } else {
            this.order(duty, about);
        }
    }

    private void startTurning() {
        if (!this.turns && DirectorClient.state().watching() == null) {
            this.turns = true;
            Window window = this.minecraft.getWindow();
            InputConstants.grabOrReleaseMouse(window.getWindow(), InputConstants.CURSOR_DISABLED, this.minecraft.mouseHandler.xpos(), this.minecraft.mouseHandler.ypos());
        }
    }

    private void stopTurning() {
        if (this.turns) {
            this.turns = false;
            Window window = this.minecraft.getWindow();
            InputConstants.grabOrReleaseMouse(window.getWindow(), InputConstants.CURSOR_NORMAL, this.pressedX * window.getScreenWidth() / window.getGuiScaledWidth(),
                    this.pressedY * window.getScreenHeight() / window.getGuiScaledHeight());
        }
    }

    /** The same sensitivity as in the game itself. */
    private void turn(double dx, double dy) {
        Window window = this.minecraft.getWindow();
        double sensitivity = this.minecraft.options.sensitivity().get() * 0.6 + 0.2;
        double factor = sensitivity * sensitivity * sensitivity * 8.0 * window.getScreenWidth() / window.getGuiScaledWidth();
        if (this.minecraft.player != null) {
            this.minecraft.player.turn(dx * factor, dy * factor * (this.minecraft.options.invertYMouse().get() ? -1.0 : 1.0));
        }
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dragX, double dragY) {
        if (this.looks && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (this.turns || Math.hypot(x - this.pressedX, y - this.pressedY) > CLICK) {
                this.startTurning();
                if (this.turns) {
                    this.turn(dragX, dragY);
                }
            }
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && (this.movesFor != null || this.frames)) {
            this.moved |= Math.hypot(x - this.pressedX, y - this.pressedY) > CLICK;
            return true;
        }
        return super.mouseDragged(x, y, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && this.looks) {
            this.looks = false;
            if (this.turns) {
                this.stopTurning();
            } else {
                this.openMenu(x, y, Target.find(x, y, this.chosen));
            }
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.movesFor != null) {
            BlockPos stand = Target.find(x, y, List.of()).stand();
            if (stand != null && (this.moved || this.movesNew)) {
                this.movePoint(this.movesFor, this.moves, this.movesNew, stand);
            }
            this.movesFor = null;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.frames) {
            this.frames = false;
            this.chooseFrame(x, y);
            return true;
        }
        for (BodySlider slider : this.bodySliders) {
            if (!Double.isNaN(slider.wanted[0])) {
                // The last step, which came too soon after the one before
                slider.changed.accept(slider.wanted[0]);
                slider.wanted[0] = Double.NaN;
            }
        }
        return super.mouseReleased(x, y, button);
    }

    /** Puts a point of his way somewhere else, or a new one in between. He goes there before he goes on. */
    void movePoint(UUID id, int index, boolean fresh, BlockPos to) {
        Sighting one = DirectorClient.sighting(id);
        if (one == null) {
            return;
        }
        Route old = one.route();
        if (old == null) {
            this.sendRoute(id, this.fresh(List.of(to), Route.End.CARRY_ON), 0);
            return;
        }
        List<BlockPos> points = new ArrayList<>(old.points());
        if (fresh) {
            points.add(Mth.clamp(index, 0, points.size()), to);
        } else if (index < points.size()) {
            points.set(index, to);
        }
        int step = fresh && index < one.step() ? one.step() + 1 : one.step();
        this.sendRoute(id, new Route(old.dimension(), points, old.end(), old.runs()), step);
    }

    private void chooseFrame(double x, double y) {
        boolean more = hasShiftDown() || hasControlDown();
        if (!more) {
            this.chosen.clear();
        }
        if (this.moved) {
            double left = Math.min(x, this.pressedX);
            double right = Math.max(x, this.pressedX);
            double top = Math.min(y, this.pressedY);
            double bottom = Math.max(y, this.pressedY);
            for (Sighting one : this.everybody()) {
                WorldView.Spot spot = one.here() && one.alive() ? DirectorClient.VIEW.project(DirectorClient.place(one, 1.0F).add(0.0, 0.9, 0.0)) : null;
                if (spot != null && spot.x() >= left && spot.x() <= right && spot.y() >= top && spot.y() <= bottom) {
                    this.chosen.add(one.id());
                }
            }
        }
        this.moved = false;
        this.rebuild();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        if (this.popup != null) {
            this.popup.scroll(delta);
            return true;
        }
        if (super.mouseScrolled(x, y, delta) || this.onPanel(x, y)) {
            return true;
        }
        if (DirectorClient.state().watching() == null) {
            this.say(text("flying_speed", number(DirectorClient.changeSpeed(delta))));
        }
        return true;
    }

    void clickedWhileFlying(Target target, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            this.openMenu(this.width * 0.5, this.height * 0.5, target);
        } else if (target.isSomebody()) {
            this.choose(target.nemesis(), false);
        }
    }

    // ------------------------------------------------------------------ The menu of the right button

    void openMenu(double x, double y, Target target) {
        this.pending = null;
        Popup menu = this.menu(x, y, target);
        this.popup = menu.isEmpty() ? null : menu;
    }

    @Nullable
    Popup popup() {
        return this.popup;
    }

    private Popup menu(double x, double y, Target target) {
        DirectorStatePacket.Mark mark = target.mark();
        if (target.point() >= 0) {
            return new Popup(x, y, Overlay.nameOf(target.nemesis()))
                    .add(text("menu.remove_point"), () -> this.removePoint(target.nemesis(), target.point()))
                    .add(text("clear_path"), () -> this.sendRoute(target.nemesis(), null, 0));
        }
        if (target.isSomebody()) {
            return this.menuOf(x, y, target.nemesis());
        }
        if (target.entity() != null) {
            LivingEntity entity = target.entity();
            Popup menu = new Popup(x, y, entity.getDisplayName());
            menu.add(text("menu.attack", this.groupName()), () -> this.order(Duty.ATTACK, entity.getUUID()));
            menu.add(text("menu.guard", this.groupName()), () -> this.order(Duty.GUARD, entity.getUUID()));
            if (entity instanceof Player) {
                menu.add(text("menu.hunt", this.groupName()), () -> this.order(Duty.HUNT, entity.getUUID()));
            }
            return menu;
        }
        if (mark != null) {
            return this.menuOfTreasure(x, y, mark);
        }
        return this.menuOfPlace(x, y, target);
    }

    private Popup menuOf(double x, double y, UUID id) {
        Popup menu = new Popup(x, y, Overlay.nameOf(id));
        boolean watched = id.equals(DirectorClient.state().watching());
        menu.add(text(watched ? "own_view" : "his_view"), () -> this.watch(watched ? null : id));
        if (!this.chosen.contains(id)) {
            if (!this.chosen.isEmpty()) {
                menu.add(text("menu.attack", this.groupName()), () -> this.order(Duty.ATTACK, id));
                menu.add(text("menu.guard", this.groupName()), () -> this.order(Duty.GUARD, id));
            }
            menu.add(text("menu.select"), () -> this.choose(id, false));
        }
        CompoundTag about = Overlay.about(id);
        boolean awake = about == null || about.getBoolean("Awake");
        menu.add(text("give_order"), () -> {
            this.choose(id, false);
            this.popup = this.orderMenu(x, y);
        });
        menu.add(text("inventory"), () -> command(CommandPacket.Action.INVENTORY, tag -> tag.putUUID("Nemesis", id)));
        menu.add(text("draw"), () -> {
            this.choose(id, false);
            this.take(Tool.ROUTE);
            this.say(text("now_points"));
        });
        menu.add(text(awake ? "switch_off" : "switch_on"), () -> command(CommandPacket.Action.WAKE, tag -> {
            tag.putString("Group", Group.one(id).write());
            tag.putBoolean("On", !awake);
        }));
        menu.add(text("send_away"), () -> command(CommandPacket.Action.SEND_AWAY, tag -> tag.putUUID("Nemesis", id)));
        return menu;
    }

    private Popup menuOfTreasure(double x, double y, DirectorStatePacket.Mark mark) {
        Popup menu = new Popup(x, y, text("treasure"));
        menu.add(text("menu.protect", this.groupName()), () -> this.order(Duty.PROTECT, mark.id()));
        menu.add(text("menu.steal", this.groupName()), () -> this.order(Duty.STEAL, mark.id()));
        menu.add(text("menu.nobodys"), mark.team() == 0, () -> this.giveTreasure(mark.id(), 0));
        for (Tag entry : DirectorClient.overview().getList("Teams", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) entry;
            menu.add(text("menu.belongs_to", read(tag, "Name")), mark.team() == tag.getInt("Id"), () -> this.giveTreasure(mark.id(), tag.getInt("Id")));
        }
        menu.add(text("menu.no_treasure"), () -> command(CommandPacket.Action.UNMARK, tag -> tag.putUUID("Treasure", mark.id())));
        return menu;
    }

    private void giveTreasure(UUID id, int team) {
        command(CommandPacket.Action.GIVE_TREASURE, tag -> {
            tag.putUUID("Treasure", id);
            tag.putInt("Team", team);
        });
    }

    private Popup menuOfPlace(double x, double y, Target target) {
        BlockPos stand = target.stand();
        Popup menu = new Popup(x, y, stand == null ? text("nothing_here") : Component.literal(stand.toShortString()));
        if (stand == null) {
            return this.chosen.isEmpty() ? menu : menu.add(text("menu.unselect"), () -> this.choose(null, false));
        }
        if (!this.chosen.isEmpty()) {
            Component who = this.groupName();
            menu.add(text("menu.go_stay", who), () -> this.chosen.forEach(id -> this.sendRoute(id, this.fresh(List.of(stand), Route.End.STAY), 0)));
            menu.add(text("menu.go_on", who), () -> this.chosen.forEach(id -> this.sendRoute(id, this.fresh(List.of(stand), Route.End.CARRY_ON), 0)));
            if (this.chosen.stream().map(DirectorClient::sighting).anyMatch(one -> one != null && one.route() != null)) {
                menu.add(text("menu.add_point"), () -> this.addPoint(stand));
                menu.add(text("clear_path"), () -> this.chosen.forEach(id -> this.sendRoute(id, null, 0)));
            }
            menu.add(text("menu.put", who), () -> this.chosen.forEach(id -> direct(DirectorPacket.Action.PUT, tag -> {
                tag.putUUID("Nemesis", id);
                tag.putLong("Pos", stand.asLong());
            })));
        }
        menu.add(text("menu.place"), () -> direct(DirectorPacket.Action.PLACE, tag -> {
            tag.putLong("Pos", stand.asLong());
            tag.putInt("Team", this.chosen.isEmpty() ? 0 : Overlay.teamOf(this.first()));
        }));
        if (target.block() != null) {
            BlockPos block = target.block();
            menu.add(text("menu.treasure"), () -> direct(DirectorPacket.Action.TREASURE, tag -> {
                tag.putLong("Pos", block.asLong());
                tag.putInt("Team", this.chosen.isEmpty() ? 0 : Overlay.teamOf(this.first()));
            }));
        }
        for (Tag entry : DirectorClient.overview().getList("Teams", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) entry;
            menu.add(text("menu.base", read(tag, "Name")), () -> this.setBase(tag.getInt("Id"), stand));
        }
        return menu;
    }

    // ------------------------------------------------------------------ Keys

    boolean isTyping() {
        return this.getFocused() instanceof EditBox;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        InputConstants.Key pressed = InputConstants.getKey(key, scanCode);
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            this.escape();
            return true;
        }
        if (ClientModEvents.DIRECTOR.isActiveAndMatches(pressed)) {
            DirectorClient.toggle();
            return true;
        }
        if (ClientModEvents.COMMANDER.isActiveAndMatches(pressed)) {
            command(CommandPacket.Action.OPEN, tag -> { });
            return true;
        }
        if (this.minecraft.options.keyChat.isActiveAndMatches(pressed) || this.minecraft.options.keyCommand.isActiveAndMatches(pressed)) {
            this.minecraft.setScreen(new ChatScreen(this.minecraft.options.keyCommand.isActiveAndMatches(pressed) ? "/" : ""));
            return true;
        }
        if (key >= GLFW.GLFW_KEY_1 && key < GLFW.GLFW_KEY_1 + Tool.values().length) {
            this.take(Tool.values()[key - GLFW.GLFW_KEY_1]);
            return true;
        }
        UUID watching = DirectorClient.state().watching();
        switch (key) {
            case GLFW.GLFW_KEY_F -> DirectorClient.fly(true);
            case GLFW.GLFW_KEY_H -> this.hide(this.showsPanels());
            case GLFW.GLFW_KEY_F5 -> this.minecraft.options.setCameraType(this.minecraft.options.getCameraType().cycle());
            case GLFW.GLFW_KEY_V -> {
                if (watching != null) {
                    this.watch(null);
                } else if (this.first() != null) {
                    this.watch(this.first());
                }
            }
            case GLFW.GLFW_KEY_C -> {
                if (this.first() != null) {
                    this.flyTo(this.first());
                }
            }
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT -> this.watchNext(key == GLFW.GLFW_KEY_RIGHT ? 1 : -1);
            default -> {
                return super.keyPressed(key, scanCode, modifiers);
            }
        }
        return true;
    }

    /** First whatever is open, then the tool, then who is selected, and only then the menu of the game. */
    private void escape() {
        if (this.popup != null) {
            this.popup = null;
        } else if (this.pending != null) {
            this.pending = null;
        } else if (DirectorClient.state().watching() != null) {
            this.watch(null);
        } else if (tool != Tool.SELECT) {
            this.take(Tool.SELECT);
        } else if (!this.chosen.isEmpty()) {
            this.choose(null, false);
        } else {
            this.minecraft.setScreen(new PauseScreen(true));
        }
    }

    /** From one to the next, always in the same order. */
    void watchNext(int direction) {
        List<UUID> alive = this.everybody().stream().filter(Sighting::alive).map(Sighting::id).toList();
        if (!alive.isEmpty()) {
            UUID from = DirectorClient.state().watching() != null ? DirectorClient.state().watching() : this.first();
            UUID next = alive.get(Math.floorMod(alive.indexOf(from) + direction, alive.size()));
            if (DirectorClient.state().watching() != null) {
                this.watch(next);
            }
            this.choose(next, false);
        }
    }

    // ------------------------------------------------------------------ Every tick

    @Override
    public void tick() {
        this.children().forEach(child -> {
            if (child instanceof EditBox box) {
                box.tick();
            }
        });
        UUID first = this.first();
        CompoundTag about = first == null ? null : Overlay.about(first);
        if (about != null && tab == Tab.BODY) {
            Sighting one = DirectorClient.sighting(first);
            if (one != null && one.alive()) {
                // Several times per second, while the rest only comes twice
                about.putFloat("Health", one.health());
                about.putInt("Food", one.food());
            }
            Physique physique = Physique.load(about.getCompound("Physique"));
            this.bodySliders.forEach(slider -> slider.slide.show(slider.value.of(about, physique)));
        }
    }

    // ------------------------------------------------------------------ Drawing

    void drawWhileFlying(GuiGraphics graphics, float partialTick) {
        Overlay.draw(graphics, partialTick, this.chosen, allWays);
        Font font = Minecraft.getInstance().font;
        Component help = text("help.flying");
        graphics.fill(0, graphics.guiHeight() - 13, font.width(help) + 8, graphics.guiHeight(), Flat.BACKGROUND);
        graphics.drawString(font, help, 4, graphics.guiHeight() - 10, TEXT, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        UUID watching = DirectorClient.state().watching();
        Overlay.draw(graphics, partialTick, this.chosen, allWays && watching == null);
        this.drawPointer(graphics);
        if (watching != null) {
            HisView.drawCrosshair(graphics, this.width, this.height);
            HisView.drawBelt(graphics, this.width, this.height - 14);
            HisView.drawKeys(graphics, this.leftSide() + 6, this.height - 66);
            this.drawThoughts(graphics, watching);
        }
        graphics.fill(0, 0, this.width, BAR, Flat.BACKGROUND);
        if (this.showsPanels()) {
            graphics.fill(0, BAR, LEFT + GAP * 2, this.height - 16, Flat.BACKGROUND);
            if (this.sideBottom() > BAR) {
                graphics.fill(this.side(), BAR, this.width, this.sideBottom(), Flat.BACKGROUND);
                this.drawSide(graphics);
            }
        }
        this.drawHelp(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        if (this.popup != null) {
            this.popup.draw(graphics, mouseX, mouseY);
        }
    }

    /** What would happen with a click right here. */
    private void drawPointer(GuiGraphics graphics) {
        if (this.turns || this.popup != null || this.onPanel(this.mouseX, this.mouseY)) {
            return;
        }
        WorldView view = DirectorClient.VIEW;
        if (this.frames && this.moved) {
            int left = (int) Math.min(this.mouseX, this.pressedX);
            int top = (int) Math.min(this.mouseY, this.pressedY);
            int width = (int) Math.abs(this.mouseX - this.pressedX);
            int height = (int) Math.abs(this.mouseY - this.pressedY);
            graphics.fill(left, top, left + width, top + height, 0x304A62C8);
            graphics.renderOutline(left, top, width, height, 0xC0A0B0FF);
            return;
        }
        if (this.movesFor != null) {
            BlockPos stand = Target.find(this.mouseX, this.mouseY, List.of()).stand();
            Sighting one = DirectorClient.sighting(this.movesFor);
            if (stand != null && one != null && (this.moved || this.movesNew)) {
                Vec3 place = Overlay.above(stand);
                view.box(graphics, new AABB(place.x - 0.3, place.y, place.z - 0.3, place.x + 0.3, place.y + 0.2, place.z + 0.3), 0xFFFFFFFF, 1.0F);
                List<BlockPos> points = one.route() == null ? List.of() : one.route().points();
                int before = this.moves - 1;
                int after = this.movesNew ? this.moves : this.moves + 1;
                Vec3 from = before >= 0 && before < points.size() ? Overlay.above(points.get(before)) : DirectorClient.place(one, 1.0F);
                view.line(graphics, from, place, 0xFFFFFFFF, 1.0F);
                if (after < points.size()) {
                    view.line(graphics, place, Overlay.above(points.get(after)), 0xFFFFFFFF, 1.0F);
                } else if (one.goal() != null && points.isEmpty()) {
                    view.line(graphics, place, Overlay.above(one.goal()), 0xFFFFFFFF, 1.0F);
                }
            }
            return;
        }
        Target target = Target.find(this.mouseX, this.mouseY, this.chosen);
        if (this.pending == null && target.onPath() && (tool == Tool.SELECT || tool == Tool.ROUTE)) {
            graphics.renderOutline((int) this.mouseX - 4, (int) this.mouseY - 4, 9, 9, 0xFFFFFFFF);
            return;
        }
        boolean places = tool == Tool.PLACE || tool == Tool.BASE || tool == Tool.ROUTE && !this.chosen.isEmpty();
        if (this.pending == null && places && target.stand() != null) {
            BlockPos pos = target.stand();
            double height = tool == Tool.PLACE ? 1.8 : 0.1;
            double half = tool == Tool.PLACE ? 0.3 : 0.5;
            int color = tool == Tool.ROUTE ? Overlay.colorOf(Overlay.teamOf(this.first())) : Overlay.colorOf(team);
            view.box(graphics, new AABB(pos.getX() + 0.5 - half, pos.getY(), pos.getZ() + 0.5 - half, pos.getX() + 0.5 + half, pos.getY() + height, pos.getZ() + 0.5 + half), 0xE0000000 | color, 1.2F);
        } else if (this.pending == null && tool == Tool.TREASURE && target.block() != null) {
            view.box(graphics, new AABB(target.block()).inflate(0.01), 0xFFFFD700, 1.2F);
        } else if (target.isSomebody() || target.entity() != null) {
            Entity entity = target.entity() != null ? target.entity() : DirectorClient.body(target.nemesis());
            if (entity != null) {
                view.box(graphics, entity.getBoundingBox().inflate(0.08), this.pending != null ? 0xFFFF6060 : 0xC0FFFFFF, 1.0F);
            }
        }
    }

    private void drawHelp(GuiGraphics graphics) {
        graphics.fill(0, this.height - 16, this.width, this.height, Flat.BACKGROUND);
        Component help = Util.getMillis() < this.noteUntil ? this.note : this.help();
        graphics.drawString(this.font, Flat.cut(this.font, help.getString(), this.width - 10), 5, this.height - 12, Util.getMillis() < this.noteUntil ? 0xFFFF80 : TEXT, false);
    }

    private Component help() {
        if (this.pending != null) {
            return text("help.pending", Component.translatable(this.pending.key()), text(this.pending.aboutTreasure() ? "click_treasure" : "click_somebody"));
        }
        if (DirectorClient.state().watching() != null) {
            return text("help.watching");
        }
        return tool == Tool.SELECT && !this.chosen.isEmpty() ? text("help.selected") : text("help." + tool.name().toLowerCase(Locale.ROOT));
    }

    /** Who this is, what he has in mind, and how sure he is. */
    private void drawThoughts(GuiGraphics graphics, UUID id) {
        WatchPacket watch = DirectorClient.watch();
        Sighting one = DirectorClient.sighting(id);
        if (one == null) {
            return;
        }
        List<Component> lines = new ArrayList<>();
        lines.add(one.alive() ? Component.empty().append(Overlay.nameOf(id)).append(": ").append(Overlay.activity(one)) : text("he_is_dead", Overlay.nameOf(id)));
        Entity target = watch == null || watch.target() < 0 || this.minecraft.level == null ? null : this.minecraft.level.getEntity(watch.target());
        if (one.alive() && target != null) {
            lines.add(text("thinks_of", target.getDisplayName(), Math.round(target.distanceTo(this.minecraft.getCameraEntity() == null ? target : this.minecraft.getCameraEntity()))));
        }
        if (one.alive() && watch != null && watch.chance() >= 0.0F) {
            lines.add(text("chance", Math.round(watch.chance() * 100.0F)));
        }
        int width = lines.stream().mapToInt(this.font::width).max().orElse(0) + 10;
        int left = (this.width - width) / 2;
        graphics.fill(left, BAR + 3, left + width, BAR + 7 + lines.size() * 11, Flat.BACKGROUND);
        for (int i = 0; i < lines.size(); i++) {
            graphics.drawCenteredString(this.font, lines.get(i), this.width / 2, BAR + 6 + i * 11, i == 0 ? 0xFFFFFF : LABEL);
        }
    }

    private void drawSide(GuiGraphics graphics) {
        int x = this.side() + 4;
        int y = BAR + GAP + 2;
        if (tool == Tool.PLACE || tool == Tool.TREASURE || tool == Tool.BASE) {
            graphics.drawString(this.font, text("for_team"), x, y + 2, LABEL, false);
            return;
        }
        UUID id = this.first();
        CompoundTag about = id == null ? null : Overlay.about(id);
        Sighting one = DirectorClient.sighting(id);
        if (about == null || one == null) {
            return;
        }
        Appearance appearance = RivalSkins.of(id);
        PlayerFaceRenderer.draw(graphics, RivalSkins.look(appearance == null ? Appearance.DEFAULT : appearance).texture(), x, y, 20);
        graphics.drawString(this.font, Flat.cut(this.font, this.chosen.size() > 1 ? text("several", this.chosen.size()).getString() : Overlay.nameOf(id).getString(), RIGHT - 32), x + 24, y + 1,
                Overlay.colorOf(about.getInt("Team")), false);
        graphics.drawString(this.font, Flat.cut(this.font, Overlay.activity(one).getString(), RIGHT - 32), x + 24, y + 12, LABEL, false);
        y += 44;
        switch (tab) {
            case INFO -> this.drawInfo(graphics, x, y, about, one);
            case ORDERS -> {
                graphics.drawString(this.font, text("order_now"), x, y, LABEL, false);
                graphics.drawString(this.font, Flat.cut(this.font, read(about, "Order").getString(), RIGHT - 8), x, y + 11, TEXT, false);
            }
            case PATH -> {
                if (one.route() == null) {
                    graphics.drawWordWrap(this.font, text("no_path"), x, y + 24, RIGHT - 8, LABEL);
                }
            }
            case BODY -> { }
        }
    }

    private int line(GuiGraphics graphics, int x, int y, String key, Component value) {
        Component label = text("info." + key);
        graphics.drawString(this.font, label, x, y, LABEL, false);
        String text = Flat.cut(this.font, value.getString(), RIGHT - 12 - this.font.width(label));
        graphics.drawString(this.font, text, x + RIGHT - 8 - this.font.width(text), y, TEXT, false);
        return y + 11;
    }

    private void drawInfo(GuiGraphics graphics, int x, int y, CompoundTag about, Sighting one) {
        int bottom = this.height - 16 - GAP * 2 - 42;
        if (one.alive()) {
            y = this.line(graphics, x, y, "health", Component.literal(number(one.health()) + " / " + number(one.most())));
            y = this.line(graphics, x, y, "food", Component.literal(one.food() + " / 20"));
            y = this.line(graphics, x, y, "armor", Component.literal(Integer.toString(about.getInt("Armor"))));
        }
        if (one.fighting()) {
            y = this.line(graphics, x, y, "chance", Component.literal(Math.round(one.chance() * 100.0F) + " %"));
        }
        if (about.contains("Against")) {
            y = this.line(graphics, x, y, "against", read(about, "Against"));
        }
        BlockPos goal = one.goal();
        if (goal != null) {
            double away = Math.sqrt(goal.distToCenterSqr(one.place()));
            y = this.line(graphics, x, y, "goes_to", text("info.goal", goal.toShortString(), Math.round(away)));
        } else if (one.alive()) {
            y = this.line(graphics, x, y, "is_at", Component.literal(about.getString("Place")));
        }
        if (one.role() >= 0 && one.role() < Captain.Role.values().length) {
            y = this.line(graphics, x, y, "role", Component.translatable("role.projectnemesis." + Captain.Role.values()[one.role()].name().toLowerCase(Locale.ROOT)));
        }
        y = this.line(graphics, x, y, "order", read(about, "Order"));
        y = this.line(graphics, x, y, "level", Component.literal(Integer.toString(about.getInt("Level"))));
        y = this.line(graphics, x, y, "record", Component.literal(about.getInt("Kills") + " / " + about.getInt("Deaths")));
        if (y + 18 < bottom) {
            ListTag worn = about.getList("Worn", Tag.TAG_COMPOUND);
            for (int i = 0; i < worn.size(); i++) {
                int at = x + i * 24;
                graphics.fill(at, y + 2, at + 18, y + 20, 0x40FFFFFF);
                ItemStack stack = ItemStack.of(worn.getCompound(i));
                graphics.renderItem(stack, at + 1, y + 3);
                graphics.renderItemDecorations(this.font, stack, at + 1, y + 3);
            }
        }
    }
}
