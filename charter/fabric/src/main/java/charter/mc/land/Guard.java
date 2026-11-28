package charter.mc.land;

import charter.mc.CharterServer;
import charter.org.Guests;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Fabric API half of protection (PLAN.md §5.6): break, use block, use item,
 * attack entity, use entity and attack block. Each asks {@link Protection}; none
 * decides anything itself. Walking is never touched.
 *
 * <p>Use entity is answered in {@link #ENTITY_PHASE}, ahead of the default phase, so another mod's handler (Serverside
 * CarryOn picks up mobs with a sneaking empty hand and answers success) is never asked before Charter refuses a stranger.
 */
public final class Guard {

    /** The event phase Charter's use entity check runs in, before {@link Event#DEFAULT_PHASE}. */
    public static final Identifier ENTITY_PHASE = Identifier.fromNamespaceAndPath("charter", "protection");

    private Guard() {
    }

    public static void register() {
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> mayBreak(level, player, pos));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            if (!(player instanceof ServerPlayer) || !CharterServer.running()) return InteractionResult.PASS;
            // The War Table: nobody breaks it, operators included (they clear it with the command).
            if (charter.mc.season.WarTable.covers(level, pos)) {
                warTableRefused((ServerPlayer) player);
                return InteractionResult.FAIL;
            }
            // An outpost's flag: someone who may not break it is stopped at the first hit, not after the whole dig.
            var flag = charter.mc.season.SeasonWorld.flagAt(CharterServer.runtime(), level, pos);
            if (flag != null) {
                return charter.mc.season.SeasonWorld.refuseDig((ServerPlayer) player, flag) ? InteractionResult.FAIL : InteractionResult.PASS;
            }
            // The nexus and a finished banner have their own refusal in the break event.
            if (Protection.fixtureAt(level, pos) != null) return InteractionResult.PASS;
            if (charter.mc.raid.RaidWorld.mayBreak(player, level, pos)) return InteractionResult.PASS;
            if (mayBreakAsGuest(player, level, pos)) return InteractionResult.PASS;
            Protection.deny(player, level, pos);
            return InteractionResult.FAIL;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer) || !CharterServer.running()) return InteractionResult.PASS;
            // A Guild board opens for everyone too, for the same reason: it stands in the spawn.
            InteractionResult guildBoard = charter.mc.guild.GuildBoards.useBlock((ServerPlayer) player, level, hand, hit);
            if (guildBoard != null) return guildBoard;
            // So does a Bounty Board, which stands in the spawn as well.
            InteractionResult bountyBoard = charter.mc.bounty.BountyBoards.useBlock((ServerPlayer) player, level, hand, hit);
            if (bountyBoard != null) return bountyBoard;
            // A Charter terminal opens the menu for everyone, ahead of every rule below (drifters and the spawn included).
            InteractionResult terminal = charter.mc.terminal.Terminals.useBlock((ServerPlayer) player, level, hand, hit);
            if (terminal != null) return terminal;
            InteractionResult bound = charter.mc.book.BoundItems.useBlock((ServerPlayer) player, level, hand, hit);
            if (bound != null) return bound;
            // A raider opens the raided kingdom's chests in the window, and no ender chest anywhere while on a raid.
            InteractionResult raid = charter.mc.raid.RaidWorld.useBlock((ServerPlayer) player, level, hand, hit);
            if (raid != null) return raid;
            BlockPos pos = hit.getBlockPos();
            // Nothing is placed on or poured into the War Table, by anyone.
            if (!player.getItemInHand(hand).isEmpty() && (charter.mc.season.WarTable.covers(level, pos)
                    || charter.mc.season.WarTable.covers(level, pos.relative(hit.getDirection())))) {
                warTableRefused((ServerPlayer) player);
                return InteractionResult.FAIL;
            }
            if (hand == net.minecraft.world.InteractionHand.MAIN_HAND) Placement.inspectBanner((ServerPlayer) player, level, pos);
            // In the spawn, doors, buttons and the other allowlisted blocks work for everyone; nothing else does.
            InteractionResult spawn = SpawnRules.useBlockVerdict(player, level, hand, hit);
            if (spawn == InteractionResult.FAIL) Protection.deny(player, level, pos);
            if (spawn != null) return spawn;
            ItemStack held = player.getItemInHand(hand);
            // A hopper cart empties a chest as a hopper does, and a TNT cart or an end crystal blows frames and carts open,
            // so a guest needs the right to chests to set one down too. Blocks (TNT, rails, pistons) are judged where they land.
            boolean raids = GuestActs.raidsItems(held) && !(held.getItem() instanceof net.minecraft.world.item.BlockItem);
            if (Protection.mayAct(player, level, pos, GuestActs.toUse(player, level, pos, held))
                    && (!raids || Protection.mayAct(player, level, pos, Guests.Right.CONTAINERS))
                    && !(GuestActs.carriesOff(held) && Protection.outsiderOnDroppedLand(player, level, pos))
                    && mayOpenPartner(player, level, pos)) return InteractionResult.PASS;
            Protection.deny(player, level, pos);
            return InteractionResult.FAIL;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer) || !CharterServer.running()) return InteractionResult.PASS;
            ItemStack stack = player.getItemInHand(hand);
            if (Protection.isDrifter(player)) {
                // Everything but the Charter book, which is how a newcomer chooses a kingdom or sign on as a mercenary.
                if (charter.mc.book.CharterBook.isBook(stack)) return InteractionResult.PASS;
                Protection.denyDrifter((ServerPlayer) player);
                return InteractionResult.FAIL;
            }
            InteractionResult spawn = SpawnRules.useItemVerdict(player, hand);
            if (spawn != null) {
                Protection.deny(player, level, player.blockPosition());
                return spawn;
            }
            if (!aimsAtTheGround(stack)) return InteractionResult.PASS;
            BlockHitResult block = aim(player, level, stack);
            if (block.getType() == HitResult.Type.MISS) return InteractionResult.PASS;
            BlockPos clicked = block.getBlockPos();
            BlockPos beside = clicked.relative(block.getDirection());
            // A bucket or a spawn egg is building for a guest; flint and steel, a fire charge and lava stay with members (fire).
            boolean fire = stack.getItem() instanceof FlintAndSteelItem || stack.getItem() instanceof FireChargeItem
                    || stack.is(net.minecraft.world.item.Items.LAVA_BUCKET);
            Guests.Right right = fire ? null : Guests.Right.BUILDING;
            boolean carriesOff = (GuestActs.carriesOff(stack) || GuestActs.pours(stack)) && (Protection.outsiderOnDroppedLand(player, level, clicked)
                    || Protection.outsiderOnDroppedLand(player, level, beside));
            if (!carriesOff && may(player, level, clicked, right) && may(player, level, beside, right)) return InteractionResult.PASS;
            Protection.deny(player, level, clicked);
            return InteractionResult.FAIL;
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            InteractionResult spawn = drifterSafe(player) ? SpawnRules.attackVerdict(player, entity) : null;
            if (spawn != null) {
                Protection.deny(player, level, entity.blockPosition());
                return spawn;
            }
            return entityVerdict(player, level, entity, GuestActs.toHurt(entity));
        });
        // Protection dropped: the carry mod's block pick up is refused ahead of the default phase, as for mobs below.
        UseBlockCallback.EVENT.addPhaseOrdering(ENTITY_PHASE, Event.DEFAULT_PHASE);
        UseBlockCallback.EVENT.register(ENTITY_PHASE, (player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer) || !CharterServer.running() || !GuestActs.picksUp(player)) return InteractionResult.PASS;
            if (!Protection.outsiderOnDroppedLand(player, level, hit.getBlockPos())) return InteractionResult.PASS;
            Protection.deny(player, level, hit.getBlockPos());
            return InteractionResult.FAIL;
        });
        // Arrows, tridents, potions, fire charges and dispensers: the damage a melee check never sees.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !CharterServer.running() || Hazards.livingMayBeHurt(entity.level(), entity, source, amount));
        UseEntityCallback.EVENT.addPhaseOrdering(ENTITY_PHASE, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(ENTITY_PHASE, (player, level, hand, entity, hit) -> {
            InteractionResult spawn = drifterSafe(player) ? SpawnRules.useEntityVerdict(player, hand, entity) : null;
            if (spawn == InteractionResult.FAIL) Protection.deny(player, level, entity.blockPosition());
            if (spawn != null) return spawn;
            // Protection dropped: an outsider carries nothing off with a carry mod's sneaking empty hand.
            if (player instanceof ServerPlayer && CharterServer.running() && isProtectedKind(entity) && GuestActs.picksUp(player)
                    && Protection.outsiderOnDroppedLand(player, level, entity.blockPosition())) {
                Protection.deny(player, level, entity.blockPosition());
                return InteractionResult.FAIL;
            }
            return entityVerdict(player, level, entity, GuestActs.toUseEntity(entity));
        });
    }

    /** A running server and a player who is not a drifter (a drifter gets the drifter's refusal, not the spawn's). */
    private static boolean drifterSafe(Player player) {
        return player instanceof ServerPlayer && CharterServer.running() && !Protection.isDrifter(player);
    }

    private static boolean mayBreak(Level level, Player player, BlockPos pos) {
        if (!(player instanceof ServerPlayer sp) || !CharterServer.running()) return true;
        if (charter.mc.season.WarTable.covers(level, pos)) {
            warTableRefused(sp);
            return false;
        }
        // A season outpost's flag never breaks as a block: breaking it takes the outpost, or is refused (SeasonWorld.breakFlag).
        var flag = charter.mc.season.SeasonWorld.flagAt(CharterServer.runtime(), level, pos);
        if (flag != null && level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            charter.mc.season.SeasonWorld.breakFlag(sp, serverLevel, pos, flag);
            return false;
        }
        // So does the King of the Hill's flag: breaking it raises the breaker's kingdom's flag, or is refused.
        if (charter.mc.season.HillWorld.isFlag(level, pos) && level instanceof net.minecraft.server.level.ServerLevel hillLevel) {
            charter.mc.season.HillWorld.breakFlag(sp, hillLevel);
            return false;
        }
        Fixtures.Fixture fixture = Protection.fixtureAt(level, pos);
        if (fixture != null) return Placement.allowBreak(sp, level, pos, fixture);
        // A keep's lectern never breaks as a plain block: the Lord's mining lifts it as a bound item.
        charter.land.Core lecternKeep = LecternLift.keepOf(level, pos);
        if (lecternKeep != null) {
            LecternLift.tryLift(sp, level, pos, lecternKeep);
            return false;
        }
        // In a raid's window, with raidBreakBlocks on, the raider may break blocks on the raided land, never a container
        // (RaidWorld.mayBreak). The block
        // goes without a drop, so a gold block cannot walk out past the caps; the vanilla break is cancelled.
        if (charter.mc.raid.RaidWorld.mayBreak(player, level, pos)) {
            charter.mc.raid.RaidWorld.breakWithoutDrop(sp, level, pos);
            return false;
        }
        if (mayBreakAsGuest(player, level, pos)) {
            // Protection dropped: an outsider's break drops nothing (owner, 2026-11-27, "No drops"), as a raider's.
            if (!Protection.outsiderOnDroppedLand(player, level, pos)) return true;
            charter.mc.raid.RaidWorld.breakWithoutDrop(sp, level, pos);
            return false;
        }
        Protection.deny(player, level, pos);
        return false;
    }

    /** {@link Protection#mayAct} with a guest right, or the members only form when {@code right} is null. */
    private static boolean may(Player player, Level level, BlockPos pos, Guests.Right right) {
        return right == null ? Protection.mayAct(player, level, pos) : Protection.mayAct(player, level, pos, right);
    }

    /**
     * Breaking a block, a guest's way: a crop needs farming, anything else building, and a block that holds items needs
     * the right to chests as well, so a Builder cannot empty a chest by breaking it, nor drop a full item frame by
     * breaking the wall it hangs on.
     */
    static boolean mayBreakAsGuest(Player player, Level level, BlockPos pos) {
        if (!Protection.mayAct(player, level, pos, GuestActs.toBreak(level.getBlockState(pos)))) return false;
        boolean items = GuestActs.holdsItems(level, pos) || GuestActs.holdsHangingItems(level, pos);
        return !items || Protection.mayAct(player, level, pos, Guests.Right.CONTAINERS);
    }

    /**
     * Either half of a double chest opens both, so a double chest that straddles a border (built before the chest
     * rule, or before the land was claimed) is judged at its other half too (review 2026-11-08, H9).
     */
    private static boolean mayOpenPartner(Player player, Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.ChestBlock)
                || state.getValue(net.minecraft.world.level.block.ChestBlock.TYPE) == net.minecraft.world.level.block.state.properties.ChestType.SINGLE) {
            return true;
        }
        BlockPos partner = net.minecraft.world.level.block.ChestBlock.getConnectedBlockPos(pos, state);
        return Protection.mayAct(player, level, partner, Guests.Right.CONTAINERS);
    }

    private static void warTableRefused(ServerPlayer player) {
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(charter.mc.Text.get("season.table.refused"))
                .withStyle(net.minecraft.ChatFormatting.RED), true);
    }

    /**
     * Items that change the world where the player aims: buckets, flint and steel, fire charges, spawn eggs, and boats,
     * which a stranger could drop in a villager's path in a kingdom and row it out (review 2026-11-08, H10).
     */
    private static boolean aimsAtTheGround(ItemStack stack) {
        var item = stack.getItem();
        return item instanceof BucketItem || item instanceof FlintAndSteelItem || item instanceof FireChargeItem
                || item instanceof SpawnEggItem || item instanceof net.minecraft.world.item.BoatItem;
    }

    /**
     * The block an aimed item acts on, found the way the item itself finds it. A full bucket aims straight through
     * water and lava, an empty one stops at a source only, a spawn egg at a source only (review 2026-11-08, H8).
     * Judging the first fluid in the way instead let a player pour lava through a pool in the wild into a claim.
     */
    static BlockHitResult aim(Player player, Level level, ItemStack stack) {
        ClipContext.Fluid fluid = fluidMode(stack);
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(Player.calculateViewVector(player.getXRot(), player.getYRot()).scale(player.blockInteractionRange()));
        return level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, fluid, player));
    }

    /** Which fluids stop an item's aim, as vanilla asks it for that item. Anything else stops at any fluid. */
    static ClipContext.Fluid fluidMode(ItemStack stack) {
        var item = stack.getItem();
        if (item instanceof BucketItem bucket) return bucket.getFluidContext();
        if (item instanceof SpawnEggItem) return ClipContext.Fluid.SOURCE_ONLY;
        return ClipContext.Fluid.ANY;
    }

    /** Carts, boats, item frames, armor stands, animals: off limits to outsiders. Other players and hostile mobs are fair game. */
    private static InteractionResult entityVerdict(Player player, Level level, Entity entity, Guests.Right right) {
        if (!(player instanceof ServerPlayer) || !CharterServer.running()) return InteractionResult.PASS;
        if (Protection.isDrifter(player)) {
            Protection.denyDrifter((ServerPlayer) player);
            return InteractionResult.FAIL;
        }
        if (!isProtectedKind(entity)) return InteractionResult.PASS;
        BlockPos pos = entity.blockPosition();
        boolean carriesOff = GuestActs.carriesOff(entity, player) && Protection.outsiderOnDroppedLand(player, level, pos);
        if (!carriesOff && Protection.mayAct(player, level, pos, right)) return InteractionResult.PASS;
        Protection.deny(player, level, pos);
        return InteractionResult.FAIL;
    }

    public static boolean isProtectedKind(Entity entity) {
        // A combat logger's body is a player standing in for the fight, not a kingdom's thing to guard.
        return !(entity instanceof Player) && !(entity instanceof net.minecraft.world.entity.monster.Enemy)
                && !charter.mc.combat.CombatLog.isBody(entity);
    }
}
