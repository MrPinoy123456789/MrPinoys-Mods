package chartercurrency;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Order Boards are universal (owner, 2026-11-13): every board serves the kingdom of the player who clicks it.
 * Any block whose id is in {@code boardBlocks} (orders.json, default {@code kingdoms:order_board}) is a board with
 * no binding. {@code order_boards.json} only remembers where boards are, so the plain sign over each can be drawn
 * and cleared: a board is remembered on its first click or by {@code chartercurrency orders board add <x y z>}.
 * A site bound before the change (any block, with a kingdom) still works as a plain board while its block
 * stands; the kingdom it names is kept in the file and ignored.
 */
final class OrderBoards {

    public static final class Site {
        /**
         * The kingdom whose land a Lord placed this board on (owner, 2026-11-18), or the kingdom a board was bound to
         * before boards were universal. Shown to staff; every board still serves the clicker's own kingdom.
         */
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

    /**
     * Remembers a board here, with the kingdom whose land it was placed on (null for none). False when one with this
     * block is remembered already and the kingdom is not new.
     */
    synchronized boolean add(Level level, BlockPos pos, String kingdom, String blockId) {
        String key = key(level, pos);
        Site was = file.sites.get(key);
        if (was != null && blockId.equals(was.block) && (kingdom == null || kingdom.equals(was.kingdom))) return false;
        file.sites.put(key, new Site(was != null && kingdom == null ? was.kingdom : kingdom, blockId));
        onChange.run();
        return true;
    }

    synchronized boolean remove(String key) {
        boolean removed = file.sites.remove(key) != null;
        if (removed) onChange.run();
        return removed;
    }

    /**
     * A board stands here: the block is a board block, or a site remembered here still has the block it was
     * bound on (a board bound before boards were universal, on any block).
     */
    synchronized boolean isBoard(Level level, BlockPos pos, BlockState state, Set<String> boardBlocks) {
        String id = MintSites.blockId(state);
        if (boardBlocks.contains(id)) return true;
        Site site = file.sites.get(key(level, pos));
        return site != null && site.block != null && site.block.equals(id);
    }

    /** The kingdom a board here was placed for, or null. Boards serve every kingdom either way. */
    synchronized String kingdom(Level level, BlockPos pos) {
        Site site = file.sites.get(key(level, pos));
        return site == null ? null : site.kingdom;
    }

    synchronized boolean remembered(Level level, BlockPos pos) {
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
