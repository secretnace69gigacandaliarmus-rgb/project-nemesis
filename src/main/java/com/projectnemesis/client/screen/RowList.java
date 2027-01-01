package com.projectnemesis.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/** A list of rows that can be clicked and scrolled. What a row looks like is decided by whoever fills the list. */
public final class RowList extends AbstractWidget {
    private static final int BAR = 4;
    private static final int BACKGROUND = 0x60000000;
    private static final int HOVERED = 0x30FFFFFF;
    private static final int SELECTED = 0x505A7AFF;

    /** One row. */
    public interface Row {
        void draw(GuiGraphics graphics, Font font, int x, int y, int width, int mouseX, int mouseY);

        /** @param x where it was clicked, seen from the left side of the row */
        void click(int x, int width);

        default boolean selected() {
            return false;
        }
    }

    private final int rowHeight;
    private List<Row> rows = new ArrayList<>();
    private double scroll;

    public RowList(int x, int y, int width, int height, int rowHeight) {
        super(x, y, width, height, Component.empty());
        this.rowHeight = rowHeight;
    }

    public void fill(List<Row> rows) {
        this.rows = rows;
        this.scroll = Mth.clamp(this.scroll, 0.0, this.most());
    }

    public double scroll() {
        return this.scroll;
    }

    public void scrollTo(double scroll) {
        this.scroll = Mth.clamp(scroll, 0.0, this.most());
    }

    private double most() {
        return Math.max(0, this.rows.size() * this.rowHeight - this.height + 2);
    }

    private int inner() {
        return this.width - 2 - (this.most() > 0.0 ? BAR + 1 : 0);
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        int left = this.getX() + 1;
        int top = this.getY() + 1;
        graphics.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, BACKGROUND);
        graphics.enableScissor(this.getX(), top, this.getX() + this.width, this.getY() + this.height - 1);
        boolean inside = this.isMouseOver(mouseX, mouseY);
        for (int i = 0; i < this.rows.size(); i++) {
            int y = top + i * this.rowHeight - (int) this.scroll;
            if (y + this.rowHeight < this.getY() || y > this.getY() + this.height) {
                continue;
            }
            Row row = this.rows.get(i);
            boolean hovered = inside && mouseX < left + this.inner() && mouseY >= y && mouseY < y + this.rowHeight;
            if (row.selected()) {
                graphics.fill(left, y, left + this.inner(), y + this.rowHeight - 1, SELECTED);
            } else if (hovered) {
                graphics.fill(left, y, left + this.inner(), y + this.rowHeight - 1, HOVERED);
            }
            row.draw(graphics, font, left + 3, y + 2, this.inner() - 6, hovered ? mouseX - left - 3 : -1, mouseY - y);
        }
        graphics.disableScissor();
        if (this.most() > 0.0) {
            int bar = Math.max(10, this.height * this.height / (this.rows.size() * this.rowHeight));
            int at = this.getY() + (int) ((this.height - bar) * this.scroll / this.most());
            graphics.fill(this.getX() + this.width - BAR, at, this.getX() + this.width, at + bar, 0xFF7A7A90);
        }
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        int index = (int) ((mouseY - this.getY() - 1 + this.scroll) / this.rowHeight);
        if (index >= 0 && index < this.rows.size() && mouseX < this.getX() + 1 + this.inner()) {
            this.rows.get(index).click((int) mouseX - this.getX() - 4, this.inner() - 6);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!this.isMouseOver(mouseX, mouseY) || this.most() <= 0.0) {
            return false;
        }
        this.scrollTo(this.scroll - delta * this.rowHeight);
        return true;
    }

    @Override
    protected void onDrag(double mouseX, double mouseY, double dragX, double dragY) {
        if (this.most() > 0.0 && mouseX > this.getX() + this.width - BAR * 3) {
            this.scrollTo(this.scroll + dragY * this.rows.size() * this.rowHeight / this.height);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, this.getMessage());
    }
}
