package pocketdungeons;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /dungeon admin hollow ...} (owner, 2026-11-06): a Hollow on the live server, reached only on purpose by an
 * admin. It sits under {@code /dungeon admin}, so it carries that node's operator check. {@code open} builds the cave in
 * the dungeon dimension and stands nothing in the world, so no player can find or walk into it. {@code enter} takes a
 * player in, {@code close} ends it.
 *
 * <p>The spot only says where a closing Hollow leaves what it swept off its floor. {@code /dungeon admin wild list} shows
 * every open one, and one nobody closes collapses at the end of its lifespan like any lodestone.
 */
final class HollowCommands {

    private HollowCommands() {}

    static void register(LiteralArgumentBuilder<CommandSourceStack> admin) {
        admin.then(Commands.literal("hollow")
                .then(Commands.literal("open")
                        .executes(ctx -> open(ctx.getSource(), 0, null))
                        .then(Commands.argument("level", IntegerArgumentType.integer(1, 1000))
                                .executes(ctx -> open(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "level"), null))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> open(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "level"),
                                                BlockPosArgument.getBlockPos(ctx, "pos"))))))
                .then(Commands.literal("enter")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> enter(ctx.getSource(), StringArgumentType.getString(ctx, "id"),
                                        ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> enter(ctx.getSource(), StringArgumentType.getString(ctx, "id"),
                                                EntityArgument.getPlayer(ctx, "player"))))))
                .then(Commands.literal("close")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> close(ctx.getSource(), StringArgumentType.getString(ctx, "id"))))));
    }

    /** {@code levelOverride} 0 means by distance from spawn, and no {@code pos} means where the command runs. */
    private static int open(CommandSourceStack source, int levelOverride, BlockPos pos) {
        MinecraftServer server = source.getServer();
        WildState state = WildStore.state();
        ServerLevel here = source.getLevel();
        if (state == null) {
            return fail(source, "Wild mode is off.");
        }
        if (DungeonWorldRules.inDungeon(here)) {
            return fail(source, "Choose a spot outside a dungeon.");
        }
        WildDungeons.Offering offering = WildDungeons.hollow();
        ServerLevel dungeon = server.getLevel(PocketDungeonsMod.DUNGEON_LEVEL);
        if (offering == null || dungeon == null) {
            return fail(source, "No Hollow offering, or no dungeon dimension.");
        }
        String full = WildRun.refuseNewRecord();
        if (full != null) {
            return fail(source, full);
        }
        BlockPos spot = pos != null ? pos : BlockPos.containing(source.getPosition());
        double distance = Math.sqrt(spot.distSqr(server.overworld().getRespawnData().pos()));
        int level = levelOverride > 0 ? levelOverride : WildLevel.of(distance, offering.maxLevel());
        WildState.Lodestone opened = HollowRun.openForAdmin(server, dungeon, state, offering,
                WildLodestones.dimensionKey(here), spot, level);
        if (opened == null) {
            return fail(source, "The Hollow did not build: " + WildRun.lastRefusal() + ". See the log.");
        }
        source.sendSuccess(() -> Component.literal("Opened Hollow " + opened.id + " at level " + level
                + ". Nothing stands in the world. /dungeon admin hollow enter " + opened.id + " [player]"), true);
        return 1;
    }

    private static int enter(CommandSourceStack source, String id, ServerPlayer player) {
        WildState.Lodestone lodestone = adminHollow(id);
        if (lodestone == null) {
            return fail(source, "No open Hollow " + id + ".");
        }
        Component stopped = WildRun.bringIn(player, lodestone);
        if (stopped != null) {
            source.sendFailure(stopped);
            return 0;
        }
        source.sendSuccess(() -> Component.literal(player.getName().getString() + " is in Hollow " + id + "."), true);
        return 1;
    }

    /** Sends anyone inside home, sweeps loose items to chests at the spot, clears the cave and forgets it. */
    private static int close(CommandSourceStack source, String id) {
        WildState.Lodestone lodestone = adminHollow(id);
        if (lodestone == null) {
            return fail(source, "No open Hollow " + id + ".");
        }
        WildCollapse.collapse(source.getServer(), lodestone);
        int chests = lodestone.lostAndFound.size();
        source.sendSuccess(() -> Component.literal("Closed Hollow " + id + ". "
                + (chests == 0 ? "Nothing was left behind." : chests + " lost and found chest(s) at the spot; see wild list.")),
                true);
        return 1;
    }

    private static WildState.Lodestone adminHollow(String id) {
        WildState state = WildStore.state();
        WildState.Lodestone lodestone = state == null ? null : state.get(id);
        return lodestone != null && lodestone.adminOnly ? lodestone : null;
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message).withStyle(ChatFormatting.RED));
        return 0;
    }
}
