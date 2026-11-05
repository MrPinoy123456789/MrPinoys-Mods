package fortune.gametest;

import fortune.core.Claims;
import fortune.core.PlayerRecord;
import fortune.core.Settings;
import fortune.mc.FortuneService;
import fortune.mc.MachineGui;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Fortune Tickets in a running server. The payout command tags the player, so a test sees exactly whether it ran: the
 * tag from the day's spin is taken off first, and a ticket's spin must not put it back.
 */
public final class FortuneTicketGameTest {

    /** The day's spin, paid, with the payout tag taken off again. */
    private static void spendTheDay(FortuneService service, ServerPlayer player, GameTestHelper helper) {
        helper.assertTrue(service.pull(player, null) instanceof FortuneService.Pull.Spun, "The day's spin did not go");
        service.deliver(player);
        helper.assertTrue(player.entityTags().contains(FortuneKit.PAID_TAG), "The day's spin did not pay");
        player.removeTag(FortuneKit.PAID_TAG);
    }

    private static int run(GameTestHelper helper, String command) {
        CommandSourceStack console = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, console);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    @GameTest
    public void aTicketIsExactlyOneMorePullThatPaysNoValorAndLeavesTheCalendar(GameTestHelper helper) {
        FortuneService service = FortuneKit.service(helper);
        ServerPlayer player = FortuneKit.player(helper);
        spendTheDay(service, player, helper);
        PlayerRecord record = service.record(player.getUUID());

        helper.assertTrue(service.pull(player, null) instanceof FortuneService.Pull.Refused, "A second pull went with no ticket");
        helper.assertTrue(run(helper, "fortune admin ticket give " + player.getUUID()) == 1, "The console could not give a ticket");
        helper.assertTrue(record.tickets == 1, "The command did not give exactly one ticket: " + record.tickets);
        helper.assertTrue(service.canPull(player.getUUID()) && !service.canSpinToday(player.getUUID()), "A ticket changed the day's spin");

        int position = record.weekPosition;
        int streak = record.streak;
        int claims = record.totalClaims;
        long day = record.lastClaimDay;
        List<String> week = new ArrayList<>(record.weekSymbols);

        FortuneService.Pull pull = service.pull(player, null);
        helper.assertTrue(pull instanceof FortuneService.Pull.Spun, "The ticket did not spin");
        FortuneService.Pull.Spun spun = (FortuneService.Pull.Spun) pull;
        helper.assertTrue(spun.spin().plan().kind() == Claims.Kind.TICKET, "It was not a ticket's spin");
        helper.assertTrue(spun.spin().reward().level() == 0, "The ticket spin carries Valor");
        helper.assertTrue(spun.milestone() == 0, "A ticket reached a milestone");
        helper.assertTrue(record.tickets == 0, "The ticket was not used");
        helper.assertTrue(record.payPending && record.pendingNoValor, "The no Valor mark was not saved with the reward");

        service.deliver(player);
        helper.assertTrue(!player.entityTags().contains(FortuneKit.PAID_TAG), "The payout command ran on a ticket's spin");
        helper.assertTrue(!record.payPending && !record.pendingNoValor, "The ticket's reward stayed pending");
        helper.assertTrue(record.weekPosition == position && record.streak == streak && record.totalClaims == claims
                        && record.lastClaimDay == day && record.weekSymbols.equals(week),
                "A ticket moved the calendar");
        helper.assertTrue(service.pull(player, null) instanceof FortuneService.Pull.Refused, "One ticket gave two pulls");

        // An operator reset still gives back the day's spin, which the ticket never touched.
        helper.assertTrue(service.reset(player.getUUID()), "The reset was refused after a ticket");
        helper.assertTrue(record.totalClaims == claims - 1, "The reset undid more than the day's spin");
        helper.succeed();
    }

    @GameTest
    public void aTicketWaitsForTheDaysOwnSpin(GameTestHelper helper) {
        FortuneService service = FortuneKit.service(helper);
        ServerPlayer player = FortuneKit.player(helper);
        helper.assertTrue(service.giveTickets(player.getUUID(), "Tester", 2), "The tickets were not given");
        FortuneService.Pull pull = service.pull(player, null);
        helper.assertTrue(pull instanceof FortuneService.Pull.Spun spun && spun.spin().plan().kind() != Claims.Kind.TICKET,
                "A ticket went before the day's spin");
        helper.assertTrue(service.record(player.getUUID()).tickets == 2, "The day's spin used a ticket");
        service.deliver(player);
        helper.assertTrue(player.entityTags().contains(FortuneKit.PAID_TAG), "The day's spin stopped paying");
        helper.succeed();
    }

    @GameTest
    public void aTicketsSpinLeftPendingStillPaysNoValorOnTheNextJoin(GameTestHelper helper) {
        FortuneService service = FortuneKit.service(helper);
        ServerPlayer player = FortuneKit.player(helper);
        spendTheDay(service, player, helper);
        service.giveTickets(player.getUUID(), "Tester", 1);
        helper.assertTrue(service.pull(player, null) instanceof FortuneService.Pull.Spun, "The ticket did not spin");

        // Left mid spin. The items are fixed by hand: most rows of the normal table have none.
        PlayerRecord record = service.record(player.getUUID());
        record.pendingExtras = new ArrayList<>(List.of(new Settings.Extra("minecraft:diamond", 3)));
        service.finishPending(player);
        helper.assertTrue(!player.entityTags().contains(FortuneKit.PAID_TAG), "Finishing on join paid Valor");
        helper.assertTrue(player.getInventory().countItem(Items.DIAMOND) == 3, "Finishing on join lost the items");
        helper.succeed();
    }

    @GameTest
    public void theMachineSaysSoAndThePullWorksFromTheWindow(GameTestHelper helper) {
        FortuneService service = FortuneKit.service(helper);
        ServerPlayer player = FortuneKit.player(helper);
        spendTheDay(service, player, helper);

        MachineGui before = service.open(player, null);
        String noTicket = before.getGuiElement(MachineGui.LEVER).getItemStack().getHoverName().getString();
        helper.assertTrue(noTicket.contains("tomorrow"), "With no ticket the lever says: " + noTicket);
        before.close();

        service.giveTickets(player.getUUID(), "Tester", 1);
        MachineGui gui = service.open(player, null);
        String lever = gui.getGuiElement(MachineGui.LEVER).getItemStack().getHoverName().getString();
        helper.assertTrue(lever.contains("Fortune Ticket"), "The lever does not name the ticket: " + lever);
        gui.pullLever();
        helper.assertTrue(gui.spinning(), "The window did not spin the ticket");
        gui.advance(200);
        helper.assertTrue(gui.revealed() && !player.entityTags().contains(FortuneKit.PAID_TAG), "The reveal paid Valor");
        String after = gui.getGuiElement(MachineGui.LEVER).getItemStack().getHoverName().getString();
        helper.assertTrue(after.contains("tomorrow"), "With the ticket used the lever says: " + after);
        gui.close();
        helper.succeed();
    }

    @GameTest
    public void theCommandRefusesAPlayerTheServerHasNotSeen(GameTestHelper helper) {
        FortuneKit.service(helper);
        helper.assertTrue(run(helper, "fortune admin ticket give Nobody_Here") == 0, "A ticket went to nobody");
        helper.assertTrue(run(helper, "fortune admin ticket give 00000000-0000-0000-0000-00000000dead") == 0, "A ticket went to a stray uuid");
        helper.succeed();
    }
}
