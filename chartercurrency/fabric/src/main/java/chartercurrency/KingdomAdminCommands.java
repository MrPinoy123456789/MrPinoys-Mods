package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.CoinInput;
import chartercurrency.core.Currency;
import chartercurrency.core.CurrencyRegistry;
import chartercurrency.core.Denomination;
import chartercurrency.core.KingdomNames;
import chartercurrency.core.ManualKingdomSource;
import chartercurrency.core.Wallet;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Optional;
import java.util.UUID;

/**
 * The op-level commands for kingdoms (manual stand-in), Mint sites and treasuries.
 * Registered under the same {@code /chartercurrency} root as the fork's admin commands;
 * Brigadier merges the two registrations.
 *
 * <p>Every action is logged with the operator's name.
 */
final class KingdomAdminCommands {

    private final Services s;
    private final TreasuryCommands treasuryCommands;

    KingdomAdminCommands(Services services, TreasuryCommands treasuryCommands) {
        this.s = services;
        this.treasuryCommands = treasuryCommands;
    }

    void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chartercurrency")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("kingdom")
                        .then(Commands.literal("list").executes(this::kingdomList))
                        .then(Commands.literal("set")
                                .then(player().then(Commands.argument("kingdom", StringArgumentType.string())
                                        .suggests(kingdomsAndNone())
                                        .executes(this::kingdomSet))))
                        .then(Commands.literal("lord")
                                .then(Commands.argument("kingdom", StringArgumentType.string())
                                        .suggests(kingdoms())
                                        .then(player().executes(this::kingdomLord))))
                        .then(Commands.literal("create")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(ctx -> kingdomCreate(ctx, null))
                                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                                .executes(ctx -> kingdomCreate(ctx, "name")))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        // The stand-in's own ids, a bare word; only offered when kingdoms are manual.
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                                s.kingdoms.manualActive() ? s.kingdoms.manual().kingdomIds()
                                                        : java.util.List.<String>of(), b))
                                        .executes(this::kingdomRemove))))
                .then(Commands.literal("money").then(player().executes(this::money)))
                .then(Commands.literal("fine")
                        .then(player().then(Commands.argument("sovereigns", LongArgumentType.longArg(1))
                                .executes(ctx -> fine(ctx, false))
                                .then(Commands.argument("kingdom", StringArgumentType.string()).suggests(kingdoms())
                                        .executes(ctx -> fine(ctx, true))))))
                .then(Commands.literal("mint")
                        .then(Commands.literal("bind").executes(ctx -> mintSite(ctx, true))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> mintAt(ctx, true))))
                        .then(Commands.literal("unbind").executes(ctx -> mintSite(ctx, false))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> mintAt(ctx, false))))
                        .then(Commands.literal("rebind")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(this::mintRebind)))
                        .then(Commands.literal("list").executes(this::mintList)))
                .then(Commands.literal("bank")
                        .then(Commands.literal("give")
                                .executes(ctx -> bankGive(ctx, null))
                                .then(player().executes(ctx -> bankGive(ctx, "player"))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .then(player().executes(this::bankAddAt))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> s.station.removeAt(ctx.getSource().getLevel(),
                                                BlockPosArgument.getBlockPos(ctx, "pos"), ctx.getSource()))))
                        .then(Commands.literal("rebind")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> s.station.rebindAt(ctx.getSource().getLevel(),
                                                BlockPosArgument.getBlockPos(ctx, "pos"), ctx.getSource()))))
                        .then(Commands.literal("list").executes(this::bankList))
                        .then(Commands.literal("forget")
                                .then(Commands.argument("kingdom", StringArgumentType.string()).suggests(kingdoms())
                                        .executes(this::bankForget))))
                .then(Commands.literal("treasury")
                        .then(Commands.literal("add")
                                .then(Commands.argument("kingdom", StringArgumentType.string()).suggests(kingdoms())
                                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                                .executes(ctx -> treasuryAdjust(ctx, true, null))
                                                .then(denominationArg().executes(ctx -> treasuryAdjust(ctx, true, "denomination"))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("kingdom", StringArgumentType.string()).suggests(kingdoms())
                                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                                .executes(ctx -> treasuryAdjust(ctx, false, null))
                                                .then(denominationArg().executes(ctx -> treasuryAdjust(ctx, false, "denomination"))))))
                        .then(treasuryMove("pay", false))
                        .then(treasuryMove("give", true))));
    }

    private com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> treasuryMove(
            String name, boolean physical) {
        return Commands.literal(name)
                .then(Commands.argument("kingdom", StringArgumentType.string()).suggests(kingdoms())
                        .then(player().then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(ctx -> treasuryMove(ctx, physical, null))
                                .then(Commands.argument("denomination", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider
                                                .suggest(s.currencies.denominationWords(), b))
                                        .executes(ctx -> treasuryMove(ctx, physical, "denomination"))))));
    }

    private com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> denominationArg() {
        return Commands.argument("denomination", StringArgumentType.word())
                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(s.currencies.denominationWords(), b));
    }

    /**
     * Typed coin, read as players type it (owner, 2026-11-07): a bare count is whole Sovereigns, a coin word names its
     * own coin ({@code 3200 marks}). Returns Marks, or -1 after telling the operator why not.
     */
    private long typedMarks(CommandContext<CommandSourceStack> ctx, long count, String wordArg) {
        Currency coin = s.coin();
        Denomination named = null;
        if (wordArg != null) {
            Optional<CurrencyRegistry.Word> word = s.currencies.resolveWord(StringArgumentType.getString(ctx, wordArg));
            if (word.isEmpty() || word.get().currency() != coin) {
                ctx.getSource().sendFailure(Messages.bad("Only coin goes in a treasury."));
                return -1;
            }
            named = word.get().denomination();
        }
        long marks = CoinInput.marks(count, coin, named);
        if (marks < 0) ctx.getSource().sendFailure(Messages.bad("That amount is too large."));
        return marks;
    }

    private com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> player() {
        return Commands.argument("player", StringArgumentType.word()).suggests((ctx, builder) -> {
            java.util.List<String> options = new java.util.ArrayList<>(ctx.getSource().getOnlinePlayerNames());
            for (String n : s.names.knownNames()) if (!options.contains(n)) options.add(n);
            return SharedSuggestionProvider.suggest(options, builder);
        });
    }

    /** Kingdom names, quoted where needed; never the org: codes (owner, 2026-11-10). */
    private SuggestionProvider<CommandSourceStack> kingdoms() {
        return KingdomArgs.names(s.kingdoms::source, false);
    }

    private SuggestionProvider<CommandSourceStack> kingdomsAndNone() {
        return KingdomArgs.names(s.kingdoms::source, false, "none");
    }

    /** A kingdom's name for a reply. */
    private String name(String id) {
        return KingdomNames.name(s.kingdoms.source(), id);
    }

    /** A kingdom for a log line: its name with the id in brackets for tracing. */
    private String traced(String id) {
        return KingdomNames.traced(s.kingdoms.source(), id);
    }

    private String op(CommandContext<CommandSourceStack> ctx) {
        return ctx.getSource().getTextName();
    }

    private Optional<UUID> uuidOf(CommandContext<CommandSourceStack> ctx, String arg) {
        String name = StringArgumentType.getString(ctx, arg);
        ServerPlayer online = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
        Optional<UUID> id = online != null ? Optional.of(online.getUUID()) : s.names.resolve(name);
        if (id.isEmpty()) {
            ctx.getSource().sendFailure(Messages.bad("No player named '" + name
                    + "' has been seen on this server."));
        }
        return id;
    }

    private boolean manualOnly(CommandSourceStack source) {
        if (s.kingdoms.manualActive()) return true;
        source.sendFailure(Messages.bad("Kingdoms come from Charter here. Edit them in Charter."));
        return false;
    }

    // ---- kingdom ------------------------------------------------------------

    private int kingdomList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        var src = s.kingdoms.source();
        source.sendSuccess(Messages::rule, false);
        source.sendSuccess(() -> Messages.title("KINGDOMS (" + s.kingdoms.activeName() + ")"), false);
        if (src.kingdomIds().isEmpty()) {
            source.sendSuccess(() -> Messages.body("None yet. /chartercurrency kingdom create <id> [name]"), false);
        }
        for (String id : src.kingdomIds()) {
            var lords = src.lordsOf(id);
            String lord = lords.isEmpty() ? "vacant" : String.join(" and ", lords.stream().map(s.names::nameOf).toList());
            String members = s.kingdoms.manualActive()
                    ? String.valueOf(s.kingdoms.manual().memberCount(id)) : "n/a";
            String label = s.kingdoms.manualActive() ? name(id) + " (" + id + ")" : name(id);
            source.sendSuccess(() -> Messages.body(label + "  Lord: " + lord
                    + "  members: " + members + "  treasury: " + s.coin().describe(s.treasury.balance(id))), false);
        }
        source.sendSuccess(Messages::rule, false);
        return 1;
    }

    private int kingdomSet(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!manualOnly(source)) return 0;
        Optional<UUID> id = uuidOf(ctx, "player");
        if (id.isEmpty()) return 0;
        String kingdom = StringArgumentType.getString(ctx, "kingdom");
        String target = kingdom.equalsIgnoreCase("none") ? null
                : KingdomNames.resolve(s.kingdoms.manual(), kingdom, false).orElse(kingdom);
        if (!s.kingdoms.manual().setMember(id.get(), target)) {
            source.sendFailure(Messages.bad("No kingdom called '" + kingdom + "'."));
            return 0;
        }
        String who = s.names.nameOf(id.get());
        source.sendSuccess(() -> Messages.good(who + " is now "
                + (target == null ? "in no kingdom." : "in " + s.kingdoms.manual().displayName(target) + ".")), true);
        s.log.admin(op(ctx) + " set " + who + " to kingdom " + (target == null ? "none" : traced(target)));
        return 1;
    }

    private int kingdomLord(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!manualOnly(source)) return 0;
        Optional<UUID> id = uuidOf(ctx, "player");
        if (id.isEmpty()) return 0;
        String typed = StringArgumentType.getString(ctx, "kingdom");
        String kingdom = KingdomNames.resolve(s.kingdoms.manual(), typed, false).orElse(typed);
        if (!s.kingdoms.manual().setLord(kingdom, id.get())) {
            source.sendFailure(Messages.bad("No kingdom called '" + typed + "'."));
            return 0;
        }
        String who = s.names.nameOf(id.get());
        source.sendSuccess(() -> Messages.good(who + " is now Lord of "
                + s.kingdoms.manual().displayName(kingdom) + "."), true);
        s.log.admin(op(ctx) + " made " + who + " Lord of " + traced(kingdom));
        return 1;
    }

    private int kingdomCreate(CommandContext<CommandSourceStack> ctx, String nameArg) {
        CommandSourceStack source = ctx.getSource();
        if (!manualOnly(source)) return 0;
        String id = StringArgumentType.getString(ctx, "id");
        String name = nameArg == null ? id : StringArgumentType.getString(ctx, nameArg);
        if (!s.kingdoms.manual().create(id, name)) {
            source.sendFailure(Messages.bad("A kingdom with that id already exists."));
            return 0;
        }
        source.sendSuccess(() -> Messages.good("Created kingdom " + name + " (" + id.toLowerCase() + ")."), true);
        s.log.admin(op(ctx) + " created kingdom " + id);
        return 1;
    }

    private int kingdomRemove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!manualOnly(source)) return 0;
        String id = StringArgumentType.getString(ctx, "id");
        if (!s.kingdoms.manual().remove(id)) {
            source.sendFailure(Messages.bad("No kingdom called '" + id + "'."));
            return 0;
        }
        source.sendSuccess(() -> Messages.good("Removed kingdom " + id + ". Its treasury balance is kept."), true);
        s.log.admin(op(ctx) + " removed kingdom " + id);
        return 1;
    }

    // ---- mint sites ---------------------------------------------------------

    private int mintSite(CommandContext<CommandSourceStack> ctx, boolean bind) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HitResult hit = player.pick(player.blockInteractionRange(), 1.0f, false);
        if (!(hit instanceof BlockHitResult block)) {
            ctx.getSource().sendFailure(Messages.bad("Look at a smithing table."));
            return 0;
        }
        BlockPos pos = block.getBlockPos();
        if (!player.level().getBlockState(pos).is(Blocks.SMITHING_TABLE)) {
            ctx.getSource().sendFailure(Messages.bad("That is not a smithing table."));
            return 0;
        }
        boolean changed = bind ? s.sites.bind(player.level(), pos) : s.sites.unbind(player.level(), pos);
        if (!changed) {
            ctx.getSource().sendFailure(Messages.bad(bind ? "That table is already a Mint."
                    : "That table is not a Mint."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good((bind ? "Bound" : "Unbound") + " the Mint at "
                + pos.getX() + " " + pos.getY() + " " + pos.getZ() + "."), true);
        s.log.admin(op(ctx) + (bind ? " bound" : " unbound") + " a Mint at " + MintSites.key(player.level(), pos));
        return 1;
    }

    /**
     * {@code mint bind <pos>} and {@code unbind <pos>}: the block at a position in the source's dimension, whatever it
     * is, placing nothing. For another mod's Mint block, run from the console with {@code execute in <dim>}. A block
     * bound this way is a Mint only while that same block stands.
     */
    private int mintAt(CommandContext<CommandSourceStack> ctx, boolean bind) {
        net.minecraft.server.level.ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        if (bind && level.getBlockState(pos).isAir()) {
            ctx.getSource().sendFailure(Messages.bad("Nothing stands at " + at + "."));
            return 0;
        }
        boolean changed = bind ? s.sites.bindBlock(level, pos, MintSites.blockId(level.getBlockState(pos)))
                : s.sites.unbind(level, pos);
        if (!changed) {
            ctx.getSource().sendFailure(Messages.bad(bind ? "The block at " + at + " is a Mint already."
                    : "There is no Mint at " + at + "."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good((bind ? "Bound" : "Unbound") + " the Mint at " + at + "."), true);
        s.log.admin(op(ctx) + (bind ? " bound" : " unbound") + " a Mint at " + MintSites.key(level, pos));
        return 1;
    }

    /**
     * {@code mint rebind <pos>}: another mod swapped a Mint's block in place. A bound Mint keeps its site and takes
     * the block standing there now; a smithing table in a Bank's chunk (a Mint with no site) is bound on it, so the
     * swapped block stays a Mint. Anything else is refused.
     */
    private int mintRebind(CommandContext<CommandSourceStack> ctx) {
        net.minecraft.server.level.ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            ctx.getSource().sendFailure(Messages.bad("Nothing stands at " + at + "."));
            return 0;
        }
        String id = MintSites.blockId(state);
        String recorded = state.is(Blocks.SMITHING_TABLE) ? null : id;
        boolean done = s.sites.rebind(level, pos, recorded);
        if (!done && s.banks != null && s.banks.inChunkOf(level, pos)) {
            done = recorded == null ? s.sites.bind(level, pos) : s.sites.bindBlock(level, pos, recorded);
        }
        if (!done) {
            ctx.getSource().sendFailure(Messages.bad("There is no Mint at " + at + "."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good("The Mint at " + at + " is now " + id + "."), true);
        s.log.admin(op(ctx) + " rebound the Mint at " + MintSites.key(level, pos) + " to " + id);
        return 1;
    }

    private int bankAddAt(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "player");
        // A name, or a UUID (safe for any name a Floodgate prefix makes).
        ServerPlayer placer = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
        if (placer == null) {
            try {
                placer = ctx.getSource().getServer().getPlayerList().getPlayer(UUID.fromString(name));
            } catch (IllegalArgumentException notAUuid) {
                placer = null;
            }
        }
        if (placer == null) {
            ctx.getSource().sendFailure(Messages.bad(name + " is not online."));
            return 0;
        }
        return s.station.addAt(ctx.getSource().getLevel(), BlockPosArgument.getBlockPos(ctx, "pos"), placer, ctx.getSource());
    }

    private int mintList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        var sites = s.sites.list();
        source.sendSuccess(() -> Messages.title("MINTS (" + sites.size() + ")"), false);
        for (String site : sites) source.sendSuccess(() -> Messages.body("  " + site), false);
        return 1;
    }

    // ---- banks ----------------------------------------------------------------

    /** {@code money <player>}: what they hold and what they have struck today, for an operator checking on them. */
    private int money(CommandContext<CommandSourceStack> ctx) {
        Optional<UUID> id = uuidOf(ctx, "player");
        if (id.isEmpty()) return 0;
        for (chartercurrency.core.Currency currency : s.currencies.all()) {
            long balance = s.economy.getBalance(id.get(), currency);
            ctx.getSource().sendSuccess(() -> Messages.balanceLine(currency, balance), false);
        }
        long ingots = s.mint.state(id.get(), s.settings.today()).ingotsToday;
        long cap = s.settings.mint.softCapIngots();
        ctx.getSource().sendSuccess(() -> Messages.body("Struck today: " + ingots + " ingots (" + cap + " at full rate)."), false);
        return 1;
    }

    private int bankGive(CommandContext<CommandSourceStack> ctx, String arg) throws CommandSyntaxException {
        ServerPlayer target;
        if (arg == null) {
            target = ctx.getSource().getPlayerOrException();
        } else {
            String name = StringArgumentType.getString(ctx, arg);
            target = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
            if (target == null) {
                ctx.getSource().sendFailure(Messages.bad(name + " is not online."));
                return 0;
            }
        }
        ItemBank.give(target, BankStation.item(), 1);
        String who = target.getName().getString();
        ctx.getSource().sendSuccess(() -> Messages.good("Gave a Bank to " + who + "."), true);
        s.log.admin(op(ctx) + " gave a Bank to " + who);
        return 1;
    }

    private int bankList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        var banks = s.banks.snapshot();
        source.sendSuccess(() -> Messages.title("BANKS (" + banks.size() + ")"), false);
        banks.forEach((site, kingdom) -> source.sendSuccess(() -> Messages.body("  "
                + (kingdom.isEmpty() ? "nobody's" : name(kingdom))
                + ": " + BankStation.coordinates(site)), false));
        return 1;
    }

    /** Frees a kingdom's Bank slot when its Bank is gone in a way the server never saw. */
    private int bankForget(CommandContext<CommandSourceStack> ctx) {
        Optional<String> org = orgArg(ctx);
        if (org.isEmpty()) return 0;
        Optional<String> site = s.banks.siteOf(org.get());
        if (site.isEmpty() || !s.banks.remove(site.get())) {
            ctx.getSource().sendFailure(Messages.bad(name(org.get()) + " has no Bank."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good("Forgot " + name(org.get())
                + "'s Bank at " + BankStation.coordinates(site.get()) + ". The vault block, if any, is now plain."), true);
        s.log.admin(op(ctx) + " forgot " + traced(org.get()) + "'s Bank at " + site.get());
        return 1;
    }

    // ---- treasury -----------------------------------------------------------

    private Optional<String> orgArg(CommandContext<CommandSourceStack> ctx) {
        String typed = StringArgumentType.getString(ctx, "kingdom");
        Optional<String> id = KingdomNames.resolve(s.kingdoms.source(), typed, false);
        if (id.isEmpty()) ctx.getSource().sendFailure(Messages.bad("No kingdom called '" + typed + "'."));
        return id;
    }

    private int treasuryAdjust(CommandContext<CommandSourceStack> ctx, boolean add, String wordArg) {
        CommandSourceStack source = ctx.getSource();
        Optional<String> org = orgArg(ctx);
        if (org.isEmpty()) return 0;
        long amount = typedMarks(ctx, LongArgumentType.getLong(ctx, "amount"), wordArg);
        if (amount < 0) return 0;
        boolean ok = add
                ? s.treasury.credit(org.get(), amount, "admin_add", op(ctx), "")
                : s.treasury.charge(org.get(), amount, "admin_remove", op(ctx), "");
        if (!ok) {
            source.sendFailure(Messages.bad(add ? "That would exceed the maximum balance."
                    : "The treasury holds only " + s.coin().describe(s.treasury.balance(org.get())) + "."));
            return 0;
        }
        source.sendSuccess(() -> Messages.good((add ? "Added " : "Removed ")
                + s.coin().describe(amount) + (add ? " to " : " from ") + name(org.get())
                + ". Balance " + s.coin().describe(s.treasury.balance(org.get())) + "."), true);
        s.log.admin(op(ctx) + (add ? " added " : " removed ") + amount + " Marks "
                + (add ? "to" : "from") + " the " + traced(org.get()) + " treasury",
                Analytics.Event.of(Analytics.TREASURY_ADMIN).kingdom(org.get()).currency(Analytics.COIN)
                        .amount(amount).balanceAfter(s.treasury.balance(org.get()))
                        .put("delta", add ? amount : -amount).put("by", op(ctx)));
        return 1;
    }

    /** {@code pay}: into the player's bank. {@code give}: as physical coin. */
    private int treasuryMove(CommandContext<CommandSourceStack> ctx, boolean physical, String wordArg) {
        CommandSourceStack source = ctx.getSource();
        Currency coin = s.coin();
        Optional<String> org = orgArg(ctx);
        if (org.isEmpty()) return 0;
        Optional<UUID> target = uuidOf(ctx, "player");
        if (target.isEmpty()) return 0;

        long marks = typedMarks(ctx, LongArgumentType.getLong(ctx, "amount"), wordArg);
        if (marks < 0) return 0;
        String who = s.names.nameOf(target.get());

        if (!physical) {
            if (s.treasury.balance(org.get()) < marks) {
                source.sendFailure(Messages.bad("The treasury holds only "
                        + coin.describe(s.treasury.balance(org.get())) + "."));
                return 0;
            }
            if (!s.treasury.charge(org.get(), marks, "pay", op(ctx), "to " + who)) return 0;
            if (!s.economy.deposit(target.get(), coin, marks).ok()) {
                s.treasury.credit(org.get(), marks, "refund", op(ctx), "pay to " + who + " failed");
                source.sendFailure(Messages.bad("Could not credit " + who + ". Nothing was changed."));
                return 0;
            }
            source.sendSuccess(() -> Messages.good("Paid " + coin.describe(marks) + " from " + name(org.get())
                    + " to " + who + "'s bank."), true);
            ServerPlayer online = source.getServer().getPlayerList().getPlayer(target.get());
            if (online != null) {
                online.sendSystemMessage(Messages.good("Received ").append(Messages.priced(coin, marks))
                        .append(Messages.good(" from the " + name(org.get()) + " treasury.")));
            }
            s.log.admin(op(ctx) + " paid " + marks + " Marks from the " + traced(org.get()) + " treasury to " + who,
                    Analytics.Event.of(Analytics.TREASURY_PAY).player(target.get(), who).kingdom(org.get())
                            .currency(Analytics.COIN).amount(marks).balanceAfter(s.treasury.balance(org.get()))
                            .put("to", "bank").put("playerBalanceAfter", s.economy.getBalance(target.get(), coin))
                            .put("by", op(ctx)));
            return 1;
        }

        ServerPlayer online = source.getServer().getPlayerList().getPlayer(target.get());
        if (online == null) {
            source.sendFailure(Messages.bad(who + " must be online to be handed coin. Use pay for their bank."));
            return 0;
        }
        int[] faces = coin.faceValues();
        // The value is handed over in the fewest coins, whichever coin the amount was typed in.
        int[] needed = Wallet.makeChange(marks, faces);
        if (s.treasury.balance(org.get()) < marks) {
            source.sendFailure(Messages.bad("The treasury holds only "
                    + coin.describe(s.treasury.balance(org.get())) + "."));
            return 0;
        }
        if (!CoinOps.fits(online, coin, needed)) {
            source.sendFailure(Messages.bad(who + "'s inventory cannot hold " + coin.describe(marks)
                    + ". Nothing was changed."));
            return 0;
        }
        if (!s.treasury.charge(org.get(), marks, "give", op(ctx), "to " + who)) return 0;
        if (!s.saved("treasury give", target.get())) {
            s.treasury.credit(org.get(), marks, "undo", op(ctx), "give not saved");
            source.sendFailure(Messages.bad(Services.NOT_SAVED));
            return 0;
        }
        CoinOps.give(online, coin, needed);
        online.sendSystemMessage(Messages.good("Received ").append(Messages.priced(coin, marks))
                .append(Messages.good(" from the " + name(org.get()) + " treasury.")));
        source.sendSuccess(() -> Messages.good("Handed " + coin.describe(marks) + " from " + name(org.get())
                + " to " + who + "."), true);
        s.log.admin(op(ctx) + " gave " + marks + " Marks of coin from the " + traced(org.get()) + " treasury to " + who,
                Analytics.Event.of(Analytics.TREASURY_GIVE).player(target.get(), who).kingdom(org.get())
                        .currency(Analytics.COIN).amount(marks).balanceAfter(s.treasury.balance(org.get()))
                        .put("to", "inventory").put("by", op(ctx)));
        return 1;
    }

    /**
     * {@code /chartercurrency fine <player> <Sovereigns> [kingdom]}: takes whole Sovereigns from the player's bank, all or
     * nothing, and pays them into the named kingdom's treasury, or destroys them when no kingdom is named. The player is
     * told if online, and the operator's name goes in the log.
     */
    private int fine(CommandContext<CommandSourceStack> ctx, boolean toKingdom) {
        CommandSourceStack source = ctx.getSource();
        Currency coin = s.coin();
        Optional<UUID> target = uuidOf(ctx, "player");
        if (target.isEmpty()) return 0;
        Optional<String> org = toKingdom ? orgArg(ctx) : Optional.empty();
        if (toKingdom && org.isEmpty()) return 0;
        long marks = CoinInput.marks(LongArgumentType.getLong(ctx, "sovereigns"), coin, null);
        if (marks < 0) {
            source.sendFailure(Messages.bad("That amount is too large."));
            return 0;
        }
        String who = s.names.nameOf(target.get());
        long has = s.economy.getBalance(target.get(), coin);
        if (has < marks) {
            source.sendFailure(Messages.bad(who + " has only " + coin.describe(has) + " in the bank. Nothing was taken."));
            return 0;
        }
        if (!s.economy.withdraw(target.get(), coin, marks).ok()) {
            source.sendFailure(Messages.bad("Could not take the fine from " + who + ". Nothing was changed."));
            return 0;
        }
        if (org.isPresent() && !s.treasury.credit(org.get(), marks, "fine", op(ctx), "from " + who)) {
            s.economy.deposit(target.get(), coin, marks);
            source.sendFailure(Messages.bad("The " + name(org.get()) + " treasury could not take it. " + who + " was refunded."));
            return 0;
        }
        String where = org.map(o -> " to " + name(o)).orElse("");
        source.sendSuccess(() -> Messages.good("Fined " + who + " " + coin.describe(marks) + where + ". "
                + who + " has " + coin.describe(s.economy.getBalance(target.get(), coin)) + " left."), true);
        ServerPlayer online = source.getServer().getPlayerList().getPlayer(target.get());
        if (online != null) {
            online.sendSystemMessage(Messages.bad("You were fined ").append(Messages.priced(coin, marks))
                    .append(Messages.bad(org.isPresent() ? ", paid to " + name(org.get()) + "." : ".")));
        }
        s.log.admin(op(ctx) + " fined " + who + " " + marks + " Marks" + org.map(o -> " to the " + traced(o) + " treasury").orElse(""),
                Analytics.Event.of(Analytics.ADMIN_BALANCE).player(target.get(), who).currency(Analytics.COIN)
                        .amount(marks).balanceAfter(s.economy.getBalance(target.get(), coin))
                        .put("op", "fine").put("delta", -marks).put("to", org.orElse("destroyed")).put("by", op(ctx)));
        return 1;
    }
}
