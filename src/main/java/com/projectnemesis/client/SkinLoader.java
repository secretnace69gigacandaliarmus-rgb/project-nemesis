package com.projectnemesis.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.customization.SkinSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads player skins in the background, two at a time, and keeps them as textures. Downloads stay on disk for a week.
 * Only the finished image is handed to the render thread.
 */
public final class SkinLoader {
    public enum State { LOADING, READY, FAILED }

    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;
    private static final Duration CACHE_TIME = Duration.ofDays(7);
    private static final Duration RETRY_AFTER = Duration.ofMinutes(5);

    /** Only used on the render thread. */
    private static final Map<String, Skin> SKINS = new HashMap<>();
    private static final ExecutorService LOADER = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "Nemesis skin loader");
        thread.setDaemon(true);
        return thread;
    });

    private SkinLoader() {
    }

    /** A skin and how far its loading has come. Written by the loader thread, read while drawing. */
    public static final class Skin {
        private volatile State state = State.LOADING;
        private volatile Component message = Component.translatable("skin.projectnemesis.loading");
        private volatile ResourceLocation texture = DefaultPlayerSkin.getDefaultSkin();
        private volatile boolean slim;
        private final Instant started = Instant.now();

        public State state() {
            return this.state;
        }

        /** Short status for the editor. */
        public Component message() {
            return this.message;
        }

        public ResourceLocation texture() {
            return this.texture;
        }

        public boolean isSlim(Appearance.Arms arms) {
            return arms == Appearance.Arms.AUTO ? this.slim : arms == Appearance.Arms.SLIM;
        }

        private void ready(ResourceLocation newTexture, boolean slimArms, Component text) {
            this.texture = newTexture;
            this.slim = slimArms;
            this.message = text;
            this.state = State.READY;
        }

        private void failed(Component text) {
            this.message = text;
            this.state = State.FAILED;
        }
    }

    /** A problem the player can do something about. */
    private static final class SkinException extends IOException {
        private final Component text;

        private SkinException(String reason, Object... args) {
            super(reason);
            this.text = Component.translatable("skin.projectnemesis.error." + reason, args);
        }
    }

    /** Starts loading on the first call and tries again some minutes after a failure. Null if there is no skin to load. */
    @Nullable
    public static Skin get(String source) {
        if (source.isEmpty()) {
            return null;
        }
        Skin known = SKINS.get(source);
        if (known != null && (known.state != State.FAILED || Instant.now().isBefore(known.started.plus(RETRY_AFTER)))) {
            return known;
        }
        Skin skin = new Skin();
        SKINS.put(source, skin);
        LOADER.execute(() -> load(source, skin));
        return skin;
    }

    /** Forgets a skin, for example because the picture behind the link has changed. */
    public static void forget(String source) {
        Skin skin = SKINS.remove(source);
        try {
            Files.deleteIfExists(cacheFile(source));
        } catch (IOException e) {
            ProjectNemesis.LOGGER.warn("Could not delete the cached skin", e);
        }
        if (skin != null && skin.texture.getNamespace().equals(ProjectNemesis.MOD_ID)) {
            Minecraft.getInstance().getTextureManager().release(skin.texture);
        }
    }

    /** Skins for {@code file:name.png}. */
    public static Path folder() {
        Path folder = Minecraft.getInstance().gameDirectory.toPath().resolve("nemesisskins");
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            ProjectNemesis.LOGGER.warn("Could not create the skin folder", e);
        }
        return folder;
    }

    // ------------------------------------------------------------------ Loading

    private static void load(String text, Skin skin) {
        try {
            SkinSource source = SkinSource.parse(text);
            switch (source.kind()) {
                case PLAYER -> loadPlayer(text, source.value(), skin);
                case LINK -> finish(text, skin, download(text, source.value()), null, Component.translatable("skin.projectnemesis.loaded"));
                case EMBEDDED -> finish(text, skin, Base64.getMimeDecoder().decode(source.value()), null,
                        Component.translatable("skin.projectnemesis.loaded"));
                case FILE -> {
                    Path file = folder().resolve(source.value());
                    if (!Files.isRegularFile(file)) {
                        throw new SkinException("file_missing", source.value());
                    }
                    finish(text, skin, Files.readAllBytes(file), null, Component.translatable("skin.projectnemesis.loaded"));
                }
                default -> throw new SkinException("unknown_format");
            }
        } catch (SkinException e) {
            skin.failed(e.text);
        } catch (IOException | RuntimeException e) {
            ProjectNemesis.LOGGER.warn("Could not load the skin {}: {}", text.length() > 80 ? text.substring(0, 80) + "..." : text, e.toString());
            skin.failed(Component.translatable("skin.projectnemesis.error.no_connection"));
        }
    }

    private static void loadPlayer(String text, String name, Skin skin) throws IOException {
        JsonObject profile = findProfile(name);
        UUID id = readUuid(profile.get("id").getAsString());
        Component message = Component.translatable("skin.projectnemesis.loaded_player", profile.get("name").getAsString());
        JsonObject session = json("https://sessionserver.mojang.com/session/minecraft/profile/" + id.toString().replace("-", ""));
        for (JsonElement element : session.getAsJsonArray("properties")) {
            JsonObject property = element.getAsJsonObject();
            if (!"textures".equals(property.get("name").getAsString())) {
                continue;
            }
            String decoded = new String(Base64.getDecoder().decode(property.get("value").getAsString()), StandardCharsets.UTF_8);
            JsonObject textures = JsonParser.parseString(decoded).getAsJsonObject().getAsJsonObject("textures");
            if (textures != null && textures.has("SKIN")) {
                JsonObject skinData = textures.getAsJsonObject("SKIN");
                boolean slim = skinData.has("metadata") && "slim".equals(skinData.getAsJsonObject("metadata").get("model").getAsString());
                // The API still answers with http links, the server itself speaks https.
                String url = skinData.get("url").getAsString().replaceFirst("^http://", "https://");
                finish(text, skin, download(text, url), slim, message);
                return;
            }
        }
        // This player never chose a skin, so he has one of the default ones.
        skin.ready(DefaultPlayerSkin.getDefaultSkin(id), "slim".equals(DefaultPlayerSkin.getSkinModelName(id)), message);
    }

    private static JsonObject findProfile(String name) throws IOException {
        try {
            return json("https://api.mojang.com/users/profiles/minecraft/" + name);
        } catch (SkinException first) {
            // The older address is sometimes overloaded, so ask the newer one before giving up.
            try {
                return json("https://api.minecraftservices.com/minecraft/profile/lookup/name/" + name);
            } catch (SkinException second) {
                throw new SkinException("player_missing", name);
            }
        }
    }

    private static UUID readUuid(String digits) {
        BigInteger number = new BigInteger(digits.replace("-", ""), 16);
        return new UUID(number.shiftRight(64).longValue(), number.longValue());
    }

    private static void finish(String text, Skin skin, byte[] png, @Nullable Boolean knownSlim, Component message) throws IOException {
        NativeImage image;
        try {
            image = NativeImage.read(new ByteArrayInputStream(png));
        } catch (IOException | RuntimeException e) {
            throw new SkinException("not_an_image");
        }
        int width = image.getWidth();
        int height = image.getHeight();
        if (width < 64 || width > 1024 || width % 64 != 0 || height != width && height * 2 != width) {
            image.close();
            throw new SkinException("wrong_size", width, height);
        }
        boolean slim = knownSlim != null ? knownSlim : height == width && hasSlimArms(image);
        NativeImage finished = prepare(image);
        ResourceLocation location = ProjectNemesis.id("skins/" + sha1(text));
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            minecraft.getTextureManager().register(location, new DynamicTexture(finished));
            skin.ready(location, slim, message);
        });
    }

    /** Skins with slim arms leave the last two columns of the arm empty. */
    private static boolean hasSlimArms(NativeImage image) {
        int s = image.getWidth() / 64;
        for (int y = 20 * s; y < 32 * s; y++) {
            for (int x = 54 * s; x < 56 * s; x++) {
                if (alpha(image, x, y) != 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Same treatment as in the game itself: old 64x32 skins get a left arm and leg, the inner layer becomes opaque. */
    private static NativeImage prepare(NativeImage image) {
        int s = image.getWidth() / 64;
        boolean old = image.getHeight() * 2 == image.getWidth();
        if (old) {
            NativeImage square = new NativeImage(64 * s, 64 * s, true);
            square.copyFrom(image);
            image.close();
            image = square;
            image.fillRect(0, 32 * s, 64 * s, 32 * s, 0);
            // from x, from y, moved by x, moved by y, width, height
            int[][] limbs = {
                    {4, 16, 16, 32, 4, 4}, {8, 16, 16, 32, 4, 4}, {0, 20, 24, 32, 4, 12},
                    {4, 20, 16, 32, 4, 12}, {8, 20, 8, 32, 4, 12}, {12, 20, 16, 32, 4, 12},
                    {44, 16, -8, 32, 4, 4}, {48, 16, -8, 32, 4, 4}, {40, 20, 0, 32, 4, 12},
                    {44, 20, -8, 32, 4, 12}, {48, 20, -16, 32, 4, 12}, {52, 20, -8, 32, 4, 12},
            };
            for (int[] l : limbs) {
                image.copyRect(l[0] * s, l[1] * s, l[2] * s, l[3] * s, l[4] * s, l[5] * s, true, false);
            }
            clearSolidHat(image, s);
        }
        makeOpaque(image, 0, 0, 32 * s, 16 * s);
        makeOpaque(image, 0, 16 * s, 64 * s, 32 * s);
        makeOpaque(image, 16 * s, 48 * s, 48 * s, 64 * s);
        return image;
    }

    /** Old skins without any transparency would otherwise wear a solid box around the head. */
    private static void clearSolidHat(NativeImage image, int s) {
        for (int y = 0; y < 32 * s; y++) {
            for (int x = 32 * s; x < 64 * s; x++) {
                if (alpha(image, x, y) < 128) {
                    return;
                }
            }
        }
        for (int y = 0; y < 32 * s; y++) {
            for (int x = 32 * s; x < 64 * s; x++) {
                image.setPixelRGBA(x, y, image.getPixelRGBA(x, y) & 0x00FFFFFF);
            }
        }
    }

    private static void makeOpaque(NativeImage image, int fromX, int fromY, int toX, int toY) {
        for (int y = fromY; y < toY; y++) {
            for (int x = fromX; x < toX; x++) {
                image.setPixelRGBA(x, y, image.getPixelRGBA(x, y) | 0xFF000000);
            }
        }
    }

    private static int alpha(NativeImage image, int x, int y) {
        return image.getPixelRGBA(x, y) >>> 24;
    }

    // ------------------------------------------------------------------ Network and files

    private static byte[] download(String text, String url) throws IOException {
        Path cached = cacheFile(text);
        if (Files.isRegularFile(cached) && Files.getLastModifiedTime(cached).toInstant().isAfter(Instant.now().minus(CACHE_TIME))) {
            return Files.readAllBytes(cached);
        }
        byte[] data = request(url);
        Files.createDirectories(cached.getParent());
        Files.write(cached, data);
        return data;
    }

    private static JsonObject json(String url) throws IOException {
        return JsonParser.parseString(new String(request(url), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static byte[] request(String url) throws IOException {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new SkinException("bad_link");
        }
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            requirePublicHost(uri);
            HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection(Minecraft.getInstance().getProxy());
            try {
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(12000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; Project Nemesis for Minecraft)");
                int status = connection.getResponseCode();
                String target = connection.getHeaderField("Location");
                if (status >= 300 && status < 400 && target != null) {
                    uri = uri.resolve(target);
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK) {
                    throw new SkinException("not_found", status);
                }
                try (InputStream in = connection.getInputStream()) {
                    byte[] data = in.readNBytes(MAX_BYTES + 1);
                    if (data.length > MAX_BYTES) {
                        throw new SkinException("too_big");
                    }
                    return data;
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new SkinException("bad_link");
    }

    /** Skins are chosen by others. Without this check a server could send every player's game to devices in his home network. */
    private static void requirePublicHost(URI uri) throws IOException {
        String scheme = uri.getScheme();
        if (uri.getHost() == null || !"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            throw new SkinException("bad_link");
        }
        for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
            boolean uniqueLocal = address instanceof Inet6Address && (address.getAddress()[0] & 0xFE) == 0xFC;
            if (uniqueLocal || address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                    || address.isAnyLocalAddress()) {
                throw new SkinException("bad_link");
            }
        }
    }

    private static Path cacheFile(String text) {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("cache/projectnemesis-skins").resolve(sha1(text) + ".png");
    }

    private static String sha1(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8));
            return String.format("%040x", new BigInteger(1, digest));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java has SHA-1", e);
        }
    }
}
