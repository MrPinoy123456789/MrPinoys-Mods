package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A right click meant for a chest, a door or a villager belongs to them, not to a weapon's power. Before a Foundry item
 * fires an on_use mechanic or starts a charge or a cast, it asks here whether the click was for something else:
 *
 * <ul>
 *   <li>the player is aiming, within interaction reach, at an interactive block or entity (the same pick a Java client
 *       makes: the nearer of the block and the entity under the crosshair), or</li>
 *   <li>a block or entity interaction consumed this player's click a moment ago. That covers blocks another mod opens
 *       from the server alone, which a Java client predicts as a plain block and follows with a use packet: Fortune
 *       machines (any registered block), Charter's granary screens, Polymer blocks.</li>
 * </ul>
 *
 * Players and ordinary mobs are never interactive, so a power aimed at them still fires. Server thread only.
 */
public final class UseGuard {
    /** Blocks that answer a right click with no menu of their own (levers, bells, lecterns). Datapacks may add more. */
    public static final TagKey<Block> INTERACTIVE = TagKey.create(Registries.BLOCK, Identifier.parse("foundry:interactive"));

    /** A use this many ticks after a consumed interaction is part of that click (both packets of one Java click). */
    static final int WINDOW = 1;

    private static final Map<UUID, Long> INTERACTED_AT = new HashMap<>();

    private UseGuard() {}

    /** True when this right click was meant for a block or entity, so no power may fire or start from it. */
    public static boolean meantForTarget(ServerPlayer player) {
        return interactedJustNow(player) || aimedAtInteractive(player);
    }

    /** A block or entity interaction just consumed this player's click (foundry.mixin.UseTaken and UseTakenEntity, and a block click useOn let through). */
    public static void interacted(ServerPlayer player) {
        INTERACTED_AT.put(player.getUUID(), (long) player.level().getServer().getTickCount());
    }

    static boolean interactedJustNow(ServerPlayer player) {
        Long at = INTERACTED_AT.get(player.getUUID());
        if (at == null) return false;
        long now = player.level().getServer().getTickCount();
        return now >= at && now - at <= WINDOW;
    }

    static void forget(UUID player) {
        INTERACTED_AT.remove(player);
    }

    static void clear() {
        INTERACTED_AT.clear();
    }

    /** Whether the block or entity under this player's crosshair, within reach, is something a right click opens or uses. */
    public static boolean aimedAtInteractive(ServerPlayer player) {
        HitResult hit = aim(player);
        if (hit instanceof EntityHitResult e) return interactiveEntity(e.getEntity());
        if (hit instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = b.getBlockPos();
            return interactiveBlock(player.level(), pos, player.level().getBlockState(pos));
        }
        return false;
    }

    /**
     * What a Java client would have under its crosshair: the block outline the view meets within reach, or a pickable
     * entity in front of it within entity reach. Null when there is neither (air, or a target out of reach).
     */
    public static HitResult aim(ServerPlayer player) {
        double blockRange = player.blockInteractionRange();
        double entityRange = player.entityInteractionRange();
        double reach = Math.max(blockRange, entityRange);
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1f);
        Vec3 end = eye.add(look.scale(reach));
        BlockHitResult block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        double limitSq = block.getType() == HitResult.Type.MISS ? reach * reach : block.getLocation().distanceToSqr(eye);
        AABB box = player.getBoundingBox().expandTowards(look.scale(reach)).inflate(1.0);
        EntityHitResult entity = ProjectileUtil.getEntityHitResult(player, eye, end, box, e -> !e.isSpectator() && e.isPickable(), limitSq);
        if (entity != null && entity.getLocation().distanceToSqr(eye) < limitSq) {
            // the entity is in front of the block: the client picks it, or nothing when it is out of entity reach
            return entity.getLocation().distanceToSqr(eye) <= entityRange * entityRange ? entity : null;
        }
        if (block.getType() == HitResult.Type.BLOCK && block.getLocation().distanceToSqr(eye) <= blockRange * blockRange) return block;
        return null;
    }

    /**
     * A block a right click opens or works: anything with a menu or a container (chests, barrels, shulkers, furnaces,
     * hoppers, crafting and smithing tables, the Mint), doors, trapdoors and fence gates a hand can open, buttons, beds,
     * anvils, and the foundry:interactive tag (lecterns, so Charter terminals and Guild Boards; levers, bells and others).
     */
    public static boolean interactiveBlock(Level level, BlockPos pos, BlockState state) {
        if (state.is(INTERACTIVE)) return true;
        if (state.is(BlockTags.DOORS)) return !(state.getBlock() instanceof DoorBlock door) || door.type().canOpenByHand();
        if (state.is(BlockTags.TRAPDOORS)) return !state.is(Blocks.IRON_TRAPDOOR);
        if (state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.BUTTONS) || state.is(BlockTags.BEDS) || state.is(BlockTags.ANVIL)) {
            return true;
        }
        if (state.getMenuProvider(level, pos) != null) return true;
        var blockEntity = level.getBlockEntity(pos);
        return blockEntity instanceof MenuProvider || blockEntity instanceof Container;
    }

    /**
     * An entity a right click talks to, fills, rides or presses: villagers and wandering traders, item frames, armour
     * stands, allays, boats and minecarts, a tamed or saddled mount, and interaction click boxes (wall boards). Never a
     * player or an ordinary mob.
     */
    public static boolean interactiveEntity(Entity entity) {
        if (entity instanceof Player) return false;
        if (entity instanceof Merchant || entity instanceof ItemFrame || entity instanceof ArmorStand || entity instanceof Allay
                || entity instanceof VehicleEntity || entity instanceof Interaction) {
            return true;
        }
        if (entity instanceof AbstractHorse horse && horse.isTamed()) return true;
        return entity instanceof Mob mob && mob.isSaddled();
    }
}
