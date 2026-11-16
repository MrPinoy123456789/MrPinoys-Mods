package charter.mc.season;

import charter.id.ChunkKey;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.land.Protection;
import charter.season.SeasonBook;
import charter.season.Seasons;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An outpost's flag takes {@code seasonFlagBreakSeconds} to break, whatever the player holds, fists included (owner,
 * 2026-11-09). A banner breaks almost at once, so while a player stands in a standing outpost's plot their
 * {@code minecraft:block_break_speed} gets a transient modifier, worked out every tick from their real dig speed on the
 * flag (tool, enchantments, Haste, Mining Fatigue, water, off the ground, other modifiers). The attribute is synced, so
 * the client's crack and timing match the server's. It goes when they leave the plot or the season ends.
 *
 * <p>A player who may not break the flag now (their own, a shut gate, no side) gets a speed of nothing instead, so
 * their dig stops at the first hit. Only the flag can be broken in a plot (it is The Wilds' land), so nothing else is slowed for players. An operator
 * who digs there is slowed too.
 */
public final class FlagDig {

    public static final Identifier MODIFIER = Identifier.fromNamespaceAndPath("charter", "outpost_flag_dig");
    /** A banner's hardness is 1 and no tool is needed for it, so the vanilla progress per tick is speed / 30. */
    private static final double DIVISOR = 30.0;

    private FlagDig() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(FlagDig::tick);
    }

    private static void tick(MinecraftServer server) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) apply(rt, player);
    }

    /** Sets or clears the modifier for this player now. */
    public static void apply(CharterRuntime rt, ServerPlayer player) {
        AttributeInstance speed = player.getAttribute(Attributes.BLOCK_BREAK_SPEED);
        if (speed == null) return;
        SeasonBook.Standing s = plotOf(rt, player);
        // The King of the Hill's flag breaks the same way, at its own seconds, and only while the player aims at it: every
        // other block near the hill breaks as normal (owner, 2026-11-16).
        boolean hill = s == null && HillWorld.nearFlag(rt, player) && aimsAt(player, HillWorld.flagPos(rt));
        double seconds = hill ? rt.knobs.hillFlagBreakSeconds : rt.knobs.seasonFlagBreakSeconds;
        if ((s == null && !hill) || seconds <= 0) {
            if (speed.getModifier(MODIFIER) != null) speed.removeModifier(MODIFIER);
            return;
        }
        BlockState flag = hill ? flagStateAt(player, HillWorld.flagPos(rt)) : flagState(player, s);
        AttributeModifier held = speed.getModifier(MODIFIER);
        double heldAmount = held == null ? 0 : held.amount();
        // Someone who may not break the flag now digs nothing at all: the crack never starts on their screen either.
        var refused = hill ? HillWorld.digRefusal(rt, player) : SeasonWorld.digRefusal(rt, player, s);
        if (refused != null) {
            if (held == null || held.amount() != -1) {
                speed.addOrUpdateTransientModifier(new AttributeModifier(MODIFIER, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
                // The flag will not crack, so the break never runs to say why: say it once now, in chat, where the combat
                // tag on the action bar does not paint over it (UX review, H).
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal(charter.mc.cmd.Chat.reason(refused))
                        .withStyle(net.minecraft.ChatFormatting.RED));
            }
            return;
        }
        double now = player.getDestroySpeed(flag);
        // The modifier multiplies the total, so the player's own speed is today's over (1 + ours). From a stop (-1) there
        // is nothing to divide: take it off and read the speed afresh.
        if (heldAmount <= -1 + 1e-9) {
            speed.removeModifier(MODIFIER);
            held = null;
            heldAmount = 0;
            now = player.getDestroySpeed(flag);
        }
        double own = now / (1 + heldAmount);
        if (!(own > 1e-6)) return;
        double want = DIVISOR / (20.0 * seconds);
        double amount = want / own - 1;
        if (held != null && Math.abs(amount - heldAmount) <= 1e-4 * Math.max(1, Math.abs(heldAmount))) return;
        speed.addOrUpdateTransientModifier(new AttributeModifier(MODIFIER, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    /** Whether the block this player is aiming at, within their reach, is {@code pos}. */
    static boolean aimsAt(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        var hit = player.pick(player.blockInteractionRange(), 1.0f, false);
        return hit instanceof net.minecraft.world.phys.BlockHitResult b && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && b.getBlockPos().equals(pos);
    }

    /** The standing outpost whose plot this player is in, or null (no season, or the system off). */
    static SeasonBook.Standing plotOf(CharterRuntime rt, ServerPlayer player) {
        SeasonBook book = rt.state.season;
        if (!rt.knobs.seasonEnabled || !book.running || player.isSpectator()) return null;
        ChunkKey here = new ChunkKey(Protection.dimension(player.level()), player.getBlockX() >> 4, player.getBlockZ() >> 4);
        for (SeasonBook.Standing s : book.standing) {
            if (!s.stamped) continue;
            SeasonBook.Spot spot = book.spot(s.spot).orElse(null);
            if (spot != null && Seasons.inPlot(spot.chunk, here, rt.knobs.seasonPlotRadius)) return s;
        }
        return null;
    }

    private static BlockState flagState(ServerPlayer player, SeasonBook.Standing s) {
        return flagStateAt(player, new BlockPos(s.flagX, s.flagY, s.flagZ));
    }

    private static BlockState flagStateAt(ServerPlayer player, BlockPos pos) {
        BlockState there = player.level().getBlockState(pos);
        if (there.is(net.minecraft.tags.BlockTags.BANNERS)) return there;
        return ((BlockItem) Items.BANNER.white()).getBlock().defaultBlockState();
    }

    /** Whole ticks this player needs to break the flag now, by the vanilla rule. For the tests. */
    public static int ticksToBreak(ServerPlayer player, SeasonBook.Standing s) {
        BlockPos pos = new BlockPos(s.flagX, s.flagY, s.flagZ);
        float perTick = player.level().getBlockState(pos).getDestroyProgress(player, player.level(), pos);
        return perTick <= 0 ? Integer.MAX_VALUE : (int) Math.ceil(1.0 / perTick);
    }
}
