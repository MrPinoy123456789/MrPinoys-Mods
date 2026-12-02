package foundry.mc;

import foundry.core.XpPoints;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;

/**
 * The Bottle of Stored XP (owner, 2026-12-02: "Have them store 16 XP each and stack up to 64"). Crouch and right click
 * with an empty glass bottle to put {@value XpPoints#BOTTLE} experience points in one; right click the bottle to get
 * them back with the glass bottle. Points, not levels, and never as thrown orbs. The item itself is data
 * (kingdoms/items/xp_bottle.json); its use is the release_xp action.
 */
public final class XpBottles {
    public static final String ITEM = "kingdoms:xp_bottle";
    static final String TOO_LITTLE = "You need " + XpPoints.BOTTLE + " XP to fill a bottle.";

    private record Filled(ItemStack stack, int tick) {}
    private static final java.util.Map<ServerPlayer, Filled> JUST_FILLED = new java.util.WeakHashMap<>();

    private XpBottles() {}

    static void register() {
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer sp) || sp.isSpectator() || !sp.isShiftKeyDown()
                    || !sp.getItemInHand(hand).is(Items.GLASS_BOTTLE) || bottle() == null) {
                return InteractionResult.PASS;
            }
            return fill(sp, hand) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        });
    }

    /** Every experience point the player holds. */
    public static int points(ServerPlayer p) {
        return XpPoints.total(p.experienceLevel, p.experienceProgress);
    }

    /** Sets the player's experience to exactly {@code total} points. */
    static void setPoints(ServerPlayer p, int total) {
        int[] at = XpPoints.split(total);
        p.setExperienceLevels(at[0]);
        p.setExperiencePoints(at[1]);
    }

    /** Takes {@value XpPoints#BOTTLE} points and one glass bottle from the hand for a Bottle of Stored XP. */
    public static boolean fill(ServerPlayer p, InteractionHand hand) {
        int have = points(p);
        if (!XpPoints.canFill(have)) {
            p.sendSystemMessage(Component.literal(TOO_LITTLE), true);
            return false;
        }
        var bottle = bottle();
        if (bottle == null) return false;
        setPoints(p, have - XpPoints.BOTTLE);
        ItemStack filled = new ItemStack(bottle);
        p.setItemInHand(hand, ItemUtils.createFilledResult(p.getItemInHand(hand), p, filled));
        JUST_FILLED.put(p, new Filled(filled, p.level().getServer().getTickCount()));
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, 1f, 1f);
        return true;
    }

    /** The release_xp action: one Bottle of Stored XP in the hand becomes {@value XpPoints#BOTTLE} points and a glass bottle. */
    public static void release(ServerPlayer p, String contentId) {
        InteractionHand hand = held(p.getMainHandItem(), contentId) ? InteractionHand.MAIN_HAND
                : held(p.getOffhandItem(), contentId) ? InteractionHand.OFF_HAND : null;
        if (hand == null || justFilled(p, p.getItemInHand(hand))) return;
        setPoints(p, points(p) + XpPoints.BOTTLE);
        p.setItemInHand(hand, ItemUtils.createFilledResult(p.getItemInHand(hand), p, new ItemStack(Items.GLASS_BOTTLE)));
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5f, 1f);
    }

    /** The bottle item while its definition is loaded; null when the content set has none, so glass bottles act as usual. */
    private static FoundryItem bottle() {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(ITEM)) instanceof FoundryItem f && f.def() != null ? f : null;
    }

    /**
     * True for the bottle filled this tick: a Java client that crouch clicks air sends the off hand use too, and an off
     * hand Bottle of Stored XP must not empty the bottle just filled.
     */
    private static boolean justFilled(ServerPlayer p, ItemStack stack) {
        Filled f = JUST_FILLED.get(p);
        return f != null && f.stack() == stack && f.tick() == p.level().getServer().getTickCount();
    }

    private static boolean held(ItemStack stack, String contentId) {
        return stack.getItem() instanceof FoundryItem f && contentId.equals(f.contentId());
    }
}
