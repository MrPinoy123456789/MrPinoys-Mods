package charter.mc.land;

import charter.mc.CharterServer;
import charter.mc.FriendlyFire;
import charter.mc.Text;
import charter.mc.book.Cues;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;

/**
 * The Nether portal safe zone (owner, 2026-11-10): within {@code netherPortalSafeRadius} blocks of a Nether portal in
 * the Nether, players cannot hurt each other (either of them inside is enough), cannot place lava, fire, TNT, end
 * crystals or respawn anchors, and cannot break the frame. Mobs and the Nether still hurt. It holds in war hour too.
 * Operators bypass, as everywhere. The overworld side is unchanged. Radius 0 turns it off.
 *
 * <p>Portal blocks are vanilla points of interest (that is how a portal finds its partner), so the check is a lookup in
 * that list, not a block scan.
 */
public final class PortalSafeZone {

    private PortalSafeZone() {
    }

    public static void register() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !refusesHit(entity, source.getEntity()));
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer sp) || !dangerous(player.getItemInHand(hand))) return InteractionResult.PASS;
            HitResult hit = player.pick(player.blockInteractionRange(), 0, true);
            BlockPos at = hit.getType() == HitResult.Type.BLOCK ? BlockPos.containing(hit.getLocation()) : player.blockPosition();
            return refused(sp, level, at) ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            ItemStack held = player.getItemInHand(hand);
            if (!dangerous(held)) return InteractionResult.PASS;
            BlockPos clicked = hit.getBlockPos();
            // Lighting the frame is how a portal a ghast put out comes back, so flint and steel on obsidian is fine.
            if (held.is(Items.FLINT_AND_STEEL) && level.getBlockState(clicked).is(Blocks.OBSIDIAN)) return InteractionResult.PASS;
            return refused(sp, level, clicked.relative(hit.getDirection())) || refused(sp, level, clicked)
                    ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> {
            if (!(player instanceof ServerPlayer sp) || !frame(state)) return true;
            return !refused(sp, level, pos);
        });
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> {
            if (inZone(to, player.blockPosition())) Cues.actionBar(player, Text.get("portal.safe_zone"), ChatFormatting.GREEN);
        });
    }

    /** Whether a player's hit on a player is refused because either of them stands in a portal safe zone. */
    public static boolean refusesHit(Entity victim, Entity cause) {
        if (charter.mc.duel.Duels.duelHit(victim, cause)) return false;
        if (!(victim instanceof ServerPlayer target) || !CharterServer.running()) return false;
        Player attacker = FriendlyFire.playerBehind(cause);
        if (attacker == null || attacker == target) return false;
        if (SpawnRules.isOp(attacker)) return false;
        boolean refused = refusesHitAt(target.level(), target.blockPosition(), attacker.level(), attacker.blockPosition());
        if (refused && attacker instanceof ServerPlayer sp) Cues.actionBar(sp, Text.get("portal.refused"), ChatFormatting.RED);
        return refused;
    }

    /** The rule by place: a hit between players is refused when either one stands in a zone. */
    public static boolean refusesHitAt(Level targetLevel, BlockPos target, Level attackerLevel, BlockPos attacker) {
        return inZone(targetLevel, target) || inZone(attackerLevel, attacker);
    }

    /** Whether this block is within the safe radius of a Nether portal, in the Nether. */
    public static boolean inZone(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server) || level.dimension() != Level.NETHER || !CharterServer.running()) return false;
        int radius = CharterServer.runtime().knobs.netherPortalSafeRadius;
        if (radius <= 0) return false;
        return server.getPoiManager().findClosest(type -> type.is(PoiTypes.NETHER_PORTAL), pos, radius, PoiManager.Occupancy.ANY).isPresent();
    }

    private static boolean refused(ServerPlayer player, Level level, BlockPos pos) {
        if (SpawnRules.isOp(player) || !inZone(level, pos)) return false;
        Cues.actionBar(player, Text.get("portal.refused"), ChatFormatting.RED);
        return true;
    }

    /** What may not be set down at a portal: lava, fire, and the things that blow up. */
    static boolean dangerous(ItemStack stack) {
        return stack.is(Items.LAVA_BUCKET) || stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE) || stack.is(Items.TNT)
                || stack.is(Items.TNT_MINECART) || stack.is(Items.END_CRYSTAL) || stack.is(Items.RESPAWN_ANCHOR);
    }

    private static boolean frame(BlockState state) {
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.CRYING_OBSIDIAN) || state.is(Blocks.NETHER_PORTAL);
    }
}
