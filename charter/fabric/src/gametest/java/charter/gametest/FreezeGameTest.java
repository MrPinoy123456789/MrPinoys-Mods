package charter.gametest;

import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.moderation.Freeze;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

/**
 * Staff freeze (owner, 2026-11-13): staff freeze a player by name or id, who is then held on the spot, refused items,
 * attacks, teleports and commands other than chat, takes no damage and is listed; unfreeze lets them go. A player who
 * is not staff cannot freeze anyone. Runs in one tick.
 */
public final class FreezeGameTest {

    private static void as(ServerPlayer p, String command) {
        p.level().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), command);
    }

    @GameTest(maxTicks = 100)
    public void staffFreezeAndUnfreeze(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            ServerPlayer op = kit.outsider();
            kit.server.getPlayerList().op(op.nameAndId(), java.util.Optional.of(
                    net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
            ServerPlayer held = kit.outsider();
            ServerPlayer other = kit.outsider();
            PlayerId heldId = new PlayerId(held.getUUID());
            rt.state.touch(heldId, "FrozenFred", rt.clock.now());
            try {
                // Not staff: nothing happens.
                as(other, "freeze " + held.getUUID());
                helper.assertTrue(!Freeze.frozen(held), "A player who is not staff froze someone");

                as(op, "freeze " + held.getUUID());
                helper.assertTrue(Freeze.frozen(held), "Staff could not freeze");
                helper.assertTrue(rt.state.knownPlayer(heldId).orElseThrow().frozenBy.length() > 0, "Nobody is named as the freezer");
                helper.assertTrue(Freeze.frozenList(rt).stream().anyMatch(l -> l.contains(rt.state.knownPlayer(heldId).orElseThrow().name)), "The list does not show the frozen player");

                // Held on the spot.
                BlockPos at = held.blockPosition();
                held.teleportTo(held.getX() + 6, held.getY(), held.getZ());
                Freeze.tend(kit.server);
                helper.assertTrue(held.blockPosition().distManhattan(at) <= 1, "The frozen player was not put back: " + held.blockPosition() + " vs " + at);

                // No items, no attacks, no damage, no teleports, no commands but chat.
                helper.assertTrue(UseItemCallback.EVENT.invoker().interact(held, kit.level, InteractionHand.MAIN_HAND) == InteractionResult.FAIL,
                        "A frozen player used an item");
                helper.assertTrue(AttackEntityCallback.EVENT.invoker().interact(held, kit.level, InteractionHand.MAIN_HAND, other, null) == InteractionResult.FAIL,
                        "A frozen player attacked");
                float health = held.getHealth();
                held.hurtServer(kit.level, kit.level.damageSources().generic(), 6.0f);
                helper.assertTrue(held.getHealth() == health, "A frozen player took damage");
                float otherHealth = other.getHealth();
                other.hurtServer(kit.level, kit.level.damageSources().playerAttack(held), 6.0f);
                helper.assertTrue(other.getHealth() == otherHealth, "A frozen player hurt someone");
                helper.assertTrue(charter.mc.combat.Capture.holdsTeleport(held), "A frozen player may teleport");
                helper.assertTrue(charter.mc.justice.CommandGate.blocked(held.createCommandSourceStack(), "spawn"), "A frozen player ran /spawn");
                helper.assertTrue(!charter.mc.justice.CommandGate.blocked(held.createCommandSourceStack(), "msg someone hi"), "A frozen player cannot message");

                // Twice is refused; unfreeze lets them go.
                as(op, "unfreeze " + held.getUUID());
                helper.assertTrue(!Freeze.frozen(held), "Unfreeze did not let them go");
                BlockPos free = held.blockPosition().offset(4, 0, 0);
                held.teleportTo(free.getX() + 0.5, held.getY(), free.getZ() + 0.5);
                Freeze.tend(kit.server);
                helper.assertTrue(held.blockPosition().distManhattan(free) <= 1, "An unfrozen player was still held");
                helper.assertTrue(rt.state.knownPlayer(heldId).orElseThrow().frozenBy.isEmpty(), "The list still shows them");

                // The Discord path runs the same command under /charter admin.
                as(op, "charter admin freeze " + held.getUUID());
                helper.assertTrue(Freeze.frozen(held), "/charter admin freeze did not freeze");
                as(op, "charter admin unfreeze " + held.getUUID());
                helper.assertTrue(!Freeze.frozen(held), "/charter admin unfreeze did not unfreeze");
                helper.succeed();
            } finally {
                var r = rt.state.knownPlayer(heldId).orElse(null);
                if (r != null) r.frozenBy = "";
                kit.server.getPlayerList().deop(op.nameAndId());
            }
        }
    }
}
