package com.projectnemesis.customization;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Understands what was typed into the skin field:
 * <ul>
 *   <li>a player name, for example {@code Notch}</li>
 *   <li>a link to an image, including pages of NameMC, minecraftskins.com and Imgur</li>
 *   <li>HTML code with {@code <img src="...">}</li>
 *   <li>an embedded image, {@code data:image/png;base64,...}</li>
 *   <li>a file from the skin folder, {@code file:knight.png}</li>
 * </ul>
 *
 * @param value the player name, link, base64 text or file name. For {@link Kind#INVALID} the reason, which is the last
 *              part of a translation key.
 */
public record SkinSource(Kind kind, String value) {
    public enum Kind { NONE, PLAYER, LINK, EMBEDDED, FILE, INVALID }

    /** A packet to the server may not be larger than 32767 bytes. */
    public static final int MAX_LENGTH = 30000;

    private static final String EMBEDDED_PREFIX = "data:image/png;base64,";
    private static final String FILE_PREFIX = "file:";

    private static final Pattern SRC = Pattern.compile("(?i)\\bsrc\\s*=\\s*([\"'])(.*?)\\1");
    private static final Pattern SRC_WITHOUT_QUOTES = Pattern.compile("(?i)\\bsrc\\s*=\\s*([^\\s>\"']+)()");
    private static final Pattern HREF = Pattern.compile("(?i)\\bhref\\s*=\\s*([\"'])(.*?)\\1");

    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9 _.\\-]{1,80}");
    private static final Pattern NAMEMC_PAGE = Pattern.compile("(?i)^https?://(?:[a-z]{2}\\.|www\\.)?namemc\\.com/skin/([0-9a-f]{16})");
    private static final Pattern SKINDEX_PAGE = Pattern.compile("(?i)^https?://(?:www\\.)?minecraftskins\\.com/skin/(\\d+)/");
    private static final Pattern IMGUR_PAGE = Pattern.compile("(?i)^https?://(?:www\\.)?imgur\\.com/([A-Za-z0-9]{5,10})$");

    public static SkinSource parse(@Nullable String text) {
        SkinSource source = read(text == null ? "" : text.strip());
        return source.text().getBytes(StandardCharsets.UTF_8).length > MAX_LENGTH ? invalid("too_long") : source;
    }

    private static SkinSource read(String text) {
        if (text.isEmpty()) {
            return new SkinSource(Kind.NONE, "");
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (text.contains("<") || lower.contains("src=")) {
            String link = firstMatch(text, 2, SRC, HREF);
            if (link == null) {
                link = firstMatch(text, 1, SRC_WITHOUT_QUOTES);
            }
            return link == null || link.isBlank() || link.contains("<") ? invalid("no_image_in_html")
                    : read(link.strip().replace("&amp;", "&"));
        }
        if (lower.startsWith("data:")) {
            int comma = text.indexOf(',');
            boolean base64Image = comma > 0 && lower.startsWith("data:image") && lower.substring(0, comma).endsWith("base64");
            return base64Image ? new SkinSource(Kind.EMBEDDED, text.substring(comma + 1).replaceAll("\\s", "")) : invalid("not_base64");
        }
        if (lower.startsWith(FILE_PREFIX)) {
            String name = text.substring(FILE_PREFIX.length()).strip();
            if (!FILE_NAME.matcher(name).matches() || name.contains("..")) {
                return invalid("bad_file_name");
            }
            return new SkinSource(Kind.FILE, name.toLowerCase(Locale.ROOT).endsWith(".png") ? name : name + ".png");
        }
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return new SkinSource(Kind.LINK, directLink(text));
        }
        if (PLAYER_NAME.matcher(text).matches()) {
            return new SkinSource(Kind.PLAYER, text);
        }
        if (text.contains(".") && text.contains("/") && !text.contains(" ")) {
            return new SkinSource(Kind.LINK, directLink("https://" + text));
        }
        return invalid("unknown_format");
    }

    /** The shortest text with the same meaning. This is what gets stored and sent, so HTML code shrinks to its link. */
    public String text() {
        return switch (this.kind) {
            case NONE, INVALID -> "";
            case PLAYER, LINK -> this.value;
            case EMBEDDED -> EMBEDDED_PREFIX + this.value;
            case FILE -> FILE_PREFIX + this.value;
        };
    }

    /** Turns pages that show a skin into the link of the image itself. */
    private static String directLink(String link) {
        String url = link.replace(" ", "%20");
        Matcher match = NAMEMC_PAGE.matcher(url);
        if (match.find()) {
            return "https://s.namemc.com/i/" + match.group(1) + ".png";
        }
        match = SKINDEX_PAGE.matcher(url);
        if (match.find()) {
            return "https://www.minecraftskins.com/skin/download/" + match.group(1);
        }
        match = IMGUR_PAGE.matcher(url);
        if (match.find()) {
            return "https://i.imgur.com/" + match.group(1) + ".png";
        }
        return url;
    }

    @Nullable
    private static String firstMatch(String text, int group, Pattern... patterns) {
        for (Pattern pattern : patterns) {
            Matcher match = pattern.matcher(text);
            if (match.find()) {
                return match.group(group);
            }
        }
        return null;
    }

    private static SkinSource invalid(String reason) {
        return new SkinSource(Kind.INVALID, reason);
    }
}
