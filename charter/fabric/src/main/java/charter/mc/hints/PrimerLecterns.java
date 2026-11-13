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
 * The old Primer lecterns, retired (owner, 2026-11-11: "primer lectern is also annoying, it should just be part of the
 * main kingdom lectern. The old primer lecterns also can't be destroyed"). Keeps no longer get one: the Primer is a
 * page of the Charter menu, which the keep's own lectern opens. Every old Primer lectern is unregistered once when the
 * server starts ({@link #retire}), so it is an ordinary lectern that the keep's rules let its Lords, builders and staff
 * break. With {@code primerLecternBooks} off (owner, 2026-11-13: no Primers) its book comes off at the first right-click.
 */
public final class PrimerLecterns {

    public static final String TAG = "foundry_primer_lectern";
    /** How often every Primer lectern is checked for its book. */
    /** The runtime the old lecterns were last retired for, so a restart (or a gametest server) runs it once. */
    private static CharterRuntime retiredFor;

    private PrimerLecterns() {
    }

    /** Runs before Foundry's lectern handler, which hands a race Primer from a tagged book. */
    public static final net.minecraft.resources.Identifier PHASE = net.minecraft.resources.Identifier.fromNamespaceAndPath("charter", "primer_books");

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(PrimerLecterns::tick);
        var use = net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT;
        use.addPhaseOrdering(PHASE, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        use.register(PHASE, (player, level, hand, hit) ->
                player instanceof ServerPlayer && level instanceof ServerLevel server && takeBook(server, hit.getBlockPos())
                        ? net.minecraft.world.InteractionResult.SUCCESS : net.minecraft.world.InteractionResult.PASS);
    }

    /**
     * With {@code primerLecternBooks} off (owner, 2026-11-13): an old Primer lectern's book is taken off it, so the lectern
     * hands nothing and is a plain empty lectern after. True when a book was taken (the click is used up).
     */
    public static boolean takeBook(ServerLevel level, BlockPos pos) {
        if (!CharterServer.running() || CharterServer.runtime().knobs.primerLecternBooks) return false;
        if (!(level.getBlockEntity(pos) instanceof LecternBlockEntity lectern) || !lectern.hasBook()) return false;
        if (!isLecternBook(lectern.getBook())) return false;
        lectern.setBook(ItemStack.EMPTY);
        BlockState state = level.getBlockState(pos);
        if (state.hasProperty(LecternBlock.HAS_BOOK) && state.getValue(LecternBlock.HAS_BOOK)) {
            level.setBlock(pos, state.setValue(LecternBlock.HAS_BOOK, false), 3);
        }
        return true;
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
     * Unregisters every old Primer lectern: from now on each is a plain lectern under the keep's usual rules. Returns
     * how many there were. Safe to run again (the staff command does).
     */
    public static int retire(CharterRuntime rt) {
        Fixtures fixtures = Fixtures.of(rt.state);
        int n = 0;
        for (Fixtures.Fixture f : List.copyOf(fixtures.all())) {
            if (f.kind() != Fixtures.Kind.PRIMER_LECTERN) continue;
            fixtures.remove(f);
            n++;
        }
        if (n > 0) rt.save();
        return n;
    }

    /** Once per runtime, on the first tick it runs: the old lecterns are let go, and the log says how many. */
    private static void tick(MinecraftServer server) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        if (retiredFor == rt) return;
        retiredFor = rt;
        int n = retire(rt);
        if (n > 0) charter.mc.CharterMod.LOG.info("[Primer] {} old Primer lecterns are plain lecterns now; Lords and staff can break them", n);
    }

    static ServerLevel levelOf(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (Protection.dimension(level).equals(dimension)) return level;
        }
        return null;
    }
}
