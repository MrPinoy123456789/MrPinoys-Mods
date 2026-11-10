package charter.mc.book;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.Text;
import charter.mc.book.AdminCommandRunner.Result;
import charter.mc.book.AdminPages.Page;
import charter.org.Organization;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static charter.mc.book.AdminPages.failed;
import static charter.mc.book.AdminPages.go;
import static charter.mc.book.AdminPages.onlineIds;
import static charter.mc.book.AdminPages.onlineShown;
import static charter.mc.book.AdminPages.ran;
import static charter.mc.book.AdminPages.rt;
import static charter.mc.book.AdminPages.submit;
import static charter.mc.book.AdminPages.with;
import static charter.mc.book.AdminWorldPages.ask;
import static charter.mc.book.AdminWorldPages.back;

/**
 * The Admin Book's Charter Currency pages (book gaps, 2026-11-09): a player's coin and Valor, a kingdom's treasury
 * and Renown, Banks, mints and shopkeepers, and the shop tools with a button that opens the Shop Editor. Charter has no
 * code dependency on Charter Currency: each button runs its typed command, and no button shows when it is not here.
 */
final class AdminCurrencyPages {

    private static final int NUMBER_MAX = 12;

    private AdminCurrencyPages() {
    }

    static boolean currency(ServerPlayer player) {
        return BookCommands.has(player.level().getServer(), "chartercurrency");
    }

    private static Organization org(OrgId id) {
        return AdminPeoplePages.org(id);
    }

    static List<BookButton> worldButtons(ServerPlayer player) {
        List<BookButton> out = new ArrayList<>();
        if (BookCommands.has(player.level().getServer(), "chartercurrency bank")) {
            out.add(go(player, Text.get("admin.banks.button"), null, p -> banks(p, null)));
        }
        return out;
    }

    static List<BookButton> toolsButtons(ServerPlayer player) {
        Page tools = AdminPages::tools;
        List<BookButton> out = new ArrayList<>();
        if (BookCommands.has(player.level().getServer(), "chartercurrency shop")) {
            // The Shop Editor is Charter Currency's own menu: the command opens it in place of this book.
            out.add(go(player, Text.get("admin.shop.edit"), null, p -> {
                Result r = AdminCommandRunner.run(p, "chartercurrency shop edit");
                if (!r.ok()) tools.open(p, r);
            }));
            out.add(go(player, Text.get("admin.shop.list"), null, p -> ran(p, "chartercurrency shop list", tools)));
            out.add(go(player, Text.get("admin.shop.restock"), null, p -> ask(p, Text.get("admin.shop.restock"),
                    Text.get("admin.shop.restock_ask"), Text.get("admin.shop.restock_yes"), "chartercurrency shop restock", tools)));
            out.add(go(player, Text.get("admin.shop.examples"), null, p -> ask(p, Text.get("admin.shop.examples"),
                    Text.get("admin.shop.examples_ask"), Text.get("admin.shop.examples_yes"), "chartercurrency shop examples", tools)));
            out.add(go(player, Text.get("admin.shop.reload"), null, p -> ran(p, "chartercurrency shop reload", tools)));
        }
        if (BookCommands.has(player.level().getServer(), "chartercurrency stats")) {
            out.add(go(player, Text.get("admin.currency.stats"), null, p -> ran(p, "chartercurrency stats", tools)));
        }
        if (BookCommands.has(player.level().getServer(), "chartercurrency reload")) {
            out.add(go(player, Text.get("admin.currency.reload"), null, p -> ran(p, "chartercurrency reload", tools)));
        }
        return out;
    }

    static List<BookButton> kingdomButtons(ServerPlayer player, OrgId id) {
        List<BookButton> out = new ArrayList<>();
        if (currency(player)) out.add(go(player, Text.get("admin.treasury.button"), null, p -> treasury(p, id, null)));
        return out;
    }

    static List<BookButton> playerButtons(ServerPlayer player, UUID uuid) {
        List<BookButton> out = new ArrayList<>();
        if (currency(player)) out.add(go(player, Text.get("admin.money.button"), null, p -> money(p, uuid, null)));
        return out;
    }

    // ---- Charter Currency: banks, mints, shopkeepers ----

    static void banks(ServerPlayer player, Result notice) {
        Page again = AdminCurrencyPages::banks;
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(go(player, Text.get("admin.banks.give"), null, p -> ran(p, "chartercurrency bank give", again)));
        buttons.add(go(player, Text.get("admin.banks.list"), null, p -> ran(p, "chartercurrency bank list", again)));
        buttons.add(go(player, Text.get("admin.banks.forget"), null, AdminCurrencyPages::forgetForm));
        buttons.add(go(player, Text.get("admin.banks.mint_bind"), null, p -> ran(p, "chartercurrency mint bind", again)));
        buttons.add(go(player, Text.get("admin.banks.mint_unbind"), null, p -> ran(p, "chartercurrency mint unbind", again)));
        buttons.add(go(player, Text.get("admin.banks.mint_list"), null, p -> ran(p, "chartercurrency mint list", again)));
        if (BookCommands.has(player.level().getServer(), "shopnpc")) {
            buttons.add(go(player, Text.get("admin.banks.npc_spawn"), null, p -> ran(p, "shopnpc spawn", again)));
            buttons.add(go(player, Text.get("admin.banks.npc_remove"), null, p -> ran(p, "shopnpc remove", again)));
        }
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.banks.title"),
                with(notice, List.of(BookDialogs.text(Text.get("admin.banks.intro")))), buttons, back(player)));
    }

    /** Forget a kingdom's Bank, picked from the kingdoms; asked first. */
    private static void forgetForm(ServerPlayer player) {
        List<String> ids = new ArrayList<>();
        List<String> shown = new ArrayList<>();
        for (charter.org.Organization org : AdminPages.kingdoms()) {
            ids.add(org.id.toString());
            shown.add(org.name());
        }
        if (ids.isEmpty()) {
            banks(player, failed(Text.get("admin.kingdoms.none")));
            return;
        }
        List<BookInput> inputs = List.of(BookDialogs.choice("kingdom", Text.get("admin.banks.kingdom"), ids, shown));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.banks.forget"),
                List.of(BookDialogs.text(Text.get("admin.banks.forget_intro"))), inputs,
                submit(player, Text.get("admin.banks.forget_yes"), inputs, (p, values) -> {
                    if (!ids.contains(values.get(0))) {
                        banks(p, failed(Text.get("admin.menu.form_bad")));
                        return;
                    }
                    ran(p, "chartercurrency bank forget " + FormValues.quote(values.get(0)), AdminCurrencyPages::banks);
                }),
                BookDialogs.back(player, p -> banks(p, null))));
    }

    // ---- a kingdom's treasury and Renown (Charter Currency) ----

    static void treasury(ServerPlayer player, OrgId id, Result notice) {
        Organization org = org(id);
        if (org == null) {
            AdminPages.kingdomList(player, null);
            return;
        }
        List<Component> body = new ArrayList<>();
        String balance = charter.mc.Treasury.balance(rt(), id);
        if (balance != null) body.add(BookDialogs.text(Text.get("book.faction.treasury", "balances", balance)));
        List<BookButton> buttons = new ArrayList<>();
        for (String op : List.of("add", "remove", "pay", "give", "renown_add", "renown_remove")) {
            buttons.add(go(player, Text.get("admin.treasury." + op), null, p -> treasuryForm(p, id, op)));
        }
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.treasury.title", "kingdom", org.name()), with(notice, body), buttons,
                BookDialogs.back(player, p -> AdminPages.kingdom(p, id, null))));
    }

    /** One amount (and a player for pay and give), read back on a confirm since money moves. */
    private static void treasuryForm(ServerPlayer player, OrgId id, String op) {
        Organization org = org(id);
        boolean toPlayer = op.equals("pay") || op.equals("give");
        List<String> online = onlineIds(player);
        if (org == null || (toPlayer && online.isEmpty())) {
            treasury(player, id, failed(Text.get("admin.menu.nobody")));
            return;
        }
        List<BookInput> inputs = new ArrayList<>();
        if (toPlayer) inputs.add(BookDialogs.choice("player", Text.get("admin.give.player"), online, onlineShown(player, online)));
        inputs.add(BookDialogs.textInput("amount", Text.get(op.startsWith("renown") ? "admin.treasury.renown_amount" : "admin.treasury.amount"), "", NUMBER_MAX));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.treasury." + op),
                List.of(BookDialogs.text(Text.get("admin.treasury." + op + "_intro", "kingdom", org.name()))), inputs,
                submit(player, Text.get("admin.money.next"), inputs, (p, values) -> {
                    var amount = FormValues.integer(values.get(values.size() - 1));
                    ServerPlayer to = toPlayer ? online(p, values.get(0)) : null;
                    if (amount.isEmpty() || amount.getAsInt() < 1 || (toPlayer && to == null)) {
                        treasury(p, id, failed(Text.get("admin.money.bad")));
                        return;
                    }
                    String ref = FormValues.quote(id.toString());
                    String command = switch (op) {
                        case "renown_add" -> "chartercurrency renown add " + ref + " " + amount.getAsInt();
                        case "renown_remove" -> "chartercurrency renown remove " + ref + " " + amount.getAsInt();
                        case "pay", "give" -> "chartercurrency treasury " + op + " " + ref + " " + to.getPlainTextName() + " " + amount.getAsInt();
                        default -> "chartercurrency treasury " + op + " " + ref + " " + amount.getAsInt();
                    };
                    String said = Text.get("admin.money.ask", "what", Text.get("admin.treasury." + op), "amount", amount.getAsInt(),
                            "who", to != null ? to.getPlainTextName() : org.name());
                    ask(p, Text.get("admin.treasury." + op), said, Text.get("admin.money.yes"), command,
                            (pp, n) -> treasury(pp, id, n));
                }),
                BookDialogs.back(player, p -> treasury(p, id, null))));
    }

    private static ServerPlayer online(ServerPlayer player, String uuid) {
        try {
            return player.level().getServer().getPlayerList().getPlayer(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ---- a player's coin and Valor (Charter Currency) ----

    static void money(ServerPlayer player, UUID uuid, Result notice) {
        String name = rt().describe.player(new PlayerId(uuid));
        List<Component> body = notice == null ? BookCommands.lines(AdminCommandRunner.run(player, "chartercurrency balance " + name)) : List.of();
        List<BookButton> buttons = new ArrayList<>();
        for (String op : List.of("set", "add", "remove", "fine", "valor")) {
            buttons.add(go(player, Text.get("admin.money." + op), null, p -> moneyForm(p, uuid, op)));
        }
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.money.title", "player", name), with(notice, body), buttons,
                BookDialogs.back(player, p -> AdminPages.playerPage(p, uuid, null))));
    }

    /** One amount in whole Sovereigns (Valor for a pledge credit), read back on a confirm. */
    private static void moneyForm(ServerPlayer player, UUID uuid, String op) {
        String name = rt().describe.player(new PlayerId(uuid));
        List<BookInput> inputs = List.of(BookDialogs.textInput("amount",
                Text.get(op.equals("valor") ? "admin.money.valor_amount" : "admin.treasury.amount"), "", NUMBER_MAX));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.money." + op),
                List.of(BookDialogs.text(Text.get("admin.money." + op + "_intro", "player", name))), inputs,
                submit(player, Text.get("admin.money.next"), inputs, (p, values) -> {
                    var amount = FormValues.integer(values.get(0));
                    if (amount.isEmpty() || amount.getAsInt() < (op.equals("set") ? 0 : 1) || !name.matches("[A-Za-z0-9_.]{1,32}")) {
                        money(p, uuid, failed(Text.get("admin.money.bad")));
                        return;
                    }
                    int n = amount.getAsInt();
                    String command = switch (op) {
                        case "fine" -> "chartercurrency fine " + name + " " + n;
                        case "valor" -> "valor admin pledge " + name + " " + n;
                        default -> "chartercurrency " + op + " " + name + " " + n + " coin";
                    };
                    ask(p, Text.get("admin.money." + op), Text.get("admin.money.ask", "what", Text.get("admin.money." + op),
                            "amount", n, "who", name), Text.get("admin.money.yes"), command, (pp, r) -> money(pp, uuid, r));
                }),
                BookDialogs.back(player, p -> money(p, uuid, null))));
    }
}
