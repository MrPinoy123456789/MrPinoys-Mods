package chartercurrency;

import chartercurrency.core.Banks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import net.minecraft.world.level.block.Blocks;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The Banks in the world ({@code banks.json}): {@link Banks} plus saving. Keys are the
 * same form as {@link MintSites}: {@code namespace:dimension x y z}.
 */
final class BankSites {

    /** The shape of {@code banks.json}: site to kingdom id, "" for a Bank that is nobody's. */
    public static final class File {
        public Map<String, String> banks = new LinkedHashMap<>();
        /**
         * The block a Bank was registered on by position (another mod's block), by site. A site with no entry is a
         * vault placed from the Bank item, and stands only while a vault stands there.
         */
        public Map<String, String> blocks = new LinkedHashMap<>();

        public File() {}
    }

    private final Banks banks;
    private final Map<String, String> blocks = new LinkedHashMap<>();
    private final Runnable onChange;

    BankSites(File initial, Runnable onChange) {
        this.banks = new Banks(initial == null ? null : initial.banks);
        if (initial != null && initial.blocks != null) {
            initial.blocks.forEach((site, block) -> { if (banks.isBank(site)) blocks.put(site, block); });
        }
        this.onChange = onChange;
    }

    static String key(Level level, BlockPos pos) {
        return MintSites.key(level, pos);
    }

    static String dimension(Level level) {
        return level.dimension().identifier().toString();
    }

    synchronized Banks.Placement check(boolean operator, Optional<String> playerKingdom, boolean lord,
                                       boolean landKnown, Optional<String> landOwner) {
        return banks.check(operator, playerKingdom, lord, landKnown, landOwner);
    }

    synchronized boolean isBank(Level level, BlockPos pos) {
        return banks.isBank(key(level, pos));
    }

    synchronized boolean add(Level level, BlockPos pos, Optional<String> kingdom) {
        boolean added = banks.add(key(level, pos), kingdom);
        if (added) onChange.run();
        return added;
    }

    /** Registers a Bank on whatever block stands at a position; it stands only while that same block does. */
    synchronized boolean addBlock(Level level, BlockPos pos, Optional<String> kingdom, String blockId) {
        boolean added = banks.add(key(level, pos), kingdom);
        if (added) {
            blocks.put(key(level, pos), blockId);
            onChange.run();
        }
        return added;
    }

    /**
     * Keeps the Bank at a site and records the block that stands there now, after another mod swapped it in place.
     * {@code blockId} null means a vault, the Bank item's block. False when there is no Bank there.
     */
    synchronized boolean rebind(Level level, BlockPos pos, String blockId) {
        String site = key(level, pos);
        if (!banks.isBank(site)) return false;
        if (blockId == null) blocks.remove(site);
        else blocks.put(site, blockId);
        onChange.run();
        return true;
    }

    /** The block a Bank was registered on by position, or empty for a vault placed from the Bank item. */
    synchronized Optional<String> blockOf(String site) {
        return Optional.ofNullable(blocks.get(site));
    }

    /** Whether the Bank at this site still has its block: its recorded block, or a vault. */
    synchronized boolean stands(Level level, BlockPos pos) {
        String id = blocks.get(key(level, pos));
        return id == null ? level.getBlockState(pos).is(Blocks.VAULT)
                : id.equals(MintSites.blockId(level.getBlockState(pos)));
    }

    synchronized boolean remove(String site) {
        blocks.remove(site);
        boolean removed = banks.remove(site);
        if (removed) onChange.run();
        return removed;
    }

    synchronized Optional<String> kingdomOf(Level level, BlockPos pos) {
        return banks.kingdomOf(key(level, pos));
    }

    synchronized Optional<String> siteOf(String kingdom) {
        return banks.siteOf(kingdom);
    }

    /** Whether a Bank stands in the chunk of this block, which makes a smithing table there a Mint. */
    synchronized boolean inChunkOf(Level level, BlockPos pos) {
        return banks.inChunk(dimension(level), pos.getX() >> 4, pos.getZ() >> 4);
    }

    synchronized Map<String, String> snapshot() {
        return banks.snapshot();
    }

    synchronized List<String> list() {
        return banks.siteList();
    }

    /** JSON for the state file. */
    synchronized String json() {
        File f = new File();
        f.banks = banks.snapshot();
        f.blocks = new LinkedHashMap<>(blocks);
        return JsonStateFile.toJson(f);
    }
}
