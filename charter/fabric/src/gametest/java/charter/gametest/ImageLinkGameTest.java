package charter.gametest;

import charter.mc.frame.ButtonGlow;
import charter.mc.frame.ImageLinks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Consumer;

/**
 * Image signs: {@code /imagelink} puts a link on every piece of a picture, a right or left click gives it in chat and
 * never rotates, empties or breaks the frame for a player, staff may, the link is saved with the frame, and the button
 * lights for the player looking at it alone. Every case builds on the neutral ground of its own {@link LandKit}.
 */
public final class ImageLinkGameTest {

    private static final String URL = "https://discord.gg/mDDWyQ9Mu8";
    private static final String LABEL = "Join our Discord: 20 Valor for linking";

    /** A wall of frames facing north on neutral ground; cell (u, v) is u to the viewer's right, v down. */
    private static final class Wall {
        final LandKit kit;
        final ServerLevel level;
        /** The block of the top left frame. */
        final BlockPos origin;

        Wall(LandKit kit, int dx) {
            this.kit = kit;
            this.level = kit.level;
            this.origin = kit.pos(dx, 3).above(3);
            ImageLinks.recordForTests();
            for (int x = -6; x <= 1; x++) {
                for (int dy = -4; dy <= 1; dy++) level.setBlockAndUpdate(origin.offset(x, dy, 1), Blocks.STONE.defaultBlockState());
            }
        }

        BlockPos cell(int u, int v) {
            // Facing north the viewer looks south, so their right hand is west.
            return origin.west(u).below(v);
        }

        ItemFrame frame(int u, int v, boolean glow, ItemStack item) {
            BlockPos at = cell(u, v);
            ItemFrame f = glow ? new GlowItemFrame(level, at, Direction.NORTH) : new ItemFrame(level, at, Direction.NORTH);
            level.addFreshEntity(f);
            if (item != null) f.setItem(item);
            return f;
        }

        /** The world point on a frame's face showing pixel (px, py), counted from the top left as seen from in front. */
        Vec3 pixel(int u, int v, int px, int py) {
            BlockPos at = cell(u, v);
            return new Vec3(at.getX() + 1 - (px + 0.5) / 128.0, at.getY() + 1 - (py + 0.5) / 128.0, at.getZ() + 0.94);
        }

        /** A player on the ground in front of the wall, within reach of cell (u, 0). */
        ServerPlayer player(int u, int back) {
            ServerPlayer p = kit.outsider();
            BlockPos at = cell(u, 0);
            p.teleportTo(at.getX() + 0.5, kit.y, at.getZ() - back + 0.5);
            loaded(p);
            ImageLinks.resetCooldown(p);
            return p;
        }
    }

    private static ItemStack map(ServerLevel level, Consumer<byte[]> paint) {
        MapId id = level.getFreeMapId();
        MapItemSavedData data = MapItemSavedData.createFresh(0, 0, (byte) 0, false, true, level.dimension());
        java.util.Arrays.fill(data.colors, (byte) 34);
        paint.accept(data.colors);
        level.setMapData(id, data);
        ItemStack stack = new ItemStack(Items.FILLED_MAP);
        stack.set(DataComponents.MAP_ID, id);
        return stack;
    }

    private static ItemStack plainMap(ServerLevel level) {
        return map(level, c -> {
        });
    }

    /** Sets the mock player's client as loaded, as SpawnRulesGameTest does, so packets are not dropped. */
    private static void loaded(ServerPlayer p) {
        try {
            var mark = net.minecraft.server.network.ServerGamePacketListenerImpl.class.getDeclaredMethod("markClientLoaded");
            mark.setAccessible(true);
            mark.invoke(p.connection);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not mark a mock player's client as loaded", e);
        }
    }

    private static ServerPlayer staff(Wall wall, int u) {
        ServerPlayer p = wall.player(u, 2);
        wall.kit.server.getPlayerList().op(p.nameAndId(), java.util.Optional.of(
                net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
        return p;
    }

    private static void deop(Wall wall, ServerPlayer p) {
        wall.kit.server.getPlayerList().deop(p.nameAndId());
    }

    private static int run(ServerPlayer player, String command) {
        try {
            return player.level().getServer().getCommands().getDispatcher().execute(command, player.createCommandSourceStack());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    private static void rightClick(ServerPlayer player, ItemFrame frame, InteractionHand hand, boolean sneak) {
        player.connection.handleInteract(new ServerboundInteractPacket(frame.getId(), hand, new Vec3(0, 0.5, 0.5), sneak));
    }

    private static void lookAt(ServerPlayer player, Vec3 at) {
        player.lookAt(EntityAnchorArgument.Anchor.EYES, at);
    }

    private static ImageLinks.Link link() {
        return new ImageLinks.Link(URL, LABEL);
    }

    @GameTest(maxTicks = 100)
    public void imageLinkSpreadsOverThePictureAndClears(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            Wall wall = new Wall(kit, -20);
            ItemFrame[] picture = {
                    wall.frame(0, 0, false, plainMap(kit.level)), wall.frame(1, 0, true, plainMap(kit.level)),
                    wall.frame(0, 1, false, plainMap(kit.level)), wall.frame(1, 1, false, plainMap(kit.level))};
            ItemFrame empty = wall.frame(2, 0, false, null);
            ItemFrame apart = wall.frame(4, 0, false, plainMap(kit.level));
            ServerPlayer op = staff(wall, 0);
            ServerPlayer stranger = wall.player(1, 3);
            try {
                lookAt(op, wall.pixel(0, 0, 64, 64));
                helper.assertTrue(ImageLinks.lookedAt(op) == picture[0], "The staff member was not looking at the top left frame");

                helper.assertTrue(run(stranger, "imagelink " + URL) <= 0, "A player who is not staff could set a link");
                helper.assertTrue(!ImageLinks.linked(picture[0]), "A player who is not staff put a link on a frame");

                for (String bad : new String[]{"ftp://example.com", "javascript:alert(1)", "https://", "example.com",
                        "https://example.com/§c", "https://example.com/" + "a".repeat(300)}) {
                    helper.assertTrue(run(op, "imagelink " + bad) == 0, "A bad link was taken: " + bad);
                }
                helper.assertTrue(!ImageLinks.linked(picture[0]), "A bad link was put on a frame");

                int count = run(op, "imagelink " + URL + " " + LABEL);
                helper.assertTrue(count == 4, "The link went on " + count + " frames, not the 4 of the picture");
                for (ItemFrame f : picture) {
                    ImageLinks.Link on = ImageLinks.linkOf(f);
                    helper.assertTrue(on != null && on.url().equals(URL) && on.label().equals(LABEL), "A piece of the picture has no link: " + on);
                }
                helper.assertTrue(!ImageLinks.linked(empty), "An empty frame beside the picture got the link");
                helper.assertTrue(!ImageLinks.linked(apart), "A frame not joined to the picture got the link");
                helper.assertTrue(run(op, "imagelink") == 1, "/imagelink did not say the frame has a link");

                int cleared = run(op, "imagelink clear");
                helper.assertTrue(cleared == 4, "Clear took the link off " + cleared + " frames, not 4");
                for (ItemFrame f : picture) helper.assertTrue(!ImageLinks.linked(f), "Clear left a link on a piece");
                helper.assertTrue(run(op, "imagelink") == 0, "/imagelink still saw a link after clear");
            } finally {
                deop(wall, op);
            }
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void imageLinkClickGivesTheLinkAndNeverRotates(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            Wall wall = new Wall(kit, -20);
            ItemFrame frame = wall.frame(0, 0, true, plainMap(kit.level));
            ImageLinks.setLink(frame, link());
            ItemFrame control = wall.frame(2, 0, false, plainMap(kit.level));
            ServerPlayer player = wall.player(0, 2);

            rightClick(player, frame, InteractionHand.MAIN_HAND, false);
            List<Component> lines = ImageLinks.lastLines(player.getUUID());
            helper.assertTrue(lines != null && lines.size() == 2, "A right click did not give the label and the link: " + lines);
            helper.assertTrue(lines.get(0).getString().equals("JOIN OUR DISCORD: 20 VALOR FOR LINKING"), "The first line is not the label in capitals: " + lines.get(0).getString());
            helper.assertTrue(lines.get(0).getStyle().isBold(), "The label is not bold");
            helper.assertTrue(lines.get(1).getString().equals("• " + URL), "The link is not written out for Bedrock: " + lines.get(1).getString());
            helper.assertTrue(lines.get(1).getSiblings().get(0).getStyle().isUnderlined(), "The link is not underlined");
            helper.assertTrue(lines.get(1).getStyle().getClickEvent() instanceof ClickEvent.OpenUrl open && open.uri().toString().equals(URL),
                    "The link line does not open the link on a click");
            helper.assertTrue(lines.get(1).getStyle().getHoverEvent() != null, "The link line has no hover");
            helper.assertTrue(frame.getRotation() == 0, "A right click rotated a linked map");

            ImageLinks.forgetLines(player.getUUID());
            rightClick(player, frame, InteractionHand.MAIN_HAND, false);
            helper.assertTrue(!(ImageLinks.lastLines(player.getUUID()) != null), "A held click sent the link again within the cooldown");
            rightClick(player, frame, InteractionHand.OFF_HAND, false);
            rightClick(player, frame, InteractionHand.MAIN_HAND, true);
            helper.assertTrue(frame.getRotation() == 0, "A click on cooldown, the off hand or a sneak click rotated a linked map");

            ImageLinks.resetCooldown(player);
            player.attack(frame);
            helper.assertTrue((ImageLinks.lastLines(player.getUUID()) != null), "A left click did not give the link");
            helper.assertTrue(!frame.isRemoved() && frame.hasFramedMap(), "A left click emptied or broke a linked frame");

            rightClick(player, control, InteractionHand.MAIN_HAND, false);
            helper.assertTrue(control.getRotation() == 1, "The control missed: a plain frame did not rotate on a right click");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void imageLinkFrameIsSafeFromPlayersNotStaff(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            Wall wall = new Wall(kit, -20);
            ItemFrame frame = wall.frame(0, 0, false, plainMap(kit.level));
            ImageLinks.setLink(frame, link());
            ItemFrame piece = wall.frame(1, 0, false, plainMap(kit.level));
            ImageLinks.setLink(piece, link());
            ItemFrame otherSign = wall.frame(0, 1, false, plainMap(kit.level));
            ImageLinks.setLink(otherSign, new ImageLinks.Link("https://example.com", ""));
            ItemFrame control = wall.frame(3, 0, false, plainMap(kit.level));
            ServerPlayer stranger = wall.player(0, 2);
            var damage = kit.level.damageSources();

            stranger.setShiftKeyDown(true);
            stranger.attack(frame);
            stranger.setShiftKeyDown(false);
            helper.assertTrue(frame.hurtServer(kit.level, damage.playerAttack(stranger), 5f) == false, "A player's punch landed on a linked frame");
            var arrow = EntityTypes.ARROW.create(kit.level, EntitySpawnReason.COMMAND);
            arrow.setOwner(stranger);
            frame.hurtServer(kit.level, damage.arrow(arrow, stranger), 5f);
            frame.hurtServer(kit.level, damage.explosion(null, null), 5f);
            helper.assertTrue(!frame.isRemoved() && frame.hasFramedMap(), "A punch, an arrow or a blast emptied or broke a linked frame");

            stranger.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
            rightClick(stranger, frame, InteractionHand.MAIN_HAND, true);
            helper.assertTrue(frame.getRotation() == 0 && !frame.isInvisible(), "A player's sneak click with shears changed a linked frame");

            kit.level.setBlockAndUpdate(wall.cell(0, 0).south(), Blocks.AIR.defaultBlockState());
            kit.level.setBlockAndUpdate(wall.cell(3, 0).south(), Blocks.AIR.defaultBlockState());
            helper.assertTrue(frame.survives(), "A linked frame falls when the block behind it goes");
            helper.assertTrue(!control.survives(), "The control missed: a plain frame stayed up with no block behind it");

            ServerPlayer op = staff(wall, 0);
            try {
                rightClick(op, frame, InteractionHand.MAIN_HAND, false);
                helper.assertTrue(frame.getRotation() == 0 && (ImageLinks.lastLines(op.getUUID()) != null),
                        "A staff member's plain click did not give the link, or rotated the map");
                rightClick(op, frame, InteractionHand.MAIN_HAND, true);
                helper.assertTrue(frame.getRotation() == 1, "A staff member's sneak click did not rotate a linked map");
                op.setShiftKeyDown(true);
                op.attack(frame);
                op.setShiftKeyDown(false);
                helper.assertTrue(!frame.hasFramedMap(), "A staff member's sneak punch did not take the map out");
                helper.assertTrue(!ImageLinks.linked(frame), "The link stayed on a frame staff emptied");
                helper.assertTrue(!ImageLinks.linked(piece), "The link stayed on another piece of the picture staff broke");
                helper.assertTrue(ImageLinks.linked(otherSign), "A staff hit took the link off a different sign beside it");
            } finally {
                deop(wall, op);
            }
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void imageLinkIsSavedWithTheFrame(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            Wall wall = new Wall(kit, -20);
            ItemFrame frame = wall.frame(0, 0, true, plainMap(kit.level));
            ImageLinks.setLink(frame, link());
            TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, kit.level.registryAccess());
            helper.assertTrue(frame.save(out), "The frame did not save");
            CompoundTag tag = out.buildResult();
            frame.discard();
            var loaded = net.minecraft.world.entity.EntityType.create(EntityTypes.GLOW_ITEM_FRAME,
                    TagValueInput.create(ProblemReporter.DISCARDING, kit.level.registryAccess(), tag), kit.level, EntitySpawnReason.LOAD);
            helper.assertTrue(loaded.isPresent() && loaded.get() instanceof GlowItemFrame, "The saved frame did not load");
            ImageLinks.Link back = ImageLinks.linkOf(loaded.get());
            helper.assertTrue(link().equals(back), "The link did not survive saving and loading: " + back);

            var plain = new ImageLinks.Link(URL, "");
            frame = wall.frame(1, 0, false, plainMap(kit.level));
            ImageLinks.setLink(frame, plain);
            out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, kit.level.registryAccess());
            frame.save(out);
            var again = net.minecraft.world.entity.EntityType.create(EntityTypes.ITEM_FRAME,
                    TagValueInput.create(ProblemReporter.DISCARDING, kit.level.registryAccess(), out.buildResult()), kit.level, EntitySpawnReason.LOAD);
            helper.assertTrue(again.isPresent() && plain.equals(ImageLinks.linkOf(again.get())), "A link with no label did not survive saving");
            helper.assertTrue(ImageLinks.lines(plain).size() == 1, "A link with no label did not give one line");
            frame.discard();
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void imageLinkLargeOrangeAreaIsNotAButton(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            Wall wall = new Wall(kit, -20);
            // A sunset sky: 128 by 100 pixels of the button colour, more than a button may have.
            ItemStack sky = map(kit.level, c -> {
                for (int y = 0; y < 100; y++) for (int x = 0; x < 128; x++) c[x + y * 128] = ButtonGlow.BUTTON;
            });
            ItemFrame frame = wall.frame(0, 0, false, sky);
            ImageLinks.setLink(frame, link());
            ServerPlayer looker = wall.player(0, 3);
            lookAt(looker, wall.pixel(0, 0, 64, 50));
            ButtonGlow.look(looker);
            helper.assertTrue(!ButtonGlow.lit(looker) && ButtonGlow.lastSent(looker.getUUID()) == null,
                    "A huge orange area glowed like a button");
            helper.assertTrue(ButtonGlow.near(looker), "The player in front of a linked frame was not seen as near it");
            ServerPlayer far = wall.player(0, 14);
            helper.assertTrue(!ButtonGlow.near(far), "A player 14 blocks away was seen as near a linked frame");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void imageLinkButtonLightsForTheLookerAlone(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            Wall wall = new Wall(kit, -20);
            // The button runs across the seam: pixels 100 to 127 of the left map and 0 to 27 of the right one, rows 40 to 80.
            // Above it, rows 0 to 30, a dithered photo's stray orange: a checkerboard, no two pixels side by side.
            ItemStack left = map(kit.level, c -> {
                for (int y = 0; y <= 30; y++) for (int x = 0; x < 128; x++) if ((x + y) % 2 == 0) c[x + y * 128] = ButtonGlow.BUTTON;
                for (int y = 40; y <= 80; y++) for (int x = 100; x < 128; x++) c[x + y * 128] = ButtonGlow.BUTTON;
            });
            ItemStack right = map(kit.level, c -> {
                for (int y = 40; y <= 80; y++) for (int x = 0; x <= 27; x++) c[x + y * 128] = ButtonGlow.BUTTON;
            });
            ItemFrame a = wall.frame(0, 0, false, left);
            ItemFrame b = wall.frame(1, 0, false, right);
            ImageLinks.setLink(a, link());
            ImageLinks.setLink(b, link());
            ServerPlayer looker = wall.player(0, 3);
            ServerPlayer other = wall.player(1, 3);
            lookAt(other, wall.pixel(1, 0, 120, 120));

            lookAt(looker, wall.pixel(0, 0, 11, 35));
            ButtonGlow.look(looker);
            helper.assertTrue(!ButtonGlow.lit(looker), "The button lit with the crosshair off it");

            lookAt(looker, wall.pixel(0, 0, 115, 60));
            ButtonGlow.look(looker);
            helper.assertTrue(ButtonGlow.lit(looker), "The button did not light under the crosshair");
            List<MapItemSavedData.MapPatch> sent = ButtonGlow.lastSent(looker.getUUID());
            helper.assertTrue(sent != null && sent.size() == 2, "The glow did not go to both maps of the button: " + sent);
            for (MapItemSavedData.MapPatch patch : sent) {
                helper.assertTrue(patch.width() == 28 && patch.height() == 41,
                        "The patch is not just the button: " + patch.width() + " by " + patch.height() + " at " + patch.startX() + ", " + patch.startY());
                boolean any = false;
                for (byte c : patch.mapColors()) {
                    helper.assertTrue(c != ButtonGlow.BUTTON, "A button pixel was left unlit in the patch");
                    any |= c == ButtonGlow.LIT;
                }
                helper.assertTrue(any, "A patch had no lit pixels");
            }
            // The gap between the two maps is still the button: the box spans the whole picture.
            lookAt(looker, wall.pixel(1, 0, 20, 45));
            ButtonGlow.look(looker);
            helper.assertTrue(ButtonGlow.lit(looker), "The button went dark over its right half");

            ButtonGlow.look(other);
            helper.assertTrue(!ButtonGlow.lit(other) && !(ButtonGlow.lastSent(other.getUUID()) != null), "Another player was sent the glow");
            MapItemSavedData data = kit.level.getMapData(a.getFramedMapId(a.getItem()));
            helper.assertTrue(data.colors[110 + 60 * 128] == ButtonGlow.BUTTON, "The shared map was changed by the glow");

            lookAt(looker, wall.pixel(0, 0, 11, 35));
            ButtonGlow.look(looker);
            helper.assertTrue(!ButtonGlow.lit(looker), "The button stayed lit when the player looked away");
            sent = ButtonGlow.lastSent(looker.getUUID());
            helper.assertTrue(sent != null && sent.size() == 2, "The plain colours were not sent back to both maps");
            for (MapItemSavedData.MapPatch patch : sent) {
                for (byte c : patch.mapColors()) helper.assertTrue(c != ButtonGlow.LIT, "A lit pixel was left after looking away");
            }

            // A stray orange pixel of the photo lights only itself, never the whole picture.
            lookAt(looker, wall.pixel(0, 0, 64, 10));
            ButtonGlow.look(looker);
            sent = ButtonGlow.lastSent(looker.getUUID());
            helper.assertTrue(ButtonGlow.lit(looker) && sent.size() == 1 && sent.get(0).width() * sent.get(0).height() <= 9,
                    "A stray orange pixel lit more than a speck: " + sent);
            lookAt(looker, wall.pixel(0, 0, 11, 35));
            ButtonGlow.look(looker);

            // A click anywhere on the picture gives the link, not only on the button.
            rightClick(looker, a, InteractionHand.MAIN_HAND, false);
            helper.assertTrue((ImageLinks.lastLines(looker.getUUID()) != null), "A click off the button gave no link");
            helper.succeed();
        }
    }
}
