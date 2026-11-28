package charter.mc.mannequin;

import charter.mc.CharterMod;
import charter.mc.CharterServer;
import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.component.ResolvableProfile;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Skins for mannequins (owner, 2026-11-27), any mannequin, Charter's or not: a player name, or a MineSkin link or id
 * for a skin no player wears. A MineSkin skin is fetched off the server thread from {@code api.mineskin.org} (its signed
 * texture value and signature) and set as the mannequin's profile; that profile is vanilla entity data and saves with
 * it. {@code mineskinApiKey} in charter.json is sent when set; blank sends none.
 */
public final class MannequinSkins {

    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12}");
    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final String API = "https://api.mineskin.org/v2/skins/";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private MannequinSkins() {
    }

    /**
     * The MineSkin skin id in a reference, or null when the reference is a player name. A reference that names MineSkin
     * but holds no id gives "" (refused). A bare UUID is a MineSkin id: no player name is 32 characters long.
     */
    public static String mineskinId(String ref) {
        String r = ref == null ? "" : ref.strip();
        Matcher m = UUID_TEXT.matcher(r);
        if (m.find()) return m.group().replace("-", "").toLowerCase(Locale.ROOT);
        if (r.toLowerCase(Locale.ROOT).contains("mineskin") || r.contains("/")) return "";
        return null;
    }

    /** Whether a reference is usable: a player name or a MineSkin id. */
    public static boolean valid(String ref) {
        String id = mineskinId(ref);
        return id == null ? PLAYER_NAME.matcher(ref.strip()).matches() : !id.isEmpty();
    }

    /** A profile that carries a signed skin texture, as MineSkin gives it. */
    public static ResolvableProfile textured(String value, String signature) {
        GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)), "MineSkin",
                new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", value, signature))));
        return ResolvableProfile.createResolved(profile);
    }

    /** Sets a signed texture on the mannequin now. */
    public static void applyTexture(Mannequin m, String value, String signature) {
        m.setComponent(DataComponents.PROFILE, textured(value, signature));
    }

    /**
     * Puts the skin a reference names on the mannequin. A player name is set at once (an offline player's is looked up
     * off the server thread); a MineSkin id is fetched first. {@code told} gets the line to show staff on the server
     * thread: null for a skin set, else a text key. False when the reference is no good.
     */
    public static boolean apply(Mannequin m, String ref, Consumer<String> told) {
        if (!valid(ref)) return false;
        MinecraftServer server = m.level().getServer();
        String id = mineskinId(ref);
        UUID entity = m.getUUID();
        if (id == null) {
            String name = ref.strip();
            ServerPlayer online = server.getPlayerList().getPlayerByName(name);
            if (online != null) {
                m.setComponent(DataComponents.PROFILE, ResolvableProfile.createResolved(online.getGameProfile()));
            } else {
                m.setComponent(DataComponents.PROFILE, ResolvableProfile.createUnresolved(name));
                resolveName(server, entity, name);
            }
            told.accept(null);
            return true;
        }
        fetch(id).whenComplete((texture, error) -> server.execute(() -> {
            if (error != null || texture == null) {
                CharterMod.LOG.warn("[Mannequin] MineSkin gave no skin for {} ({})", id, error == null ? "no texture" : error.getMessage());
                told.accept("mannequin.skin_failed");
                return;
            }
            Mannequin target = find(server, entity);
            if (target == null) return;
            applyTexture(target, texture[0], texture[1]);
            told.accept(null);
        }));
        return true;
    }

    /** An offline player's full profile, fetched off the server thread, set if the mannequin still stands. */
    static void resolveName(MinecraftServer server, UUID entity, String name) {
        try {
            ResolvableProfile.createUnresolved(name).resolveProfile(server.services().profileResolver())
                    .thenAccept(profile -> server.execute(() -> {
                        if (profile == null || profile.properties().isEmpty()) return;
                        Mannequin target = find(server, entity);
                        if (target != null) target.setComponent(DataComponents.PROFILE, ResolvableProfile.createResolved(profile));
                    }));
        } catch (RuntimeException e) {
            CharterMod.LOG.warn("[Mannequin] Could not look up the skin {} ({})", name, e.getMessage());
        }
    }

    private static Mannequin find(MinecraftServer server, UUID entity) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(entity) instanceof Mannequin m && !m.isRemoved()) return m;
        }
        return null;
    }

    /** The skin's texture {value, signature} from MineSkin, off the server thread. */
    private static java.util.concurrent.CompletableFuture<String[]> fetch(String id) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(API + id))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "Charter-Mannequins/1.0")
                .header("Accept", "application/json")
                .GET();
        String key = CharterServer.running() ? CharterServer.runtime().knobs.mineskinApiKey : "";
        if (key != null && !key.isBlank()) request.header("Authorization", "Bearer " + key.strip());
        return HTTP.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() != 200) throw new IllegalStateException("HTTP " + response.statusCode());
                    return texture(response.body());
                });
    }

    /** The {value, signature} in a MineSkin v2 skin answer ({@code skin.texture.data}), or null. Public for tests. */
    public static String[] texture(String body) {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonObject data = root.getAsJsonObject("skin").getAsJsonObject("texture").getAsJsonObject("data");
            String value = data.get("value").getAsString();
            String signature = data.get("signature").getAsString();
            return value.isEmpty() || signature.isEmpty() ? null : new String[]{value, signature};
        } catch (RuntimeException e) {
            return null;
        }
    }
}
