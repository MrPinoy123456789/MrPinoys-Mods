package charter.gametest;

import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.justice.CommandGate;
import charter.mc.moderation.Freeze;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Staff freeze (owner, 2026-11-13, and the review of it): staff freeze a player by name or id; the player is held on
 * the spot (their own movement undone, a staff /tp moving the spot), refused items, blocks, attacks and every command
 * but chat, takes and deals no damage, is never downed or arrested, and is listed. A player frozen in the air is set on
 * the ground and lives when let go. A frozen staff member may still unfreeze. Runs in one tick.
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
            ServerPlayer air = kit.outsider();
            PlayerId heldId = new PlayerId(held.getUUID());
            try {
                // Not staff: nothing happens.
                as(other, "freeze " + held.getUUID());
                helper.assertTrue(!Freeze.frozen(held), "A player who is not staff froze someone");

                as(op, "freeze " + held.getUUID());
                helper.assertTrue(Freeze.frozen(held), "Staff could not freeze");
                helper.assertTrue(rt.state.knownPlayer(heldId).orElseThrow().frozenBy.length() > 0, "Nobody is named as the freezer");
                helper.assertTrue(Freeze.frozenList(rt).stream().anyMatch(l -> l.contains(rt.state.knownPlayer(heldId).orElseThrow().name)),
                        "The list does not show the frozen player");

                // Their own movement is undone.
                Vec3 at = held.position();
                held.setPos(at.x + 6, at.y, at.z);
                Freeze.tend(kit.server);
                helper.assertTrue(held.position().distanceTo(at) < 0.5, "The frozen player was not put back: " + held.position() + " vs " + at);

                // The server's own movement correction (a modified client walking off) does not move the spot.
                held.connection.teleport(at.x + 9, at.y, at.z, held.getYRot(), held.getXRot());
                Freeze.tend(kit.server);
                helper.assertTrue(held.position().distanceTo(at) < 0.5, "A movement correction moved the held spot: " + held.position());
                helper.assertTrue(Freeze.refusesPearl(held), "A frozen player's pearl would move them");

                // A staff /tp moves the spot: held where staff put them.
                BlockPos to = held.blockPosition().offset(3, 0, 0);
                as(op, "tp " + held.getUUID() + " " + (to.getX() + 0.5) + " " + held.getY() + " " + (to.getZ() + 0.5));
                Vec3 moved = held.position();
                helper.assertTrue(moved.distanceTo(at) > 2, "The staff /tp did not move the player");
                held.setPos(moved.x - 2, moved.y, moved.z);
                Freeze.tend(kit.server);
                helper.assertTrue(held.position().distanceTo(moved) < 0.5, "After a staff /tp the player was pulled back to the old spot: " + held.position());

                // No items, blocks, attacks, damage or capture, no lead arrest, no teleports, no commands but chat.
                helper.assertTrue(UseItemCallback.EVENT.invoker().interact(held, kit.level, InteractionHand.MAIN_HAND) == InteractionResult.FAIL,
                        "A frozen player used an item");
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(held.blockPosition().below()), Direction.UP, held.blockPosition().below(), false);
                helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(held, kit.level, InteractionHand.MAIN_HAND, hit) == InteractionResult.FAIL,
                        "A frozen player used a block");
                helper.assertTrue(AttackEntityCallback.EVENT.invoker().interact(held, kit.level, InteractionHand.MAIN_HAND, other, null) == InteractionResult.FAIL,
                        "A frozen player attacked");
                float health = held.getHealth();
                held.hurtServer(kit.level, kit.level.damageSources().playerAttack(other), 1000.0f);
                helper.assertTrue(held.isAlive() && held.getHealth() == health, "A frozen player took damage");
                helper.assertTrue(!charter.mc.combat.Capture.downed(held) && !charter.mc.combat.Capture.carried(held), "A frozen player was downed");
                float otherHealth = other.getHealth();
                other.hurtServer(kit.level, kit.level.damageSources().playerAttack(held), 6.0f);
                helper.assertTrue(other.getHealth() == otherHealth, "A frozen player hurt someone");
                other.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD));
                UseEntityCallback.EVENT.invoker().interact(other, kit.level, InteractionHand.MAIN_HAND, held, null);
                helper.assertTrue(!charter.mc.justice.Jail.held(heldId), "A frozen player was arrested with a lead");
                other.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                helper.assertTrue(charter.mc.combat.Capture.holdsTeleport(held), "A frozen player may teleport");
                helper.assertTrue(CommandGate.blocked(held.createCommandSourceStack(), "spawn"), "A frozen player ran /spawn");
                helper.assertTrue(CommandGate.blocked(held.createCommandSourceStack(), "minecraft:tp ~ ~ ~"), "A frozen player ran a namespaced teleport");
                helper.assertTrue(CommandGate.blocked(held.createCommandSourceStack(), "charter home"), "A frozen player ran /charter home");
                helper.assertTrue(!CommandGate.blocked(held.createCommandSourceStack(), "msg someone hi"), "A frozen player cannot message");

                // A frozen staff member may still unfreeze.
                as(op, "freeze " + op.getUUID());
                helper.assertTrue(Freeze.frozen(op) && !CommandGate.blocked(op.createCommandSourceStack(), "unfreeze " + op.getUUID()),
                        "A frozen staff member cannot unfreeze");
                as(op, "unfreeze " + op.getUUID());
                helper.assertTrue(!Freeze.frozen(op), "Staff could not unfreeze themselves");

                // Unfreeze lets them go.
                as(op, "unfreeze " + held.getUUID());
                helper.assertTrue(!Freeze.frozen(held), "Unfreeze did not let them go");
                Vec3 free = held.position().add(4, 0, 0);
                held.setPos(free.x, free.y, free.z);
                Freeze.tend(kit.server);
                helper.assertTrue(held.position().distanceTo(free) < 0.5, "An unfrozen player was still held");

                // Frozen in mid air: set on the ground, no fall distance kept, alive when let go.
                Vec3 ground = air.position();
                air.teleportTo(ground.x, ground.y + 10, ground.z);
                air.setOnGround(false);
                as(op, "freeze " + air.getUUID());
                helper.assertTrue(air.getY() < ground.y + 1.5, "A player frozen in the air was left up there: " + air.getY() + " vs " + ground.y);
                air.fallDistance = 80;
                Freeze.tend(kit.server);
                helper.assertTrue(air.fallDistance == 0, "Fall distance built up while frozen");
                as(op, "unfreeze " + air.getUUID());
                helper.assertTrue(air.isAlive() && air.fallDistance == 0, "A player let go after an air freeze still carries a fall");

                // Over lava: held where they are, not set on the lava. Over a deep drop: held there; let go with slow falling.
                ServerPlayer glider = kit.outsider();
                Vec3 base = glider.position();
                BlockPos lava = BlockPos.containing(base).above(2);
                try {
                    kit.level.setBlockAndUpdate(lava, net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState());
                    glider.teleportTo(base.x, base.y + 6, base.z);
                    glider.setOnGround(false);
                    as(op, "freeze " + glider.getUUID());
                    helper.assertTrue(Math.abs(glider.getY() - (base.y + 6)) < 0.5, "A player frozen over lava was moved: " + glider.getY());
                    as(op, "unfreeze " + glider.getUUID());
                    kit.level.setBlockAndUpdate(lava, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    glider.removeEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING);
                    glider.teleportTo(base.x, base.y + 25, base.z);
                    glider.setOnGround(false);
                    as(op, "freeze " + glider.getUUID());
                    helper.assertTrue(Math.abs(glider.getY() - (base.y + 25)) < 0.5, "A player frozen over a deep drop was moved: " + glider.getY());
                    as(op, "unfreeze " + glider.getUUID());
                    helper.assertTrue(glider.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING), "Let go in the air without slow falling");
                } finally {
                    kit.level.setBlockAndUpdate(lava, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    rt.state.knownPlayer(new PlayerId(glider.getUUID())).ifPresent(r -> r.frozenBy = "");
                }

                // The Discord path runs the same command under /charter admin.
                as(op, "charter admin freeze " + held.getUUID());
                helper.assertTrue(Freeze.frozen(held), "/charter admin freeze did not freeze");
                as(op, "charter admin unfreeze " + held.getUUID());
                helper.assertTrue(!Freeze.frozen(held), "/charter admin unfreeze did not unfreeze");
                helper.succeed();
            } finally {
                for (ServerPlayer p : new ServerPlayer[] {held, op, air}) {
                    rt.state.knownPlayer(new PlayerId(p.getUUID())).ifPresent(r -> r.frozenBy = "");
                }
                kit.server.getPlayerList().deop(op.nameAndId());
            }
        }
    }
}
