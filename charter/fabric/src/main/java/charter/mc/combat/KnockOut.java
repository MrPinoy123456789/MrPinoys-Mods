package charter.mc.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.function.Supplier;

/**
 * A death that does not happen (owner, 2026-11-26): the player is healed to full, put out, kept from a spot where it would
 * happen again, and keeps everything. No death screen, no drops, no death message. The Juggernaut arena and Friendly PvP
 * build areas both knock out this way, each with its own rules on top (who takes the title, who is frozen).
 */
public final class KnockOut {

    private KnockOut() {
    }

    /** As any death: a lifted Nexus or lectern goes home. First, before anything that reads where the player is. */
    public static void lifts(ServerPlayer p) {
        charter.mc.land.NexusLift.downed(p);
        charter.mc.land.LecternLift.downed(p);
    }

    /**
     * Back on their feet where they fell, unless that spot would kill them again (lava, fire, the void, inside a block):
     * then onto {@code safe}, when it gives one. Healed, fed, put out and untagged.
     */
    public static void restore(ServerPlayer p, Supplier<BlockPos> safe) {
        if (unsafe(p)) {
            BlockPos to = safe.get();
            if (to != null) {
                p.stopRiding();
                p.teleportTo(p.level(), to.getX() + 0.5, to.getY(), to.getZ() + 0.5, Set.of(), p.getYRot(), p.getXRot(), true);
            }
        }
        p.setHealth(p.getMaxHealth());
        p.removeAllEffects();
        p.clearFire();
        p.setAirSupply(p.getMaxAirSupply());
        p.getFoodData().setFoodLevel(20);
        p.getFoodData().setSaturation(5f);
        p.resetFallDistance();
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        CombatLog.untag(p);
    }

    /** Frozen for {@code millis} (none for 0), with the down line in chat and on the action bar. */
    public static void hold(ServerPlayer p, long millis, String downKey, String upKey) {
        if (millis > 0) charter.mc.moderation.Freeze.holdFor(p, millis, downKey, upKey);
        p.sendSystemMessage(net.minecraft.network.chat.Component.literal(charter.mc.Text.get(downKey))
                .withStyle(net.minecraft.ChatFormatting.RED));
    }

    /**
     * In lava or fire, below the world or inside a block: a hold here would end in the same death. A player knocked into
     * the air is held on the ground below them (Freeze), so mid air alone is not unsafe.
     */
    public static boolean unsafe(ServerPlayer p) {
        var level = p.level();
        BlockPos feet = p.blockPosition();
        boolean lava = p.isInLava() || level.getFluidState(feet).is(net.minecraft.tags.FluidTags.LAVA)
                || level.getFluidState(feet.below()).is(net.minecraft.tags.FluidTags.LAVA)
                || level.getBlockState(feet).is(net.minecraft.tags.BlockTags.FIRE);
        return lava || p.getY() < level.getMinY() || p.isInWall();
    }
}
