package chartercurrency;

import com.mojang.serialization.DynamicOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The sign on an Order Board. A board that faces a way (Foundry's board keeps {@code FACING} from its placement)
 * gets its sign just off that front face, low on the board, fixed to the face like writing on it. A block with no
 * facing (an old bound site on any block) keeps the sign floating above it, turning to the viewer.
 *
 * <p>A display is a saved entity, so after a restart the old one is still there; this adopts a tagged display at
 * the spot, or at the old spot above the block, before making a new one (the same way as Charter's granary labels).
 * Bedrock draws a text display as a name tag (Geyser): it moves to the same spot but always turns to the viewer,
 * at its own size, with no background.
 */
final class OrderBoardDisplays {

    static final String TAG = "chartercurrency_orders";
    /** Where the sign floated before it moved to the front: the spot a board with no facing still uses. */
    static final double ABOVE = 1.6;
    /** How near a tagged display must be to a board's spot to count as that board's. */
    private static final double ADOPT_RADIUS = 0.6;
    /** How near an untagged display must be to this site's spot to be taken as its own. */
    private static final double EXACT = 0.1;

    /** The tag on this set's displays; the spawn buyers use their own, so neither adopts the other's text. */
    private final String tag;

    OrderBoardDisplays() {
        this(TAG);
    }

    OrderBoardDisplays(String tag) {
        this.tag = tag;
    }

    /** Where a sign sits and which way it reads. {@code yaw} is NaN for one that turns to the viewer. */
    record Spot(double x, double y, double z, float yaw, double scale) {
        boolean fixed() {
            return !Float.isNaN(yaw);
        }
    }

    private final Map<String, Display.TextDisplay> shown = new HashMap<>();
    private final Map<String, Component> last = new HashMap<>();
    private final Map<String, Spot> lastSpot = new HashMap<>();

    /** The spot for a board here: off its front face when it faces a way, else above it. */
    static Spot spot(BlockPos pos, BlockState state, OrdersConfigFile.Sign sign) {
        double cx = pos.getX() + 0.5;
        double cz = pos.getZ() + 0.5;
        Direction facing = state == null ? null
                : state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING).orElse(null);
        if (facing == null) return new Spot(cx, pos.getY() + ABOVE, cz, Float.NaN, 1.0);
        double reach = 0.5 + sign.out();
        return new Spot(cx + facing.getStepX() * reach, pos.getY() + sign.height(), cz + facing.getStepZ() * reach,
                facing.toYRot(), sign.scale());
    }

    void show(ServerLevel level, String key, BlockPos pos, Component text) {
        show(level, key, pos, text, false, spot(pos, level.getBlockState(pos), OrdersConfigFile.Sign.DEFAULT));
    }

    /** As above; a framed board gets a wider panel on Java so its longer lines do not wrap. */
    void show(ServerLevel level, String key, BlockPos pos, Component text, boolean wide, Spot at) {
        Display.TextDisplay display = shown.get(key);
        if (display != null && display.isRemoved()) {
            shown.remove(key);
            last.remove(key);
            lastSpot.remove(key);
            display = null;
        }
        if (display != null && text.equals(last.get(key)) && at.equals(lastSpot.get(key))) return;
        if (display == null) {
            display = adopt(level, key, pos, at);
            if (display == null) {
                display = EntityTypes.TEXT_DISPLAY.create(level, EntitySpawnReason.COMMAND);
                if (display == null) return;
                load(level, display, key, text, at, wide);
                level.addFreshEntity(display);
            }
        }
        load(level, display, key, text, at, wide);
        // A display adopted from the old spot above the block moves to the new one.
        display.setPos(at.x(), at.y(), at.z());
        if (at.fixed()) {
            display.setYRot(at.yaw());
            display.setXRot(0f);
        }
        shown.put(key, display);
        last.put(key, text);
        lastSpot.put(key, at);
    }

    /** Removes the sign of a board taken away, at its spot or the old spot above it. */
    void clear(Level level, String key, BlockPos pos) {
        Display.TextDisplay display = shown.remove(key);
        last.remove(key);
        Spot was = lastSpot.remove(key);
        if (display != null && !display.isRemoved()) display.discard();
        for (Display.TextDisplay found : near(level, key, pos, was)) found.discard();
    }

    void forgetAll() {
        shown.clear();
        last.clear();
        lastSpot.clear();
    }

    /** What a board shows now, for tests. */
    Component text(String key) {
        return last.get(key);
    }

    /** The display drawn for a board, for tests. */
    Display.TextDisplay entity(String key) {
        return shown.get(key);
    }

    /** The tag naming the one site a display belongs to: spaces made safe for a tag. */
    String siteTag(String key) {
        return tag + "@" + key.replace(' ', '_');
    }

    /**
     * This site's displays: those carrying its site tag, or an older untagged one standing exactly at its spot or the
     * old spot above it. Never another site's (two buyers one above the other kept taking each other's text,
     * review A8a).
     */
    private List<Display.TextDisplay> near(Level level, String key, BlockPos pos, Spot at) {
        AABB box = new AABB(pos.getX() - 1.0, pos.getY() - 1.5, pos.getZ() - 1.0,
                pos.getX() + 2.0, pos.getY() + 3.0, pos.getZ() + 2.0);
        String site = siteTag(key);
        String anySite = tag + "@";
        List<double[]> spots = new java.util.ArrayList<>();
        spots.add(new double[] {pos.getX() + 0.5, pos.getY() + ABOVE, pos.getZ() + 0.5});
        if (at != null) spots.add(new double[] {at.x(), at.y(), at.z()});
        return level.getEntitiesOfClass(Display.TextDisplay.class, box, e -> {
            if (e.entityTags().contains(site)) return true;
            if (!e.entityTags().contains(tag)) return false;
            for (String t : e.entityTags()) if (t.startsWith(anySite)) return false;
            for (double[] s : spots) {
                if (e.distanceToSqr(s[0], s[1], s[2]) <= EXACT * EXACT) return true;
            }
            // An untagged sign from before site tags, on any side of this block (a board turned since it was drawn):
            // taken once, then tagged as this site's (review 2, item 11).
            double dx = Math.abs(e.getX() - (pos.getX() + 0.5));
            double dz = Math.abs(e.getZ() - (pos.getZ() + 0.5));
            return dx <= 1.2 && dz <= 1.2 && e.getY() >= pos.getY() - 0.5 && e.getY() <= pos.getY() + 2.2;
        });
    }

    private Display.TextDisplay adopt(ServerLevel level, String key, BlockPos pos, Spot at) {
        List<Display.TextDisplay> found = near(level, key, pos, at);
        for (int i = 1; i < found.size(); i++) found.get(i).discard();
        return found.isEmpty() ? null : found.getFirst();
    }

    private void load(ServerLevel level, Display.TextDisplay display, String key, Component text, Spot at,
                      boolean wide) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:text_display");
        tag.put("text", encode(level, text));
        tag.putString("billboard", at.fixed() ? "fixed" : "center");
        tag.putFloat("view_range", 1.0f);
        tag.putBoolean("see_through", false);
        tag.putBoolean("shadow", true);
        tag.putBoolean("default_background", true);
        tag.putString("alignment", "center");
        tag.putInt("line_width", wide ? 320 : 220);
        tag.putByte("text_opacity", (byte) 255);
        if (at.scale() != 1.0) {
            CompoundTag transformation = new CompoundTag();
            transformation.put("left_rotation", floats(0f, 0f, 0f, 1f));
            transformation.put("right_rotation", floats(0f, 0f, 0f, 1f));
            transformation.put("translation", floats(0f, 0f, 0f));
            float s = (float) at.scale();
            transformation.put("scale", floats(s, s, s));
            tag.put("transformation", transformation);
        }
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(this.tag));
        tags.add(StringTag.valueOf(siteTag(key)));
        tag.put("Tags", tags);
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(at.x()));
        pos.add(DoubleTag.valueOf(at.y()));
        pos.add(DoubleTag.valueOf(at.z()));
        tag.put("Pos", pos);
        if (at.fixed()) tag.put("Rotation", floats(at.yaw(), 0f));
        try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(display.problemPath(),
                CharterCurrencyMod.LOG)) {
            ValueInput in = TagValueInput.create(reporter, level.registryAccess(), tag);
            display.load(in);
        }
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float v : values) list.add(FloatTag.valueOf(v));
        return list;
    }

    private static Tag encode(ServerLevel level, Component text) {
        DynamicOps<Tag> ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        return ComponentSerialization.CODEC.encodeStart(ops, text)
                .resultOrPartial(err -> CharterCurrencyMod.LOG.warn("Kingdom Orders could not encode board text: {}", err))
                .orElseGet(() -> StringTag.valueOf(text.getString()));
    }
}
