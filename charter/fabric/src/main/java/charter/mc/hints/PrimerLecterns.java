package charter.mc.hints;

import charter.gov.Deciders;
import charter.gov.Office;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.RaceNodes;
import charter.mc.Text;
import charter.mc.land.Fixtures;
import charter.mc.land.Protection;
import charter.org.Organization;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Optional;

/**
 * The Primer lectern in every keep hall (docs/2026-11-04-world-hints-and-primer-tab.md, "The keep lectern"): a
 * lectern beside the Nexus holding a written book whose custom data {@value #TAG} names the kingdom's race node, so
 * Foundry answers a right click with the player's own race Primer. Charter places the block and the book and does
 * nothing else with it; with Foundry absent it is a lectern with a book in it. For a mixed kingdom the book names the
 * founder's race (the Lord's, when placed later by command).
 *
 * <p>The lectern is a fixture, protected like the Nexus: nobody breaks it, members included. A book taken off it is
 * put back within ten seconds, and a lectern knocked out by anything but a player is stood up again when its block
 * is free.
 */
public final class PrimerLecterns {

    /** The custom data key Foundry reads on a lectern's book; its value is the race node, {@code race:<kingdom>}. */
    public static final String TAG = "foundry_primer_lectern";
    /** How often every Primer lectern is checked for its book. */
    static final int CHECK_TICKS = 200;

    private static long ticks;

    private PrimerLecterns() {
    }

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(PrimerLecterns::tick);
    }

    /** The race node a keep's lectern names: the kingdom's own race, or for a mixed kingdom the placer's. */
    public static String nodeFor(CharterRuntime rt, OrgId org, PlayerId placer) {
        Organization kingdom = rt.state.org(rt.state.root(org)).orElse(null);
        if (kingdom == null) return RaceNodes.nodeOf("unknown").toString();
        if (kingdom.mixedRace) {
            Optional<OrgId> race = placer == null ? Optional.empty() : rt.state.raceOf(placer);
            if (race.isPresent()) return RaceNodes.nodeOf(rt.state.org(race.get()).map(Organization::name).orElse(kingdom.name())).toString();
            // No placer, or one with no race: the Lord's race, then the kingdom's own name.
            Optional<Office> lords = Deciders.of(rt.state, kingdom.id);
            if (lords.isPresent()) {
                for (Office.Seat seat : lords.get().holders()) {
                    Optional<OrgId> lordRace = rt.state.raceOf(seat.player());
                    if (lordRace.isPresent()) return RaceNodes.nodeOf(rt.state.org(lordRace.get()).map(Organization::name).orElse(kingdom.name())).toString();
                }
            }
        }
        return RaceNodes.nodeOf(kingdom.name()).toString();
    }

    /** The book a lectern holds: the tag Foundry reads, and one page that says what the lectern does. */
    public static ItemStack book(String node, String kingdom) {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG, node);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        List<Filterable<Component>> pages = List.of(Filterable.passThrough(Component.literal(Text.get("primer.lectern.page"))));
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(Text.get("primer.lectern.title")),
                kingdom, 0, pages, true));
        return stack;
    }

    /** True for a book Charter put on a Primer lectern. */
    public static boolean isLecternBook(ItemStack stack) {
        if (stack.isEmpty()) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && !data.copyTag().getStringOr(TAG, "").isEmpty();
    }

    /**
     * Puts a Primer lectern beside a keep's Nexus, inside the Nexus's own chunk, on a free side (the terminal lectern
     * takes one). Called when a keep is founded; the keep keeps the lectern it has when one already stands. Returns
     * the lectern's block, or null when no side had room.
     */
    public static BlockPos placeBeside(CharterRuntime rt, Level level, BlockPos nexus, CoreId core, PlayerId placer) {
        if (!(level instanceof ServerLevel)) return null;
        Fixtures fixtures = Fixtures.of(rt.state);
        Fixtures.Fixture standing = fixtures.first(core, Fixtures.Kind.PRIMER_LECTERN);
        if (standing != null) return new BlockPos(standing.x(), standing.y(), standing.z());
        Core keep = rt.state.core(core).orElse(null);
        if (keep == null) return null;
        String node = nodeFor(rt, keep.owner, placer);
        String kingdom = rt.state.org(rt.state.root(keep.owner)).map(Organization::name).orElse("");
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos at = nexus.relative(side);
            if ((at.getX() >> 4) != (nexus.getX() >> 4) || (at.getZ() >> 4) != (nexus.getZ() >> 4)) continue;
            if (!level.getBlockState(at).canBeReplaced()) continue;
            stand(level, at, side, node, kingdom);
            fixtures.add(new Fixtures.Fixture(Fixtures.Kind.PRIMER_LECTERN, Protection.dimension(level), at.getX(), at.getY(), at.getZ(), core));
            return at;
        }
        return null;
    }

    private static void stand(Level level, BlockPos at, Direction facing, String node, String kingdom) {
        level.setBlockAndUpdate(at, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, facing).setValue(LecternBlock.HAS_BOOK, true));
        if (level.getBlockEntity(at) instanceof LecternBlockEntity lectern) lectern.setBook(book(node, kingdom));
    }

    /**
     * The one-off command for keeps founded before Primer lecterns existed: every keep without one gets one. Returns
     * how many were placed and how many keeps had no free side or no loaded Nexus.
     */
    public static int[] backfill(MinecraftServer server, CharterRuntime rt) {
        int placed = 0;
        int skipped = 0;
        Fixtures fixtures = Fixtures.of(rt.state);
        for (Core core : List.copyOf(rt.state.cores())) {
            if (!core.isKeep() || fixtures.first(core.id, Fixtures.Kind.PRIMER_LECTERN) != null) continue;
            if (rt.state.org(core.owner).map(o -> o.npc).orElse(true)) continue;
            Fixtures.Fixture nexus = fixtures.first(core.id, Fixtures.Kind.NEXUS);
            ServerLevel level = nexus == null ? null : levelOf(server, nexus.dimension());
            if (level == null) {
                skipped++;
                continue;
            }
            level.getChunk(nexus.x() >> 4, nexus.z() >> 4);
            BlockPos at = placeBeside(rt, level, new BlockPos(nexus.x(), nexus.y(), nexus.z()), core.id, null);
            if (at == null) skipped++;
            else placed++;
        }
        return new int[]{placed, skipped};
    }

    /** The refusal for a break: the lectern stays with the keep. Called from {@code Placement.allowBreak}. */
    public static void refuseBreak(ServerPlayer player) {
        player.sendSystemMessage(Component.literal(Text.get("land.primer_lectern_stays")).withStyle(net.minecraft.ChatFormatting.RED), true);
    }

    /** Every ten seconds: a lectern whose book was taken gets it back; a lectern knocked down is stood up when its block is free. */
    private static void tick(MinecraftServer server) {
        if (!CharterServer.running() || ++ticks % CHECK_TICKS != 0) return;
        CharterRuntime rt = CharterServer.runtime();
        Fixtures fixtures = Fixtures.of(rt.state);
        for (Fixtures.Fixture f : List.copyOf(fixtures.all())) {
            if (f.kind() != Fixtures.Kind.PRIMER_LECTERN) continue;
            Core keep = rt.state.core(f.core()).orElse(null);
            if (keep == null) {
                fixtures.remove(f);
                continue;
            }
            ServerLevel level = levelOf(server, f.dimension());
            if (level == null || level.getChunkSource().getChunkNow(f.x() >> 4, f.z() >> 4) == null) continue;
            BlockPos at = new BlockPos(f.x(), f.y(), f.z());
            BlockState state = level.getBlockState(at);
            String kingdom = rt.state.org(rt.state.root(keep.owner)).map(Organization::name).orElse("");
            if (state.is(Blocks.LECTERN)) {
                if (level.getBlockEntity(at) instanceof LecternBlockEntity lectern && !lectern.hasBook()) {
                    level.setBlock(at, state.setValue(LecternBlock.HAS_BOOK, true), 3);
                    if (level.getBlockEntity(at) instanceof LecternBlockEntity again) again.setBook(book(nodeFor(rt, keep.owner, null), kingdom));
                }
            } else if (state.canBeReplaced()) {
                Direction facing = Direction.NORTH;
                Fixtures.Fixture nexus = fixtures.first(keep.id, Fixtures.Kind.NEXUS);
                if (nexus != null) {
                    Direction away = Direction.getApproximateNearest(f.x() - nexus.x(), 0, f.z() - nexus.z());
                    if (away.getAxis().isHorizontal()) facing = away;
                }
                stand(level, at, facing, nodeFor(rt, keep.owner, null), kingdom);
            }
        }
    }

    static ServerLevel levelOf(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (Protection.dimension(level).equals(dimension)) return level;
        }
        return null;
    }
}
