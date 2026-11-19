package charter.mc.land;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Claim;
import charter.land.ClaimKind;
import charter.land.LandGraph;
import charter.land.actions.ClaimLand;
import charter.land.actions.Unclaim;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The claiming wand (owner, 2026-11-16: "a better UI for claiming plots"). Held, it fills the chunk the holder stands in
 * with coloured dust, for the holder only: green when they could claim it now, red when not, yellow when it is one of
 * their own kingdom's Expansions, blue on their own keep (owner, 2026-11-16: "blue for the kingdom chunks as they're
 * not changeable"). The action bar says why in a few words. A right click (a tap on Bedrock) claims a green chunk. In a
 * yellow one the first click asks and a second within {@link #CONFIRM_TICKS} unclaims, unless that would cut other
 * Expansions off the kingdom. A red or blue chunk only gets a failure sound and the reason.
 *
 * <p>Every answer comes from {@link charter.engine.ActionEngine#preview}, the same checks {@code /charter claim} and
 * {@code /charter unclaim} run, so the colour never disagrees with the click. Like the Charter book it is a stamped paper
 * (drawn as a blaze rod on Java), belongs to nobody and does nothing else; {@code /charter wand} or the book gives another.
 *
 * <p>Cost, held only: one look (the kingdom's land plan) and {@link #POINTS} dust particles every {@link #EVERY_TICKS}
 * ticks, sent to the holder alone; nothing at all for anyone not holding it.
 */
public final class ClaimWand {

    public static final String KIND = "claim_wand";
    /** The block click phase: after the freeze, before the land rules. */
    public static final Identifier PHASE = Identifier.fromNamespaceAndPath("charter", "claim_wand");
    /** Ticks between refreshes: twice a second. */
    public static final int EVERY_TICKS = 10;
    /** The fill: an 8 by 8 grid, a dot every 2 blocks, centred in each 2 by 2 cell. */
    public static final int POINTS = 64;
    /** Ticks after another action bar line during which the wand keeps quiet, so it never talks over the combat tag. */
    static final long QUIET_MILLIS = 3000;
    /** Ticks a click is ignored after one, since a vanilla client can send the block click and the item use for one tap. */
    static final int DEBOUNCE_TICKS = 6;
    /** Ticks after the first click on a yellow chunk in which a second click unclaims it (owner: "confirm unclaim"). */
    public static final int CONFIRM_TICKS = 60;

    public enum Colour {
        GREEN(0x55FF55, ChatFormatting.GREEN), RED(0xFF5555, ChatFormatting.RED), YELLOW(0xFFFF55, ChatFormatting.YELLOW),
        BLUE(0x5599FF, ChatFormatting.BLUE), ORANGE(0xFFAA00, ChatFormatting.GOLD);

        final int rgb;
        final ChatFormatting chat;

        Colour(int rgb, ChatFormatting chat) {
            this.rgb = rgb;
            this.chat = chat;
        }
    }

    /** What the wand shows here: the colour, the action bar line, and what a click would do. */
    public record Look(Colour colour, String line, boolean claims, boolean unclaims) {
    }

    private static final Map<UUID, Long> OTHER_BAR = new HashMap<>();
    private static final Map<UUID, Long> LAST_CLICK = new HashMap<>();
    private static final Map<UUID, String> SHOWN = new HashMap<>();
    /** The tick and chunk of a first click on a yellow chunk, waiting for the second. */
    private record Asked(long tick, ChunkKey chunk) {
    }

    private static final Map<UUID, Asked> ASKED = new HashMap<>();
    private static boolean sending;
    private static long ticks;

    private ClaimWand() {
    }

    public static ItemStack create() {
        ItemStack stack = new ItemStack(Items.PAPER);
        CompoundTag tag = new CompoundTag();
        tag.putString(LandItems.KEY, KIND);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.ITEM_MODEL, Identifier.withDefaultNamespace("blaze_rod"));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(Text.get("wand.item.name"))
                .withStyle(style -> style.withColor(ChatFormatting.GOLD).withItalic(false)));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                (Component) Component.literal(Text.get("wand.item.lore")).withStyle(ChatFormatting.GRAY))));
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        return stack;
    }

    public static boolean isWand(ItemStack stack) {
        return KIND.equals(LandItems.kindOf(stack));
    }

    static boolean holding(ServerPlayer player) {
        return isWand(player.getMainHandItem()) || isWand(player.getOffhandItem());
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(ClaimWand::tick);
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || !isWand(player.getItemInHand(hand))) return InteractionResult.PASS;
            if (hand == InteractionHand.MAIN_HAND) click(sp);
            return InteractionResult.SUCCESS_SERVER;
        });
        // A tap on a block: a chest, a door, a button or anything with a screen still works as normal; on anything else
        // the wand answers, and nothing is placed or used on the block.
        // Ahead of the land rules (a frozen player is still refused first), so a tap on a block in someone's land is the
        // wand's answer, not a protection line.
        UseBlockCallback.EVENT.addPhaseOrdering(PHASE, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        UseBlockCallback.EVENT.addPhaseOrdering(charter.mc.moderation.Freeze.PHASE, PHASE);
        UseBlockCallback.EVENT.register(PHASE, (player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || !isWand(player.getItemInHand(hand))) return InteractionResult.PASS;
            if (opensSomething(level, hit.getBlockPos())) return InteractionResult.PASS;
            if (hand == InteractionHand.MAIN_HAND) click(sp);
            return InteractionResult.SUCCESS_SERVER;
        });
    }

    /** A chest, a door, a button or anything with a screen: a wand tap on it works as normal. */
    static boolean opensSomething(net.minecraft.world.level.Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getMenuProvider(level, pos) != null || state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS)
                || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.BUTTONS) || state.getBlock() instanceof net.minecraft.world.level.block.LeverBlock;
    }

    // ---- what the wand shows ----

    /** The look for the chunk this player stands in. Public for gametests. */
    public static Look look(CharterRuntime rt, ServerPlayer player) {
        ChunkKey chunk = new ChunkKey(Protection.dimension(player.level()), player.chunkPosition().x(), player.chunkPosition().z());
        return look(rt, player, chunk);
    }

    static Look look(CharterRuntime rt, ServerPlayer player, ChunkKey chunk) {
        Optional<OrgId> org = charter.mc.cmd.CharterCommands.orgOf(rt, player);
        Claim held = rt.state.claimAt(chunk).orElse(null);
        LandGraph graph = new LandGraph(rt.state, rt.knobs);
        Actor me = new Actor.Player(new PlayerId(player.getUUID()));
        if (held != null && org.isPresent() && graph.faction(held.owner).equals(graph.faction(org.get()))) {
            // The kingdom's own land: a keep plot or an outpost's banner chunk can never be given up with the wand. Blue.
            if (held.fixed()) {
                boolean keep = held.kind() == ClaimKind.KEEP_CORE || held.kind() == ClaimKind.KEEP_RING;
                return new Look(Colour.BLUE, Text.get(keep ? "wand.own_keep" : "wand.own_outpost"), false, false);
            }
            Outcome o = rt.engine.preview(me, new Unclaim(org.get(), chunk));
            if (o instanceof Outcome.Refused(Reason reason)) {
                return new Look(Colour.YELLOW, Text.get("wand.expansion_no", "reason", why(reason)), false, false);
            }
            if (graph.unclaimCutsOff(held.owner, chunk)) return new Look(Colour.YELLOW, Text.get("wand.cuts_off"), false, false);
            return new Look(Colour.YELLOW, Text.get("wand.unclaim_ok"), false, true);
        }
        if (org.isEmpty()) return new Look(Colour.RED, Text.get("wand.no_kingdom"), false, false);
        String count = count(rt, graph, org.get());
        Outcome o = rt.engine.preview(me, new ClaimLand(org.get(), chunk));
        if (o instanceof Outcome.Refused(Reason reason)) {
            String line = held != null && rt.state.org(graph.faction(held.owner)).map(x -> x.adminKingdom).orElse(false)
                    ? Text.get("wand.why.spawn") : why(reason);
            return new Look(Colour.RED, count == null ? line : line + " · " + count, false, false);
        }
        String line = Text.get("wand.claim_ok");
        return new Look(Colour.GREEN, count == null ? line : line + " · " + count, true, false);
    }

    /** A reason in a few words: the wand's own short line where there is one, else the reason as the commands say it. */
    static String why(Reason reason) {
        String key = "wand.why." + reason.key();
        return Text.has(key) ? Text.get(key) : charter.mc.cmd.Chat.reason(reason);
    }

    /** "3 of 5 claims" for a kingdom held to its keep side, or null where claims are not counted that way. */
    static String count(CharterRuntime rt, LandGraph graph, OrgId org) {
        OrgId kingdom = graph.faction(org);
        if (rt.knobs.keepClaims) return null;
        if (rt.state.org(kingdom).map(o -> o.adminKingdom || o.npc || o.raceOnly).orElse(true)) return null;
        return Text.get("wand.count", "used", graph.keepSideUsed(kingdom), "allowed", graph.keepSideAllowance(kingdom));
    }

    // ---- the click ----

    /** A right click with the wand: claim, unclaim, or say why not. Public for gametests; true when land changed. */
    public static boolean click(ServerPlayer player) {
        if (!CharterServer.running()) return false;
        Long last = LAST_CLICK.get(player.getUUID());
        if (last != null && ticks - last < DEBOUNCE_TICKS && ticks >= last) return false;
        LAST_CLICK.put(player.getUUID(), ticks);
        CharterRuntime rt = CharterServer.runtime();
        ChunkKey chunk = new ChunkKey(Protection.dimension(player.level()), player.chunkPosition().x(), player.chunkPosition().z());
        Look look = look(rt, player, chunk);
        Optional<OrgId> org = charter.mc.cmd.CharterCommands.orgOf(rt, player);
        if (look.unclaims()) {
            // The confirm: the first click asks, a second in the same chunk within a few seconds unclaims.
            Asked asked = ASKED.get(player.getUUID());
            if (asked == null || !asked.chunk().equals(chunk) || ticks - asked.tick() > CONFIRM_TICKS) {
                ASKED.put(player.getUUID(), new Asked(ticks, chunk));
                say(player, Text.get("wand.unclaim_again"), ChatFormatting.GOLD);
                SHOWN.remove(player.getUUID());
                return false;
            }
            ASKED.remove(player.getUUID());
        }
        if (org.isPresent() && (look.claims() || look.unclaims())) {
            rt.state.touch(new PlayerId(player.getUUID()), player.getPlainTextName(), rt.clock.now());
            Outcome done = rt.engine.run(new Actor.Player(new PlayerId(player.getUUID())),
                    look.claims() ? new ClaimLand(org.get(), chunk) : new Unclaim(org.get(), chunk));
            if (done instanceof Outcome.Refused(Reason reason)) {
                fail(player, why(reason));
                return false;
            }
            sound(player, true);
            say(player, Text.get(look.claims() ? "wand.claimed" : "wand.unclaimed"), ChatFormatting.GREEN);
            SHOWN.remove(player.getUUID());
            return true;
        }
        fail(player, look.line());
        return false;
    }

    private static void fail(ServerPlayer player, String line) {
        sound(player, false);
        say(player, line, ChatFormatting.RED);
    }

    /** Success: a bright bell. Failure: the villager's no. Both are plain vanilla sounds Bedrock plays as well. */
    static void sound(ServerPlayer player, boolean ok) {
        net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> sound = ok ? SoundEvents.NOTE_BLOCK_BELL
                : net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.VILLAGER_NO);
        player.connection.send(new ClientboundSoundPacket(sound, SoundSource.PLAYERS, player.getX(), player.getY(), player.getZ(),
                ok ? 0.8F : 0.7F, ok ? 1.4F : 1.0F, player.getRandom().nextLong()));
    }

    /** An action bar line from a wand; it never counts as another line holding the bar. */
    static void say(ServerPlayer player, String line, ChatFormatting colour) {
        sending = true;
        try {
            player.sendSystemMessage(Component.literal(line).withStyle(colour), true);
        } finally {
            sending = false;
        }
    }

    // ---- the action bar's turn ----

    /** Behind the ServerPlayer mixin: another action bar line went to this player now. */
    public static void otherBar(ServerPlayer player) {
        if (!sending) OTHER_BAR.put(player.getUUID(), System.currentTimeMillis());
    }

    /** Whether another Charter line (the combat tag, a duel, a capture) holds the action bar now. */
    static boolean quiet(ServerPlayer player) {
        Long at = OTHER_BAR.get(player.getUUID());
        return at != null && System.currentTimeMillis() - at < QUIET_MILLIS;
    }

    // ---- every few ticks ----

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks % EVERY_TICKS != 0 || !CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!holding(player) || player.isSpectator()) {
                SHOWN.remove(player.getUUID());
                continue;
            }
            Look look = look(rt, player);
            fill(player, look.colour());
            // The line again every second, or at once when it changed; never over another Charter line.
            String before = SHOWN.get(player.getUUID());
            if (quiet(player)) continue;
            if (!look.line().equals(before) || ticks % 20 == 0) {
                say(player, look.line(), look.colour().chat);
                SHOWN.put(player.getUUID(), look.line());
            }
        }
    }

    /**
     * The fill: {@link #POINTS} dust dots over the whole chunk, just above the ground near the holder's feet. Each dot
     * steps up out of a solid block or down onto the ground, at most 3 blocks, so it follows a slope or a step without
     * looking far. Returns the number of dots sent. Public for gametests.
     */
    public static int fill(ServerPlayer player, Colour colour) {
        ServerLevel level = player.level();
        int x0 = player.chunkPosition().x() << 4;
        int z0 = player.chunkPosition().z() << 4;
        int feet = player.getBlockY();
        DustParticleOptions dust = new DustParticleOptions(colour.rgb, 1.0F);
        int sent = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 1; dx < 16; dx += 2) {
            for (int dz = 1; dz < 16; dz += 2) {
                int x = x0 + dx;
                int z = z0 + dz;
                int y = feet;
                for (int step = 0; step < 3 && !level.getBlockState(at.set(x, y, z)).getCollisionShape(level, at).isEmpty(); step++) y++;
                for (int step = 0; step < 3 && level.getBlockState(at.set(x, y - 1, z)).getCollisionShape(level, at).isEmpty(); step++) y--;
                level.sendParticles(player, dust, false, false, x + 0.5, y + 0.15, z + 0.5, 1, 0, 0, 0, 0);
                sent++;
            }
        }
        return sent;
    }

    /** Gives the player a wand: the book's button and {@code /charter wand}. A text line for the result. */
    public static String give(ServerPlayer player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (isWand(inv.getItem(i))) return Text.get("wand.have");
        }
        return inv.add(create()) ? Text.get("wand.given") : Text.get("wand.full");
    }

    /** Forgets a player's clicks and lines, for tests. */
    public static void forget(ServerPlayer player) {
        LAST_CLICK.remove(player.getUUID());
        SHOWN.remove(player.getUUID());
        OTHER_BAR.remove(player.getUUID());
        ASKED.remove(player.getUUID());
    }

    /** As if the last click were long enough ago to pass the debounce, keeping a confirm under way, for tests. */
    public static void testNextClick(ServerPlayer player) {
        LAST_CLICK.remove(player.getUUID());
    }

    /** As if the confirm had run out, for tests. */
    public static void testConfirmExpired(ServerPlayer player) {
        Asked a = ASKED.get(player.getUUID());
        if (a != null) ASKED.put(player.getUUID(), new Asked(a.tick() - CONFIRM_TICKS - 1, a.chunk()));
    }
}
