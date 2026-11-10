package chartercurrency;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The bound Mint blocks ({@code mints.json}). A site is a dimension and a block
 * position, stored as {@code namespace:dimension x y z}.
 */
final class MintSites {

    /** The shape of {@code mints.json}. */
    public static final class File {
        public List<String> sites = new ArrayList<>();
        /**
         * The block a site was bound on by position (another mod's block), by site. A site with no entry is a
         * smithing table bound by looking at it, and answers only while a smithing table stands there.
         */
        public Map<String, String> blocks = new LinkedHashMap<>();

        public File() {}
    }

    private final File file;
    private final Runnable onChange;

    MintSites(File initial, Runnable onChange) {
        this.file = initial == null ? new File() : initial;
        if (this.file.sites == null) this.file.sites = new ArrayList<>();
        if (this.file.blocks == null) this.file.blocks = new LinkedHashMap<>();
        this.onChange = onChange;
    }

    static String key(Level level, BlockPos pos) {
        return level.dimension().identifier() + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    synchronized boolean isBound(Level level, BlockPos pos) {
        return file.sites.contains(key(level, pos));
    }

    synchronized boolean bind(Level level, BlockPos pos) {
        String key = key(level, pos);
        if (file.sites.contains(key)) return false;
        file.sites.add(key);
        onChange.run();
        return true;
    }

    /** Binds the block at a position, whatever it is; the site answers only while that same block stands. */
    synchronized boolean bindBlock(Level level, BlockPos pos, String blockId) {
        String key = key(level, pos);
        if (file.sites.contains(key)) return false;
        file.sites.add(key);
        file.blocks.put(key, blockId);
        onChange.run();
        return true;
    }

    /**
     * Keeps a bound Mint and records the block that stands there now, after another mod swapped it in place.
     * {@code blockId} null means a smithing table. False when nothing is bound there.
     */
    synchronized boolean rebind(Level level, BlockPos pos, String blockId) {
        String key = key(level, pos);
        if (!file.sites.contains(key)) return false;
        if (blockId == null) file.blocks.remove(key);
        else file.blocks.put(key, blockId);
        onChange.run();
        return true;
    }

    /** Whether this block is a bound Mint now: bound, and the block it was bound on still stands. */
    synchronized boolean answers(Level level, BlockPos pos, BlockState state) {
        String key = key(level, pos);
        if (!file.sites.contains(key)) return false;
        String id = file.blocks.get(key);
        return id == null ? state.is(Blocks.SMITHING_TABLE) : id.equals(blockId(state));
    }

    /** {@code minecraft:smithing_table}, or a modded block's id. */
    static String blockId(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    synchronized boolean unbind(Level level, BlockPos pos) {
        file.blocks.remove(key(level, pos));
        boolean removed = file.sites.remove(key(level, pos));
        if (removed) onChange.run();
        return removed;
    }

    synchronized List<String> list() {
        return List.copyOf(file.sites);
    }

    /** JSON for the state file; call through {@link #json()}. */
    synchronized String json() {
        return JsonStateFile.toJson(file);
    }
}
