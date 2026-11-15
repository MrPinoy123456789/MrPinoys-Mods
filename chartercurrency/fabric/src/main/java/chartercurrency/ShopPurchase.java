package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.Currency;
import chartercurrency.core.EconomyService;
import chartercurrency.core.Shop;
import chartercurrency.core.ShopCommand;
import chartercurrency.core.ShopEntry;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.permission.v1.PermissionContextOwner;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.world.item.Item;

import java.util.Map;
import java.util.Optional;

/**
 * The one purchase attempt, shared by {@code /buy} and the sgui shop screens.
 *
 * <p>Resolving the item (vanilla vs. wondrous), checking capacity, calling
 * {@link Shop#buy}, delivering the goods and writing the transaction log all happen
 * here, once. Only the chat feedback wording lives with each caller through the
 * {@code announce} flag -- the chat command always wants it, the GUI wants it on a
 * single click but not on every step of a bulk buy.
 */
final class ShopPurchase {

    private ShopPurchase() {}

    /**
     * The item an entry hands over, wondrous listings included. Package-private so
     * {@link PurchaseConfirm} can size a bulk buy against the same item this class
     * would deliver, rather than reimplementing the wondrous fork and drifting from it.
     */
    static Optional<Item> itemOf(ShopEntry entry) {
        if (SuiteItems.isSuiteItemId(entry.itemId())) {
            return SuiteItems.baseItem(SuiteItems.idFrom(entry.itemId()));
        }
        return ItemBank.resolve(entry.itemId());
    }

    static Shop.PurchaseResult attempt(EconomyService economy, TransactionLog log,
                                       ServerPlayer player, ShopEntry entry, boolean announce) {
        return attempt(economy, log, player, entry, announce, true);
    }

    /**
     * One purchase. With {@code flush} false the money files are not written here: a bulk
     * buy calls this up to 64 times in one tick and flushes once at the end (review N5).
     * The goods and the money still move in the same tick, so the crash window is unchanged.
     */
    static Shop.PurchaseResult attempt(EconomyService economy, TransactionLog log,
                                       ServerPlayer player, ShopEntry entry, boolean announce,
                                       boolean flush) {
        Optional<Item> maybeItem = entry.hasItem() ? itemOf(entry) : Optional.empty();
        if (entry.hasItem() && maybeItem.isEmpty()) {
            // Startup already warned about this; say something useful rather than
            // charging the player for an item that cannot be created.
            if (announce) {
                player.sendSystemMessage(Messages.bad("That shop entry is misconfigured. Tell an admin."));
            }
            CharterCurrencyMod.LOG.error("Shop entry '{}' names unknown item {}",
                    entry.key(), entry.itemId());
            return new Shop.PurchaseResult(Shop.PurchaseStatus.UNAVAILABLE, entry, null);
        }
        Item item = maybeItem.orElse(null);

        long capacity = item == null ? 0 : ItemBank.freeCapacity(player, item);
        Services current = Services.current;
        long today = current == null ? 0 : current.settings.today();
        String name = player.getName().getString();
        Shop.PurchaseResult result = Shop.buy(economy, player.getUUID(), name, entry, capacity,
                (itemId, quantity) -> {
                    if (SuiteItems.isSuiteItemId(itemId)) {
                        // The suite loader already validated the definition and its
                        // components; delivery builds the same stamped stack the GUI icon
                        // shows.
                        return SuiteItems.deliver(player, SuiteItems.idFrom(itemId), quantity, player.registryAccess());
                    }
                    // Components, if the listing has any -- a Spirit Stone is an echo
                    // shard plus custom_data, and the plain item does nothing.
                    long dropped = ItemBank.give(player, item, quantity,
                            ItemComponents.parse(entry.components(), player.registryAccess())
                                    .orElse(null));
                    if (dropped > 0) {
                        // Capacity was checked, so this is unreachable. If it fires,
                        // the goods are on the floor rather than gone.
                        CharterCurrencyMod.LOG.warn("Purchase for {} overflowed capacity by {}",
                                player.getName().getString(), dropped);
                    }
                    return true;
                },
                command -> runCommand(player.level().getServer(), command),
                current == null ? null : current.shopLimits, today, node -> holds(player, node),
                // The charge reaches disk before the goods or the command (owner, 2026-11-15).
                flush && current != null ? () -> current.saved("shop " + entry.key(), player.getUUID()) : null);

        if (result.ok()) {
            if (flush && current != null) current.flushMoney.run();
            String ran = entry.hasCommand() ? " (ran: " + expanded(entry, player) + ")" : "";
            log.tx(name + " purchased " + entry.quantity()
                    + " " + entry.key() + " for " + entry.describePrice() + ran, purchaseEvent(player, entry));
            grantOnboarding(player);
        } else if (result.status() == Shop.PurchaseStatus.NOT_SAVED) {
            log.tx(name + " was refunded " + entry.describePrice() + " for " + entry.key()
                    + ": the charge could not be saved", refundEvent(player, entry));
        } else if (result.status() == Shop.PurchaseStatus.COMMAND_FAILED) {
            if (flush && current != null) current.flushMoney.run();
            log.tx(name + " was refunded " + entry.describePrice() + " for " + entry.key()
                    + ": the command failed (" + expanded(entry, player) + ")", refundEvent(player, entry));
        }

        if (announce) {
            announce(economy, player, entry, result);
        }
        return result;
    }

    /**
     * Runs a listing's command as the server, with no chat feedback: the buyer hears from
     * the shop, and nobody else needs to. Any way of not working is false, which is what
     * refunds the purchase.
     *
     * <p>A command that does its work later (LuckPerms hands {@code lp} to its own thread
     * and answers at once) reports success here whether or not that work goes well. Only
     * a command the server itself runs to the end can be refunded on failure.
     */
    static boolean runCommand(MinecraftServer server, String command) {
        try {
            int result = server.getCommands().getDispatcher()
                    .execute(command, server.createCommandSourceStack().withSuppressedOutput());
            if (result <= 0) CharterCurrencyMod.LOG.warn("Shop command did nothing: {}", command);
            return result > 0;
        } catch (CommandSyntaxException e) {
            CharterCurrencyMod.LOG.warn("Shop command was refused: {} ({})", command, e.getMessage());
            return false;
        } catch (RuntimeException e) {
            CharterCurrencyMod.LOG.error("Shop command failed: {}", command, e);
            return false;
        }
    }

    /**
     * Whether a player holds a permission node, asked the way Foundry asks it, so a listing
     * and the look it sells cannot disagree. The Fabric permission API is fed by Charter
     * ({@code race:<kingdom>}) and LuckPerms, which spells {@code skin:merfolk_dusk} with a
     * dot. The jar needs neither: with no answer the node is simply not held.
     */
    static boolean holds(ServerPlayer player, String node) {
        Identifier id = Identifier.tryParse(node);
        if (id == null) return false;
        if (((PermissionContextOwner) player).checkPermission(id, false)) return true;
        return player.permissions().hasPermission(Permission.Atom.create(id));
    }

    private static String expanded(ShopEntry entry, ServerPlayer player) {
        return ShopCommand.expand(entry.details().command(), player.getName().getString(), player.getUUID())
                .orElse(entry.details().command());
    }

    /** A refund nets to nothing, so it is its own line: a purchase line would count as revenue. */
    private static Analytics.Event refundEvent(ServerPlayer player, ShopEntry entry) {
        java.util.Map<String, Long> price = new java.util.LinkedHashMap<>();
        entry.price().forEach((currency, amount) -> price.put(currency.id(), amount));
        return Analytics.Event.of(Analytics.SHOP_REFUND)
                .player(player.getUUID(), player.getName().getString())
                .put("item", entry.key()).put("price", price);
    }

    /**
     * The analytics line for a purchase: the listing, how many items it delivers, and what
     * was paid in each currency. A single currency price is also the line's currency and
     * amount, so a coin purchase reads like every other coin line.
     */
    static Analytics.Event purchaseEvent(ServerPlayer player, ShopEntry entry) {
        java.util.Map<String, Long> price = new java.util.LinkedHashMap<>();
        entry.price().forEach((currency, amount) -> price.put(currency.id(), amount));
        Analytics.Event event = Analytics.Event.of(Analytics.SHOP_PURCHASE)
                .player(player.getUUID(), player.getName().getString());
        if (price.size() == 1) {
            var only = price.entrySet().iterator().next();
            event.currency(only.getKey()).amount(only.getValue())
                    .put("unitPrice", entry.quantity() > 0 ? (double) only.getValue() / entry.quantity() : null);
        } else {
            event.currency("compound");
        }
        event.put("item", entry.key()).put("itemId", entry.itemId())
                .put("quantity", entry.quantity()).put("price", price);
        if (entry.hasCommand()) event.put("command", entry.details().command());
        return event;
    }

    /** First purchase only -- {@code award} is a no-op once the criterion is already met. */
    private static void grantOnboarding(ServerPlayer player) {
        AdvancementHolder advancement = player.level().getServer().getAdvancements()
                .get(Identifier.fromNamespaceAndPath("chartercurrency", "first_purchase"));
        if (advancement != null) {
            player.getAdvancements().award(advancement, "code_triggered");
        }
    }

    private static void announce(EconomyService economy, ServerPlayer player, ShopEntry entry,
                                  Shop.PurchaseResult result) {
        switch (result.status()) {
            case OK -> {
                Chime.purchased(player);
                player.sendSystemMessage(Messages.good("Purchased ")
                        .append(Messages.body(ShopDisplay.lotLabel(entry)))
                        .append(Messages.good(" for "))
                        .append(ShopDisplay.priceComponent(entry))
                        .append(Messages.good(".")));
                player.sendSystemMessage(ShopDisplay.youHave(economy, player.getUUID(), entry, false));
            }
            case INSUFFICIENT_FUNDS -> {
                player.sendSystemMessage(Messages.bad("You cannot afford that. It costs "
                        + entry.describePrice() + "."));
                player.sendSystemMessage(ShopDisplay.youHave(economy, player.getUUID(), entry, true));
            }
            case INSUFFICIENT_SPACE -> {
                player.sendSystemMessage(Messages.bad("Your inventory does not have enough space."));
                player.sendSystemMessage(Messages.bad("Purchase cancelled."));
            }
            case DELIVERY_FAILED -> {
                player.sendSystemMessage(Messages.bad("Could not deliver that. You have not been charged."));
                CharterCurrencyMod.LOG.error("Delivery failed for {} buying {}",
                        player.getName().getString(), entry.key());
            }
            case COMMAND_FAILED -> {
                player.sendSystemMessage(Messages.bad("That could not be done, so the full price came back."));
                player.sendSystemMessage(ShopDisplay.youHave(economy, player.getUUID(), entry, false));
            }
            case LIMIT_REACHED -> player.sendSystemMessage(Messages.bad(
                    "You have bought all you can of that for now. " + ShopDisplay.limitText(entry) + "."));
            case ALREADY_OWNED -> player.sendSystemMessage(Messages.bad(
                    "You already have " + ShopDisplay.displayName(entry) + ". Nothing was charged."));
            case NOT_FOR_YOU -> {
                player.sendSystemMessage(Messages.bad("That is not open to you. Nothing was charged."));
                if (entry.details().hasDescription()) {
                    player.sendSystemMessage(Messages.body(entry.details().description()));
                }
            }
            case UNAVAILABLE -> player.sendSystemMessage(Messages.bad("That item is not for sale."));
            case NOT_SAVED -> player.sendSystemMessage(Messages.bad(Services.NOT_SAVED));
        }
    }
}
