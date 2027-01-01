package com.projectnemesis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.squad.Captain;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Route;
import com.projectnemesis.squad.Squad;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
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

    @Test
    void theCommanderScreenHasAllItsTexts() throws IOException {
        Set<String> known = json("lang/en_us.json").keySet();
        String code = Files.readString(SOURCES.resolve("com/projectnemesis/client/screen/CommanderScreen.java"));
        String prefix = "gui.projectnemesis.commander.";
        TreeSet<String> missing = new TreeSet<>();
        collect(Pattern.compile("(?<![.\\w])text\\(\"([a-z_.]*[a-z_])\""), code, prefix, "", known, missing);
        collect(Pattern.compile("this\\.button\\(\"([a-z_]+)\""), code, prefix, "", known, missing);
        collect(Pattern.compile("(?:this\\.button|tip)\\(\"([a-z_]+)\""), code, prefix, ".tooltip", known, missing);
        assertTrue(missing.isEmpty(), "Missing texts: " + missing);
    }

    @Test
    void theDirectorModeAndTheKitsHaveAllTheirTexts() throws IOException {
        Set<String> known = json("lang/en_us.json").keySet();
        TreeSet<String> missing = new TreeSet<>();
        for (String[] screen : new String[][]{{"director/DirectorScreen", "director."}, {"screen/KitScreen", "kit."}}) {
            String code = Files.readString(SOURCES.resolve("com/projectnemesis/client/" + screen[0] + ".java"));
            String prefix = "gui.projectnemesis." + screen[1];
            collect(Pattern.compile("(?<![.\\w])text\\(\"([a-z_.]*[a-z_])\""), code, prefix, "", known, missing);
            collect(Pattern.compile("this\\.(?:press|bodySlider|button)\\([^\"()]*(?:\\([^\"()]*\\)[^\"()]*)*\"([a-z_]+)\", *(?:\\(\\)|\\(about|this::|DirectorClient|TOP|BELT|width)"), code, prefix, "", known, missing);
        }
        for (String name : new String[]{"select", "selected", "place", "route", "treasure", "base", "watching", "flying", "pending"}) {
            missing.add("gui.projectnemesis.director.help." + name);
        }
        for (Captain.Role role : Captain.Role.values()) {
            missing.add("role.projectnemesis." + role.name().toLowerCase(Locale.ROOT));
        }
        for (Route.End end : Route.End.values()) {
            missing.add(end.key());
        }
        missing.removeAll(known);
        assertTrue(missing.isEmpty(), "Missing texts: " + missing);
    }

    /** Orders, gear, games and activities get their texts from the name of the value. */
    @Test
    void everyChoiceHasAName() throws IOException {
        Set<String> known = json("lang/en_us.json").keySet();
        TreeSet<String> missing = new TreeSet<>();
        for (Duty duty : Duty.values()) {
            missing.add(duty.key());
            missing.add(duty.key() + ".tooltip");
        }
        for (Loadout loadout : Loadout.values()) {
            missing.add(loadout.key());
            missing.add(loadout.key() + ".tooltip");
        }
        for (Match.Mode mode : Match.Mode.values()) {
            missing.add(mode.key());
            missing.add(mode.key() + ".tooltip");
            missing.add(mode.key() + ".goal");
        }
        for (Hunter.Activity activity : Hunter.Activity.values()) {
            missing.add("activity.projectnemesis." + activity.name().toLowerCase(Locale.ROOT));
        }
        Squad.COLORS.forEach(color -> missing.add("color.projectnemesis." + color.getName()));
        missing.removeAll(known);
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
