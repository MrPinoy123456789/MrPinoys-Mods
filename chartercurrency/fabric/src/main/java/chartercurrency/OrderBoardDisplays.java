package chartercurrency;

import com.mojang.serialization.DynamicOps;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The text over an Order Board. A display is a saved entity, so after a restart the old one is still there; this
 * adopts a tagged display at the spot before making a new one (the same way as Charter's granary labels).
 */
final class OrderBoardDisplays {

    static final String TAG = "chartercurrency_orders";
    private static final double ABOVE = 1.6;

    private final Map<String, Display.TextDisplay> shown = new HashMap<>();
    private final Map<String, Component> last = new HashMap<>();

    void show(ServerLevel level, String key, BlockPos pos, Component text) {
        show(level, key, pos, text, false);
    }

    /** As above; a framed board gets a wider panel on Java so its longer lines do not wrap. */
    void show(ServerLevel level, String key, BlockPos pos, Component text, boolean wide) {
        Display.TextDisplay display = shown.get(key);
        if (display != null && display.isRemoved()) {
            shown.remove(key);
            last.remove(key);
            display = null;
        }
        if (display != null && text.equals(last.get(key))) return;
        double x = pos.getX() + 0.5;
        double y = pos.getY() + ABOVE;
        double z = pos.getZ() + 0.5;
        if (display == null) {
            display = adopt(level, x, y, z);
            if (display == null) {
                display = EntityTypes.TEXT_DISPLAY.create(level, EntitySpawnReason.COMMAND);
                if (display == null) return;
                load(level, display, text, x, y, z, wide);
                level.addFreshEntity(display);
            }
        }
        load(level, display, text, x, y, z, wide);
        shown.put(key, display);
        last.put(key, text);
    }

    /** Removes the text over a board taken away. */
    void clear(Level level, String key, BlockPos pos) {
        Display.TextDisplay display = shown.remove(key);
        last.remove(key);
        if (display != null && !display.isRemoved()) display.discard();
        double x = pos.getX() + 0.5;
        double y = pos.getY() + ABOVE;
        double z = pos.getZ() + 0.5;
        AABB box = new AABB(x - 1, y - 1, z - 1, x + 1, y + 1, z + 1);
        for (Display.TextDisplay found : level.getEntitiesOfClass(Display.TextDisplay.class, box,
                e -> e.entityTags().contains(TAG))) {
            found.discard();
        }
    }

    void forgetAll() {
        shown.clear();
        last.clear();
    }

    /** What a board shows now, for tests. */
    Component text(String key) {
        return last.get(key);
    }

    private static Display.TextDisplay adopt(ServerLevel level, double x, double y, double z) {
        AABB box = new AABB(x - 1, y - 1, z - 1, x + 1, y + 1, z + 1);
        List<Display.TextDisplay> found = level.getEntitiesOfClass(Display.TextDisplay.class, box,
                e -> e.entityTags().contains(TAG));
        for (int i = 1; i < found.size(); i++) found.get(i).discard();
        return found.isEmpty() ? null : found.getFirst();
    }

    private static void load(ServerLevel level, Display.TextDisplay display, Component text, double x, double y, double z,
                             boolean wide) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:text_display");
        tag.put("text", encode(level, text));
        tag.putString("billboard", "center");
        tag.putFloat("view_range", 1.0f);
        tag.putBoolean("see_through", false);
        tag.putBoolean("shadow", true);
        tag.putBoolean("default_background", true);
        tag.putString("alignment", "center");
        tag.putInt("line_width", wide ? 320 : 220);
        tag.putByte("text_opacity", (byte) 255);
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(TAG));
        tag.put("Tags", tags);
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(x));
        pos.add(DoubleTag.valueOf(y));
        pos.add(DoubleTag.valueOf(z));
        tag.put("Pos", pos);
        try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(display.problemPath(),
                CharterCurrencyMod.LOG)) {
            ValueInput in = TagValueInput.create(reporter, level.registryAccess(), tag);
            display.load(in);
        }
    }

    private static Tag encode(ServerLevel level, Component text) {
        DynamicOps<Tag> ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        return ComponentSerialization.CODEC.encodeStart(ops, text)
                .resultOrPartial(err -> CharterCurrencyMod.LOG.warn("Kingdom Orders could not encode board text: {}", err))
                .orElseGet(() -> StringTag.valueOf(text.getString()));
    }
}
