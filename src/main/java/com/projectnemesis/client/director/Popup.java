package com.projectnemesis.client.director;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/** A small menu that opens where somebody has clicked. */
final class Popup {
    private static final int ROW = 13;
    private static final int MOST_ROWS = 16;

    private record Entry(Component text, boolean chosen, Runnable action) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private final Component title;
    private double x;
    private double y;
    private int scroll;

    Popup(double x, double y, Component title) {
        this.x = x;
        this.y = y;
        this.title = title;
    }

    Popup add(Component text, Runnable action) {
        return this.add(text, false, action);
    }

    Popup add(Component text, boolean chosen, Runnable action) {
        this.entries.add(new Entry(text, chosen, action));
        return this;
    }

    boolean isEmpty() {
        return this.entries.isEmpty();
    }

    List<Component> texts() {
        return this.entries.stream().map(Entry::text).toList();
    }

    /** For tests: as if somebody had clicked on this line. */
    void choose(int index) {
        this.entries.get(index).action.run();
    }

    private int width() {
        Font font = Minecraft.getInstance().font;
        int width = font.width(this.title);
        for (Entry entry : this.entries) {
            width = Math.max(width, font.width(entry.text));
        }
        return width + 10;
    }

    private int rows() {
        return Math.min(MOST_ROWS, this.entries.size());
    }

    private int height() {
        return (this.rows() + 1) * ROW + 3;
    }

    void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        int width = this.width();
        int height = this.height();
        this.x = Mth.clamp(this.x, 2.0, Math.max(2.0, graphics.guiWidth() - width - 2.0));
        this.y = Mth.clamp(this.y, 2.0, Math.max(2.0, graphics.guiHeight() - height - 2.0));
        int left = (int) this.x;
        int top = (int) this.y;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);
        graphics.fill(left, top, left + width, top + height, 0xF0181820);
        graphics.renderOutline(left, top, width, height, 0xFF5A5A70);
        graphics.drawString(font, this.title, left + 5, top + 3, 0xA0A0B0, false);
        int over = this.at(mouseX, mouseY);
        for (int i = 0; i < this.rows(); i++) {
            Entry entry = this.entries.get(i + this.scroll);
            int y = top + (i + 1) * ROW;
            if (i + this.scroll == over) {
                graphics.fill(left + 1, y, left + width - 1, y + ROW, 0xFF4A62C8);
            }
            graphics.drawString(font, entry.text, left + 5, y + 3, entry.chosen ? 0x80FF80 : 0xFFFFFF, false);
        }
        if (this.entries.size() > MOST_ROWS) {
            int bar = Math.max(8, this.rows() * ROW * MOST_ROWS / this.entries.size());
            int at = top + ROW + (this.rows() * ROW - bar) * this.scroll / (this.entries.size() - MOST_ROWS);
            graphics.fill(left + width - 3, at, left + width - 1, at + bar, 0xFF9A9AB0);
        }
        graphics.pose().popPose();
    }

    private int at(double mouseX, double mouseY) {
        int row = Mth.floor((mouseY - this.y) / ROW) - 1;
        return mouseX >= this.x && mouseX < this.x + this.width() && row >= 0 && row < this.rows() ? row + this.scroll : -1;
    }

    void scroll(double delta) {
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0, Math.max(0, this.entries.size() - MOST_ROWS));
    }

    /** What was clicked, null if it was outside. */
    Runnable click(double mouseX, double mouseY) {
        int index = this.at(mouseX, mouseY);
        return index < 0 ? null : this.entries.get(index).action;
    }
}
