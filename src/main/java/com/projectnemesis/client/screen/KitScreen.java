package com.projectnemesis.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.networking.CommandPacket;
import com.projectnemesis.networking.GearPacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.networking.SaveGearPacket;
import com.projectnemesis.rival.StarterGear;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Puts together what a Nemesis has with him: a starter kit, or the inventory of somebody right now. Above are his places, below
 * is every item of the game and of all mods with a search. Nothing in here is a real item until the server has checked it.
 */
public class KitScreen extends Screen {
    private static final int WIDTH = NemesisEditorScreen.WIDTH;
    private static final int HEIGHT = NemesisEditorScreen.HEIGHT;
    private static final int SLOT = 18;
    /** From the head down, then the second hand. The same numbers as in the inventory of a player. */
    private static final int[] WORN = {39, 38, 37, 36, 40};
    private static final EquipmentSlot[] WORN_BY = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int SECOND_HAND = 40;
    private static final int PLACES = 41;

    private static final int GRID_X = 52;
    private static final int TOP = 26;
    private static final int BELT = TOP + 3 * SLOT + 3;
    private static final int SIDE = GRID_X + 9 * SLOT + 6;
    private static final int SEARCH = BELT + SLOT + 6;
    private static final int LIST = SEARCH + 20;
    private static final int COLUMNS = 16;
    private static final int ROWS = 5;
    private static final int LIST_X = 9;
    private static final int BAR_X = LIST_X + COLUMNS * SLOT + 3;

    /** What somebody has searched for the last time. */
    private static String search = "";

    private final String before;
    private final boolean exists;
    /** Whose inventory it is, null for a kit. */
    @Nullable
    private final UUID nemesis;
    /** What was open before. It comes back when this is closed. */
    @Nullable
    private final Screen parent;
    private String name;
    private final ItemStack[] things = new ItemStack[PLACES];
    private ItemStack carried = ItemStack.EMPTY;
    private boolean keeps = true;
    private boolean changed;
    @Nullable
    private Component problem;

    private final ItemCatalog catalog = ItemCatalog.get();
    private List<ItemStack> found = List.of();
    private double scroll;
    private boolean dragsBar;
    private int left;
    private int top;
    private EditBox searchBox;

    private KitScreen(GearPacket packet, @Nullable Screen parent) {
        super(Component.translatable("gui.projectnemesis.kit"));
        this.name = packet.name();
        this.before = packet.exists() ? packet.name() : "";
        this.exists = packet.exists();
        this.nemesis = packet.nemesis();
        this.parent = parent;
        this.fill(packet.items());
    }

    public static void open(GearPacket packet) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            Screen now = minecraft.screen;
            minecraft.setScreen(new KitScreen(packet, now instanceof KitScreen kit ? kit.parent : now));
        }
    }

    private void fill(ListTag items) {
        java.util.Arrays.fill(this.things, ItemStack.EMPTY);
        for (Tag entry : items) {
            CompoundTag tag = (CompoundTag) entry;
            int saved = tag.getByte("Slot") & 255;
            int place = saved >= 150 ? SECOND_HAND : saved >= 100 ? 36 + saved - 100 : saved;
            if (place < PLACES) {
                this.things[place] = ItemStack.of(tag.copy());
            }
        }
    }

    private ListTag write() {
        ListTag list = new ListTag();
        for (int i = 0; i < PLACES; i++) {
            if (!this.things[i].isEmpty()) {
                CompoundTag tag = StarterGear.unmark(this.things[i].copy()).save(new CompoundTag());
                tag.putByte("Slot", (byte) (i == SECOND_HAND ? 150 : i >= 36 ? 100 + i - 36 : i));
                list.add(tag);
            }
        }
        return list;
    }

    // ------------------------------------------------------------------ Widgets

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("gui.projectnemesis.kit." + key, args);
    }

    private Button button(String key, int y, int width, Runnable action) {
        return this.addRenderableWidget(Button.builder(text(key), button -> action.run()).bounds(this.left + SIDE, this.top + y, width, 18)
                .tooltip(Tooltip.create(text(key + ".tooltip"))).build());
    }

    @Override
    protected void init() {
        this.left = (this.width - WIDTH) / 2;
        this.top = (this.height - HEIGHT) / 2;
        int width = WIDTH - SIDE - 8;
        if (this.nemesis == null) {
            EditBox nameBox = new EditBox(this.font, this.left + GRID_X, this.top + 6, 9 * SLOT - 1, 15, text("name"));
            nameBox.setMaxLength(GearKit.MAX_NAME);
            nameBox.setValue(this.name);
            nameBox.setResponder(value -> {
                this.name = value;
                this.changed = true;
            });
            this.addRenderableWidget(nameBox);
        } else {
            Button keep = this.button(this.keeps ? "keeps" : "only_now", TOP + 38, width, () -> {
                this.keeps = !this.keeps;
                this.rebuildWidgets();
            });
            keep.active = true;
        }
        this.button("like_me", TOP, width, this::copyMine);
        this.button("clear", TOP + 19, width, () -> {
            java.util.Arrays.fill(this.things, ItemStack.EMPTY);
            this.changed = true;
        });
        this.button("save", BELT, width / 2 - 1, this::save);
        this.addRenderableWidget(Button.builder(text("cancel"), button -> this.onClose()).bounds(this.left + SIDE + width / 2 + 1, this.top + BELT, width - width / 2 - 1, 18).build());
        this.searchBox = new EditBox(this.font, this.left + LIST_X, this.top + SEARCH, 150, 15, text("search"));
        this.searchBox.setMaxLength(60);
        this.searchBox.setValue(search);
        this.searchBox.setHint(text("search").withStyle(ChatFormatting.DARK_GRAY));
        this.searchBox.setResponder(value -> {
            search = value;
            this.scroll = 0.0;
            this.found = this.catalog.find(value);
        });
        this.addRenderableWidget(this.searchBox);
        this.found = this.catalog.find(search);
    }

    private void copyMine() {
        LocalPlayer player = this.minecraft.player;
        if (player != null) {
            Inventory mine = player.getInventory();
            for (int i = 0; i < PLACES; i++) {
                this.things[i] = mine.getItem(i).copy();
            }
            this.changed = true;
        }
    }

    private void save() {
        ListTag items = this.write();
        if (GearKit.pack(items).length > GearKit.MOST_TO_SERVER) {
            this.problem = text("too_big").withStyle(ChatFormatting.RED);
            return;
        }
        ModNetwork.sendToServer(new SaveGearPacket(this.name, this.before, this.nemesis, this.keeps, items));
        this.onClose();
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
        if (this.parent instanceof CommanderScreen) {
            ModNetwork.sendToServer(new CommandPacket(CommandPacket.Action.REFRESH, new CompoundTag()));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        this.children().forEach(child -> {
            if (child instanceof EditBox box) {
                box.tick();
            }
        });
    }

    // ------------------------------------------------------------------ Places

    private int placeX(int place) {
        if (place == SECOND_HAND) {
            return this.left + LIST_X + 21;
        }
        return place >= 36 ? this.left + LIST_X : this.left + GRID_X + place % 9 * SLOT;
    }

    private int placeY(int place) {
        if (place == SECOND_HAND) {
            return this.top + BELT;
        }
        return place >= 36 ? this.top + TOP + (39 - place) * SLOT + (place == 36 ? 3 : 0) : place < 9 ? this.top + BELT : this.top + TOP + (place / 9 - 1) * SLOT;
    }

    private static boolean inside(double x, double y, int left, int top) {
        return x >= left && x < left + SLOT && y >= top && y < top + SLOT;
    }

    private int placeAt(double x, double y) {
        for (int i = 0; i < PLACES; i++) {
            if (inside(x, y, this.placeX(i), this.placeY(i))) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    private ItemStack foundAt(double x, double y) {
        int column = Mth.floor((x - this.left - LIST_X) / SLOT);
        int row = Mth.floor((y - this.top - LIST) / SLOT);
        int index = (row + this.firstRow()) * COLUMNS + column;
        return column >= 0 && column < COLUMNS && row >= 0 && row < ROWS && index < this.found.size() ? this.found.get(index) : null;
    }

    private int firstRow() {
        return (int) Math.round(this.scroll);
    }

    private double mostScroll() {
        return Math.max(0, (this.found.size() + COLUMNS - 1) / COLUMNS - ROWS);
    }

    /** Whether a thing can be put there: armor only on the part of the body it was made for. */
    private static boolean fits(ItemStack stack, int place) {
        for (int i = 0; i < WORN_BY.length; i++) {
            if (WORN[i] == place) {
                return LivingEntity.getEquipmentSlotForItem(stack) == WORN_BY[i];
            }
        }
        return true;
    }

    private static int most(ItemStack stack, int place) {
        return place >= 36 && place < SECOND_HAND ? 1 : stack.getMaxStackSize();
    }

    private static ItemStack full(ItemStack stack) {
        return stack.copyWithCount(stack.getMaxStackSize());
    }

    // ------------------------------------------------------------------ Mouse

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        this.problem = null;
        int place = this.placeAt(x, y);
        ItemStack wanted = this.foundAt(x, y);
        if (place < 0 && wanted == null) {
            if (x >= this.left + BAR_X - 1 && x < this.left + WIDTH - 2 && y >= this.top + LIST && y < this.top + LIST + ROWS * SLOT) {
                this.dragsBar = true;
                this.dragTo(y);
                return true;
            }
            boolean outside = x < this.left || x >= this.left + WIDTH || y < this.top || y >= this.top + HEIGHT;
            if (outside && !this.carried.isEmpty()) {
                this.carried = ItemStack.EMPTY;
                return true;
            }
            return super.mouseClicked(x, y, button);
        }
        this.setFocused(null);
        if (place >= 0) {
            this.clickPlace(place, button);
        } else {
            this.clickFound(wanted, button);
        }
        return true;
    }

    private void clickFound(ItemStack wanted, int button) {
        if (hasShiftDown()) {
            this.putAway(button == 1 ? wanted.copyWithCount(1) : full(wanted));
        } else if (!this.carried.isEmpty() && ItemStack.isSameItemSameTags(this.carried, wanted) && button == 1) {
            this.carried.setCount(Math.min(this.carried.getMaxStackSize(), this.carried.getCount() + 1));
        } else if (!this.carried.isEmpty() && !ItemStack.isSameItemSameTags(this.carried, wanted) && button == 0) {
            // Back into the list, like in the creative inventory
            this.carried = ItemStack.EMPTY;
        } else {
            this.carried = button == 1 ? wanted.copyWithCount(1) : full(wanted);
        }
    }

    /** Armor goes where it belongs, everything else to the first free place. */
    private void putAway(ItemStack stack) {
        for (int i = 0; i < WORN_BY.length; i++) {
            if (LivingEntity.getEquipmentSlotForItem(stack) == WORN_BY[i] && this.things[WORN[i]].isEmpty()) {
                this.put(WORN[i], stack.copyWithCount(1));
                return;
            }
        }
        if (stack.is(Items.SHIELD) && this.things[SECOND_HAND].isEmpty()) {
            this.put(SECOND_HAND, stack);
            return;
        }
        for (int i = 0; i < 36; i++) {
            if (this.things[i].isEmpty()) {
                this.put(i, stack);
                return;
            }
        }
    }

    private void put(int place, ItemStack stack) {
        this.things[place] = stack;
        this.changed = true;
    }

    private void clickPlace(int place, int button) {
        ItemStack there = this.things[place];
        if (hasShiftDown()) {
            this.put(place, ItemStack.EMPTY);
        } else if (button == 2) {
            this.carried = there.isEmpty() ? this.carried : full(there);
        } else if (this.carried.isEmpty()) {
            if (button == 1 && there.getCount() > 1) {
                this.carried = there.split((there.getCount() + 1) / 2);
            } else {
                this.carried = there;
                this.things[place] = ItemStack.EMPTY;
            }
            this.changed = true;
        } else if (this.carried.getItem() instanceof EnchantedBookItem && !there.isEmpty() && !there.is(Items.ENCHANTED_BOOK)) {
            this.enchant(place, there);
        } else if (fits(this.carried, place)) {
            this.drop(place, there, button);
        }
    }

    private void drop(int place, ItemStack there, int button) {
        int most = most(this.carried, place);
        if (there.isEmpty()) {
            this.put(place, this.carried.split(button == 1 ? 1 : most));
        } else if (ItemStack.isSameItemSameTags(there, this.carried) && there.isStackable()) {
            int moved = Math.min(button == 1 ? 1 : this.carried.getCount(), most - there.getCount());
            there.grow(Math.max(0, moved));
            this.carried.shrink(Math.max(0, moved));
            this.changed = true;
        } else if (this.carried.getCount() <= most) {
            this.put(place, this.carried);
            this.carried = there;
        }
    }

    /** A book on a thing puts its enchantments on it, whatever it is. The book stays in the hand for the next one. */
    private void enchant(int place, ItemStack there) {
        Map<Enchantment, Integer> all = EnchantmentHelper.getEnchantments(there);
        EnchantmentHelper.getEnchantments(this.carried).forEach((enchantment, level) -> all.merge(enchantment, level, Math::max));
        ItemStack better = there.copy();
        EnchantmentHelper.setEnchantments(all, better);
        this.put(place, better);
        this.minecraft.player.playSound(SoundEvents.ENCHANTMENT_TABLE_USE, 0.6F, 1.0F);
    }

    private void dragTo(double y) {
        double share = Mth.clamp((y - this.top - LIST - 8.0) / (ROWS * SLOT - 16.0), 0.0, 1.0);
        this.scroll = share * this.mostScroll();
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dragX, double dragY) {
        if (this.dragsBar) {
            this.dragTo(y);
            return true;
        }
        return super.mouseDragged(x, y, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        this.dragsBar = false;
        return super.mouseReleased(x, y, button);
    }

    /** Over a place it changes how many there are, everywhere else it turns the pages. */
    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        int place = this.placeAt(x, y);
        if (place >= 0 && !this.things[place].isEmpty()) {
            int count = this.things[place].getCount() + (delta > 0 ? 1 : -1) * (hasShiftDown() ? 8 : 1);
            this.things[place].setCount(Mth.clamp(count, 1, most(this.things[place], place)));
            this.changed = true;
            return true;
        }
        this.scroll = Mth.clamp(this.scroll - delta, 0.0, this.mostScroll());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        boolean typing = this.getFocused() instanceof EditBox;
        if (!typing && key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9) {
            double x = this.minecraft.mouseHandler.xpos() * this.width / this.minecraft.getWindow().getScreenWidth();
            double y = this.minecraft.mouseHandler.ypos() * this.height / this.minecraft.getWindow().getScreenHeight();
            ItemStack wanted = this.foundAt(x, y);
            if (wanted != null) {
                this.put(key - GLFW.GLFW_KEY_1, full(wanted));
                return true;
            }
        }
        if (!typing && this.minecraft.options.keyInventory.isActiveAndMatches(InputConstants.getKey(key, scanCode))) {
            this.onClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    // ------------------------------------------------------------------ Drawing

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.fill(this.left, this.top, this.left + WIDTH, this.top + HEIGHT, NemesisEditorScreen.PANEL);
        graphics.renderOutline(this.left, this.top, WIDTH, HEIGHT, NemesisEditorScreen.PANEL_BORDER);
        if (this.nemesis != null) {
            graphics.drawString(this.font, text("inventory_of", this.name), this.left + GRID_X, this.top + 10, 0xFFFFFF);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        int hovered = this.placeAt(mouseX, mouseY);
        for (int i = 0; i < PLACES; i++) {
            this.drawPlace(graphics, i, i == hovered);
        }
        ItemStack over = this.foundAt(mouseX, mouseY);
        for (int i = 0; i < COLUMNS * ROWS; i++) {
            int index = this.firstRow() * COLUMNS + i;
            int x = this.left + LIST_X + i % COLUMNS * SLOT;
            int y = this.top + LIST + i / COLUMNS * SLOT;
            graphics.fill(x, y, x + SLOT - 1, y + SLOT - 1, 0x30FFFFFF);
            if (index < this.found.size()) {
                ItemStack stack = this.found.get(index);
                graphics.renderItem(stack, x + 1, y + 1);
                if (stack == over) {
                    graphics.fill(x, y, x + SLOT - 1, y + SLOT - 1, 0x60FFFFFF);
                }
            }
        }
        if (this.mostScroll() > 0.0) {
            int y = this.top + LIST + (int) ((ROWS * SLOT - 17) * this.scroll / this.mostScroll());
            graphics.fill(this.left + BAR_X, this.top + LIST, this.left + BAR_X + 6, this.top + LIST + ROWS * SLOT - 1, 0x30FFFFFF);
            graphics.fill(this.left + BAR_X, y, this.left + BAR_X + 6, y + 16, 0xFF9A9AB0);
        }
        Component hint = this.problem != null ? this.problem : this.hint();
        graphics.drawString(this.font, this.font.substrByWidth(hint, WIDTH - 172).getString(), this.left + LIST_X + 156, this.top + SEARCH + 4,
                this.problem != null ? NemesisEditorScreen.BAD : NemesisEditorScreen.LABEL);
        if (!this.carried.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 300.0F);
            graphics.renderItem(this.carried, mouseX - 8, mouseY - 8);
            graphics.renderItemDecorations(this.font, this.carried, mouseX - 8, mouseY - 8);
            graphics.pose().popPose();
        } else if (hovered >= 0 && !this.things[hovered].isEmpty()) {
            graphics.renderTooltip(this.font, this.things[hovered], mouseX, mouseY);
        } else if (over != null) {
            graphics.renderTooltip(this.font, over, mouseX, mouseY);
        }
    }

    private Component hint() {
        return this.carried.getItem() instanceof EnchantedBookItem ? text("hint.book") : text("hint");
    }

    private void drawPlace(GuiGraphics graphics, int place, boolean hovered) {
        int x = this.placeX(place);
        int y = this.placeY(place);
        ItemStack stack = this.things[place];
        boolean refuses = hovered && !this.carried.isEmpty() && !(this.carried.getItem() instanceof EnchantedBookItem) && !fits(this.carried, place);
        graphics.fill(x, y, x + SLOT - 1, y + SLOT - 1, refuses ? 0x80A03030 : place >= 36 ? 0x50809AFF : 0x50FFFFFF);
        if (stack.isEmpty()) {
            if (place >= 36) {
                String letter = text("worn." + place).getString();
                graphics.drawString(this.font, letter, x + (SLOT - this.font.width(letter)) / 2, y + 5, 0xFF707080, false);
            }
        } else {
            graphics.renderItem(stack, x + 1, y + 1);
            graphics.renderItemDecorations(this.font, stack, x + 1, y + 1);
        }
        if (hovered) {
            graphics.fill(x, y, x + SLOT - 1, y + SLOT - 1, 0x50FFFFFF);
        }
    }

    /** Everything that was changed but not saved, for tests. */
    public boolean hasChanged() {
        return this.changed;
    }
}
