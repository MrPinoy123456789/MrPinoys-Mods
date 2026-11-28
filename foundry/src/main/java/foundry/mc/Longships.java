package foundry.mc;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.boat.AbstractChestBoat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Skarn's Longship (owner, 2026-11-27): a boat only a Skarn can craft (its recipe is theirs) and anyone can sail. It
 * is a spruce chest boat with a mark on it ({@link #TAG}), so it needs nothing on the client:
 * <ul>
 *   <li>it seats two as well as carrying its chest (the LongshipBoat mixin), and the chest opens from the inventory key
 *   while aboard, as any chest boat's does;</li>
 *   <li>nothing breaks it (permanently invulnerable), not a crash and not a hit; a creative player can still remove it;</li>
 *   <li>a sneaking right click packs it back into its item, once it is empty: nobody aboard and nothing in the chest
 *   (a full chest opens instead, as vanilla does, with a hint). Its contents never go into the item.</li>
 * </ul>
 * It is no faster than any boat: boat speed is the rider's own game's to decide, and a faster one rubber bands. Java
 * players see it drawn as a longship ({@link LongshipLook}); Bedrock players see the chest boat.
 */
public final class Longships {
    /** The mark on a Longship's boat entity, kept with it in the world save. */
    public static final String TAG = "foundry_longship";
    /** The item that places one and that it packs into. */
    public static final String ITEM = "kingdoms:skarn_longship";
    static final Component NAME = Component.literal("Longship");

    private Longships() {}

    public static boolean is(Entity boat) {
        return boat instanceof AbstractChestBoat && boat.entityTags().contains(TAG);
    }

    /**
     * Puts a Longship on the water or ground the player looks at, as a boat item does, and takes the item from the hand
     * that holds it. True when it was placed (the {@code longship} action).
     */
    static boolean place(ServerPlayer player) {
        InteractionHand hand = holding(player, InteractionHand.MAIN_HAND) ? InteractionHand.MAIN_HAND
                : holding(player, InteractionHand.OFF_HAND) ? InteractionHand.OFF_HAND : null;
        if (hand == null) return false;
        ServerLevel level = player.level();
        double reach = player.blockInteractionRange();
        Vec3 eye = player.getEyePosition();
        var hit = level.clip(new ClipContext(eye, eye.add(player.getViewVector(1f).scale(reach)), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.ANY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        if (foreignLand(player, level, net.minecraft.core.BlockPos.containing(hit.getLocation()))) {
            // Review, 27 Nov: a Longship can't be broken, so it can't be dropped on someone else's land either.
            player.sendSystemMessage(Component.literal("Not on another kingdom's land."), true);
            return false;
        }
        // as a boat item: not from inside another boat or anything else in the way
        Vec3 view = player.getViewVector(1f);
        for (Entity e : level.getEntities(player, player.getBoundingBox().expandTowards(view.scale(5)).inflate(1), EntitySelector.CAN_BE_PICKED)) {
            if (e.getBoundingBox().inflate(e.getPickRadius()).contains(eye)) return false;
        }
        AbstractBoat boat = spawn(level, hit.getLocation(), player.getYRot());
        if (boat == null || !level.noCollision(boat, boat.getBoundingBox())) return false;
        level.addFreshEntity(boat);
        level.gameEvent(player, GameEvent.ENTITY_PLACE, hit.getLocation());
        player.getItemInHand(hand).consume(1, player);
        return true;
    }

    private static java.lang.reflect.Method areaAt;
    private static java.lang.reflect.Method kingdomOf;
    private static boolean looked;
    private static java.util.function.BiPredicate<ServerPlayer, net.minecraft.core.BlockPos> foreignForTest;

    /** True when a kingdom other than the player's own holds this land. Staff place anywhere. */
    static boolean foreignLand(ServerPlayer player, ServerLevel level, net.minecraft.core.BlockPos pos) {
        if (foreignForTest != null) return foreignForTest.test(player, pos);
        if (player.permissions().hasPermission(new net.minecraft.server.permissions.Permission.HasCommandLevel(
                net.minecraft.server.permissions.PermissionLevel.GAMEMASTERS))) return false;
        if (!looked) {
            looked = true;
            try {
                areaAt = Class.forName("charter.api.CharterAreas").getMethod("areaAt", String.class, int.class, int.class);
                kingdomOf = Class.forName("charter.api.CharterKingdoms").getMethod("kingdomOf", java.util.UUID.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                areaAt = null;
            }
        }
        if (areaAt == null) return false;
        try {
            var area = (java.util.Optional<?>) areaAt.invoke(null, level.dimension().identifier().toString(), pos.getX() >> 4, pos.getZ() >> 4);
            if (area.isEmpty()) return false;
            Object holder = area.get().getClass().getMethod("kingdom").invoke(area.get());
            var mine = (java.util.Optional<?>) kingdomOf.invoke(null, player.getUUID());
            return mine.isEmpty() || !mine.get().equals(holder);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    /** For tests: which land counts as foreign, or null for Charter's map again. */
    public static void foreignForTest(java.util.function.BiPredicate<ServerPlayer, net.minecraft.core.BlockPos> rule) {
        foreignForTest = rule;
    }

    /** A Longship at this spot facing this way, not yet added to the world; null if it could not be made. Public for tests. */
    public static AbstractBoat spawn(ServerLevel level, Vec3 at, float yaw) {
        AbstractBoat boat = EntityTypes.SPRUCE_CHEST_BOAT.create(level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (boat == null) return null;
        boat.setInitialPos(at.x, at.y, at.z);
        boat.setYRot(yaw);
        boat.addTag(TAG);
        boat.setPermanentlyInvulnerable(true);
        boat.setCustomName(NAME);
        return boat;
    }

    /**
     * A sneaking right click on a Longship. Packs it into its item when it is empty and gives that to the player; with a
     * rider aboard it says so; with cargo in its chest it returns null, so the chest opens as usual, and says why it
     * did not pack. Public for tests.
     */
    public static InteractionResult pack(ServerPlayer player, AbstractChestBoat boat) {
        if (boat.isRemoved()) return InteractionResult.FAIL;
        if (!boat.getPassengers().isEmpty()) {
            player.sendSystemMessage(Component.literal("Someone's aboard. Pack it once it's empty."), true);
            return InteractionResult.FAIL;
        }
        if (boat.getItemStacks().stream().anyMatch(s -> !s.isEmpty())) {
            player.sendSystemMessage(Component.literal("Empty the hold to pack it."), true);
            return null;
        }
        var item = BuiltInRegistries.ITEM.getOptional(Identifier.parse(ITEM)).orElse(null);
        if (item == null) return null;
        ServerLevel level = player.level();
        level.playSound(null, boat.getX(), boat.getY(), boat.getZ(), SoundEvents.WOOD_BREAK, SoundSource.PLAYERS, 0.8f, 0.9f);
        boat.discard();
        player.getInventory().placeItemBackInInventory(new ItemStack(item), net.minecraft.util.Prediction.SERVER_ONLY);
        return InteractionResult.SUCCESS;
    }

    private static boolean holding(ServerPlayer player, InteractionHand hand) {
        return player.getItemInHand(hand).getItem() instanceof FoundryItem f && ITEM.equals(f.contentId());
    }
}
