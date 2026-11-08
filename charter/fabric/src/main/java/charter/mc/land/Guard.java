package charter.mc.land;

import charter.mc.CharterServer;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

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
            // The nexus and a finished banner have their own refusal in the break event.
            if (Protection.fixtureAt(level, pos) != null) return InteractionResult.PASS;
            if (charter.mc.raid.RaidWorld.mayBreak(player, level, pos)) return InteractionResult.PASS;
            if (Protection.mayAct(player, level, pos)) return InteractionResult.PASS;
            Protection.deny(player, level, pos);
            return InteractionResult.FAIL;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer) || !CharterServer.running()) return InteractionResult.PASS;
            // A Guild board opens for everyone too, for the same reason: it stands in the spawn.
            InteractionResult guildBoard = charter.mc.guild.GuildBoards.useBlock((ServerPlayer) player, level, hand, hit);
            if (guildBoard != null) return guildBoard;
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
            if (Protection.mayAct(player, level, pos)) return InteractionResult.PASS;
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
            HitResult hit = player.pick(player.blockInteractionRange(), 0.0F, true);
            if (!(hit instanceof BlockHitResult block) || block.getType() == HitResult.Type.MISS) return InteractionResult.PASS;
            BlockPos clicked = block.getBlockPos();
            BlockPos beside = clicked.relative(block.getDirection());
            if (Protection.mayAct(player, level, clicked) && Protection.mayAct(player, level, beside)) return InteractionResult.PASS;
            Protection.deny(player, level, clicked);
            return InteractionResult.FAIL;
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            InteractionResult spawn = drifterSafe(player) ? SpawnRules.attackVerdict(player, entity) : null;
            if (spawn != null) {
                Protection.deny(player, level, entity.blockPosition());
                return spawn;
            }
            return entityVerdict(player, level, entity);
        });
        // Arrows, tridents, potions, fire charges and dispensers: the damage a melee check never sees.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !CharterServer.running() || Hazards.livingMayBeHurt(entity.level(), entity, source, amount));
        UseEntityCallback.EVENT.addPhaseOrdering(ENTITY_PHASE, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(ENTITY_PHASE, (player, level, hand, entity, hit) -> {
            InteractionResult spawn = drifterSafe(player) ? SpawnRules.useEntityVerdict(player, hand, entity) : null;
            if (spawn == InteractionResult.FAIL) Protection.deny(player, level, entity.blockPosition());
            if (spawn != null) return spawn;
            return entityVerdict(player, level, entity);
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
        Fixtures.Fixture fixture = Protection.fixtureAt(level, pos);
        if (fixture != null) return Placement.allowBreak(sp, level, pos, fixture);
        // A keep's lectern never breaks as a plain block: the Lord's mining lifts it as a bound item.
        charter.land.Core lecternKeep = LecternLift.keepOf(level, pos);
        if (lecternKeep != null) {
            LecternLift.tryLift(sp, level, pos, lecternKeep);
            return false;
        }
        // In a raid's window the raider may break blocks on the raided land, never a container (RaidWorld.mayBreak). The block
        // goes without a drop, so a gold block cannot walk out past the caps; the vanilla break is cancelled.
        if (charter.mc.raid.RaidWorld.mayBreak(player, level, pos)) {
            charter.mc.raid.RaidWorld.breakWithoutDrop(sp, level, pos);
            return false;
        }
        if (Protection.mayAct(player, level, pos)) return true;
        Protection.deny(player, level, pos);
        return false;
    }

    private static void warTableRefused(ServerPlayer player) {
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(charter.mc.Text.get("season.table.refused"))
                .withStyle(net.minecraft.ChatFormatting.RED), true);
    }

    /** Items that change the world where the player aims: buckets, flint and steel, fire charges, spawn eggs. */
    private static boolean aimsAtTheGround(ItemStack stack) {
        var item = stack.getItem();
        return item instanceof BucketItem || item instanceof FlintAndSteelItem || item instanceof FireChargeItem
                || item instanceof SpawnEggItem;
    }

    /** Carts, boats, item frames, armor stands, animals: off limits to outsiders. Other players and hostile mobs are fair game. */
    private static InteractionResult entityVerdict(Player player, Level level, Entity entity) {
        if (!(player instanceof ServerPlayer) || !CharterServer.running()) return InteractionResult.PASS;
        if (Protection.isDrifter(player)) {
            Protection.denyDrifter((ServerPlayer) player);
            return InteractionResult.FAIL;
        }
        if (!isProtectedKind(entity)) return InteractionResult.PASS;
        BlockPos pos = entity.blockPosition();
        if (Protection.mayAct(player, level, pos)) return InteractionResult.PASS;
        Protection.deny(player, level, pos);
        return InteractionResult.FAIL;
    }

    public static boolean isProtectedKind(Entity entity) {
        return !(entity instanceof Player) && !(entity instanceof net.minecraft.world.entity.monster.Enemy);
    }
}
