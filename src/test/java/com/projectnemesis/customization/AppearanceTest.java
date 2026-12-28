package com.projectnemesis.customization;

import com.projectnemesis.customization.Appearance.Arms;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AppearanceTest {
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({"#FF5555, #FF5555", "#f55, #FF5555", "ff5555, #FF5555", "gold, #FFAA00", "' Red ', #FF5555"})
    void understandsColors(String typed, String stored) {
        assertEquals(stored, new Appearance("Varok", typed, false, "", Arms.AUTO).color());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "#", "#12", "#GGGGGG", "no color", "#1234567"})
    void anythingElseIsNotAColor(String typed) {
        assertNull(Appearance.parseColor(typed));
        assertEquals(Appearance.DEFAULT_COLOR, new Appearance("Varok", typed, false, "", Arms.AUTO).color());
    }

    @Test
    void repairsNames() {
        assertEquals("Varok", new Appearance("  Varok\n ", "#FFFFFF", false, "", Arms.AUTO).name());
        assertEquals("cVarok", new Appearance("\u00a7cVarok", "#FFFFFF", false, "", Arms.AUTO).name());
        assertEquals(Appearance.MAX_NAME_LENGTH, new Appearance("x".repeat(500), "#FFFFFF", false, "", Arms.AUTO).name().length());
    }

    @Test
    void anEmptyNameMeansTheDefaultName() {
        assertNull(Appearance.DEFAULT.styledName());
        assertEquals("Varok", new Appearance("Varok", "gold", false, "", Arms.AUTO).styledName().getString());
        assertEquals(0xFFAA00, new Appearance("Varok", "gold", false, "", Arms.AUTO).styledName().getStyle().getColor().getValue());
        assertNull(new Appearance("Varok", "white", false, "", Arms.AUTO).styledName().getStyle().getColor());
    }

    @Test
    void survivesSavingAndLoading() {
        Appearance appearance = new Appearance("Varok", "gold", true, "file:knight.png", Arms.SLIM);
        assertEquals(appearance, Appearance.load(appearance.save()));
        assertEquals(Appearance.DEFAULT, Appearance.load(new CompoundTag()));
    }

    @Test
    void ignoresImpossibleArms() {
        assertEquals(Arms.AUTO, Arms.byId(-1));
        assertEquals(Arms.AUTO, Arms.byId(3));
        assertEquals(Arms.SLIM, Arms.byId(2));
    }
}
