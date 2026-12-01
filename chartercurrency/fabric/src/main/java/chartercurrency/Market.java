package chartercurrency;

import chartercurrency.core.MarketBook;
import chartercurrency.core.TxResult;
import chartercurrency.core.Wallet;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Player shops (owner, 2026-11-30). A plot is bought in {@code /shop} (the listing runs {@code market admin grant
 * %player%}); it is one chunk in the void dimension {@code chartercurrency:market}, built with a floor and an exit.
 * The owner decorates it and makes chest shops: a wall sign on a chest or barrel with {@code [shop]}, a price in
 * Sovereigns and a count, then a right click. Visitors buy by clicking the sign twice; the price moves bank to bank,
 * the items come out of the chest. {@code /market} lists every item for sale in a chest window, which Bedrock sees
 * through Geyser, and a click takes the player to that shop.
 *
 * <p>Nobody is hurt, killed or robbed in the market: no damage of any kind, a fall into the void puts the player back
 * on a plot, visitors cannot open containers, break, place or touch entities, and only the plot's owner builds, inside
 * its 16 by 16 columns and 32 blocks of height. The exit (a button on a lodestone) and {@code /market leave} send a
 * player back where they came from. Getting in uses the same limits as {@code /tpa}: not in a fight or a duel, not a
 * prisoner, bonded, held or captured (Charter's own checks), and only from the vanilla worlds.
 */
public final class Market {

    static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,
            Identifier.parse("chartercurrency:market"));
    /** A player hit by a mob or a player this recently is in a fight. */
    static final int HURT_TICKS = 100;
    static final int CONFIRM_TICKS = 100;
    static final int STOCK_TICKS = 200;

    private final Services s;
    private final MarketBook book;
    private final Runnable save;
    /** A buyer's first click on a shop, waiting for the second: the sign, what it asked, and the tick it expires. */
    private final Map<UUID, Pending> pending = new HashMap<>();
    /** Each player's last shop click; a held button repeats clicks, and those never count as the second. */
    private final Map<UUID, Long> lastClick = new HashMap<>();
    private final Map<String, ItemStack> items = new HashMap<>();
    /** Clicks closer together than this are one held press. */
    static final int HELD_TICKS = 8;

    private record Pending(BlockPos sign, String item, int count, long price, long until) {}

    /** The /tpa wait (review 2026-11-30): stand still this long to go in, then wait the cooldown to go in again. */
    static final int WARMUP_TICKS = 100;
    static final int COOLDOWN_TICKS = 600;
    private final Map<UUID, Warmup> warmups = new HashMap<>();
    private final Map<UUID, Long> lastEntry = new HashMap<>();
    /** Players this class is moving into the market right now; anyone else who arrives is sent out. */
    private final java.util.Set<UUID> entering = new java.util.HashSet<>();

    private record Warmup(MarketBook.Plot plot, BlockPos stand, float yaw, Vec3 from, long done) {}

    Market(Services services, MarketBook book, Runnable save) {
        this.s = services;
        this.book = book;
        this.save = save;
    }

    MarketBook book() {
        return book;
    }

    /**
     * Gametests only: the gametest server has no data pack dimensions, so a test lends a level and the market is
     * that level's space from {@link #TEST_MIN_Y} up, well above anything the other tests build.
     */
    static volatile ServerLevel testLevel;
    static final int TEST_MIN_Y = MarketBook.FLOOR_Y - 30;

    static ServerLevel level(MinecraftServer server) {
        ServerLevel test = testLevel;
        if (test != null) return test;
        return server == null ? null : server.getLevel(KEY);
    }

    static boolean inMarket(Level level, BlockPos pos) {
        if (level == null) return false;
        if (level.dimension() == KEY) return true;
        return level == testLevel && pos != null && pos.getY() >= TEST_MIN_Y;
    }

    static boolean inMarket(Entity entity) {
        return inMarket(entity.level(), entity.blockPosition());
    }

    private static boolean staff(Player player) {
        return player instanceof ServerPlayer sp
                && Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(sp.createCommandSourceStack());
    }

    private static void say(ServerPlayer player, String text, ChatFormatting colour) {
        player.sendSystemMessage(Component.literal(text).withStyle(colour));
    }

    private static void hint(ServerPlayer player, String text) {
        player.sendOverlayMessage(Component.literal(text).withStyle(ChatFormatting.GRAY));
    }

    // ---- wiring ---------------------------------------------------------------------------------------------------

    void register() {
        // No damage of any kind in the market (a /kill by staff still works).
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer sp && warmups.remove(sp.getUUID()) != null) {
                hint(sp, "Hurt. The market can wait.");
            }
            return !inMarket(entity) || source.is(DamageTypes.GENERIC_KILL);
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) ->
                !inMarket(entity) || source.is(DamageTypes.GENERIC_KILL));
        // Nothing that blows up or flies between plots.
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (inMarket(entity) && (entity instanceof WitherBoss || entity instanceof EnderDragon
                    || entity instanceof PrimedTnt || entity instanceof net.minecraft.world.entity.boss.enderdragon.EndCrystal
                    || entity instanceof net.minecraft.world.entity.vehicle.minecart.MinecartTNT
                    || entity instanceof net.minecraft.world.entity.monster.Enemy)) {
                entity.discard();
            }
            // No ender pearl rests in the market (review H1): a pearl kept in a stasis chamber would pull its owner in
            // from anywhere, past every check. Pearls are not thrown here either.
            if (inMarket(entity) && entity instanceof net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl) {
                entity.discard();
            }
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> mayBreak(level, player, pos));
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
            if (inMarket(level, pos)) broken((ServerLevel) level, pos);
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            if (!inMarket(level, hit.getBlockPos())) {
                // Only a sign that says [shop] with the brackets: a plain "Shop" sign at a store or spawn stays quiet.
                if (hand == InteractionHand.MAIN_HAND && shopWordSign(level, hit.getBlockPos()) != null
                        && MarketBook.SIGN_WORD.equals(firstLine(level, hit.getBlockPos()))) {
                    hint(sp, book.plotOf(sp.getUUID()) == null ? "Shop signs work on a Shop Plot. Get one in /shop."
                            : "Shop signs work on your plot. /market home");
                }
                return InteractionResult.PASS;
            }
            return useBlock(sp, (ServerLevel) level, hand, hit.getBlockPos());
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!inMarket(player) || !(player instanceof ServerPlayer sp) || staff(sp)) return InteractionResult.PASS;
            ItemStack held = sp.getItemInHand(hand);
            var item = held.getItem();
            // Nothing shot or thrown: an arrow crosses the gap to a neighbour's frames, a pearl is a way in. Rockets fly elytra.
            if ((item instanceof net.minecraft.world.item.ProjectileWeaponItem || item instanceof net.minecraft.world.item.TridentItem
                    || item instanceof net.minecraft.world.item.ProjectileItem || item instanceof net.minecraft.world.item.EnderpearlItem)
                    && !(item instanceof net.minecraft.world.item.FireworkRocketItem)) {
                hint(sp, "Nothing thrown or shot in the market.");
                return InteractionResult.FAIL;
            }
            if ((held.getItem() instanceof BucketItem || held.getItem() instanceof SpawnEggItem)
                    && !ownsHere(sp, sp.blockPosition())) {
                hint(sp, "Only in your own plot.");
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        // Left the market some other way (a staff teleport, a portal): the stored way back is dropped, so a later
        // /market leave is never a free teleport.
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> {
            if (from.dimension() == KEY && to.dimension() != KEY) book.takeBack(player.getUUID());
            // Into the market any way but ours (a pearl, another mod's teleport): sent out again. Staff may come.
            if (to.dimension() == KEY && from.dimension() != KEY && !entering.contains(player.getUUID()) && !staff(player)) {
                to.getServer().execute(() -> {
                    if (!player.isRemoved() && player.level().dimension() == KEY) bounce(player);
                });
            }
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.getPlayer().getUUID();
            pending.remove(id);
            lastClick.remove(id);
            warmups.remove(id);
            lastOutside.remove(id);
        });
        // First, ahead of every other mod's listener (review M-c): in the market nobody leads, captures or arrests by
        // hand, whatever order the mods registered in.
        Identifier first = Identifier.parse("chartercurrency:market_first");
        UseEntityCallback.EVENT.addPhaseOrdering(first, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        AttackEntityCallback.EVENT.addPhaseOrdering(first, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(first, (player, level, hand, entity, hit) -> entityRule(player, level, entity));
        AttackEntityCallback.EVENT.register(first, (player, level, hand, entity, hit) -> entityRule(player, level, entity));
    }

    /** Where each online player last stood outside the market, at the end of the last tick. */
    private final Map<UUID, MarketBook.Back> lastOutside = new HashMap<>();

    /**
     * Someone who reached the market another way goes back where they stood a moment before, never to spawn, so
     * arriving is never an escape. With no such place (it cannot normally happen) they are held here and logged.
     */
    void bounce(ServerPlayer player) {
        MarketBook.Back was = lastOutside.get(player.getUUID());
        MinecraftServer server = player.level().getServer();
        ServerLevel to = was == null ? null
                : server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(was.dimension)));
        if (to == null) {
            CharterCurrencyMod.LOG.warn("{} reached the market without /market and has no place to go back to; held",
                    player.getName().getString());
            hint(player, "Use /market to come in.");
            return;
        }
        say(player, "Use /market to come in.", ChatFormatting.GRAY);
        player.teleport(new TeleportTransition(to, new Vec3(was.x, was.y, was.z), Vec3.ZERO, was.yaw, 0f,
                TeleportTransition.DO_NOTHING));
    }

    /** Remembers where a player outside the market stands. Every tick, one small update per player. */
    void noteOutside(ServerPlayer p) {
        MarketBook.Back b = lastOutside.computeIfAbsent(p.getUUID(), k -> new MarketBook.Back());
        b.dimension = p.level().dimension().identifier().toString();
        b.x = p.getX();
        b.y = p.getY();
        b.z = p.getZ();
        b.yaw = p.getYRot();
    }

    private InteractionResult entityRule(Player player, Level level, Entity entity) {
        if (!inMarket(entity) || !(player instanceof ServerPlayer sp) || staff(sp)) return InteractionResult.PASS;
        if (!(entity instanceof Player) && ownsHere(sp, entity.blockPosition())) return InteractionResult.PASS;
        return InteractionResult.FAIL;
    }

    /** True when this player owns the plot whose building space holds {@code pos}. */
    boolean ownsHere(ServerPlayer player, BlockPos pos) {
        MarketBook.Plot plot = book.plotOf(player.getUUID());
        return plot != null && MarketBook.inBuildSpace(plot.slot, pos.getX(), pos.getY(), pos.getZ())
                && !MarketBook.isExit(pos.getX(), pos.getY(), pos.getZ());
    }

    private boolean mayBreak(Level level, Player player, BlockPos pos) {
        if (!inMarket(level, pos) || staff(player)) return true;
        if (player instanceof ServerPlayer sp && ownsHere(sp, pos)) return true;
        if (player instanceof ServerPlayer sp) hint(sp, "Not your plot.");
        return false;
    }

    /**
     * From the piston mixin (review M5): a push in the market moves only blocks that start and end inside the
     * piston's own plot, so no piston or flying machine crosses into a neighbour's plot.
     */
    public static boolean pistonAllowed(Level level, BlockPos piston, Direction dir, List<BlockPos> push,
                                        List<BlockPos> destroy) {
        if (!inMarket(level, piston)) return true;
        int slot = MarketBook.slotAt(piston.getX(), piston.getZ());
        for (BlockPos p : push) {
            BlockPos to = p.relative(dir);
            if (!MarketBook.inBuildSpace(slot, p.getX(), p.getY(), p.getZ())
                    || !MarketBook.inBuildSpace(slot, to.getX(), to.getY(), to.getZ())
                    || MarketBook.isExit(p.getX(), p.getY(), p.getZ()) || MarketBook.isExit(to.getX(), to.getY(), to.getZ())) {
                return false;
            }
        }
        for (BlockPos p : destroy) {
            if (!MarketBook.inBuildSpace(slot, p.getX(), p.getY(), p.getZ()) || MarketBook.isExit(p.getX(), p.getY(), p.getZ())) {
                return false;
            }
        }
        return true;
    }

    /** From the dispenser mixin: dispensers do not fire in the market (arrows and fire charges cross the gap). */
    public static boolean dispenserBlocked(Level level, BlockPos pos) {
        return inMarket(level, pos);
    }

    /** From the {@code BlockItem.place} mixin: true when this placement must not happen. */
    public static boolean refusePlace(BlockPlaceContext context) {
        Services at = Services.current;
        Market market = at == null ? null : at.market;
        if (market == null || !inMarket(context.getLevel(), context.getClickedPos()) || !(context.getPlayer() instanceof ServerPlayer sp)) {
            return false;
        }
        if (staff(sp) || market.ownsHere(sp, context.getClickedPos())) return false;
        hint(sp, "Only in your own plot.");
        return true;
    }

    // ---- clicks ---------------------------------------------------------------------------------------------------

    private InteractionResult useBlock(ServerPlayer player, ServerLevel level, InteractionHand hand, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (isExitButton(pos, state)) {
            if (hand == InteractionHand.MAIN_HAND) leave(player);
            return InteractionResult.SUCCESS;
        }
        if (state.getBlock() instanceof WallSignBlock) {
            MarketBook.Shop shop = book.shopAt(pos.getX(), pos.getY(), pos.getZ());
            if (shop != null) {
                if (hand == InteractionHand.MAIN_HAND) clickShop(player, level, pos, shop);
                return InteractionResult.SUCCESS;
            }
        }
        // A sign that says [shop] but is not a shop yet: open it, or say exactly what to fix (owner, 2026-12-01).
        MarketBook.SignAsk ask = shopWordSign(level, pos);
        if (ask != null && level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            if (hand != InteractionHand.MAIN_HAND) return InteractionResult.SUCCESS;
            if (!ownsHere(player, pos)) {
                if (staff(player)) return InteractionResult.PASS;
                hint(player, book.plotOf(player.getUUID()) == null ? "Not your plot. Get a Shop Plot in /shop."
                        : "Not your plot. Shop signs work on yours: /market home");
                return InteractionResult.FAIL;
            }
            if (!(state.getBlock() instanceof WallSignBlock)) {
                say(player, "Use a wall sign on the front of the chest or barrel." + REWRITE, ChatFormatting.RED);
                return InteractionResult.SUCCESS;
            }
            open(player, level, pos, sign, ask);
            return InteractionResult.SUCCESS;
        }
        Block block = state.getBlock();
        // Beds and respawn anchors: this refusal is what stops them here (26.3 ignores the old bed_works keys).
        if ((block instanceof net.minecraft.world.level.block.BedBlock
                || block instanceof net.minecraft.world.level.block.RespawnAnchorBlock) && !staff(player)) {
            hint(player, "Not here.");
            return InteractionResult.FAIL;
        }
        if (staff(player) || ownsHere(player, pos)) return InteractionResult.PASS;
        // Visitors: doors, gates, trapdoors, buttons and levers work. Nothing else: no chests, pots, cake, repeaters.
        // Only empty handed and standing: a sneak click or an item in hand would use the item on the block.
        if ((block instanceof DoorBlock || block instanceof FenceGateBlock || block instanceof TrapDoorBlock
                || block instanceof ButtonBlock || block instanceof LeverBlock)
                && !player.isShiftKeyDown() && player.getItemInHand(hand).isEmpty()) {
            return InteractionResult.PASS;
        }
        if (level.getBlockEntity(pos) != null) hint(player, "Not your shop.");
        return InteractionResult.FAIL;
    }

    /** The sign at {@code pos} if its front reads as a shop sign ([shop] on line 1), else null. Any kind of sign. */
    static MarketBook.SignAsk shopWordSign(Level level, BlockPos pos) {
        if (!(level.getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.SignBlock)) return null;
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) return null;
        SignText front = sign.getText(SignTextSlot.FRONT);
        return MarketBook.readSign(line(front, 0), line(front, 1), line(front, 2));
    }

    /** Line 1 of a sign's front, trimmed and lower case, or null. */
    static String firstLine(Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) return null;
        return line(sign.getText(SignTextSlot.FRONT), 0).trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** After a fix that needs new sign text: the editor stays closed, so the sign is written again. */
    static final String REWRITE = " Break it and write it again.";

    private static String line(SignText text, int i) {
        return text.getMessages(false).get(i).getString();
    }

    private static boolean isExitButton(BlockPos pos, BlockState state) {
        return state.getBlock() instanceof ButtonBlock && MarketBook.isExit(pos.getX(), pos.getY(), pos.getZ())
                && pos.getY() == MarketBook.FLOOR_Y + 2;
    }

    /** The container a wall sign hangs on, or null. */
    static Container chestOf(ServerLevel level, BlockPos sign) {
        BlockState state = level.getBlockState(sign);
        if (!(state.getBlock() instanceof WallSignBlock)) return null;
        Direction facing = state.getValue(WallSignBlock.FACING);
        return HopperBlockEntity.getContainerAt(level, sign.relative(facing.getOpposite()));
    }

    /** The owner turns a written sign into a shop. */
    private void open(ServerPlayer owner, ServerLevel level, BlockPos pos, SignBlockEntity sign, MarketBook.SignAsk ask) {
        Container chest = chestOf(level, pos);
        if (chest == null) {
            say(owner, "Put the sign on the front of a chest or barrel." + REWRITE, ChatFormatting.RED);
            return;
        }
        if (ask.priceMarks() <= 0) {
            say(owner, (ask.problem() == null ? MarketBook.BAD_PRICE : ask.problem()) + REWRITE, ChatFormatting.RED);
            return;
        }
        ItemStack template = ItemStack.EMPTY;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            if (!chest.getItem(i).isEmpty()) {
                template = chest.getItem(i).copyWithCount(1);
                break;
            }
        }
        if (template.isEmpty()) {
            say(owner, "Put what you sell in the chest first.", ChatFormatting.RED);
            return;
        }
        String json = encode(level, template);
        if (json == null || !ItemStack.isSameItemSameComponents(decode(level, json), template)) {
            say(owner, "That item cannot be sold here.", ChatFormatting.RED);
            return;
        }
        MarketBook.Shop shop = new MarketBook.Shop();
        shop.owner = owner.getUUID().toString();
        shop.ownerName = owner.getName().getString();
        shop.x = pos.getX();
        shop.y = pos.getY();
        shop.z = pos.getZ();
        shop.item = json;
        shop.itemName = template.getItemName().getString();
        Component custom = template.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        shop.customName = custom == null ? null : custom.getString();
        shop.count = ask.count();
        shop.priceMarks = ask.priceMarks();
        shop.stock = count(chest, template);
        book.addShop(shop);
        String[] lines = MarketBook.signLines(shop.itemName, shop.count, shop.priceMarks, shop.ownerName);
        List<Component> msgs = List.of(
                Component.literal(lines[0]).withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.BOLD),
                Component.literal(lines[1]), Component.literal(lines[2]).withStyle(ChatFormatting.GOLD),
                Component.literal(lines[3]).withStyle(ChatFormatting.DARK_GRAY));
        sign.setText(new SignText(msgs, msgs, DyeColor.BLACK, false), SignTextSlot.FRONT);
        sign.setWaxed(true);
        sign.setChanged();
        level.sendBlockUpdated(pos, sign.getBlockState(), sign.getBlockState(), Block.UPDATE_ALL);
        say(owner, "Shop open: " + shop.count + " " + shop.itemName + " for " + Wallet.sovereignWords(shop.priceMarks)
                + ". Stock " + shop.stock + ".", ChatFormatting.GREEN);
    }

    private void clickShop(ServerPlayer player, ServerLevel level, BlockPos pos, MarketBook.Shop shop) {
        Container chest = chestOf(level, pos);
        ItemStack template = item(level, shop);
        if (chest == null || template.isEmpty()) {
            book.removeShop(shop.x, shop.y, shop.z);
            hint(player, "This shop is closed.");
            return;
        }
        int stock = count(chest, template);
        book.stock(shop, stock);
        if (player.getUUID().toString().equals(shop.owner)) {
            hint(player, "Stock " + stock + ". Break the sign to close the shop.");
            return;
        }
        if (stock < shop.count) {
            hint(player, "Sold out.");
            return;
        }
        long now = level.getServer().getTickCount();
        Long last = lastClick.put(player.getUUID(), now);
        if (last != null && now - last < HELD_TICKS) return; // a held button, not a second click
        Pending was = pending.get(player.getUUID());
        if (was == null || !was.sign().equals(pos) || now > was.until() || !was.item().equals(shop.item)
                || was.count() != shop.count || was.price() != shop.priceMarks) {
            pending.put(player.getUUID(), new Pending(pos.immutable(), shop.item, shop.count, shop.priceMarks,
                    now + CONFIRM_TICKS));
            player.sendOverlayMessage(Component.literal("Click again: " + shop.count + " " + shop.itemName + " for "
                    + Wallet.sovereignWords(shop.priceMarks)).withStyle(ChatFormatting.YELLOW));
            preview(player, template, shop);
            return;
        }
        pending.remove(player.getUUID());
        buy(player, chest, template, shop);
    }

    /**
     * What a buyer sees on the first click (review M2): the real item, any anvil name in quotes, its enchantments,
     * wear and contents, in chat so Bedrock reads it too. On Java the item name also shows the full tooltip on hover.
     */
    static void preview(ServerPlayer player, ItemStack item, MarketBook.Shop shop) {
        player.sendSystemMessage(Component.literal(shop.count + " x ").withStyle(ChatFormatting.GRAY)
                .append(item.getDisplayName()).append(Component.literal(" for " + Wallet.sovereignWords(shop.priceMarks)
                        + ". Click again to buy.").withStyle(ChatFormatting.GRAY)));
        for (String line : details(item)) player.sendSystemMessage(Component.literal("  " + line).withStyle(ChatFormatting.DARK_AQUA));
    }

    /** Plain lines about an item: its anvil name, enchantments, wear and what it holds. */
    static List<String> details(ItemStack item) {
        List<String> out = new java.util.ArrayList<>();
        Component custom = item.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        if (custom != null) out.add("Renamed \"" + custom.getString() + "\", really " + item.getItemName().getString());
        for (var ench : List.of(item.getEnchantments(),
                item.getOrDefault(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,
                        net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY))) {
            for (var e : ench.entrySet()) {
                out.add(net.minecraft.world.item.enchantment.Enchantment.getFullname(e.getKey(), e.getIntValue()).getString());
            }
        }
        if (item.isDamageableItem() && item.getDamageValue() > 0) {
            out.add("Durability " + (item.getMaxDamage() - item.getDamageValue()) + "/" + item.getMaxDamage());
        }
        var contents = item.get(net.minecraft.core.component.DataComponents.CONTAINER);
        if (contents != null) out.add(holds(contents.nonEmptyItemCopyStream().toList()));
        var bundle = item.get(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) out.add(holds(bundle.itemCopies().filter(i -> !i.isEmpty()).toList()));
        return out;
    }

    /** "Holds 3 Diamond, 1 Stick "Sword"": real names, an anvil name in quotes, the first four stacks. */
    static String holds(List<ItemStack> stacks) {
        if (stacks.isEmpty()) return "Empty inside";
        List<String> names = new java.util.ArrayList<>();
        for (int i = 0; i < Math.min(4, stacks.size()); i++) {
            ItemStack in = stacks.get(i);
            Component custom = in.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
            names.add(in.getCount() + " " + in.getItemName().getString() + (custom == null ? "" : " \"" + custom.getString() + "\""));
        }
        return "Holds " + String.join(", ", names) + (stacks.size() > 4 ? ", more" : "");
    }

    /** Takes the price bank to bank, then the items out of the chest into the buyer's pack. */
    void buy(ServerPlayer buyer, Container chest, ItemStack template, MarketBook.Shop shop) {
        UUID owner = UUID.fromString(shop.owner);
        if (count(chest, template) < shop.count) {
            hint(buyer, "Sold out.");
            return;
        }
        if (room(buyer, template) < shop.count) {
            say(buyer, "Make room in your pack first.", ChatFormatting.RED);
            return;
        }
        TxResult paid = s.economy.transfer(buyer.getUUID(), owner, s.coin(), shop.priceMarks);
        if (!paid.ok()) {
            say(buyer, "Not enough in the bank. It costs " + Wallet.sovereignWords(shop.priceMarks) + ".",
                    ChatFormatting.RED);
            return;
        }
        // The payment reaches disk before the goods move (as /shop does); if it cannot, it goes back.
        if (!s.saved("market sale", buyer.getUUID())) {
            s.economy.transfer(owner, buyer.getUUID(), s.coin(), shop.priceMarks);
            say(buyer, Services.NOT_SAVED, ChatFormatting.RED);
            return;
        }
        int left = shop.count;
        for (int i = 0; i < chest.getContainerSize() && left > 0; i++) {
            ItemStack in = chest.getItem(i);
            if (in.isEmpty() || !ItemStack.isSameItemSameComponents(in, template)) continue;
            int take = Math.min(left, in.getCount());
            ItemStack out = in.split(take);
            left -= take;
            if (!buyer.getInventory().add(out) && !out.isEmpty()) {
                buyer.drop(out, false, net.minecraft.util.Prediction.SERVER_ONLY);
            }
        }
        chest.setChanged();
        book.stock(shop, count(chest, template));
        s.log.tx(buyer.getName().getString() + " bought " + shop.count + " " + shop.itemName + " from "
                + shop.ownerName + " for " + shop.priceMarks + " Marks at " + shop.x + "," + shop.y + "," + shop.z);
        say(buyer, "Bought " + shop.count + " " + shop.itemName + " for " + Wallet.sovereignWords(shop.priceMarks) + ".",
                ChatFormatting.GREEN);
        ServerPlayer seller = buyer.level().getServer().getPlayerList().getPlayer(owner);
        if (seller != null) {
            say(seller, buyer.getName().getString() + " bought " + shop.count + " " + shop.itemName + ". +"
                    + Wallet.sovereignWords(shop.priceMarks) + " to your bank.", ChatFormatting.GOLD);
        }
    }

    /** How many of this item the buyer's pack (not armour or offhand) can still take. */
    static int room(ServerPlayer player, ItemStack template) {
        int room = 0;
        var inv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack in = inv.getItem(i);
            if (in.isEmpty()) room += template.getMaxStackSize();
            else if (ItemStack.isSameItemSameComponents(in, template)) room += Math.max(0, in.getMaxStackSize() - in.getCount());
        }
        return room;
    }

    static int count(Container chest, ItemStack template) {
        int n = 0;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack in = chest.getItem(i);
            if (!in.isEmpty() && ItemStack.isSameItemSameComponents(in, template)) n += in.getCount();
        }
        return n;
    }

    /**
     * The item as SNBT (review M1): NBT keeps a whole number an int, where JSON came back as a double and a Foundry
     * item's custom_data no longer matched. The shop refuses an item that does not come back identical.
     */
    static String encode(ServerLevel level, ItemStack stack) {
        RegistryOps<net.minecraft.nbt.Tag> ops = RegistryOps.create(net.minecraft.nbt.NbtOps.INSTANCE, level.registryAccess());
        return ItemStack.CODEC.encodeStart(ops, stack).result().map(net.minecraft.nbt.Tag::toString).orElse(null);
    }

    static ItemStack decode(ServerLevel level, String snbt) {
        try {
            RegistryOps<net.minecraft.nbt.Tag> ops = RegistryOps.create(net.minecraft.nbt.NbtOps.INSTANCE, level.registryAccess());
            return ItemStack.CODEC.parse(ops, net.minecraft.nbt.TagParser.parseCompoundFully(snbt)).result().orElse(ItemStack.EMPTY);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    ItemStack item(ServerLevel level, MarketBook.Shop shop) {
        ItemStack cached = items.get(shop.item);
        if (cached != null) return cached;
        ItemStack parsed = decode(level, shop.item);
        if (!parsed.isEmpty()) items.put(shop.item, parsed);
        return parsed;
    }

    /** After a block breaks: a shop whose sign or chest went is closed. */
    private void broken(ServerLevel level, BlockPos pos) {
        for (BlockPos p : new BlockPos[] {pos, pos.north(), pos.south(), pos.east(), pos.west()}) {
            MarketBook.Shop shop = book.shopAt(p.getX(), p.getY(), p.getZ());
            if (shop != null && chestOf(level, p) == null) book.removeShop(shop.x, shop.y, shop.z);
        }
    }

    // ---- getting in and out ---------------------------------------------------------------------------------------

    static final String LAND = "Stand on land to go to the market.";

    /** On the ground, on nothing that carries them, out of water and lava, with a floor under them as safe() asks. */
    static boolean onLand(ServerPlayer player) {
        if (!player.onGround() || player.isPassenger() || player.isInWater() || player.isInLava() || player.isSwimming()
                || player.isFallFlying()) {
            return false;
        }
        if (!(player.level() instanceof ServerLevel level)) return false;
        BlockPos feet = player.blockPosition();
        if (!level.getFluidState(feet).isEmpty() || !level.getFluidState(feet.above()).isEmpty()) return false;
        return floorBelow(level, player, player.position(), player.isCrouching());
    }

    /** Why this player may not go into the market now, or null. */
    String refusal(ServerPlayer player) {
        if (!player.isAlive()) return "Not now.";
        String dim = player.level().dimension().identifier().getNamespace();
        if (!inMarket(player) && !dim.equals("minecraft")) return "Not from here.";
        // Owner, 2026-11-30, on boats and water: "tell them to go on land and refuse."
        if (!inMarket(player) && !onLand(player)) return LAND;
        // Charter's combat tag when Charter is here; without it, a hit in the last 5 seconds.
        if (!FabricLoader.getInstance().isModLoaded("charter") && player.getLastHurtByMob() != null
                && player.tickCount - player.getLastHurtByMobTimestamp() < HURT_TICKS) {
            return "Not in a fight.";
        }
        String charter = CharterChecks.refusal(player);
        if (charter != null) return charter;
        // Never from enemy land, so the way back is never a free trip off an enemy's ground.
        if (!inMarket(player) && player.level() instanceof ServerLevel here
                && CharterChecks.enemyLand(player, here, player.blockPosition())) {
            return "Not on enemy land.";
        }
        return null;
    }

    /**
     * Going in from outside waits like /tpa (review M3): stand still {@link #WARMUP_TICKS}, broken by moving or by
     * damage, and not again until {@link #COOLDOWN_TICKS} after the last time in. Between plots it is instant, since
     * nothing can fight in the market. True when the player is on the way.
     */
    boolean enter(ServerPlayer player, MarketBook.Plot plot, BlockPos stand, float yaw) {
        String no = refusal(player);
        if (no != null) {
            say(player, no, ChatFormatting.RED);
            return false;
        }
        if (inMarket(player) || staff(player)) return enterNow(player, plot, stand, yaw);
        long now = player.level().getServer().getTickCount();
        Long last = lastEntry.get(player.getUUID());
        if (last != null && now - last < COOLDOWN_TICKS) {
            say(player, "Wait " + ((COOLDOWN_TICKS - (now - last)) / 20 + 1) + "s.", ChatFormatting.GRAY);
            return false;
        }
        warmups.put(player.getUUID(), new Warmup(plot, stand, yaw, player.position(), now + WARMUP_TICKS));
        hint(player, "Stand still for 5 seconds.");
        return true;
    }

    /** True while a player is standing still on the way in. */
    boolean waiting(UUID player) {
        return warmups.containsKey(player);
    }

    /** Moves the player now, checking again; package private so a gametest can skip the wait. */
    boolean enterNow(ServerPlayer player, MarketBook.Plot plot, BlockPos stand, float yaw) {
        String no = refusal(player);
        if (no != null) {
            say(player, no, ChatFormatting.RED);
            return false;
        }
        ServerLevel market = level(player.level().getServer());
        if (market == null) {
            say(player, "The market is not loaded.", ChatFormatting.RED);
            return false;
        }
        ensureBuilt(market, plot);
        if (!inMarket(player)) {
            MarketBook.Back back = new MarketBook.Back();
            back.dimension = player.level().dimension().identifier().toString();
            back.x = player.getX();
            back.y = player.getY();
            back.z = player.getZ();
            back.yaw = player.getYRot();
            back.crouched = player.isCrouching();
            book.rememberBack(player.getUUID(), back);
        }
        int[] o = MarketBook.origin(plot.slot);
        Vec3 at = stand != null ? Vec3.atBottomCenterOf(stand)
                : new Vec3(o[0] + MarketBook.SPAWN_DX + 0.5, MarketBook.FLOOR_Y + 1, o[2] + MarketBook.SPAWN_DZ + 0.5);
        if (!inMarket(player)) lastEntry.put(player.getUUID(), (long) player.level().getServer().getTickCount());
        entering.add(player.getUUID());
        try {
            player.teleport(new TeleportTransition(market, at, Vec3.ZERO, stand != null ? yaw : 180f, 0f,
                    TeleportTransition.DO_NOTHING));
        } finally {
            entering.remove(player.getUUID());
        }
        hint(player, plot.ownerName + "'s shop. /market leave to go back.");
        return true;
    }

    /** Back to where the player came from, else the world spawn. Always allowed from inside the market. */
    int leave(ServerPlayer player) {
        if (!inMarket(player)) {
            say(player, "Not in the market.", ChatFormatting.GRAY);
            return 0;
        }
        MinecraftServer server = player.level().getServer();
        ServerLevel here = (ServerLevel) player.level();
        List<Entity> all = new java.util.ArrayList<>();
        here.getAllEntities().forEach(all::add);
        for (Entity e : all) {
            if (e instanceof net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl pearl
                    && pearl.getOwner() == player) {
                e.discard();
            }
        }
        MarketBook.Back back = book.takeBack(player.getUUID());
        ServerLevel to = null;
        Vec3 at = null;
        float yaw = 0f;
        if (back != null) {
            try {
                to = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(back.dimension)));
            } catch (RuntimeException malformed) {
                to = null; // a hand edited market.json: spawn instead
            }
            at = new Vec3(back.x, back.y, back.z);
            yaw = back.yaw;
        }
        if (to == null || inMarket(to, BlockPos.containing(at)) || !safe(to, player, at, back != null && back.crouched)
                || CharterChecks.enemyLand(player, to, BlockPos.containing(at))) {
            toSpawn(player);
            pending.remove(player.getUUID());
            lastClick.remove(player.getUUID());
            return 1;
        }
        pending.remove(player.getUUID());
        lastClick.remove(player.getUUID());
        player.teleport(new TeleportTransition(to, at, Vec3.ZERO, yaw, 0f, TeleportTransition.DO_NOTHING));
        return 1;
    }

    /**
     * Room for the player's body at that spot (crouched if they went in crouched), not in lava, and something solid
     * within {@link #FLOOR_DEPTH} blocks below with no lava between (review: a bridge broken while they shopped).
     * A slab, path, chest or carpet underfoot is fine. Anything else sends the player to spawn instead.
     */
    static boolean safe(ServerLevel level, ServerPlayer player, Vec3 at, boolean crouched) {
        if (at.y < level.getMinY() || at.y > level.getMaxY()) return false;
        BlockPos feet = BlockPos.containing(at);
        if (level.getFluidState(feet).is(net.minecraft.tags.FluidTags.LAVA)
                || level.getFluidState(feet.above()).is(net.minecraft.tags.FluidTags.LAVA)) {
            return false;
        }
        var pose = crouched ? net.minecraft.world.entity.Pose.CROUCHING : net.minecraft.world.entity.Pose.STANDING;
        if (!level.noCollision(player, player.getDimensions(pose).makeBoundingBox(at))) return false;
        return floorBelow(level, player, at, crouched);
    }

    /**
     * Something to stand on: the player's whole box, stretched {@link #FLOOR_DEPTH} blocks down, touches a block
     * (review LOW 1: a box, so the edge of an open door or trapdoor beside the column does not count alone), and no
     * lava in the column on the way down.
     */
    static boolean floorBelow(ServerLevel level, ServerPlayer player, Vec3 at, boolean crouched) {
        var pose = crouched ? net.minecraft.world.entity.Pose.CROUCHING : net.minecraft.world.entity.Pose.STANDING;
        net.minecraft.world.phys.AABB body = player.getDimensions(pose).makeBoundingBox(at);
        BlockPos feet = BlockPos.containing(at);
        for (int dy = 0; dy <= FLOOR_DEPTH; dy++) {
            if (level.getFluidState(feet.below(dy)).is(net.minecraft.tags.FluidTags.LAVA)) return false;
        }
        net.minecraft.world.phys.AABB under = new net.minecraft.world.phys.AABB(body.minX + 0.05, body.minY - FLOOR_DEPTH,
                body.minZ + 0.05, body.maxX - 0.05, body.minY + 0.01, body.maxZ - 0.05);
        return !level.noCollision(player, under);
    }

    static final int FLOOR_DEPTH = 3;

    /** The world spawn. */
    static void toSpawn(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        ServerLevel to = server.findRespawnDimension();
        var data = server.getRespawnData();
        player.teleport(new TeleportTransition(to, Vec3.atBottomCenterOf(data.pos()), Vec3.ZERO, data.yaw(), 0f,
                TeleportTransition.DO_NOTHING));
    }

    /** Lays a plot's floor once; puts its exit back every visit, since nobody may lose the way out. */
    void ensureBuilt(ServerLevel market, MarketBook.Plot plot) {
        int[] o = MarketBook.origin(plot.slot);
        if (!plot.built) {
            for (int dx = 0; dx < MarketBook.SIZE; dx++) {
                for (int dz = 0; dz < MarketBook.SIZE; dz++) {
                    market.setBlock(new BlockPos(o[0] + dx, MarketBook.FLOOR_Y, o[2] + dz),
                            Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            BlockPos label = new BlockPos(o[0] + MarketBook.EXIT_DX, MarketBook.FLOOR_Y + 1, o[2] + MarketBook.EXIT_DZ - 1);
            market.setBlock(label, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.NORTH),
                    Block.UPDATE_ALL);
            if (market.getBlockEntity(label) instanceof SignBlockEntity sign) {
                List<Component> msgs = List.of(Component.literal("Exit").withStyle(ChatFormatting.BOLD),
                        Component.literal("Press the button"), Component.literal("or /market leave"), Component.empty());
                sign.setText(new SignText(msgs, msgs, DyeColor.BLACK, false), SignTextSlot.FRONT);
                sign.setWaxed(true);
                sign.setChanged();
            }
            book.markBuilt(plot);
        }
        if (!plot.helpSign) {
            placeHelpSign(market, o);
            book.markHelpSign(plot);
        }
        BlockPos base = new BlockPos(o[0] + MarketBook.EXIT_DX, MarketBook.FLOOR_Y + 1, o[2] + MarketBook.EXIT_DZ);
        if (!market.getBlockState(base).is(Blocks.LODESTONE)) market.setBlock(base, Blocks.LODESTONE.defaultBlockState(), Block.UPDATE_ALL);
        if (!(market.getBlockState(base.above()).getBlock() instanceof ButtonBlock)) {
            market.setBlock(base.above(), Blocks.STONE_BUTTON.defaultBlockState()
                    .setValue(ButtonBlock.FACE, AttachFace.FLOOR), Block.UPDATE_ALL);
        }
    }

    /**
     * The how to sell sign (owner, 2026-12-01): a waxed standing sign on the floor beside the landing spot, facing
     * whoever lands. Only into an empty spot, so an old plot's build is never touched; tried once per plot. It is not
     * a shop sign, visitors cannot break it (they break nothing), and the owner may.
     */
    static BlockPos placeHelpSign(ServerLevel market, int[] o) {
        for (int dx : new int[] {-2, 2, -3, 3}) {
            BlockPos at = new BlockPos(o[0] + MarketBook.SPAWN_DX + dx, MarketBook.FLOOR_Y + 1, o[2] + MarketBook.SPAWN_DZ - 1);
            if (!market.getBlockState(at).isAir()
                    || !market.getBlockState(at.below()).isFaceSturdy(market, at.below(), Direction.UP)) continue;
            market.setBlock(at, Blocks.OAK_SIGN.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.StandingSignBlock.ROTATION, 0), Block.UPDATE_ALL);
            if (market.getBlockEntity(at) instanceof SignBlockEntity sign) {
                List<Component> msgs = List.of(
                        Component.literal(MarketBook.HELP_SIGN[0]).withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.BOLD),
                        Component.literal(MarketBook.HELP_SIGN[1]), Component.literal(MarketBook.HELP_SIGN[2]),
                        Component.literal(MarketBook.HELP_SIGN[3]));
                sign.setText(new SignText(msgs, msgs, DyeColor.BLACK, false), SignTextSlot.FRONT);
                sign.setWaxed(true);
                sign.setChanged();
                market.sendBlockUpdated(at, sign.getBlockState(), sign.getBlockState(), Block.UPDATE_ALL);
            }
            return at;
        }
        return null;
    }

    /** The selling steps in chat. */
    static void sendHelp(ServerPlayer player) {
        for (int i = 0; i < MarketBook.HELP.size(); i++) {
            player.sendSystemMessage(Component.literal(MarketBook.HELP.get(i))
                    .withStyle(i == 0 ? ChatFormatting.GOLD : i <= 4 ? ChatFormatting.WHITE : ChatFormatting.GRAY));
        }
    }

    /** The plot whose columns are nearest this spot, for a void fall. */
    static int nearestSlot(double x, double z) {
        int col = (int) Math.max(0, Math.min(MarketBook.PER_ROW - 1, Math.floor(x / MarketBook.SPACING)));
        int row = (int) Math.max(0, Math.floor(z / MarketBook.SPACING));
        return row * MarketBook.PER_ROW + col;
    }

    void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!inMarket(p)) noteOutside(p);
        }
        if (!warmups.isEmpty()) {
            // A copy: a teleport below can fire events that touch the map.
            for (var e : List.copyOf(warmups.entrySet())) {
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                Warmup w = e.getValue();
                if (warmups.get(e.getKey()) != w) continue; // changed or gone since the copy
                if (p == null || !p.isAlive()) {
                    warmups.remove(e.getKey());
                } else if (p.position().distanceToSqr(w.from()) > 0.25) {
                    warmups.remove(e.getKey());
                    hint(p, "Moved. The market can wait.");
                } else if (now >= w.done()) {
                    warmups.remove(e.getKey());
                    if (!onLand(p)) {
                        say(p, LAND, ChatFormatting.RED);
                        continue;
                    }
                    enterNow(p, w.plot(), w.stand(), w.yaw());
                }
            }
        }
        ServerLevel market = level(server);
        if (market == null) return;
        // Anything but a player that fell into the void cannot die here, so it goes.
        if (now % 20 == 0 && testLevel == null) {
            List<Entity> all = new java.util.ArrayList<>();
            market.getAllEntities().forEach(all::add);
            for (Entity e : all) {
                if (!(e instanceof Player) && e.getY() < MarketBook.FLOOR_Y - 40) e.discard();
            }
        }
        if (now % 10 == 0) rescueFallen(market);
        if (now % STOCK_TICKS == 0) restock(market);
    }

    /**
     * Players fallen into the void: back onto the nearest plot, or out of the market with no plot near. Over a copy
     * of the player list (review HIGH): sending a player out removes them from it.
     */
    void rescueFallen(ServerLevel market) {
        {
            for (ServerPlayer p : List.copyOf(market.players())) {
                if (!inMarket(p) || p.getY() >= MarketBook.FLOOR_Y - 24) continue;
                MarketBook.Plot plot = book.plotBySlot(nearestSlot(p.getX(), p.getZ()));
                if (plot == null) plot = book.plotOf(p.getUUID());
                if (plot == null) {
                    leave(p);
                    continue;
                }
                ensureBuilt(market, plot);
                int[] o = MarketBook.origin(plot.slot);
                p.teleport(new TeleportTransition(market,
                        new Vec3(o[0] + MarketBook.SPAWN_DX + 0.5, MarketBook.FLOOR_Y + 1, o[2] + MarketBook.SPAWN_DZ + 0.5),
                        Vec3.ZERO, 180f, 0f, TeleportTransition.DO_NOTHING));
                p.resetFallDistance();
            }
        }
    }

    /** Stock counts for every shop whose chunk is loaded; a shop whose sign or chest is gone closes. */
    void restock(ServerLevel market) {
        {
            for (MarketBook.Shop shop : book.listing("")) {
                BlockPos pos = new BlockPos(shop.x, shop.y, shop.z);
                if (!market.isLoaded(pos)) continue;
                Container chest = chestOf(market, pos);
                ItemStack template = item(market, shop);
                if (chest == null || template.isEmpty()) {
                    book.removeShop(shop.x, shop.y, shop.z);
                } else {
                    book.stock(shop, count(chest, template));
                }
            }
        }
    }

    void joined(ServerPlayer player) {
        book.rename(player.getUUID(), player.getName().getString());
    }

    // ---- going to a shop from the list ----------------------------------------------------------------------------

    /** Teleports to the spot in front of a shop's sign, facing it; the plot's landing spot if that is blocked. */
    boolean goTo(ServerPlayer player, MarketBook.Shop shop) {
        MarketBook.Plot plot = book.plotBySlot(MarketBook.slotAt(shop.x, shop.z));
        if (plot == null) {
            say(player, "That shop is gone.", ChatFormatting.GRAY);
            return false;
        }
        ServerLevel market = level(player.level().getServer());
        BlockPos sign = new BlockPos(shop.x, shop.y, shop.z);
        BlockPos stand = null;
        float yaw = 0f;
        if (market != null && market.getBlockState(sign).getBlock() instanceof WallSignBlock) {
            Direction facing = market.getBlockState(sign).getValue(WallSignBlock.FACING);
            BlockPos front = sign.relative(facing);
            BlockPos feet = market.getBlockState(front.below()).isAir() ? front.below() : front;
            if (market.getBlockState(feet).getCollisionShape(market, feet).isEmpty()
                    && market.getBlockState(feet.above()).getCollisionShape(market, feet.above()).isEmpty()
                    && !market.getBlockState(feet.below()).getCollisionShape(market, feet.below()).isEmpty()) {
                stand = feet;
                yaw = facing.getOpposite().toYRot();
            }
        }
        return enter(player, plot, stand, yaw);
    }

    // ---- commands -------------------------------------------------------------------------------------------------

    void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("market")
                .executes(ctx -> MarketWindow.open(this, ctx.getSource().getPlayerOrException(), "", 0))
                .then(Commands.literal("find").then(Commands.argument("item", StringArgumentType.greedyString())
                        .executes(ctx -> MarketWindow.open(this, ctx.getSource().getPlayerOrException(),
                                StringArgumentType.getString(ctx, "item"), 0))))
                .then(Commands.literal("home").executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    MarketBook.Plot plot = book.plotOf(p.getUUID());
                    if (plot == null) {
                        say(p, "No shop plot yet. Buy one in /shop.", ChatFormatting.GRAY);
                        return 0;
                    }
                    if (book.firstHelp(p.getUUID())) sendHelp(p);
                    return enter(p, plot, null, 180f) ? 1 : 0;
                }))
                .then(Commands.literal("help").executes(ctx -> {
                    sendHelp(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("visit").then(Commands.argument("owner", StringArgumentType.word())
                        .executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            MarketBook.Plot plot = book.plotByName(StringArgumentType.getString(ctx, "owner"));
                            if (plot == null) {
                                say(p, "No shop by that name.", ChatFormatting.GRAY);
                                return 0;
                            }
                            return enter(p, plot, null, 180f) ? 1 : 0;
                        })))
                .then(Commands.literal("leave").executes(ctx -> leave(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("admin").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("grant").then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> grant(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("list").executes(ctx -> {
                            List<MarketBook.Plot> plots = book.plots();
                            ctx.getSource().sendSuccess(() -> Component.literal(plots.size() + " plots, "
                                    + book.listing("").size() + " shops."), false);
                            for (MarketBook.Plot p : plots) {
                                int[] o = MarketBook.origin(p.slot);
                                ctx.getSource().sendSuccess(() -> Component.literal(p.ownerName + ": slot " + p.slot
                                        + " at " + o[0] + " " + o[1] + " " + o[2]), false);
                            }
                            return plots.size();
                        }))));
    }

    int grant(CommandSourceStack source, ServerPlayer player) {
        MarketBook.Plot plot = book.grant(player.getUUID(), player.getName().getString());
        if (plot == null) {
            source.sendFailure(Component.literal(player.getName().getString() + " already has a shop plot."));
            return 0;
        }
        ServerLevel market = level(source.getServer());
        if (market != null) ensureBuilt(market, plot);
        save.run();
        source.sendSuccess(() -> Component.literal("Shop plot granted to " + player.getName().getString()
                + " in slot " + plot.slot + "."), true);
        say(player, "Your shop plot is ready. /market home", ChatFormatting.GOLD);
        if (book.firstHelp(player.getUUID())) sendHelp(player);
        return 1;
    }

    // ---- Charter's /tpa limits ------------------------------------------------------------------------------------

    /**
     * Charter's own checks, found by reflection so Currency needs no Charter jar: in combat or a duel, or held
     * (prisoner, bonded, arrested, captured). If Charter is on the server but the checks cannot be found, the market
     * stays shut rather than let a prisoner walk out; the log says why.
     */
    static final class CharterChecks {
        private static boolean looked;
        private static boolean broken;
        private static Method tagged, inDuel, runtime, held, enemyLand, juggernaut;

        static synchronized String refusal(ServerPlayer player) {
            if (!FabricLoader.getInstance().isModLoaded("charter")) return null;
            if (!looked) {
                looked = true;
                try {
                    tagged = Class.forName("charter.mc.combat.CombatLog").getMethod("tagged", ServerPlayer.class);
                    inDuel = Class.forName("charter.mc.duel.Duels").getMethod("inDuel", ServerPlayer.class);
                    Class<?> server = Class.forName("charter.mc.CharterServer");
                    runtime = server.getMethod("runtime");
                    Class<?> rt = Class.forName("charter.mc.CharterRuntime");
                    Class<?> tpa = Class.forName("charter.mc.cmd.TpaCommands");
                    held = tpa.getMethod("held", rt, ServerPlayer.class);
                    enemyLand = tpa.getMethod("enemyLand", rt, ServerPlayer.class, ServerLevel.class, BlockPos.class);
                    juggernaut = Class.forName("charter.mc.season.JuggernautWorld").getMethod("holds", ServerPlayer.class);
                } catch (ReflectiveOperationException | LinkageError e) {
                    broken = true;
                    CharterCurrencyMod.LOG.error("The market is shut: Charter's teleport checks were not found ({})",
                            e.toString());
                }
            }
            if (broken) return "The market is shut for now.";
            try {
                if (Boolean.TRUE.equals(tagged.invoke(null, player)) || Boolean.TRUE.equals(inDuel.invoke(null, player))) {
                    return "Not in a fight.";
                }
                Object rt = runtime.invoke(null);
                if (rt != null && Boolean.TRUE.equals(held.invoke(null, rt, player))) return "Not while held.";
                if (Boolean.TRUE.equals(juggernaut.invoke(null, player))) return "Not while holding the Juggernaut.";
                return null;
            } catch (ReflectiveOperationException | RuntimeException e) {
                CharterCurrencyMod.LOG.warn("Charter's teleport check failed for {}: {}", player.getName().getString(),
                        e.toString());
                return "Not now.";
            }
        }

        /**
         * True when the way back lands on land of a kingdom at war with the player's (the /tpa rule), so the market
         * is never a hiding place next to an enemy wall. If the check cannot run, the answer is yes: spawn is safe.
         */
        static synchronized boolean enemyLand(ServerPlayer player, ServerLevel level, BlockPos pos) {
            if (!FabricLoader.getInstance().isModLoaded("charter")) return false;
            if (!looked) refusal(player);
            if (broken) return true;
            try {
                Object rt = runtime.invoke(null);
                return rt != null && Boolean.TRUE.equals(enemyLand.invoke(null, rt, player, level, pos));
            } catch (ReflectiveOperationException | RuntimeException e) {
                return true;
            }
        }
    }
}
