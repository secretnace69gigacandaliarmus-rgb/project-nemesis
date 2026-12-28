package com.projectnemesis.client.screen;

import com.projectnemesis.customization.GearMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/** The gear of a Nemesis. Drawn in the colors of a vanilla container, without a texture of its own. */
public class GearScreen extends AbstractContainerScreen<GearMenu> {
    private static final int BACKGROUND = 0xFFC6C6C6;
    private static final int LIGHT = 0xFFFFFFFF;
    private static final int SHADOW = 0xFF555555;
    private static final int SLOT = 0xFF8B8B8B;
    private static final int SLOT_SHADOW = 0xFF373737;
    private static final int LABEL = 0x404040;
    private static final Component HINT = Component.translatable("gui.projectnemesis.gear.hint");

    public GearScreen(GearMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = GearMenu.WIDTH;
        this.imageHeight = GearMenu.HEIGHT;
        this.titleLabelX = GearMenu.GRID_X;
        this.inventoryLabelX = GearMenu.GRID_X;
        this.inventoryLabelY = GearMenu.PLAYER_Y - 11;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);
        graphics.drawString(this.font, HINT, GearMenu.GRID_X, GearMenu.TOP_Y + 3 * 18 + 5, LABEL, false);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int right = this.leftPos + this.imageWidth;
        int bottom = this.topPos + this.imageHeight;
        graphics.renderOutline(this.leftPos - 1, this.topPos - 1, this.imageWidth + 2, this.imageHeight + 2, 0xFF000000);
        bevel(graphics, this.leftPos, this.topPos, right, bottom, BACKGROUND, LIGHT, SHADOW);
        for (Slot slot : this.menu.slots) {
            int x = this.leftPos + slot.x - 1;
            int y = this.topPos + slot.y - 1;
            bevel(graphics, x, y, x + 18, y + 18, SLOT, SLOT_SHADOW, LIGHT);
        }
    }

    private static void bevel(GuiGraphics graphics, int left, int top, int right, int bottom, int fill, int topLeft, int bottomRight) {
        graphics.fill(left, top, right, bottom, fill);
        graphics.fill(left, top, right - 1, top + 1, topLeft);
        graphics.fill(left, top, left + 1, bottom - 1, topLeft);
        graphics.fill(left + 1, bottom - 1, right, bottom, bottomRight);
        graphics.fill(right - 1, top + 1, right, bottom, bottomRight);
    }
}
