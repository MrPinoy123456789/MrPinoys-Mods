package foundry.mc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;

/**
 * The Singing Shell (owner, 2026-11-20: "Singing shell holds music discs and plays a random one of the collection on
 * right click", "singing shell all defaults", "range 24"). The discs live on the shell (the container component), so
 * trading it trades them, and a shell destroyed as a dropped item spills them as a shulker box does.
 * <ul>
 *   <li>Sneak and right click with a music disc in the other hand: it goes in (up to {@value #CAPACITY}). With the other
 *       hand empty: the last disc comes out into it.</li>
 *   <li>Right click: a random disc plays, attached to the holder (it follows them on Java), in the jukebox and note
 *       block channel, heard about {@value #RANGE} blocks. Again: it stops and another plays. The item's cooldown is the
 *       wait between plays.</li>
 *   <li>It stops when the shell is in neither hand, or the holder dies or leaves.</li>
 * </ul>
 * Any item with the vanilla jukebox_playable component counts as a disc.
 */
public final class SingingShell {
    public static final int CAPACITY = 16;
    public static final int RANGE = 24;

    /** What one holder is playing: the sound, which shell item, when it ends, and who was in earshot when it began. */
    public record Playing(Identifier sound, String contentId, long until, java.util.Set<UUID> heard) {}

    /** How a packet reaches a player; a test may listen in. */
    public static java.util.function.BiConsumer<ServerPlayer, net.minecraft.network.protocol.Packet<?>> sender =
            (p, packet) -> p.connection.send(packet);

    /** Everyone in this level close enough to {@code at} to be sent a tune that starts there now. */
    static java.util.Set<UUID> inEarshot(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 at) {
        java.util.Set<UUID> out = new java.util.HashSet<>();
        double reach = RANGE + 8;
        for (ServerPlayer near : level.players()) if (near.distanceToSqr(at) <= reach * reach) out.add(near.getUUID());
        return out;
    }

    /**
     * Stops a tune: for everyone who was in earshot when it began, wherever they are now (on Bedrock a tune stays where it
     * started, so a listener left behind still hears it; live bug, owner 2026-11-22: "the songs don't stop when a new one
     * is played"), and for anyone near {@code at} now. Each is reached through the player list, so the stop goes down the
     * connection the client is really on.
     */
    static void sendStop(MinecraftServer server, Identifier sound, java.util.Set<UUID> heard, net.minecraft.server.level.ServerLevel level,
            net.minecraft.world.phys.Vec3 at) {
        var packet = new ClientboundStopSoundPacket(sound, SoundSource.RECORDS);
        java.util.Set<UUID> to = new java.util.LinkedHashSet<>(heard);
        to.addAll(inEarshot(level, at));
        for (UUID id : to) {
            ServerPlayer listener = server.getPlayerList().getPlayer(id);
            if (listener != null) sender.accept(listener, packet);
        }
    }

    private static final Map<UUID, Playing> PLAYING = new HashMap<>();
    /** The tick each player last set a shell down: the right click a client sends after a block click plays nothing. */
    private static final Map<UUID, Long> PLACED = new HashMap<>();

    static void placedNow(ServerPlayer p) {
        PLACED.put(p.getUUID(), (long) p.level().getServer().getTickCount());
    }

    private SingingShell() {}

    /** The hand holding this shell: the main hand if it is there, else the off hand, or null. */
    static InteractionHand shellHand(ServerPlayer p, String contentId) {
        if (is(p.getMainHandItem(), contentId)) return InteractionHand.MAIN_HAND;
        if (is(p.getOffhandItem(), contentId)) return InteractionHand.OFF_HAND;
        return null;
    }

    private static boolean is(ItemStack s, String contentId) {
        return s.getItem() instanceof FoundryItem f && contentId.equals(f.contentId());
    }

    /**
     * What one pick plays: the sound, how long it lasts, and its name. A disc plays its song; a mob head plays that mob's
     * noise, as a note block does with the head on it (owner, 2026-11-22: "build both"), and lasts {@value #HEAD_TICKS}
     * ticks. The shell's own wait between plays (3 seconds) keeps a shell of heads from firing nonstop.
     */
    public record Pick(net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> sound, long ticks, Component name) {}

    static final int HEAD_TICKS = 40;

    /** True for what the shell holds: a music disc, or a mob head with a sound (never a player head). */
    public static boolean playable(ItemStack s) {
        return s.has(DataComponents.JUKEBOX_PLAYABLE) || headSound(s) != null;
    }

    /** A mob head's noise, the one a note block makes with it on top (its block's instrument); null otherwise. */
    private static net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> headSound(ItemStack s) {
        if (s.isEmpty() || s.is(net.minecraft.world.item.Items.PLAYER_HEAD)
                || !(s.getItem() instanceof net.minecraft.world.item.BlockItem block)) return null;
        var instrument = block.getBlock().defaultBlockState().instrument();
        return instrument.worksAboveNoteBlock() && instrument.hasCustomSound() == false ? instrument.getSoundEvent() : null;
    }

    /** What this disc or head plays, or null. */
    public static Pick pick(ItemStack disc) {
        var song = JukeboxSong.fromStack(disc).orElse(null);
        if (song != null) return new Pick(song.value().soundEvent(), song.value().lengthInTicks(), song.value().description());
        var head = headSound(disc);
        return head == null ? null : new Pick(head, HEAD_TICKS, disc.getHoverName());
    }

    /** The discs in a shell, in the order they went in. */
    public static List<ItemStack> discs(ItemStack shell) {
        var c = shell.get(DataComponents.CONTAINER);
        List<ItemStack> out = new ArrayList<>();
        if (c != null) c.nonEmptyItemCopyStream().forEach(out::add);
        return out;
    }

    public static void store(ItemStack shell, List<ItemStack> discs, List<String> baseLore) {
        shell.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(discs));
        List<Component> lines = new ArrayList<>();
        for (String l : baseLore) lines.add(Component.literal(l));
        lines.add(Component.literal(discs.isEmpty() ? "Empty" : "Holds " + discs.size()).withStyle(ChatFormatting.AQUA));
        for (ItemStack d : discs) {
            Pick pick = pick(d);
            if (pick != null) lines.add(Component.literal("  ").append(pick.name()).withStyle(ChatFormatting.GRAY));
        }
        shell.set(DataComponents.LORE, new ItemLore(lines));
    }

    private static List<String> baseLore(String contentId) {
        var def = FoundryMod.loaded().items().get(foundry.core.Ident.parse(contentId));
        return def == null ? List.of() : def.lore();
    }

    /** Sneak and right click: the other hand's disc goes in, or with that hand empty the last disc comes out. */
    public static void swapDisc(ServerPlayer p, String contentId) {
        InteractionHand hand = shellHand(p, contentId);
        if (hand == null) return;
        ItemStack shell = p.getItemInHand(hand);
        InteractionHand otherHand = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack other = p.getItemInHand(otherHand);
        List<ItemStack> discs = discs(shell);
        if (other.isEmpty()) {
            if (discs.isEmpty()) {
                tell(p, "The shell is empty");
                return;
            }
            ItemStack last = discs.remove(discs.size() - 1);
            store(shell, discs, baseLore(contentId));
            p.setItemInHand(otherHand, last);
            tell(p, "Took out " + name(last));
            return;
        }
        if (!playable(other)) {
            tell(p, "Only music discs and mob heads go in");
            return;
        }
        if (discs.size() >= CAPACITY) {
            tell(p, "The shell is full (" + CAPACITY + ")");
            return;
        }
        discs.add(other.split(1));
        store(shell, discs, baseLore(contentId));
        tell(p, "Added " + name(discs.get(discs.size() - 1)) + " (" + discs.size() + ")");
    }

    /** Right click: stops what this holder is playing, and plays a random disc from the shell. */
    public static void play(ServerPlayer p, String contentId) {
        InteractionHand hand = shellHand(p, contentId);
        if (hand == null) return;
        Long placed = PLACED.get(p.getUUID());
        if (placed != null && placed == p.level().getServer().getTickCount()) return;
        List<ItemStack> discs = discs(p.getItemInHand(hand));
        stop(p);
        if (discs.isEmpty()) {
            tell(p, "No discs in the shell");
            return;
        }
        ItemStack disc = discs.get(p.getRandom().nextInt(discs.size()));
        Pick pick = pick(disc);
        if (pick == null) return;
        var sound = pick.sound();
        // a volume of 1.5 is heard about 24 blocks off (16 a point of volume past 1)
        p.level().playSeededSound(null, p, sound, SoundSource.RECORDS, RANGE / 16f, 1f, p.getRandom().nextLong());
        long now = p.level().getServer().getTickCount();
        var heard = inEarshot(p.level(), p.position());
        heard.add(p.getUUID());
        PLAYING.put(p.getUUID(), new Playing(sound.value().location(), contentId, now + pick.ticks(), heard));
        p.sendSystemMessage(Component.literal("Now playing: ").append(pick.name())
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** What this holder is playing now, or null (for tests). */
    public static Playing playing(UUID player) {
        return PLAYING.get(player);
    }

    /** Stops this holder's tune for everyone who could hear it. */
    static void stop(ServerPlayer p) {
        Playing was = PLAYING.remove(p.getUUID());
        if (was == null) return;
        java.util.Set<UUID> to = new java.util.HashSet<>(was.heard());
        to.add(p.getUUID());
        sendStop(p.level().getServer(), was.sound(), to, p.level(), p.position());
    }

    static void tick(MinecraftServer server) {
        if (PLAYING.isEmpty() || server.getTickCount() % 5 != 0) return;
        long now = server.getTickCount();
        for (var it = PLAYING.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) {
                it.remove();
                continue;
            }
            if (now >= e.getValue().until()) {
                it.remove();
            } else if (!p.isAlive() || shellHand(p, e.getValue().contentId()) == null) {
                stop(p);
                // stop removed it from the map; the iterator is now stale, so start again next time
                return;
            }
        }
    }

    /** A holder leaving stops their tune for those still nearby. */
    static void left(ServerPlayer p) {
        stop(p);
    }

    private static String name(ItemStack disc) {
        Pick pick = pick(disc);
        return pick != null ? pick.name().getString() : disc.getHoverName().getString();
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.AQUA), true);
    }

    static void clear() {
        PLAYING.clear();
        PLACED.clear();
    }
}
