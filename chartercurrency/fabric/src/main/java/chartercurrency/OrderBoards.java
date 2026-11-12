package chartercurrency;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The bound Order Boards ({@code order_boards.json}): a position, the block bound there and the kingdom it serves.
 * Bound by an operator with {@code chartercurrency orders board add <x y z> "<kingdom>"}, like the Bank and Mint
 * by position. A board answers only while the block it was bound on still stands.
 */
final class OrderBoards {

    public static final class Site {
        public String kingdom;
        public String block;

        public Site() {}

        Site(String kingdom, String block) {
            this.kingdom = kingdom;
            this.block = block;
        }
    }

    public static final class File {
        public Map<String, Site> sites = new LinkedHashMap<>();

        public File() {}
    }

    private final File file;
    private final Runnable onChange;

    OrderBoards(File initial, Runnable onChange) {
        this.file = initial == null ? new File() : initial;
        if (file.sites == null) file.sites = new LinkedHashMap<>();
        this.onChange = onChange;
    }

    static String key(Level level, BlockPos pos) {
        return MintSites.key(level, pos);
    }

    synchronized boolean add(Level level, BlockPos pos, String kingdom, String blockId) {
        String key = key(level, pos);
        Site was = file.sites.get(key);
        if (was != null && kingdom.equals(was.kingdom) && blockId.equals(was.block)) return false;
        file.sites.put(key, new Site(kingdom, blockId));
        onChange.run();
        return true;
    }

    synchronized boolean remove(String key) {
        boolean removed = file.sites.remove(key) != null;
        if (removed) onChange.run();
        return removed;
    }

    /** The kingdom a board here serves, when one is bound here and its block still stands. */
    synchronized String kingdomAt(Level level, BlockPos pos, BlockState state) {
        Site site = file.sites.get(key(level, pos));
        if (site == null) return null;
        return site.block != null && site.block.equals(MintSites.blockId(state)) ? site.kingdom : null;
    }

    synchronized boolean isBoard(Level level, BlockPos pos) {
        return file.sites.containsKey(key(level, pos));
    }

    synchronized Map<String, Site> all() {
        Map<String, Site> out = new LinkedHashMap<>();
        for (Map.Entry<String, Site> e : file.sites.entrySet()) {
            out.put(e.getKey(), new Site(e.getValue().kingdom, e.getValue().block));
        }
        return out;
    }

    synchronized String json() {
        return JsonStateFile.toJson(file);
    }
}
