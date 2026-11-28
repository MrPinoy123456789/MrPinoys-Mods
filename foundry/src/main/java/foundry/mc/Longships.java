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
 * is a plain spruce boat with a mark on it ({@link #TAG}), so it needs nothing on the client (owner, 2026-11-28: no
 * chest or boxes showing, so it is no longer a chest boat; a Longship saved as one turns into this when it loads, its
 * chest's items kept on the boat as cargo for the first Skarn who opens a hold on it):
 * <ul>
 *   <li>it seats two, as any boat does;</li>
 *   <li>a crouching right click opens the clicker's own hold, which follows the Skarn from Longship to Longship
 *   ({@link LongshipHold}; the LongshipBoat mixin);</li>
 *   <li>nothing breaks it (permanently invulnerable), not a crash and not a hit; a creative player can still remove it;</li>
 *   <li>the hold's Pack up button packs it back into its item once nobody is aboard; the hold stays with the player.
 *   Only the Skarn who set it down may pack it (owner, 2026-11-28: "only the placer"); one with no recorded placer
 *   (from before) any Skarn may, and whoever sets it down again is recorded.</li>
 * </ul>
 * It is no faster than any boat: boat speed is the rider's own game's to decide, and a faster one rubber bands. Java
 * players see it drawn as a longship ({@link LongshipLook}); Bedrock players see the plain spruce boat.
 */
public final class Longships {
    /** The mark on a Longship's boat entity, kept with it in the world save. */
    public static final String TAG = "foundry_longship";
    /** The item that places one and that it packs into. */
    public static final String ITEM = "kingdoms:skarn_longship";
    static final Component NAME = Component.literal("Longship");

    private Longships() {}

    public static boolean is(Entity boat) {
        return boat instanceof AbstractBoat && boat.entityTags().contains(TAG);
    }

    /** True for a Longship saved before 2026-11-28, still a chest boat; it is turned into a plain one as it loads. */
    public static boolean isOld(Entity boat) {
        return boat instanceof AbstractChestBoat && boat.entityTags().contains(TAG);
    }

    /**
     * Turns an old chest boat Longship into a plain one where it floats, its chest's items kept on the new boat as cargo
     * for the first Skarn who opens a hold on it. The new boat goes into the world first; only then is the old chest
     * emptied and removed, so nothing is lost if it cannot be placed. Returns the new boat, or null. Public for tests.
     */
    public static AbstractBoat convert(AbstractChestBoat old) {
        if (old.isRemoved() || !(old.level() instanceof ServerLevel level)) return null;
        AbstractBoat boat = spawn(level, old.position(), old.getYRot());
        if (boat == null) return null;
        java.util.List<ItemStack> cargo = new java.util.ArrayList<>();
        for (ItemStack s : old.getItemStacks()) cargo.add(s.copy());
        LongshipHold.setCargo(boat, cargo);
        if (!level.addFreshEntity(boat)) return null;
        old.ejectPassengers();
        old.clearContent();
        old.discard();
        return boat;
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
        setPlacer(boat, player);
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

    /** Records who set a Longship down (only they may pack it). Public for tests. */
    public static void setPlacer(Entity boat, ServerPlayer player) {
        boat.setAttached(LongshipHold.PLACER, player.getUUID().toString());
    }

    /** For tests: which land counts as foreign, or null for Charter's map again. */
    public static void foreignForTest(java.util.function.BiPredicate<ServerPlayer, net.minecraft.core.BlockPos> rule) {
        foreignForTest = rule;
    }

    /** A Longship at this spot facing this way, not yet added to the world; null if it could not be made. Public for tests. */
    public static AbstractBoat spawn(ServerLevel level, Vec3 at, float yaw) {
        AbstractBoat boat = EntityTypes.SPRUCE_BOAT.create(level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (boat == null) return null;
        boat.setInitialPos(at.x, at.y, at.z);
        boat.setYRot(yaw);
        boat.addTag(TAG);
        boat.setPermanentlyInvulnerable(true);
        boat.setCustomName(NAME);
        return boat;
    }

    /**
     * The hold's Pack up button. Packs the Longship into its item and gives that to the player once nobody is aboard
     * (with a rider it says so and does nothing). The player's hold stays with them; any old cargo left on the boat
     * drops where it was. Public for tests.
     */
    public static InteractionResult pack(ServerPlayer player, AbstractBoat boat) {
        String placer = boat.getAttached(LongshipHold.PLACER);
        if (placer != null && !placer.equals(player.getUUID().toString())) {
            player.sendSystemMessage(Component.literal("This Longship isn't yours to pack."), true);
            return InteractionResult.FAIL;
        }
        if (boat.isRemoved()) return InteractionResult.FAIL;
        if (!boat.getPassengers().isEmpty()) {
            player.sendSystemMessage(Component.literal("Someone's aboard. Pack it once it's empty."), true);
            return InteractionResult.FAIL;
        }
        var item = BuiltInRegistries.ITEM.getOptional(Identifier.parse(ITEM)).orElse(null);
        if (item == null) return InteractionResult.FAIL;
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
