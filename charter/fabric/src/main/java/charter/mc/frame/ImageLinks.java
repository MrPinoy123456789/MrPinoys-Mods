package charter.mc.frame;

import charter.mc.CharterMod;
import charter.mc.CharterPerms;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.land.Guard;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Image signs: staff put a web link on the item frames that show a picture ({@code /imagelink <url> [label]}), and a
 * right or left click on any piece of the picture gives the clicker the link in chat. Bedrock players (Geyser) cannot
 * click a chat link, so the link is also written out as plain text.
 *
 * <p>The link lives on each frame entity as a persistent Fabric data attachment ({@code charter:image_link}), so it is
 * saved in the entity's NBT and survives restarts and chunk unloads. A picture made of several maps (Image2Map) has the
 * link on every piece: the command spreads it over the frames joined to the one looked at, on the same wall, facing the
 * same way, each holding a filled map.
 *
 * <p>Players cannot rotate, empty or break a linked frame. A click answers with the link instead, and
 * {@code charter.mc.mixin.ImageFrameMixin} refuses damage (punches, projectiles, explosions) and keeps it hanging when
 * the block behind it goes. Staff ({@link CharterPerms#admin}) sneak click to rotate or break as usual; a staff hit that
 * empties or breaks a frame takes the link off it.
 */
public final class ImageLinks {

    /** A frame's link and the optional line shown above it in chat. */
    public record Link(String url, String label) {
        public static final Codec<Link> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("url").forGetter(Link::url),
                Codec.STRING.optionalFieldOf("label", "").forGetter(Link::label)).apply(i, Link::new));
    }

    public static final AttachmentType<Link> LINK = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(CharterMod.MOD_ID, "image_link"), b -> b.persistent(Link.CODEC));

    /** The use and attack phase, ahead of land protection, so a stranger in the spawn or a keep still gets the link. */
    public static final Identifier PHASE = Identifier.fromNamespaceAndPath(CharterMod.MOD_ID, "image_link");

    public static final int MAX_URL = 256;
    public static final int MAX_LABEL = 100;
    /** How far {@code /imagelink} looks for a frame, in blocks. */
    public static final double REACH = 6.0;
    /** The most frames one picture may have; a 16 by 16 wall. */
    public static final int MAX_GROUP = 256;
    /** Ticks between two link lines for one player, so a held click does not spam. */
    public static final long COOLDOWN_TICKS = 20;

    private static final Map<UUID, Long> LAST_SHOWN = new HashMap<>();
    /** The last chat lines a click sent each player, kept only while the gametests record (mock players have no chat). */
    private static final Map<UUID, List<Component>> LAST_LINES = new HashMap<>();
    private static volatile boolean recording;

    private ImageLinks() {
    }

    public static void register() {
        UseEntityCallback.EVENT.addPhaseOrdering(PHASE, Guard.ENTITY_PHASE);
        UseEntityCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(PHASE, (player, level, hand, entity, hit) -> click(player, hand, entity));
        AttackEntityCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        AttackEntityCallback.EVENT.register(PHASE, (player, level, hand, entity, hit) -> click(player, InteractionHand.MAIN_HAND, entity));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            LAST_SHOWN.remove(handler.player.getUUID());
            LAST_LINES.remove(handler.player.getUUID());
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("imagelink")
                        .requires(CharterPerms::admin)
                        .executes(ImageLinks::show)
                        .then(Commands.literal("clear").executes(ImageLinks::clear))
                        .then(Commands.argument("link", StringArgumentType.greedyString()).executes(ImageLinks::set))));
        ButtonGlow.register();
    }

    // ---- the link on a frame ----

    public static Link linkOf(Entity entity) {
        return entity instanceof ItemFrame frame ? frame.getAttached(LINK) : null;
    }

    public static boolean linked(Entity entity) {
        return linkOf(entity) != null;
    }

    public static void setLink(ItemFrame frame, Link link) {
        if (link == null) frame.removeAttached(LINK);
        else frame.setAttached(LINK, link);
        ButtonGlow.linkChanged(frame, link != null);
    }

    /** Starts keeping the last chat lines and glow patches per player, for the gametests only. */
    public static void recordForTests() {
        recording = true;
    }

    static boolean recording() {
        return recording;
    }

    /** The chat lines last sent to this player by a click, while the gametests record; null otherwise. */
    public static List<Component> lastLines(UUID player) {
        return LAST_LINES.get(player);
    }

    /** Forgets the lines recorded for this player, for the gametests. */
    public static void forgetLines(UUID player) {
        LAST_LINES.remove(player);
    }

    /** Staff: may rotate, empty and break a linked frame. */
    public static boolean staff(Player player) {
        return player instanceof ServerPlayer sp && CharterServer.running() && CharterPerms.admin(sp);
    }

    /** Whether this damage may hurt a linked frame: only when a staff member is behind it. */
    public static boolean damageAllowed(DamageSource source) {
        return source.getEntity() instanceof Player player && staff(player);
    }

    // ---- clicks ----

    /**
     * A right or left click on a frame. A linked frame answers with the link and is never rotated, emptied or broken;
     * staff sneaking pass through to the vanilla click. Both hands answer, so the off hand never rotates it either.
     */
    public static InteractionResult click(Player player, InteractionHand hand, Entity entity) {
        Link link = linkOf(entity);
        if (link == null || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        if (player.isShiftKeyDown() && staff(player)) return InteractionResult.PASS;
        if (hand == InteractionHand.MAIN_HAND) tell(sp, link);
        return InteractionResult.SUCCESS;
    }

    /** Sends the link lines, at most once per {@link #COOLDOWN_TICKS} per player. Returns whether they were sent. */
    public static boolean tell(ServerPlayer player, Link link) {
        long now = player.level().getGameTime();
        Long last = LAST_SHOWN.get(player.getUUID());
        if (last != null && now - last >= 0 && now - last < COOLDOWN_TICKS) return false;
        LAST_SHOWN.put(player.getUUID(), now);
        List<Component> lines = lines(link);
        for (Component line : lines) player.sendSystemMessage(line);
        if (recording) LAST_LINES.put(player.getUUID(), lines);
        return true;
    }

    /** Forgets a player's cooldown, for the gametests. */
    public static void resetCooldown(ServerPlayer player) {
        LAST_SHOWN.remove(player.getUUID());
        LAST_LINES.remove(player.getUUID());
    }

    /**
     * The label in bold gold capitals (when there is one), then a bullet and the whole link, underlined and white. The
     * line opens the link on a click on Java; Bedrock players read the same text and type it.
     */
    public static List<Component> lines(Link link) {
        List<Component> out = new ArrayList<>();
        if (!link.label().isEmpty()) {
            out.add(Component.literal(link.label().toUpperCase(java.util.Locale.ROOT))
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        }
        var line = Component.literal("• ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(link.url()).withStyle(ChatFormatting.WHITE, ChatFormatting.UNDERLINE));
        // A stored link that no longer reads as an address (edited by hand in the frame's data) is shown as plain text.
        URI uri = checkUrl(link.url()) == null ? null : URI.create(link.url());
        if (uri != null) {
            line.withStyle(style -> style
                    .withClickEvent(new ClickEvent.OpenUrl(uri))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(Text.get("imagelink.hover")))));
        }
        out.add(line);
        return out;
    }

    // ---- checking what staff typed ----

    /** The link if it is a sane http or https web address, else null. */
    public static String checkUrl(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > MAX_URL) return null;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c <= ' ' || c == 0x7f || c == '§' || Character.isWhitespace(c)) return null;
        }
        try {
            URI uri = new URI(raw);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return null;
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return null;
            return raw;
        } catch (Exception e) {
            return null;
        }
    }

    /** The label with formatting codes and control characters taken out, trimmed; null when too long. */
    public static String checkLabel(String raw) {
        if (raw == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '§' || Character.isISOControl(c)) continue;
            b.append(c);
        }
        String label = b.toString().trim();
        return label.length() > MAX_LABEL ? null : label;
    }

    // ---- the command ----

    private static int show(CommandContext<CommandSourceStack> c) {
        ServerPlayer player = c.getSource().getPlayer();
        ItemFrame frame = player == null ? null : lookedAt(player);
        if (frame == null) return fail(c, Text.get("imagelink.no_frame"));
        Link link = linkOf(frame);
        if (link == null) {
            c.getSource().sendSuccess(() -> Chat.line(Text.get("imagelink.none")), false);
            return 0;
        }
        c.getSource().sendSuccess(() -> Chat.line(Text.get("imagelink.has", "count", group(frame, false).size())), false);
        for (Component line : lines(link)) c.getSource().sendSuccess(() -> line, false);
        return 1;
    }

    private static int clear(CommandContext<CommandSourceStack> c) {
        ServerPlayer player = c.getSource().getPlayer();
        ItemFrame frame = player == null ? null : lookedAt(player);
        if (frame == null) return fail(c, Text.get("imagelink.no_frame"));
        int count = 0;
        for (ItemFrame f : group(frame, true)) {
            if (linked(f)) count++;
            setLink(f, null);
        }
        int n = count;
        c.getSource().sendSuccess(() -> Chat.good(Text.get("imagelink.cleared", "count", n)), true);
        return n;
    }

    private static int set(CommandContext<CommandSourceStack> c) {
        String raw = StringArgumentType.getString(c, "link").trim();
        int space = raw.indexOf(' ');
        String url = checkUrl(space < 0 ? raw : raw.substring(0, space));
        if (url == null) return fail(c, Text.get("imagelink.bad_url", "max", MAX_URL));
        String label = checkLabel(space < 0 ? "" : raw.substring(space + 1));
        if (label == null) return fail(c, Text.get("imagelink.bad_label", "max", MAX_LABEL));
        ServerPlayer player = c.getSource().getPlayer();
        ItemFrame frame = player == null ? null : lookedAt(player);
        if (frame == null) return fail(c, Text.get("imagelink.no_frame"));
        List<ItemFrame> frames = group(frame, false);
        Link link = new Link(url, label);
        for (ItemFrame f : frames) setLink(f, link);
        int n = frames.size();
        c.getSource().sendSuccess(() -> Chat.good(Text.get("imagelink.set", "count", n)), true);
        return n;
    }

    private static int fail(CommandContext<CommandSourceStack> c, String line) {
        c.getSource().sendFailure(Chat.bad(line));
        return 0;
    }

    /** The item frame the player looks at within {@link #REACH}, not behind a block, or null. */
    public static ItemFrame lookedAt(ServerPlayer player) {
        return lookedAt(player, REACH, e -> e instanceof ItemFrame);
    }

    /** The frame hit along the player's view within the reach, if no block is in front of it. */
    static ItemFrame lookedAt(ServerPlayer player, double reach, java.util.function.Predicate<Entity> which) {
        EntityHitResult hit = lookHit(player, reach, which);
        return hit == null ? null : (ItemFrame) hit.getEntity();
    }

    static EntityHitResult lookHit(ServerPlayer player, double reach, java.util.function.Predicate<Entity> which) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1f).scale(reach));
        HitResult block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double max = reach * reach;
        if (block.getType() != HitResult.Type.MISS) {
            max = block.getLocation().distanceToSqr(eye);
            end = block.getLocation();
        }
        AABB box = player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, end, box,
                e -> e instanceof ItemFrame && which.test(e), max + 0.01);
        return hit;
    }

    // ---- the frames of one picture ----

    /**
     * The frame and every frame joined to it on the same wall, facing the same way, holding a filled map. With
     * {@code orLinked}, a frame that already has a link counts as joined too (so a clear reaches pieces whose map was
     * taken out). Breadth first from the start frame, at most {@link #MAX_GROUP}.
     */
    public static List<ItemFrame> group(ItemFrame start, boolean orLinked) {
        List<ItemFrame> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        ArrayDeque<ItemFrame> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.getUUID());
        Direction facing = start.getDirection();
        Direction[] steps = steps(facing);
        ServerLevel level = (ServerLevel) start.level();
        while (!queue.isEmpty() && out.size() < MAX_GROUP) {
            ItemFrame frame = queue.poll();
            out.add(frame);
            BlockPos at = frame.getPos();
            for (Direction step : steps) {
                BlockPos next = at.relative(step);
                for (ItemFrame other : level.getEntitiesOfClass(ItemFrame.class, new AABB(next))) {
                    if (other.isRemoved() || other.getDirection() != facing || !other.getPos().equals(next)) continue;
                    if (!(other.hasFramedMap() || (orLinked && linked(other)))) continue;
                    if (seen.add(other.getUUID())) queue.add(other);
                }
            }
        }
        return out;
    }

    /** The four steps along a wall facing this way: up, down and the two sideways, or the four flat ones for a floor. */
    static Direction[] steps(Direction facing) {
        if (facing.getAxis().isVertical()) return new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        return new Direction[]{Direction.UP, Direction.DOWN, facing.getClockWise(), facing.getCounterClockWise()};
    }
}
