package charter.mc.duel;

import charter.mc.CharterMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Duellists who were offline when their duel ended (owner, 2026-11-15: "tidy the rejoin"): their side, whether they won,
 * and the health and effects they started with, kept in {@code duel-rejoin.json} so a restart in between loses nothing.
 * An entry is taken, and the file written, the moment the player joins again.
 */
final class DuelRejoin {

    /** {@code effects} are effect ids; {@code snapshot} false means the start was not taken, so only a move out. */
    record Entry(UUID player, String side, boolean won, float health, List<String> effects, boolean snapshot) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final List<Entry> entries = new ArrayList<>();

    DuelRejoin(Path file) {
        this.file = file;
        try {
            if (Files.exists(file)) {
                List<Entry> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), new TypeToken<List<Entry>>() { }.getType());
                if (read != null) read.stream().filter(e -> e != null && e.player() != null && e.side() != null).forEach(entries::add);
            }
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.warn("Duel rejoin list {} did not read: {}", file, e.toString());
        }
    }

    void add(UUID player, Duels.Side side, boolean won, float health, Set<Holder<MobEffect>> had) {
        entries.removeIf(e -> e.player().equals(player));
        List<String> ids = new ArrayList<>();
        for (Holder<MobEffect> h : had) {
            Identifier id = BuiltInRegistries.MOB_EFFECT.getKey(h.value());
            if (id != null) ids.add(id.toString());
        }
        entries.add(new Entry(player, side.name(), won, health, ids, health > 0));
        save();
    }

    Entry take(UUID player) {
        for (Entry e : List.copyOf(entries)) {
            if (e.player().equals(player)) {
                entries.remove(e);
                save();
                return e;
            }
        }
        return null;
    }

    /** The effects the ids name, as the restore compares them. */
    static Set<Holder<MobEffect>> holders(List<String> ids) {
        Set<Holder<MobEffect>> out = new HashSet<>();
        if (ids == null) return out;
        for (String id : ids) {
            Identifier key = Identifier.tryParse(id);
            if (key == null) continue;
            BuiltInRegistries.MOB_EFFECT.get(key).ifPresent(out::add);
        }
        return out;
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(entries), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            CharterMod.LOG.warn("Duel rejoin list could not be saved to {}: {}", file, e.toString());
        }
    }
}
