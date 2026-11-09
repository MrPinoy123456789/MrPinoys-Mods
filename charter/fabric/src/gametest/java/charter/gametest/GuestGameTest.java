package charter.gametest;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.GuestPages;
import charter.mc.book.MemberPages;
import charter.mc.land.KeepGate;
import charter.mc.land.Protection;
import charter.org.Guests;
import charter.org.actions.AddGuest;
import charter.org.actions.RenameGuestRole;
import charter.siege.WarBook;
import charter.time.Durations;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Guest roles on a kingdom's land, through the real event and item paths: each of the five roles gets exactly its four
 * rights (doors, chests, farming, building) and a stranger none; breaking a chest or placing a hopper needs the right
 * to chests too; a timed pass runs out; a war or a raid puts rights on hold; the keep's core fixtures and the kingdom's
 * governance stay out of every guest's reach; a guest walks into a closed keep; and the book and the admin command
 * add and remove guests.
 */
public final class GuestGameTest {

    private static PlayerId id(ServerPlayer p) {
        return new PlayerId(p.getUUID());
    }

    private static OrgId kingdom(LandKit kit, ServerPlayer lord) {
        return kit.rt.state.root(kit.orgOf(lord));
    }

    private static void guest(GameTestHelper helper, LandKit kit, OrgId k, ServerPlayer who, String role, long term) {
        kit.rt.state.touch(id(who), "guest" + role, kit.rt.clock.now());
        helper.assertTrue(kit.rt.engine.run(new Actor.Admin("gametest"), new AddGuest(k, id(who), role, term)).done(),
                "Could not make a " + role + " guest");
    }

    private static InteractionResult use(LandKit kit, ServerPlayer player, BlockPos pos, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        return UseBlockCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, hit);
    }

    private static InteractionResult hit(LandKit kit, ServerPlayer player, BlockPos pos) {
        return AttackBlockCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, pos, Direction.UP);
    }

    private static <T extends Entity> T spawn(LandKit kit, net.minecraft.world.entity.EntityType<T> type, BlockPos at) {
        T e = type.create(kit.level, EntitySpawnReason.COMMAND);
        e.snapTo(at.getX() + 0.5, kit.y, at.getZ() + 0.5);
        kit.level.addFreshEntity(e);
        return e;
    }

    /** A guest who may build can break a minecart through its own damage path too, and a stranger still cannot (2026-11-09). */
    @GameTest(maxTicks = 200)
    public void aBuildingGuestCanBreakACart(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Carts");
            kit.keep(lord);
            OrgId k = kingdom(kit, lord);
            ServerPlayer stranger = kit.outsider();
            ServerPlayer friend = kit.outsider();
            guest(helper, kit, k, friend, Guests.FRIEND, 0);
            var cart = spawn(kit, EntityTypes.MINECART, kit.pos(4, -4));
            helper.assertFalse(cart.hurtServer(kit.level, kit.level.damageSources().playerAttack(stranger), 1f),
                    "a stranger cannot hurt a kingdom's cart");
            helper.assertTrue(cart.hurtServer(kit.level, kit.level.damageSources().playerAttack(friend), 1f),
                    "a Friend guest can");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void eachRoleGetsExactlyItsRights(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Roles");
            kit.keep(lord);
            OrgId k = kingdom(kit, lord);
            // All in the keep's ring chunk, east of the border.
            BlockPos lever = kit.pos(4, -4);
            kit.level.setBlockAndUpdate(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
            BlockPos chest = kit.pos(6, -4);
            kit.level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            BlockPos wheat = kit.pos(8, -4);
            kit.level.setBlockAndUpdate(wheat.below(), Blocks.FARMLAND.defaultBlockState());
            kit.level.setBlockAndUpdate(wheat, Blocks.WHEAT.defaultBlockState());
            BlockPos wall = kit.pos(10, -4);
            kit.level.setBlockAndUpdate(wall, Blocks.COBBLESTONE.defaultBlockState());
            var cow = spawn(kit, EntityTypes.COW, kit.pos(12, -6));

            record Want(String role, boolean doors, boolean chests, boolean farming, boolean building) {
            }
            List<Want> wants = List.of(
                    new Want(null, false, false, false, false),
                    new Want(Guests.VISITOR, true, false, false, false),
                    new Want(Guests.TRADER, true, true, false, false),
                    new Want(Guests.FARMHAND, true, false, true, false),
                    new Want(Guests.BUILDER, true, false, false, true),
                    new Want(Guests.FRIEND, true, true, true, true));
            List<String> wrong = new ArrayList<>();
            int row = 0;
            for (Want w : wants) {
                ServerPlayer p = kit.outsider();
                if (w.role() != null) guest(helper, kit, k, p, w.role(), 0);
                String who = w.role() == null ? "a stranger" : "a " + w.role();
                if ((use(kit, p, lever, ItemStack.EMPTY) == InteractionResult.PASS) != w.doors()) wrong.add(who + ": lever");
                if ((use(kit, p, chest, ItemStack.EMPTY) == InteractionResult.PASS) != w.chests()) wrong.add(who + ": chest");
                if ((hit(kit, p, wheat) == InteractionResult.PASS) != w.farming()) wrong.add(who + ": breaking wheat");
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT));
                boolean fed = UseEntityCallback.EVENT.invoker().interact(p, kit.level, InteractionHand.MAIN_HAND, cow, null) == InteractionResult.PASS;
                if (fed != w.farming()) wrong.add(who + ": feeding a cow");
                if ((hit(kit, p, wall) == InteractionResult.PASS) != w.building()) wrong.add(who + ": breaking cobblestone");
                // Placing for real, through the item path: cobblestone is building, seeds on farmland are farming.
                BlockPos stone = kit.pos(4 + row * 2, 4);
                kit.placeOn(p, new ItemStack(Items.COBBLESTONE), stone);
                if (kit.level.getBlockState(stone).is(Blocks.COBBLESTONE) != w.building()) wrong.add(who + ": placing cobblestone");
                BlockPos seed = kit.pos(4 + row * 2, 6);
                kit.level.setBlockAndUpdate(seed.below(), Blocks.FARMLAND.defaultBlockState());
                kit.placeOn(p, new ItemStack(Items.WHEAT_SEEDS), seed);
                if (kit.level.getBlockState(seed).is(Blocks.WHEAT) != w.farming()) wrong.add(who + ": planting seeds");
                row++;
            }
            helper.assertTrue(wrong.isEmpty(), "Guest rights were wrong: " + wrong);
            cow.discard();
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aChestOrAHopperNeedsTheRightToChests(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Hoppers");
            kit.keep(lord);
            OrgId k = kingdom(kit, lord);
            ServerPlayer builder = kit.outsider();
            ServerPlayer friend = kit.outsider();
            guest(helper, kit, k, builder, Guests.BUILDER, 0);
            guest(helper, kit, k, friend, Guests.FRIEND, 0);
            BlockPos chest = kit.pos(6, 2);
            kit.level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            kit.level.setChunkForced(chest.getX() >> 4, chest.getZ() >> 4, true);
            builder.gameMode.destroyBlock(chest);
            helper.assertTrue(kit.level.getBlockState(chest).is(Blocks.CHEST), "A Builder broke a chest open");
            BlockPos hopper = kit.pos(8, 2);
            kit.placeOn(builder, new ItemStack(Items.HOPPER), hopper);
            helper.assertTrue(!kit.level.getBlockState(hopper).is(Blocks.HOPPER), "A Builder placed a hopper");
            friend.gameMode.destroyBlock(chest);
            helper.assertTrue(kit.level.getBlockState(chest).isAir(), "A Friend could not break a chest");
            kit.placeOn(friend, new ItemStack(Items.HOPPER), hopper);
            helper.assertTrue(kit.level.getBlockState(hopper).is(Blocks.HOPPER), "A Friend could not place a hopper");

            BlockPos rail = kit.pos(10, 2);
            kit.level.setBlockAndUpdate(rail, Blocks.RAIL.defaultBlockState());
            helper.assertTrue(use(kit, builder, rail, new ItemStack(Items.HOPPER_MINECART)) == InteractionResult.FAIL,
                    "A Builder set a hopper cart down");
            helper.assertTrue(use(kit, friend, rail, new ItemStack(Items.HOPPER_MINECART)) == InteractionResult.PASS,
                    "A Friend could not set a hopper cart down");
            helper.assertTrue(use(kit, builder, rail, new ItemStack(Items.MINECART)) == InteractionResult.PASS,
                    "A Builder could not set a plain cart down");

            // Lava is fire: no guest pours it, a Friend included. Water is building.
            BlockPos pool = kit.pos(12, 2);
            for (ServerPlayer p : List.of(builder, friend)) {
                p.snapTo(pool.getX() + 0.5, pool.getY(), pool.getZ() + 0.5, 0, 90);
                var aim = p.pick(p.blockInteractionRange(), 0.0F, true);
                helper.assertTrue(aim instanceof BlockHitResult b && b.getType() != net.minecraft.world.phys.HitResult.Type.MISS
                        && Protection.claimed(kit.level, b.getBlockPos()), "The test's guest does not aim at the keep's floor: " + aim.getLocation());
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LAVA_BUCKET));
                helper.assertTrue(net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.invoker()
                        .interact(p, kit.level, InteractionHand.MAIN_HAND) == InteractionResult.FAIL,
                        (p == friend ? "A Friend" : "A Builder") + " poured lava");
            }
            friend.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
            helper.assertTrue(net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.invoker()
                    .interact(friend, kit.level, InteractionHand.MAIN_HAND) == InteractionResult.PASS, "A Friend could not pour water");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aTimedPassRunsOut(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Hourly");
            kit.keep(lord);
            OrgId k = kingdom(kit, lord);
            ServerPlayer p = kit.outsider();
            BlockPos wall = kit.pos(8, 0);
            long now = kit.rt.clock.now();
            kit.rt.state.guests.restorePass(new Guests.Pass(k, id(p), Guests.FRIEND, now - Durations.hours(2), now - 1));
            helper.assertTrue(!Protection.mayAct(p, kit.level, wall, Guests.Right.BUILDING), "A pass that ran out still let a guest build");
            guest(helper, kit, k, p, Guests.FRIEND, Durations.hours(1));
            helper.assertTrue(Protection.mayAct(p, kit.level, wall, Guests.Right.BUILDING), "An hour's Friend could not build");
            helper.assertTrue(Guests.pass(kit.rt.state, now + Durations.minutes(30)).isEmpty(), "The sweep ended a pass early");
            var swept = Guests.pass(kit.rt.state, now + Durations.hours(2));
            helper.assertTrue(swept.size() == 1 && swept.get(0) instanceof charter.org.GuestEvents.GuestExpired,
                    "The sweep did not end the hour's pass: " + swept);
            helper.assertTrue(!Protection.mayAct(p, kit.level, wall, Guests.Right.BUILDING), "A swept pass still let a guest build");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aWarOrARaidPutsAGuestOnHold(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Host");
            kit.keep(lord);
            OrgId k = kingdom(kit, lord);
            ServerPlayer foe = kit.faction("Foe");
            OrgId theirs = kingdom(kit, foe);
            guest(helper, kit, k, foe, Guests.FRIEND, 0);
            ServerPlayer trader = kit.outsider();
            guest(helper, kit, k, trader, Guests.TRADER, 0);
            BlockPos wall = kit.pos(8, 0);
            helper.assertTrue(Protection.mayAct(foe, kit.level, wall, Guests.Right.BUILDING), "A Friend from another kingdom could not build");

            WarBook.Goal goal = new WarBook.Goal();
            goal.attacker = theirs;
            goal.defender = k;
            goal.outpost = new CoreId(new UUID(7, 7));
            kit.rt.state.wars.goals.add(goal);
            try {
                helper.assertTrue(!Protection.mayAct(foe, kit.level, wall, Guests.Right.BUILDING), "A guest at war with the kingdom could still build");
                helper.assertTrue(!Protection.mayAct(foe, kit.level, wall, Guests.Right.DOORS), "A guest at war with the kingdom could still open doors");
                helper.assertTrue(Protection.mayAct(trader, kit.level, wall, Guests.Right.CONTAINERS), "A war of another kingdom paused an unrelated guest");
            } finally {
                kit.rt.state.wars.goals.remove(goal);
            }
            helper.assertTrue(Protection.mayAct(foe, kit.level, wall, Guests.Right.BUILDING), "The guest's rights did not come back after the war");

            PlayerId raider = id(trader);
            Guests.Pause raid = (state, kingdom, g, now) -> g.equals(raider) && kingdom.equals(k);
            Guests.addPause(raid);
            try {
                helper.assertTrue(!Protection.mayAct(trader, kit.level, wall, Guests.Right.CONTAINERS), "A guest on a raid could still open chests");
            } finally {
                Guests.removePause(raid);
            }
            helper.assertTrue(Protection.mayAct(trader, kit.level, wall, Guests.Right.CONTAINERS), "The guest's rights did not come back after the raid");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void theCoreFixturesAndGovernanceStayOutOfReach(GameTestHelper helper) {
        boolean coreKnob = charter.mc.CharterServer.runtime().knobs.coreChunkMembersBuild;
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Core");
            kit.keep(lord);
            OrgId k = kingdom(kit, lord);
            ServerPlayer friend = kit.outsider();
            guest(helper, kit, k, friend, Guests.FRIEND, 0);
            BlockPos nexus = kit.nexusPos();
            helper.assertTrue(Protection.coreFixture(kit.level, nexus), "The Nexus is not a core fixture");
            for (Guests.Right right : Guests.Right.values()) {
                helper.assertTrue(!Protection.mayAct(friend, kit.level, nexus, right), "A Friend may touch the Nexus with " + right);
            }
            kit.level.setChunkForced(nexus.getX() >> 4, nexus.getZ() >> 4, true);
            friend.gameMode.destroyBlock(nexus);
            helper.assertTrue(Protection.fixtureAt(kit.level, nexus) != null && !kit.level.getBlockState(nexus).isAir(), "A Friend broke the Nexus");

            BlockPos core = nexus.offset(3, 0, 3);
            kit.rt.knobs.coreChunkMembersBuild = true;
            helper.assertTrue(Protection.mayAct(friend, kit.level, core, Guests.Right.BUILDING), "A Friend could not build beside the Nexus");
            kit.rt.knobs.coreChunkMembersBuild = false;
            helper.assertTrue(!Protection.mayAct(friend, kit.level, core, Guests.Right.BUILDING),
                    "A Friend built in a core chunk the kingdom's own members may not");
            kit.rt.knobs.coreChunkMembersBuild = coreKnob;

            ServerPlayer other = kit.outsider();
            Outcome add = kit.rt.engine.run(new Actor.Player(id(friend)), new AddGuest(k, id(other), Guests.FRIEND, 0));
            helper.assertTrue(add instanceof Outcome.Refused, "A guest let another guest in");
            Outcome rename = kit.rt.engine.run(new Actor.Player(id(friend)), new RenameGuestRole(k, Guests.FRIEND, "Owner"));
            helper.assertTrue(rename instanceof Outcome.Refused, "A guest renamed a guest role");
            helper.assertTrue(!Protection.mayAct(friend, kit.level, kit.pos(8, 0)), "A plain members only act let a guest through");
            helper.succeed();
        } finally {
            charter.mc.CharterServer.runtime().knobs.coreChunkMembersBuild = coreKnob;
        }
    }

    @GameTest(maxTicks = 100)
    public void aGuestWalksIntoAClosedKeep(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean closed = kit.rt.knobs.closedKeeps;
        try {
            ServerPlayer lord = kit.faction("Gate");
            kit.keep(lord);
            OrgId k = kingdom(kit, lord);
            kit.rt.knobs.closedKeeps = true;
            ServerPlayer stranger = kit.outsider();
            ServerPlayer visitor = kit.outsider();
            guest(helper, kit, k, visitor, Guests.VISITOR, 0);
            BlockPos inside = kit.nexusPos().offset(2, 0, 2);
            String dimension = Protection.dimension(kit.level);

            stranger.teleportTo(inside.getX(), kit.y, inside.getZ());
            KeepGate.check(stranger, kit.rt);
            helper.assertTrue(kit.rt.claims.at(dimension, stranger.chunkPosition().x(), stranger.chunkPosition().z()) == null,
                    "A stranger stayed inside a closed keep");
            visitor.teleportTo(inside.getX(), kit.y, inside.getZ());
            KeepGate.check(visitor, kit.rt);
            helper.assertTrue(kit.rt.claims.at(dimension, visitor.chunkPosition().x(), visitor.chunkPosition().z()) != null,
                    "A Visitor was put out of a closed keep");

            PlayerId held = id(visitor);
            Guests.Pause raid = (state, kingdom, g, now) -> g.equals(held);
            Guests.addPause(raid);
            try {
                KeepGate.check(visitor, kit.rt);
                helper.assertTrue(kit.rt.claims.at(dimension, visitor.chunkPosition().x(), visitor.chunkPosition().z()) == null,
                        "A guest on hold stayed inside a closed keep");
            } finally {
                Guests.removePause(raid);
            }
            helper.succeed();
        } finally {
            kit.rt.knobs.closedKeeps = closed;
            kit.close();
        }
    }

    private static void press(GameTestHelper helper, ServerPlayer player, String label) {
        var tokens = charter.mc.cmd.CharterCommands.tokens();
        String token = tokens.newest(player.getUUID(), label).orElse(null);
        helper.assertTrue(token != null, "No [" + label + "] button was shown on " + shownTitle(player) + ": " + labels(player));
        tokens.take(token, player.getUUID(), System.currentTimeMillis()).orElseThrow().accept(player);
    }

    private static void submit(GameTestHelper helper, ServerPlayer player, String label, List<String> values) {
        var forms = charter.mc.cmd.CharterCommands.forms();
        String token = forms.newest(player.getUUID(), label).orElse(null);
        helper.assertTrue(token != null, "No [" + label + "] submit button was shown on " + shownTitle(player));
        forms.take(token, player.getUUID(), System.currentTimeMillis()).orElseThrow()
                .accept(new charter.mc.cmd.CharterCommands.Form(player, charter.mc.book.FormValues.join(values)));
    }

    private static String shownTitle(ServerPlayer player) {
        BookScreen screen = BookDialogs.LAST.get(player.getUUID());
        return screen == null ? "no page" : screen.title();
    }

    private static List<String> labels(ServerPlayer player) {
        BookScreen screen = BookDialogs.LAST.get(player.getUUID());
        return screen == null ? List.of() : screen.allButtons().stream().map(BookButton::label).toList();
    }

    private static void checkPage(GameTestHelper helper, ServerPlayer player) {
        BookScreen page = BookDialogs.LAST.get(player.getUUID());
        helper.assertTrue(page != null && page.violations().isEmpty(), "The page " + shownTitle(player) + ": "
                + (page == null ? null : page.violations()));
    }

    @GameTest(maxTicks = 100)
    public void theBookAndTheAdminCommandAddAndRemoveGuests(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Book");
            OrgId k = kingdom(kit, lord);
            ServerPlayer visitor = kit.outsider();
            kit.rt.state.touch(id(visitor), "Vee", kit.rt.clock.now());
            ServerPlayer member = kit.outsider();

            MemberPages.faction(lord, null);
            checkPage(helper, lord);
            press(helper, lord, Text.get("book.guests.title"));
            checkPage(helper, lord);
            press(helper, lord, Text.get("book.guests.add"));
            checkPage(helper, lord);
            helper.assertTrue(BookDialogs.LAST.get(lord.getUUID()).kind() == BookScreen.Kind.FORM, "Add a guest is not one form");
            submit(helper, lord, Text.get("book.guests.add_send"),
                    List.of(visitor.getUUID().toString(), Guests.TRADER, Long.toString(Durations.days(1))));
            var pass = kit.rt.state.guests.live(kit.rt.state, k, id(visitor), kit.rt.clock.now());
            helper.assertTrue(pass.isPresent() && pass.get().role().equals(Guests.TRADER) && !pass.get().untimed(),
                    "The book did not make a day's Trader: " + pass);
            checkPage(helper, lord);

            press(helper, lord, Text.get("book.guests.roles"));
            checkPage(helper, lord);
            press(helper, lord, "Trader");
            checkPage(helper, lord);
            press(helper, lord, Text.get("book.guests.right_on", "right", Text.get("book.guests.right.containers")));
            helper.assertTrue(!kit.rt.state.guests.role(k, Guests.TRADER).orElseThrow().allows(Guests.Right.CONTAINERS),
                    "The toggle did not take chests from the Trader");

            GuestPages.list(lord, null);
            press(helper, lord, Text.get("book.guests.entry", "player", "Vee", "role", "Trader"));
            checkPage(helper, lord);
            press(helper, lord, Text.get("book.guests.remove"));
            press(helper, lord, Text.get("book.guests.remove_verb", "player", "Vee"));
            helper.assertTrue(kit.rt.state.guests.pass(k, id(visitor)).isEmpty(), "The book did not remove the guest");

            // A plain member sees the list but no way to change it.
            kit.rt.engine.run(new Actor.Admin("gametest"), new charter.org.actions.AddMember(k, id(member)));
            GuestPages.list(member, null);
            helper.assertTrue(!labels(member).contains(Text.get("book.guests.add")), "A plain member was offered Add a guest");

            String name = kit.rt.state.org(k).orElseThrow().name();
            var source = kit.server.createCommandSourceStack();
            kit.server.getCommands().performPrefixedCommand(source,
                    "charter admin guests \"" + name + "\" add " + visitor.getUUID() + " builder week");
            pass = kit.rt.state.guests.live(kit.rt.state, k, id(visitor), kit.rt.clock.now());
            helper.assertTrue(pass.isPresent() && pass.get().role().equals(Guests.BUILDER)
                    && pass.get().until() - pass.get().since() == Durations.days(7), "The admin command did not make a week's Builder: " + pass);
            kit.server.getCommands().performPrefixedCommand(source, "charter admin guests \"" + name + "\" remove " + visitor.getUUID());
            helper.assertTrue(kit.rt.state.guests.pass(k, id(visitor)).isEmpty(), "The admin command did not remove the guest");
            helper.succeed();
        }
    }
}
