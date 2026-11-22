package charter.mc.land;

import charter.id.ChunkKey;
import charter.mc.CharterPerms;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.land.ClaimWand.Colour;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The build area wand (owner, 2026-11-18: "I need a claim wand for the free build areas too, model after the breeze rods"
 * and "The wand is for admins. to claim build areas"). One wand is bound to one area by name; {@code /charter admin area
 * wand <name>} gives it. Held by an admin, it colours the chunk they stand in, for them only: green when it can go into
 * the area, yellow when it is in the area already, orange when another area has it, red when it can't (kingdom land,
 * spawn). A right click (a tap on Bedrock) adds a green chunk. On a yellow one a second click within
 * {@link ClaimWand#CONFIRM_TICKS} takes it out; on an orange one the first click warns and a second moves it here (owner,
 * 2026-11-18: "also let them override eachother (as admin) with a warning"). The click runs {@link BuildAreas#add},
 * {@link BuildAreas#remove} and {@link BuildAreas#move}, the same checks as the commands, and saves.
 *
 * <p>For anyone without {@code charter.admin} it is a plain stamped paper (drawn as a breeze rod on Java): no colours, no
 * clicks, no rights.
 */
public final class BuildAreaWand {

    public static final String KIND = "area_wand";
    /** The custom data key holding the bound area's name. */
    static final String AREA = "area";

    /** What the wand shows here: the colour, the action bar line, and what a click would do. */
    public record Look(Colour colour, String line, boolean adds, boolean removes, boolean moves) {
    }

    private static final Map<UUID, Long> LAST_CLICK = new HashMap<>();
    private static final Map<UUID, String> SHOWN = new HashMap<>();

    private record Asked(long tick, ChunkKey chunk, boolean move) {
    }

    private static final Map<UUID, Asked> ASKED = new HashMap<>();
    private static long ticks;

    private BuildAreaWand() {
    }

    public static ItemStack create(BuildAreas.Area area) {
        ItemStack stack = new ItemStack(Items.PAPER);
        CompoundTag tag = new CompoundTag();
        tag.putString(LandItems.KEY, KIND);
        tag.putString(AREA, area.name);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.ITEM_MODEL, Identifier.withDefaultNamespace("breeze_rod"));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(Text.get("areawand.item.name", "name", area.name))
                .withStyle(style -> style.withColor(ChatFormatting.AQUA).withItalic(false)));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                (Component) Component.literal(Text.get("areawand.item.lore")).withStyle(ChatFormatting.GRAY))));
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        return stack;
    }

    public static boolean isWand(ItemStack stack) {
        return KIND.equals(LandItems.kindOf(stack));
    }

    /** The name of the area this wand is bound to, or "". */
    public static String areaName(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr(AREA, "");
    }

    /** The wand this player holds, main hand first, or null. */
    static ItemStack held(ServerPlayer player) {
        if (isWand(player.getMainHandItem())) return player.getMainHandItem();
        if (isWand(player.getOffhandItem())) return player.getOffhandItem();
        return null;
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(BuildAreaWand::tick);
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || !isWand(player.getItemInHand(hand))
                    || !CharterPerms.admin(sp)) return InteractionResult.PASS;
            if (hand == InteractionHand.MAIN_HAND) click(sp);
            return InteractionResult.SUCCESS_SERVER;
        });
        // In the claiming wand's phase, ahead of the land rules, so a tap in spawn or an area is the wand's answer.
        UseBlockCallback.EVENT.register(ClaimWand.PHASE, (player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || !isWand(player.getItemInHand(hand))
                    || !CharterPerms.admin(sp)) return InteractionResult.PASS;
            if (ClaimWand.opensSomething(level, hit.getBlockPos())) return InteractionResult.PASS;
            if (hand == InteractionHand.MAIN_HAND) click(sp);
            return InteractionResult.SUCCESS_SERVER;
        });
    }

    private static ChunkKey here(ServerPlayer player) {
        return new ChunkKey(Protection.dimension(player.level()), player.chunkPosition().x(), player.chunkPosition().z());
    }

    // ---- what the wand shows ----

    /** The look for the chunk this player stands in, for the area this wand names. Public for gametests. */
    public static Look look(CharterRuntime rt, ServerPlayer player, String areaName) {
        return look(rt, areaName, here(player));
    }

    /** The same answer {@link BuildAreas#add} gives: in this area, in another, kingdom or spawn land, or free. */
    static Look look(CharterRuntime rt, String areaName, ChunkKey chunk) {
        BuildAreas.Area area = BuildAreas.named(areaName).orElse(null);
        if (area == null) return new Look(Colour.RED, Text.get("areawand.gone", "name", areaName), false, false, false);
        if (rt.knobs.frontier(chunk.dimension())) return new Look(Colour.RED, Text.get("area.frontier"), false, false, false);
        BuildAreas.Area held = BuildAreas.at(chunk);
        if (held == area) return new Look(Colour.YELLOW, Text.get("areawand.remove_ok", "name", area.name), false, true, false);
        if (held != null) return new Look(Colour.ORANGE, Text.get("areawand.other_area", "name", held.name), false, false, true);
        var claim = rt.state.claimAt(chunk);
        if (claim.isPresent()) {
            boolean spawn = rt.state.org(rt.state.root(claim.get().owner)).map(o -> o.adminKingdom).orElse(false);
            return new Look(Colour.RED, Text.get(spawn ? "wand.why.spawn" : "areawand.kingdom"), false, false, false);
        }
        return new Look(Colour.GREEN, Text.get("areawand.add_ok", "name", area.name), true, false, false);
    }

    // ---- the click ----

    /** A right click with the wand: add, take out, or say why not. Public for gametests; true when the area changed. */
    public static boolean click(ServerPlayer player) {
        if (!CharterServer.running() || !CharterPerms.admin(player)) return false;
        ItemStack wand = held(player);
        if (wand == null) return false;
        Long last = LAST_CLICK.get(player.getUUID());
        if (last != null && ticks - last < ClaimWand.DEBOUNCE_TICKS && ticks >= last) return false;
        LAST_CLICK.put(player.getUUID(), ticks);
        CharterRuntime rt = CharterServer.runtime();
        String name = areaName(wand);
        ChunkKey chunk = here(player);
        Look look = look(rt, name, chunk);
        BuildAreas.Area from = BuildAreas.at(chunk);
        if (look.removes() || look.moves()) {
            // The confirm: the first click asks (or warns, for another area's chunk), a second in the same chunk acts.
            Asked asked = ASKED.get(player.getUUID());
            if (asked == null || !asked.chunk().equals(chunk) || asked.move() != look.moves() || ticks - asked.tick() > ClaimWand.CONFIRM_TICKS) {
                ASKED.put(player.getUUID(), new Asked(ticks, chunk, look.moves()));
                ClaimWand.say(player, look.moves() ? Text.get("areawand.move_again", "name", from.name) : Text.get("areawand.remove_again"),
                        ChatFormatting.GOLD);
                SHOWN.remove(player.getUUID());
                return false;
            }
            ASKED.remove(player.getUUID());
        }
        if (!look.adds() && !look.removes() && !look.moves()) {
            ClaimWand.sound(player, false);
            ClaimWand.say(player, look.line(), ChatFormatting.RED);
            return false;
        }
        BuildAreas.Area area = BuildAreas.named(name).orElseThrow();
        boolean done = look.adds() ? BuildAreas.add(rt, area, chunk)
                : look.moves() ? BuildAreas.move(rt, area, chunk) : BuildAreas.remove(chunk);
        if (!done) {
            ClaimWand.sound(player, false);
            ClaimWand.say(player, look.line(), ChatFormatting.RED);
            return false;
        }
        String what = look.adds() ? "add " : look.moves() ? "move from " + from.name + " to " : "remove ";
        rt.siegeLog.admin(rt.clock.now(), player.getPlainTextName(), "area wand " + what
                + area.name + " " + chunk.dimension() + " " + chunk.x() + " " + chunk.z());
        SHOWN.remove(player.getUUID());
        if (!BuildAreas.save(player.level().getServer())) {
            ClaimWand.sound(player, false);
            ClaimWand.say(player, Text.get("area.not_saved"), ChatFormatting.RED);
            return true;
        }
        ClaimWand.sound(player, true);
        String key = look.adds() ? "areawand.added" : look.moves() ? "areawand.moved" : "areawand.removed";
        ClaimWand.say(player, Text.get(key, "name", area.name), ChatFormatting.GREEN);
        return true;
    }

    // ---- every few ticks ----

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks % ClaimWand.EVERY_TICKS != 0 || !CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ItemStack wand = held(player);
            if (wand == null || player.isSpectator() || !CharterPerms.admin(player)) {
                SHOWN.remove(player.getUUID());
                continue;
            }
            Look look = look(rt, player, areaName(wand));
            ClaimWand.fill(player, look.colour());
            String before = SHOWN.get(player.getUUID());
            if (ClaimWand.quiet(player)) continue;
            if (!look.line().equals(before) || ticks % 20 == 0) {
                ClaimWand.say(player, look.line(), look.colour().chat);
                SHOWN.put(player.getUUID(), look.line());
            }
        }
    }

    /** Gives the player a wand for this area; false when the inventory is full. */
    public static boolean give(ServerPlayer player, BuildAreas.Area area) {
        return player.getInventory().add(create(area));
    }

    /** Forgets a player's clicks and lines, for tests. */
    public static void forget(ServerPlayer player) {
        LAST_CLICK.remove(player.getUUID());
        SHOWN.remove(player.getUUID());
        ASKED.remove(player.getUUID());
    }

    /** As if the last click were long enough ago to pass the debounce, keeping a confirm under way, for tests. */
    public static void testNextClick(ServerPlayer player) {
        LAST_CLICK.remove(player.getUUID());
    }
}
