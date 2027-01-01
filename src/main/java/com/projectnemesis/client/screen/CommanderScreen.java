package com.projectnemesis.client.screen;

import com.projectnemesis.client.RivalSkins;
import com.projectnemesis.client.director.DirectorClient;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.networking.CommandPacket;
import com.projectnemesis.networking.CommandPacket.Action;
import com.projectnemesis.networking.CommanderPacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Squad;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The screen of the commander tool. One page for single Nemesis, one for teams, one for games. It shows what the server
 * tells it and sends every click back as a request, so it never decides anything itself.
 */
public class CommanderScreen extends Screen {
    private static final int WIDTH = NemesisEditorScreen.WIDTH;
    private static final int HEIGHT = NemesisEditorScreen.HEIGHT;
    private static final int LIST_X = 8;
    private static final int LIST_WIDTH = 142;
    private static final int SIDE_X = 157;
    private static final int SIDE_WIDTH = 151;
    private static final int HALF = 74;
    private static final int TOP = 30;
    private static final int BOTTOM = HEIGHT - 26;
    private static final int BUTTON = 20;
    private static final int REFRESH_TICKS = 10;
    /** On the page with the orders: where the list of targets begins. */
    private static final int TARGETS = 24 + (Duty.values().length + 1) / 2 * 22 + 2;

    private static final int LABEL = NemesisEditorScreen.LABEL;
    private static final int TEXT = NemesisEditorScreen.TEXT;
    private static final int FAINT = 0x808090;
    private static final int[] TIMES = {0, 1, 2, 3, 5, 10, 15, 20, 30, 45, 60};
    private static final int[] GOALS = {0, 1, 2, 3, 5, 10, 15, 20, 30, 50, 100};

    private enum Page { NEMESIS, TEAMS, GAMES, KITS }

    /** The page and the rules of the last game stay for the next time. */
    private static Page page = Page.NEMESIS;
    private static Match.Rules rules = Match.Rules.DEFAULT;

    private CompoundTag overview;
    /** Selected on the first page. */
    @Nullable
    private UUID nemesis;
    /** Selected on the second page, 0 is everybody. */
    private int team;
    /** The page with the orders is open. */
    private boolean ordering;
    /** The page is open on which one chooses what somebody brings along. */
    private boolean equipping;
    /** Selected on the last page, and who gets this kit. */
    private String kit = "";
    private Group receiver = Group.ALL;
    /** The order that still needs a target. */
    private Duty duty = Duty.HUNT;
    /** Everything the widgets depend on. If it stays the same, they stay as well, so nobody is interrupted while typing. */
    private String layout = "";
    private int left;
    private int top;
    private int age;
    private RowList list;
    private RowList sideList;
    private double listScroll;
    private double sideScroll;

    private CommanderScreen(CompoundTag overview) {
        super(Component.translatable("gui.projectnemesis.commander"));
        this.overview = overview;
    }

    /** News from the server. */
    public static void receive(CommanderPacket packet) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        if (packet.open()) {
            CommanderScreen screen = new CommanderScreen(packet.overview());
            Group group = Group.read(packet.select());
            if (group.kind() == Group.Kind.ONE) {
                page = Page.NEMESIS;
                screen.nemesis = group.rival();
            } else if (group.kind() == Group.Kind.SQUAD) {
                screen.team = group.squad();
            }
            minecraft.setScreen(screen);
        } else if (minecraft.screen instanceof CommanderScreen screen) {
            screen.update(packet.overview());
        }
        if (DirectorClient.isActive()) {
            DirectorClient.learn(packet.overview());
        }
    }

    private void update(CompoundTag overview) {
        this.overview = overview;
        if (!this.layout().equals(this.layout)) {
            this.rebuildWidgets();
        } else {
            this.fillLists();
        }
    }

    // ------------------------------------------------------------------ What the server has told

    private static List<CompoundTag> entries(CompoundTag tag, String key) {
        List<CompoundTag> found = new ArrayList<>();
        for (Tag entry : tag.getList(key, Tag.TAG_COMPOUND)) {
            found.add((CompoundTag) entry);
        }
        return found;
    }

    private List<CompoundTag> all(String key) {
        return entries(this.overview, key);
    }

    @Nullable
    private CompoundTag selectedNemesis() {
        List<CompoundTag> all = this.all("Nemesis");
        CompoundTag found = all.stream().filter(entry -> entry.getUUID("Id").equals(this.nemesis)).findFirst().orElse(all.isEmpty() ? null : all.get(0));
        this.nemesis = found == null ? null : found.getUUID("Id");
        return found;
    }

    @Nullable
    private CompoundTag teamById(int id) {
        return this.all("Teams").stream().filter(entry -> entry.getInt("Id") == id).findFirst().orElse(null);
    }

    /** The selected team, or what counts for everybody. */
    private CompoundTag selectedTeam() {
        CompoundTag found = this.teamById(this.team);
        if (found == null) {
            this.team = 0;
            return this.overview.getCompound("Everybody");
        }
        return found;
    }

    private Group group() {
        return page == Page.NEMESIS ? this.nemesis == null ? Group.ALL : Group.one(this.nemesis) : this.team == 0 ? Group.ALL : Group.squad(this.team);
    }

    private static MutableComponent read(CompoundTag tag, String key) {
        try {
            MutableComponent component = Component.Serializer.fromJson(tag.getString(key));
            return component == null ? Component.empty() : component;
        } catch (RuntimeException e) {
            return Component.literal(tag.getString(key));
        }
    }

    private static int color(CompoundTag team) {
        ChatFormatting color = ChatFormatting.getByName(team.getString("Color"));
        return color == null || color.getColor() == null ? 0xFFFFFF : color.getColor();
    }

    private MutableComponent teamName(int id) {
        CompoundTag team = this.teamById(id);
        return team == null ? text("no_team") : read(team, "Name").withStyle(style -> style.withColor(color(team)));
    }

    private int members(int team) {
        return (int) this.all("Nemesis").stream().filter(entry -> entry.getInt("Team") == team).count();
    }

    private Component groupName(Group group) {
        if (group.kind() == Group.Kind.SQUAD && this.teamById(group.squad()) != null) {
            return this.teamName(group.squad());
        }
        CompoundTag one = group.kind() == Group.Kind.ONE ? this.selectedNemesis() : null;
        return one == null ? text("everybody") : read(one, "Name");
    }

    /** Everything that changes which buttons there are and what they say. */
    private String layout() {
        StringBuilder key = new StringBuilder().append(page).append(this.ordering).append(this.equipping).append(this.kit).append(this.receiver).append(this.duty).append(this.nemesis).append(this.team)
                .append(this.overview.getBoolean("Paused")).append(this.overview.contains("Match")).append(rules);
        for (CompoundTag entry : this.all("Nemesis")) {
            key.append(entry.getUUID("Id")).append(entry.getInt("Team")).append(entry.getBoolean("Awake")).append(entry.getBoolean("OwnOrder"))
                    .append(entry.getString("Order")).append(entry.getString("Activity").equals("GONE")).append(entry.getString("Loadout")).append(entry.getString("Kit"));
        }
        for (CompoundTag entry : this.all("Teams")) {
            key.append(entry.getInt("Id")).append(entry.getString("Color")).append(entry.getString("Loadout")).append(entry.getString("Kit")).append(entry.getString("Base")).append(entry.getString("Order"));
        }
        key.append(this.overview.getCompound("Everybody"));
        for (CompoundTag entry : this.all("Treasures")) {
            key.append(entry.getUUID("Id")).append(entry.getInt("Team"));
        }
        this.all("Kits").forEach(entry -> key.append(entry.getString("Name")));
        return key.append(this.all("Players").size()).toString();
    }

    // ------------------------------------------------------------------ Requests

    private static void send(Action action, CompoundTag data) {
        ModNetwork.sendToServer(new CommandPacket(action, data));
    }

    private static CompoundTag data() {
        return new CompoundTag();
    }

    private void send(Action action, Consumer<CompoundTag> fill) {
        CompoundTag data = data();
        fill.accept(data);
        send(action, data);
    }

    private void order(Duty duty, @Nullable UUID target) {
        this.send(Action.ORDER, data -> {
            data.putString("Group", this.group().write());
            data.putString("Duty", duty.name());
            if (target != null) {
                data.putUUID("Target", target);
            }
        });
        this.ordering = false;
        this.rebuildWidgets();
    }

    /** Clicks with the tool are meant for whoever is selected here. */
    private void choose() {
        if (page != Page.GAMES) {
            this.send(Action.CHOOSE, data -> data.putString("Group", this.group().write()));
        }
    }

    // ------------------------------------------------------------------ Widgets

    static MutableComponent text(String key, Object... args) {
        return Component.translatable("gui.projectnemesis.commander." + key, args);
    }

    private static Tooltip tip(String key) {
        return Tooltip.create(text(key + ".tooltip"));
    }

    private Button button(Component label, int x, int y, int width, @Nullable Tooltip tooltip, Runnable action) {
        return this.addRenderableWidget(Button.builder(label, button -> action.run()).bounds(this.left + x, this.top + y, width, BUTTON).tooltip(tooltip).build());
    }

    private Button button(String key, int x, int y, int width, Runnable action) {
        return this.button(text(key), x, y, width, tip(key), action);
    }

    @Override
    protected void init() {
        this.left = (this.width - WIDTH) / 2;
        this.top = (this.height - HEIGHT) / 2;
        if (this.list != null) {
            this.listScroll = this.list.scroll();
            this.sideScroll = this.sideList == null ? 0.0 : this.sideList.scroll();
        }
        this.list = null;
        this.sideList = null;
        this.selectedNemesis();
        this.selectedTeam();
        this.layout = this.layout();
        if (this.ordering) {
            this.initOrders();
        } else if (this.equipping) {
            this.initGear();
        } else {
            for (Page each : Page.values()) {
                Button tab = this.button(text("page." + each.name().toLowerCase(Locale.ROOT)), LIST_X + each.ordinal() * 50, 6, 48, null, () -> this.turnTo(each));
                tab.active = page != each;
            }
            boolean paused = this.overview.getBoolean("Paused");
            this.button(paused ? text("all_off") : text("all_on"), WIDTH - 8 - 98, 6, 98, tip("all_on"), () -> this.send(Action.WAKE, data -> {
                data.putString("Group", Group.ALL.write());
                data.putBoolean("On", paused);
            }));
            switch (page) {
                case NEMESIS -> this.initNemesis();
                case TEAMS -> this.initTeams();
                case GAMES -> this.initGames();
                case KITS -> this.initKits();
            }
        }
        this.fillLists();
        if (this.list != null) {
            this.list.scrollTo(this.listScroll);
        }
        if (this.sideList != null) {
            this.sideList.scrollTo(this.sideScroll);
        }
    }

    private void turnTo(Page next) {
        page = next;
        this.listScroll = this.sideScroll = 0.0;
        this.list = null;
        this.choose();
        this.rebuildWidgets();
    }

    private RowList addList(int x, int y, int width, int height, int rowHeight) {
        return this.addRenderableWidget(new RowList(this.left + x, this.top + y, width, height, rowHeight));
    }

    // The first page: one Nemesis after the other

    private void initNemesis() {
        this.list = this.addList(LIST_X, TOP, LIST_WIDTH, BOTTOM - TOP - 4, 24);
        this.button("director", LIST_X + 48, BOTTOM, LIST_WIDTH - 48, () -> {
            this.onClose();
            if (!DirectorClient.isActive()) {
                DirectorClient.toggle();
            }
        });
        this.button("summon", LIST_X, BOTTOM, 46, () -> send(Action.SUMMON, data())).active =
                this.all("Nemesis").stream().filter(entry -> !entry.getString("Activity").equals("GONE")).count() < this.overview.getInt("Most");
        CompoundTag one = this.selectedNemesis();
        if (one == null) {
            return;
        }
        UUID id = one.getUUID("Id");
        boolean awake = one.getBoolean("Awake");
        int y = TOP + 60;
        this.button("order", SIDE_X, y, HALF, () -> this.openOrders(one));
        this.button("follow_team", SIDE_X + HALF + 3, y, HALF, () -> this.send(Action.FOLLOW, data -> data.putUUID("Nemesis", id))).active = one.getBoolean("OwnOrder");
        List<Integer> teams = new ArrayList<>(List.of(0));
        this.all("Teams").forEach(team -> teams.add(team.getInt("Id")));
        this.addRenderableWidget(CycleButton.<Integer>builder(this::teamName).withValues(teams).withInitialValue(teams.contains(one.getInt("Team")) ? one.getInt("Team") : 0)
                .withTooltip(value -> tip("team"))
                .create(this.left + SIDE_X, this.top + y + 23, HALF, BUTTON, text("team"), (button, value) -> this.send(Action.JOIN, data -> {
                    data.putUUID("Nemesis", id);
                    data.putInt("Team", value);
                })));
        this.button("inventory", SIDE_X + HALF + 3, y + 23, HALF, () -> this.send(Action.INVENTORY, data -> data.putUUID("Nemesis", id))).active = one.contains("Health");
        // Starter kits can have long names
        this.button(Component.empty().append(text("gear")).append(": ").append(gearName(one)), SIDE_X, y + 46, SIDE_WIDTH, tip("gear"), this::openGear);
        this.button(awake ? text("switch_off") : text("switch_on"), SIDE_X, y + 69, HALF, tip("switch_off"), () -> this.send(Action.WAKE, data -> {
            data.putString("Group", Group.one(id).write());
            data.putBoolean("On", !awake);
        }));
        this.button("call", SIDE_X + HALF + 3, y + 69, HALF, () -> this.send(Action.CALL, data -> data.putUUID("Nemesis", id)));
        this.button("edit", SIDE_X, y + 92, HALF, () -> this.send(Action.EDIT, data -> data.putUUID("Nemesis", id)));
        this.button("send_away", SIDE_X + HALF + 3, y + 92, HALF, () -> this.send(Action.SEND_AWAY, data -> data.putUUID("Nemesis", id))).active =
                !one.getString("Activity").equals("GONE");
    }

    // The second page: teams

    private void initTeams() {
        this.list = this.addList(LIST_X, TOP, LIST_WIDTH, BOTTOM - TOP - 4, 24);
        this.button("new_team", LIST_X, BOTTOM, 70, () -> send(Action.NEW_TEAM, data())).active = this.all("Teams").size() < Squad.COLORS.size();
        this.button("split", LIST_X + 72, BOTTOM, 70, () -> this.send(Action.SPLIT, data -> data.putInt("Count", Math.max(2, this.all("Teams").size()))));
        CompoundTag chosen = this.selectedTeam();
        int id = this.team;
        int y = TOP;
        if (id != 0) {
            EditBox name = new EditBox(this.font, this.left + SIDE_X + 1, this.top + y + 2, SIDE_WIDTH - 50, 16, text("name"));
            name.setMaxLength(Squad.MAX_NAME);
            name.setValue(chosen.getString("OwnName"));
            name.setHint(read(chosen, "Name").withStyle(ChatFormatting.DARK_GRAY));
            name.setTextColor(color(chosen));
            name.setResponder(value -> this.send(Action.RENAME, data -> {
                data.putInt("Team", id);
                data.putString("Name", value);
            }));
            this.addRenderableWidget(name);
            this.button("color", SIDE_X + SIDE_WIDTH - 45, y, 45, () -> this.send(Action.PAINT, data -> {
                ChatFormatting now = ChatFormatting.getByName(chosen.getString("Color"));
                data.putInt("Team", id);
                data.putString("Color", Squad.COLORS.get((Squad.COLORS.indexOf(now) + 1) % Squad.COLORS.size()).getName());
            }));
        }
        y += 34;
        this.button("order", SIDE_X, y, SIDE_WIDTH, () -> this.openOrders(chosen));
        this.button(Component.empty().append(text("gear")).append(": ").append(gearName(chosen)), SIDE_X, y + 23, SIDE_WIDTH, tip("gear"), this::openGear);
        if (id == 0) {
            return;
        }
        String base = chosen.getString("Base");
        this.button(base.isEmpty() ? text("base") : text("base_at", base), SIDE_X, y + 46, base.isEmpty() ? SIDE_WIDTH : SIDE_WIDTH - 23, tip("base"),
                () -> this.send(Action.BASE, data -> data.putInt("Team", id)));
        if (!base.isEmpty()) {
            this.button(Component.literal("x"), SIDE_X + SIDE_WIDTH - 20, y + 46, 20, tip("no_base"), () -> this.send(Action.BASE, data -> {
                data.putInt("Team", id);
                data.putBoolean("Remove", true);
            }));
        }
        this.sideList = this.addList(SIDE_X, y + 79, SIDE_WIDTH, BOTTOM - y - 83, 12);
        this.button("remove_team", SIDE_X, BOTTOM, SIDE_WIDTH, () -> this.send(Action.REMOVE_TEAM, data -> data.putInt("Team", id)));
    }

    // The third page: games

    private void initGames() {
        boolean running = this.overview.contains("Match");
        if (running) {
            rules = Match.Rules.load(this.overview.getCompound("Match"));
        }
        int y = TOP;
        for (Match.Mode mode : Match.Mode.values()) {
            Button button = this.button(Component.translatable(mode.key()), LIST_X, y, LIST_WIDTH, Tooltip.create(Component.translatable(mode.key() + ".tooltip")),
                    () -> this.change(usual(mode)));
            button.active = rules.mode() != mode && !running;
            y += 20;
        }
        y = TOP;
        this.step(y, TIMES, rules.minutes(), rules.minutes() == 0 ? text("time.none") : text("time", rules.minutes()), running,
                value -> new Match.Rules(rules.mode(), value, rules.goal(), rules.comeBack(), rules.who(), rules.danger(), rules.players()));
        y += 23;
        if (rules.mode() == Match.Mode.SURVIVAL) {
            this.initSurvival(y, running);
        } else {
            String goal = rules.mode() == Match.Mode.BOSS ? "victims" : "goal";
            this.step(y, GOALS, rules.goal(), rules.goal() == 0 ? text(goal + ".none") : text(goal, rules.goal()), running,
                    value -> new Match.Rules(rules.mode(), rules.minutes(), value, rules.comeBack(), rules.who(), rules.danger(), rules.players()));
            y += 23;
            if (rules.mode() != Match.Mode.TREASURE) {
                this.addRenderableWidget(CycleButton.onOffBuilder(rules.comeBack()).withTooltip(value -> tip("come_back"))
                        .create(this.left + SIDE_X, this.top + y, SIDE_WIDTH, BUTTON, text("come_back"), (button, value) -> this.change(
                                new Match.Rules(rules.mode(), rules.minutes(), rules.goal(), value, rules.who(), rules.danger(), rules.players())))).active = !running;
                if (rules.mode() == Match.Mode.BOSS) {
                    this.initWho(y + 23, "boss", running);
                }
            } else {
                this.sideList = this.addList(SIDE_X, y + 11, SIDE_WIDTH, BOTTOM - y - 15, 24);
            }
        }
        if (running) {
            this.button("stop", SIDE_X, BOTTOM, SIDE_WIDTH, () -> send(Action.STOP, data()));
        } else {
            this.button("start", SIDE_X, BOTTOM, SIDE_WIDTH, () -> {
                this.send(Action.START, data -> data.put("Rules", rules.save()));
                this.onClose();
            });
        }
    }

    /** The time and who takes part stay as they were. */
    private static Match.Rules usual(Match.Mode mode) {
        Match.Rules usual = Match.Rules.usual(mode, rules.minutes());
        return new Match.Rules(mode, usual.minutes(), usual.goal(), usual.comeBack(), rules.who(), rules.danger(), rules.players() || usual.players());
    }

    private void change(Match.Rules changed) {
        rules = changed;
        this.rebuildWidgets();
    }

    private interface Changed {
        Match.Rules with(int value);
    }

    /** A number with a button on each side. */
    private void step(int y, int[] values, int now, Component label, boolean running, Changed changed) {
        int index = 0;
        for (int i = 0; i < values.length; i++) {
            index = values[i] <= now ? i : index;
        }
        int at = index;
        Button less = this.button(Component.literal("-"), SIDE_X, y, 20, null, () -> this.change(changed.with(values[Math.max(0, at - 1)])));
        less.active = !running && at > 0;
        Button value = this.button(label, SIDE_X + 21, y, SIDE_WIDTH - 42, null, () -> { });
        value.active = false;
        Button more = this.button(Component.literal("+"), SIDE_X + SIDE_WIDTH - 20, y, 20, null, () -> this.change(changed.with(values[Math.min(values.length - 1, at + 1)])));
        more.active = !running && at < values.length - 1;
    }

    /** Who has to survive, or who is the boss, and whether real players take part. */
    private void initWho(int y, String key, boolean running) {
        boolean boss = rules.mode() == Match.Mode.BOSS;
        List<Group> groups = new ArrayList<>(List.of(Group.ALL));
        if (!boss) {
            this.all("Teams").forEach(team -> groups.add(Group.squad(team.getInt("Id"))));
        }
        this.all("Nemesis").forEach(one -> groups.add(Group.one(one.getUUID("Id"))));
        this.addRenderableWidget(CycleButton.<Group>builder(group -> boss && group.kind() == Group.Kind.ALL ? text("boss.anyone") : this.survivorName(group))
                .withValues(groups).withInitialValue(groups.contains(rules.who()) ? rules.who() : Group.ALL)
                .withTooltip(value -> tip(key))
                .create(this.left + SIDE_X, this.top + y, SIDE_WIDTH, BUTTON, text(key), (button, value) -> this.change(
                        new Match.Rules(rules.mode(), rules.minutes(), rules.goal(), rules.comeBack(), value, rules.danger(), rules.players())))).active = !running;
        this.addRenderableWidget(CycleButton.onOffBuilder(rules.players()).withTooltip(value -> tip("players"))
                .create(this.left + SIDE_X, this.top + y + 23, SIDE_WIDTH, BUTTON, text("players"), (button, value) -> this.change(
                        new Match.Rules(rules.mode(), rules.minutes(), rules.goal(), rules.comeBack(), rules.who(), rules.danger(), value)))).active = !running;
    }

    private void initSurvival(int y, boolean running) {
        this.initWho(y, "who", running);
        int kind = rules.danger().isEmpty() ? 0 : rules.danger().equals("monsters") ? 1 : 2;
        this.addRenderableWidget(CycleButton.<Integer>builder(value -> text("danger." + value)).withValues(0, 1, 2).withInitialValue(kind)
                .withTooltip(value -> tip("danger." + value))
                .create(this.left + SIDE_X, this.top + y + 46, SIDE_WIDTH, BUTTON, text("danger"), (button, value) -> this.change(
                        new Match.Rules(rules.mode(), rules.minutes(), rules.goal(), rules.comeBack(), rules.who(), value == 0 ? "" : value == 1 ? "monsters" : "minecraft:zombie",
                                rules.players())))).active = !running;
        if (kind == 2) {
            EditBox mob = new EditBox(this.font, this.left + SIDE_X + 1, this.top + y + 82, SIDE_WIDTH - 2, 16, text("mob"));
            mob.setMaxLength(100);
            mob.setValue(rules.danger());
            mob.setEditable(!running);
            Consumer<String> check = value -> {
                ResourceLocation id = ResourceLocation.tryParse(value);
                boolean known = id != null && ForgeRegistries.ENTITY_TYPES.containsKey(id);
                mob.setTextColor(known ? NemesisEditorScreen.GOOD : NemesisEditorScreen.BAD);
                String proposal = known || value.isBlank() ? null : propose(value);
                mob.setSuggestion(proposal == null ? null : proposal.substring(value.length()));
            };
            mob.setResponder(value -> {
                rules = new Match.Rules(rules.mode(), rules.minutes(), rules.goal(), rules.comeBack(), rules.who(), value.strip(), rules.players());
                this.layout = this.layout();
                check.accept(value);
            });
            check.accept(rules.danger());
            this.addRenderableWidget(mob);
            this.mobBox = mob;
        }
    }

    @Nullable
    private EditBox mobBox;

    /** The first kind of mob that begins with these letters. */
    @Nullable
    private static String propose(String start) {
        return ForgeRegistries.ENTITY_TYPES.getKeys().stream().map(ResourceLocation::toString).filter(id -> id.startsWith(start)).min(Comparator.naturalOrder()).orElse(null);
    }

    private Component survivorName(Group group) {
        if (group.kind() == Group.Kind.ONE) {
            return this.all("Nemesis").stream().filter(one -> one.getUUID("Id").equals(group.rival())).findFirst().map(one -> (Component) read(one, "Name")).orElse(text("everybody"));
        }
        return group.kind() == Group.Kind.SQUAD ? this.teamName(group.squad()) : text("everybody");
    }

    // The last page: starter kits

    private void initKits() {
        List<CompoundTag> kits = this.all("Kits");
        CompoundTag chosen = kits.stream().filter(entry -> entry.getString("Name").equals(this.kit)).findFirst().orElse(kits.isEmpty() ? null : kits.get(0));
        this.kit = chosen == null ? "" : chosen.getString("Name");
        this.list = this.addList(LIST_X, TOP, LIST_WIDTH, BOTTOM - TOP - 4, 20);
        this.button("new_kit", LIST_X, BOTTOM, LIST_WIDTH, () -> send(Action.KIT_NEW, data()));
        if (chosen == null) {
            return;
        }
        int y = TOP + 28;
        this.button("kit_edit", SIDE_X, y, SIDE_WIDTH, () -> this.aboutKit(Action.KIT_EDIT));
        this.button("kit_copy", SIDE_X, y + 23, HALF, () -> this.aboutKit(Action.KIT_COPY));
        this.button("kit_delete", SIDE_X + HALF + 3, y + 23, HALF, () -> this.aboutKit(Action.KIT_DELETE));
        List<Group> groups = new ArrayList<>(List.of(Group.ALL));
        this.all("Teams").forEach(team -> groups.add(Group.squad(team.getInt("Id"))));
        this.all("Nemesis").forEach(one -> groups.add(Group.one(one.getUUID("Id"))));
        this.receiver = groups.contains(this.receiver) ? this.receiver : Group.ALL;
        this.addRenderableWidget(CycleButton.<Group>builder(this::survivorName).withValues(groups).withInitialValue(this.receiver).withTooltip(value -> tip("kit_for"))
                .create(this.left + SIDE_X, this.top + y + 56, SIDE_WIDTH, BUTTON, text("kit_for"), (button, value) -> this.receiver = value));
        this.button("kit_give", SIDE_X, y + 79, SIDE_WIDTH, () -> this.send(Action.EQUIP, data -> {
            data.putString("Group", this.receiver.write());
            data.putString("Loadout", Loadout.KIT.name());
            data.putString("Kit", this.kit);
        }));
    }

    private void aboutKit(Action action) {
        this.send(action, data -> data.putString("Kit", this.kit));
    }

    // Choosing what somebody brings along

    private static Component gearName(CompoundTag of) {
        Loadout loadout = Loadout.byName(of.getString("Loadout"));
        return loadout == Loadout.KIT ? Component.literal(of.getString("Kit")) : Component.translatable(loadout.key());
    }

    private void openGear() {
        this.equipping = true;
        this.listScroll = 0.0;
        this.list = null;
        this.rebuildWidgets();
    }

    private void initGear() {
        this.list = this.addList(LIST_X, 24, WIDTH - 16, BOTTOM - 28, 20);
        this.button("back", LIST_X, BOTTOM, 90, () -> {
            this.equipping = false;
            this.list = null;
            this.rebuildWidgets();
        });
    }

    private void equip(Loadout loadout, String kit, boolean likeTeam) {
        this.send(Action.EQUIP, data -> {
            data.putString("Group", this.group().write());
            data.putString("Loadout", loadout.name());
            data.putString("Kit", kit);
            data.putBoolean("LikeTeam", likeTeam);
        });
        this.equipping = false;
        this.list = null;
        this.rebuildWidgets();
    }

    private List<RowList.Row> gearRows() {
        CompoundTag of = page == Page.NEMESIS && this.selectedNemesis() != null ? this.selectedNemesis() : this.selectedTeam();
        boolean single = this.group().kind() == Group.Kind.ONE;
        Loadout now = Loadout.byName(of.getString("Loadout"));
        List<RowList.Row> rows = new ArrayList<>();
        if (single) {
            rows.add(new GearRow(ItemStack.EMPTY, text("gear_of_team"), text("gear_of_team.tooltip"), !of.getBoolean("OwnGear"), () -> this.equip(Loadout.OWN, "", true)));
        }
        for (CompoundTag entry : this.all("Kits")) {
            String name = entry.getString("Name");
            boolean selected = now == Loadout.KIT && name.equals(of.getString("Kit")) && (!single || of.getBoolean("OwnGear"));
            rows.add(new GearRow(ItemStack.of(entry.getCompound("Icon")), Component.literal(name), text("kit_things", entry.getInt("Things")), selected, () -> this.equip(Loadout.KIT, name, false)));
        }
        for (Loadout loadout : Loadout.values()) {
            if (loadout != Loadout.KIT) {
                boolean selected = now == loadout && (!single || of.getBoolean("OwnGear"));
                rows.add(new GearRow(new ItemStack(iconOf(loadout)), Component.translatable(loadout.key()), Component.translatable(loadout.key() + ".tooltip"), selected,
                        () -> this.equip(loadout, "", false)));
            }
        }
        return rows;
    }

    private static Item iconOf(Loadout loadout) {
        return switch (loadout) {
            case OWN -> Items.NAME_TAG;
            case LIKE_ME -> Items.PLAYER_HEAD;
            case KIT, RANDOM -> Items.BUNDLE;
            case IRON -> Items.IRON_SWORD;
            case DIAMOND -> Items.DIAMOND_SWORD;
            case NETHERITE -> Items.NETHERITE_SWORD;
        };
    }

    // Giving an order

    private void openOrders(CompoundTag of) {
        this.ordering = true;
        this.duty = Duty.byName(of.getString("Duty"));
        this.sideScroll = 0.0;
        this.rebuildWidgets();
    }

    private void initOrders() {
        Duty[] duties = Duty.values();
        for (int i = 0; i < duties.length; i++) {
            Duty each = duties[i];
            Button button = this.button(Component.translatable(each.key()), LIST_X + i % 2 * 151, 24 + i / 2 * 22, 149,
                    Tooltip.create(Component.translatable(each.key() + ".tooltip")), () -> {
                        if (needsTarget(each)) {
                            this.duty = each;
                            this.sideScroll = 0.0;
                            this.sideList = null;
                            this.rebuildWidgets();
                        } else {
                            this.order(each, null);
                        }
                    });
            button.active = this.duty != each || !needsTarget(each);
        }
        if (needsTarget(this.duty)) {
            this.sideList = this.addList(LIST_X, TARGETS + 11, WIDTH - 16, BOTTOM - TARGETS - 15, 12);
        }
        this.button("back", LIST_X, BOTTOM, 90, () -> {
            this.ordering = false;
            this.rebuildWidgets();
        });
    }

    private static boolean needsTarget(Duty duty) {
        return duty.hasTarget();
    }

    // ------------------------------------------------------------------ Rows

    private void fillLists() {
        if (this.ordering) {
            if (this.sideList != null) {
                this.sideList.fill(this.targets());
            }
            return;
        }
        if (this.equipping) {
            this.list.fill(this.gearRows());
            return;
        }
        if (this.list != null) {
            List<RowList.Row> rows = new ArrayList<>();
            if (page == Page.NEMESIS) {
                this.all("Nemesis").forEach(one -> rows.add(new NemesisRow(one)));
            } else if (page == Page.KITS) {
                this.all("Kits").forEach(entry -> rows.add(new KitRow(entry)));
            } else {
                rows.add(new TeamRow(0, this.overview.getCompound("Everybody")));
                this.all("Teams").forEach(team -> rows.add(new TeamRow(team.getInt("Id"), team)));
            }
            this.list.fill(rows);
        }
        if (this.sideList != null) {
            List<RowList.Row> rows = new ArrayList<>();
            if (page == Page.TEAMS) {
                this.all("Nemesis").forEach(one -> rows.add(new MemberRow(one, "Nemesis", read(one, "Name"))));
                this.all("Players").forEach(player -> rows.add(new MemberRow(player, "Player", Component.literal(player.getString("Name")).append(text("player")))));
            } else {
                this.all("Treasures").forEach(treasure -> rows.add(new TreasureRow(treasure)));
            }
            this.sideList.fill(rows);
        }
    }

    private List<RowList.Row> targets() {
        List<RowList.Row> rows = new ArrayList<>();
        switch (this.duty) {
            case HUNT, GUARD -> {
                if (this.duty == Duty.HUNT) {
                    rows.add(new TargetRow(text("target.anybody"), null));
                }
                UUID me = Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID();
                this.all("Players").stream().sorted(Comparator.comparing(player -> !player.getUUID("Id").equals(me))).forEach(player -> rows.add(new TargetRow(
                        player.getUUID("Id").equals(me) ? text("target.me", player.getString("Name")) : Component.literal(player.getString("Name")), player.getUUID("Id"))));
            }
            case ATTACK -> this.all("Mobs").forEach(mob -> rows.add(new TargetRow(text("target.mob", read(mob, "Name"), mob.getInt("Health"), mob.getInt("Distance")), mob.getUUID("Id"))));
            default -> {
                rows.add(new TargetRow(text("target.any_treasure"), null));
                this.all("Treasures").forEach(treasure -> rows.add(new TargetRow(text("target.treasure", read(treasure, "Name"), treasure.getString("Place")), treasure.getUUID("Id"))));
            }
        }
        return rows;
    }

    private static String cut(Font font, Component text, int width) {
        String plain = text.getString();
        return font.width(plain) <= width ? plain : font.plainSubstrByWidth(plain, width - font.width("...")) + "...";
    }

    private static int nameColor(Component name) {
        return name.getStyle().getColor() == null ? TEXT : name.getStyle().getColor().getValue();
    }

    private Component doing(CompoundTag one) {
        Component activity = Component.translatable("activity.projectnemesis." + one.getString("Activity").toLowerCase(Locale.ROOT));
        return one.contains("Against") ? Component.empty().append(activity).append(": ").append(read(one, "Against")) : activity;
    }

    private final class NemesisRow implements RowList.Row {
        private final CompoundTag one;

        private NemesisRow(CompoundTag one) {
            this.one = one;
        }

        @Override
        public boolean selected() {
            return this.one.getUUID("Id").equals(CommanderScreen.this.nemesis);
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            UUID id = this.one.getUUID("Id");
            Appearance appearance = RivalSkins.of(id);
            PlayerFaceRenderer.draw(graphics, RivalSkins.look(appearance == null ? Appearance.DEFAULT : appearance).texture(), x, y + 1, 16);
            CompoundTag team = CommanderScreen.this.teamById(this.one.getInt("Team"));
            if (team != null) {
                graphics.fill(x, y + 18, x + 16, y + 20, 0xFF000000 | color(team));
            }
            boolean awake = this.one.getBoolean("Awake");
            MutableComponent name = read(this.one, "Name");
            graphics.drawString(font, cut(font, name, width - 21), x + 20, y, awake ? nameColor(name) : FAINT);
            graphics.drawString(font, cut(font, CommanderScreen.this.doing(this.one), width - 21), x + 20, y + 10, awake ? LABEL : FAINT);
            if (this.one.contains("Health")) {
                int full = width - 21;
                int filled = Math.round(full * Mth.clamp(this.one.getFloat("Health") / Math.max(1.0F, this.one.getFloat("MaxHealth")), 0.0F, 1.0F));
                graphics.fill(x + 20, y + 19, x + 20 + full, y + 20, 0xFF402020);
                graphics.fill(x + 20, y + 19, x + 20 + filled, y + 20, 0xFFE04848);
            }
        }

        @Override
        public void click(int x, int width) {
            CommanderScreen.this.nemesis = this.one.getUUID("Id");
            CommanderScreen.this.choose();
            CommanderScreen.this.rebuildWidgets();
        }
    }

    private final class TeamRow implements RowList.Row {
        private final int id;
        private final CompoundTag team;

        private TeamRow(int id, CompoundTag team) {
            this.id = id;
            this.team = team;
        }

        @Override
        public boolean selected() {
            return this.id == CommanderScreen.this.team;
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            graphics.fill(x, y + 1, x + 4, y + 19, this.id == 0 ? 0xFF808080 : 0xFF000000 | color(this.team));
            Component name = this.id == 0 ? text("everybody") : read(this.team, "Name");
            int nemesis = this.id == 0 ? CommanderScreen.this.all("Nemesis").size() : CommanderScreen.this.members(this.id);
            int players = this.team.getList("Players", Tag.TAG_COMPOUND).size();
            String count = players == 0 ? Integer.toString(nemesis) : nemesis + "+" + players;
            graphics.drawString(font, cut(font, name, width - 14 - font.width(count)), x + 8, y, this.id == 0 ? 0xFFFFFF : color(this.team));
            graphics.drawString(font, count, x + width - font.width(count), y, LABEL);
            graphics.drawString(font, cut(font, read(this.team, "Order"), width - 9), x + 8, y + 10, LABEL);
        }

        @Override
        public void click(int x, int width) {
            CommanderScreen.this.team = this.id;
            CommanderScreen.this.sideScroll = 0.0;
            CommanderScreen.this.sideList = null;
            CommanderScreen.this.choose();
            CommanderScreen.this.rebuildWidgets();
        }
    }

    /** A starter kit on the last page. */
    private final class KitRow implements RowList.Row {
        private final String name;
        private final ItemStack icon;

        private KitRow(CompoundTag entry) {
            this.name = entry.getString("Name");
            this.icon = ItemStack.of(entry.getCompound("Icon"));
        }

        @Override
        public boolean selected() {
            return this.name.equals(CommanderScreen.this.kit);
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            graphics.renderItem(this.icon, x, y - 1);
            graphics.drawString(font, cut(font, Component.literal(this.name), width - 21), x + 20, y + 4, TEXT);
        }

        @Override
        public void click(int x, int width) {
            CommanderScreen.this.kit = this.name;
            CommanderScreen.this.rebuildWidgets();
        }
    }

    /** Something that can be brought along: a kit or one of the fixed choices. */
    private record GearRow(ItemStack icon, Component name, Component about, boolean chosen, Runnable action) implements RowList.Row {
        @Override
        public boolean selected() {
            return this.chosen;
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            graphics.renderItem(this.icon, x, y - 1);
            graphics.drawString(font, cut(font, this.name, 96), x + 20, y + 4, TEXT);
            graphics.drawString(font, cut(font, this.about, width - 122), x + 122, y + 4, FAINT);
        }

        @Override
        public void click(int x, int width) {
            this.action.run();
        }
    }

    /** Somebody who can be put into the team or taken out of it with a click. */
    private final class MemberRow implements RowList.Row {
        private final CompoundTag who;
        private final String kind;
        private final Component name;

        private MemberRow(CompoundTag who, String kind, Component name) {
            this.who = who;
            this.kind = kind;
            this.name = name;
        }

        private boolean inside() {
            return this.who.getInt("Team") == CommanderScreen.this.team;
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            graphics.renderOutline(x, y, 8, 8, 0xFFA0A0A0);
            CompoundTag team = CommanderScreen.this.teamById(this.who.getInt("Team"));
            if (team != null) {
                graphics.fill(x + (this.inside() ? 2 : 3), y + (this.inside() ? 2 : 3), x + (this.inside() ? 6 : 5), y + (this.inside() ? 6 : 5), 0xFF000000 | color(team));
            }
            graphics.drawString(font, cut(font, this.name, width - 12), x + 12, y, this.inside() ? TEXT : FAINT);
        }

        @Override
        public void click(int x, int width) {
            int now = this.inside() ? 0 : CommanderScreen.this.team;
            this.who.putInt("Team", now);
            CommanderScreen.this.send(Action.JOIN, data -> {
                data.putUUID(this.kind, this.who.getUUID("Id"));
                data.putInt("Team", now);
            });
        }
    }

    /** A click on the left changes the team, a click on the cross makes it an ordinary block again. */
    private final class TreasureRow implements RowList.Row {
        private final CompoundTag treasure;

        private TreasureRow(CompoundTag treasure) {
            this.treasure = treasure;
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            graphics.drawString(font, cut(font, read(this.treasure, "Name").append(" (" + this.treasure.getString("Place") + ")"), width - 12), x, y, TEXT);
            int team = this.treasure.getInt("Team");
            graphics.drawString(font, team == 0 ? text("treasure.nobody") : text("treasure.of", CommanderScreen.this.teamName(team)), x, y + 10, LABEL);
            graphics.drawString(font, "x", x + width - 6, y, mouseX > width - 12 ? 0xFF5555 : LABEL);
        }

        @Override
        public void click(int x, int width) {
            if (x > width - 12) {
                CommanderScreen.this.send(Action.UNMARK, data -> data.putUUID("Treasure", this.treasure.getUUID("Id")));
                return;
            }
            List<Integer> teams = new ArrayList<>(List.of(0));
            CommanderScreen.this.all("Teams").forEach(team -> teams.add(team.getInt("Id")));
            int next = teams.get((Math.max(0, teams.indexOf(this.treasure.getInt("Team"))) + 1) % teams.size());
            CommanderScreen.this.send(Action.GIVE_TREASURE, data -> {
                data.putUUID("Treasure", this.treasure.getUUID("Id"));
                data.putInt("Team", next);
            });
        }
    }

    private final class TargetRow implements RowList.Row {
        private final Component name;
        @Nullable
        private final UUID target;

        private TargetRow(Component name, @Nullable UUID target) {
            this.name = name;
            this.target = target;
        }

        @Override
        public void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
            graphics.drawString(font, cut(font, this.name, width), x, y, TEXT);
        }

        @Override
        public void click(int x, int width) {
            CommanderScreen.this.order(CommanderScreen.this.duty, this.target);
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
        if (++this.age % REFRESH_TICKS == 0) {
            send(Action.REFRESH, data());
        }
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_TAB && this.mobBox != null && this.mobBox.isFocused()) {
            String proposal = propose(this.mobBox.getValue());
            if (proposal != null) {
                this.mobBox.setValue(proposal);
            }
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ Drawing

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.fill(this.left, this.top, this.left + WIDTH, this.top + HEIGHT, NemesisEditorScreen.PANEL);
        graphics.renderOutline(this.left, this.top, WIDTH, HEIGHT, NemesisEditorScreen.PANEL_BORDER);
        if (this.ordering) {
            this.drawOrders(graphics);
        } else if (this.equipping) {
            this.line(graphics, text("gear_for", this.groupName(this.group())), LIST_X, 10, WIDTH - 16, 0xFFFFFF);
        } else {
            switch (page) {
                case NEMESIS -> this.drawNemesis(graphics);
                case TEAMS -> this.drawTeams(graphics);
                case GAMES -> this.drawGames(graphics);
                case KITS -> this.drawKits(graphics);
            }
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphics graphics, Component text, int x, int y, int width, int color) {
        graphics.drawString(this.font, cut(this.font, text, width), this.left + x, this.top + y, color);
    }

    private void drawNemesis(GuiGraphics graphics) {
        CompoundTag one = this.selectedNemesis();
        if (one == null) {
            graphics.drawWordWrap(this.font, text("nobody"), this.left + SIDE_X, this.top + TOP + 4, SIDE_WIDTH, LABEL);
            return;
        }
        MutableComponent name = read(one, "Name");
        this.line(graphics, name, SIDE_X, TOP + 1, SIDE_WIDTH - 50, nameColor(name));
        Component level = NemesisEditorScreen.text("level").append(" " + one.getInt("Level"));
        graphics.drawString(this.font, level, this.left + SIDE_X + SIDE_WIDTH - this.font.width(level), this.top + TOP + 1, LABEL);
        this.line(graphics, this.doing(one), SIDE_X, TOP + 13, SIDE_WIDTH, TEXT);
        if (one.contains("Health")) {
            int distance = one.getInt("Distance");
            Component health = text("health", String.format(Locale.ROOT, "%.0f", one.getFloat("Health")), String.format(Locale.ROOT, "%.0f", one.getFloat("MaxHealth")));
            this.line(graphics, distance < 0 ? Component.empty().append(health).append(", ").append(text("elsewhere"))
                    : Component.empty().append(health).append(", ").append(text("distance", distance)), SIDE_X, TOP + 25, SIDE_WIDTH, LABEL);
        }
        this.line(graphics, text("record", one.getInt("Kills"), one.getInt("Deaths")), SIDE_X, TOP + 37, SIDE_WIDTH, LABEL);
        this.line(graphics, Component.empty().append(text("order_now")).append(" ").append(read(one, "Order")), SIDE_X, TOP + 50, SIDE_WIDTH, TEXT);
        graphics.drawWordWrap(this.font, text("clicks", this.groupName(this.group())), this.left + SIDE_X, this.top + BOTTOM + 1, SIDE_WIDTH, FAINT);
    }

    private void drawTeams(GuiGraphics graphics) {
        CompoundTag chosen = this.selectedTeam();
        if (this.team == 0) {
            this.line(graphics, text("everybody"), SIDE_X, TOP + 2, SIDE_WIDTH, 0xFFFFFF);
        }
        this.line(graphics, Component.empty().append(text("order_now")).append(" ").append(read(chosen, "Order")), SIDE_X, TOP + 23, SIDE_WIDTH, TEXT);
        if (this.team == 0) {
            graphics.drawWordWrap(this.font, text("everybody.help"), this.left + SIDE_X, this.top + TOP + 88, SIDE_WIDTH, LABEL);
        } else {
            this.line(graphics, text("members"), SIDE_X, TOP + 103, SIDE_WIDTH, LABEL);
        }
    }

    private void drawGames(GuiGraphics graphics) {
        graphics.drawWordWrap(this.font, Component.translatable(rules.mode().key() + ".tooltip"), this.left + LIST_X, this.top + TOP + 5 + 20 * Match.Mode.values().length, LIST_WIDTH, LABEL);
        if (rules.mode() == Match.Mode.TREASURE) {
            this.line(graphics, this.all("Treasures").isEmpty() ? text("treasures.none") : text("treasures"), SIDE_X, TOP + 48, SIDE_WIDTH, LABEL);
        } else if (rules.mode() == Match.Mode.SURVIVAL && !rules.danger().isEmpty() && !rules.danger().equals("monsters")) {
            this.line(graphics, text("mob"), SIDE_X, TOP + 94, SIDE_WIDTH, LABEL);
        }
    }

    private void drawKits(GuiGraphics graphics) {
        CompoundTag chosen = this.all("Kits").stream().filter(entry -> entry.getString("Name").equals(this.kit)).findFirst().orElse(null);
        if (chosen == null) {
            graphics.drawWordWrap(this.font, text("kits.none"), this.left + SIDE_X, this.top + TOP + 4, SIDE_WIDTH, LABEL);
            return;
        }
        graphics.renderItem(ItemStack.of(chosen.getCompound("Icon")), this.left + SIDE_X, this.top + TOP + 2);
        this.line(graphics, Component.literal(this.kit), SIDE_X + 22, TOP + 2, SIDE_WIDTH - 22, 0xFFFFFF);
        this.line(graphics, text("kit_things", chosen.getInt("Things")), SIDE_X + 22, TOP + 13, SIDE_WIDTH - 22, LABEL);
        graphics.drawWordWrap(this.font, text("kits.help"), this.left + SIDE_X, this.top + TOP + 134, SIDE_WIDTH, FAINT);
    }

    private void drawOrders(GuiGraphics graphics) {
        this.line(graphics, text("order_for", this.groupName(this.group())), LIST_X, 9, WIDTH - 16, 0xFFFFFF);
        if (needsTarget(this.duty)) {
            this.line(graphics, text("target." + this.duty.name().toLowerCase(Locale.ROOT)), LIST_X, TARGETS, WIDTH - 16, LABEL);
        }
        if (this.duty == Duty.ATTACK && this.all("Mobs").isEmpty() || needsTarget(this.duty) && this.duty.aboutTreasure() && this.all("Treasures").isEmpty()) {
            graphics.drawWordWrap(this.font, text(this.duty == Duty.ATTACK ? "no_mobs" : "no_treasures"), this.left + LIST_X + 6, this.top + TARGETS + 24, WIDTH - 28, FAINT);
        }
    }
}
