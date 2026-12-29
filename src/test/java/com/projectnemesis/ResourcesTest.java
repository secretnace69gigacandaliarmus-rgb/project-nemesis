package com.projectnemesis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Catches missing texts and broken files, which the game would only show as odd names or pink squares. */
class ResourcesTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Path ASSETS = RESOURCES.resolve("assets/projectnemesis");
    private static final Path SOURCES = Path.of("src/main/java");

    @Test
    void everyJsonFileIsValid() throws IOException {
        for (Path file : files(RESOURCES, ".json")) {
            assertTrue(JsonParser.parseString(Files.readString(file)).isJsonObject(), file.toString());
        }
    }

    @Test
    void bothLanguagesHaveTheSameTexts() throws IOException {
        JsonObject english = json("lang/en_us.json");
        JsonObject german = json("lang/de_de.json");
        assertEquals(new TreeSet<>(english.keySet()), new TreeSet<>(german.keySet()));
        for (String key : english.keySet()) {
            assertEquals(placeholders(english.get(key).getAsString()), placeholders(german.get(key).getAsString()), key);
        }
    }

    @Test
    void everyTextUsedInTheCodeExists() throws IOException {
        Set<String> known = json("lang/en_us.json").keySet();
        Pattern translatable = Pattern.compile("translatable\\(\"([a-zA-Z0-9_]+\\.projectnemesis[a-zA-Z0-9_.]*[a-zA-Z0-9])\"");
        Pattern skinError = Pattern.compile("(?:SkinException|invalid)\\(\"([a-z0-9_]+)\"");
        Pattern widget = Pattern.compile("(?:text|addButton|addBox)\\((?:[^()\"]*, )?\"([a-z_.]+)\"");
        Pattern tooltip = Pattern.compile("(?:tooltip|addButton)\\(\"([a-z_]+)\"");
        TreeSet<String> missing = new TreeSet<>();
        for (Path file : files(SOURCES, ".java")) {
            String code = Files.readString(file);
            collect(translatable, code, "", "", known, missing);
            collect(skinError, code, "skin.projectnemesis.error.", "", known, missing);
            if (file.endsWith("NemesisEditorScreen.java")) {
                collect(widget, code, "gui.projectnemesis.", "", known, missing);
                collect(tooltip, code, "gui.projectnemesis.", ".tooltip", known, missing);
            }
        }
        // "arms." is completed by the name of the value
        missing.remove("gui.projectnemesis.arms.");
        assertTrue(missing.isEmpty(), "Missing texts: " + missing);
    }

    private static void collect(Pattern pattern, String code, String prefix, String suffix, Set<String> known, Set<String> missing) {
        Matcher matcher = pattern.matcher(code);
        while (matcher.find()) {
            String key = prefix + matcher.group(1) + suffix;
            if (!known.contains(key)) {
                missing.add(key);
            }
        }
    }

    private static List<String> placeholders(String text) {
        return Pattern.compile("%(?:\\d+\\$)?s").matcher(text).results().map(MatchResult::group).sorted().toList();
    }

    private static JsonObject json(String name) throws IOException {
        return JsonParser.parseString(Files.readString(ASSETS.resolve(name))).getAsJsonObject();
    }

    private static List<Path> files(Path folder, String ending) throws IOException {
        try (Stream<Path> stream = Files.walk(folder)) {
            return stream.filter(file -> file.toString().endsWith(ending)).toList();
        }
    }
}
