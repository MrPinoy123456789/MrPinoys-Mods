package charter.gametest;

import charter.id.OrgId;
import charter.mc.CharterRuntime;
import charter.mc.season.HillWorld;
import charter.season.hill.Hill;
import charter.season.hill.HillBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;

/**
 * A kingdom's banner (owner, 2026-11-12): a Lord sets it from the banner in hand with {@code /charter banner}, staff set
 * or clear any kingdom's with {@code /charter admin faction banner}, the banner held is not taken, a member who is not
 * the Lord cannot, and the hill's standing flag redraws in the new design on its next pass. Runs in one tick.
 */
public final class BannerGameTest {

    private static final net.minecraft.world.level.block.Block WHITE =
            ((net.minecraft.world.item.BlockItem) Items.BANNER.white()).getBlock();
    private static final net.minecraft.world.level.block.Block RED =
            ((net.minecraft.world.item.BlockItem) Items.BANNER.red()).getBlock();

    private static void as(ServerPlayer p, String command) {
        p.level().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), command);
    }

    /** Faeloria's design: a white banner, a blue border, a purple flow. */
    private static ItemStack faeloria(LandKit kit) {
        var patterns = kit.server.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        ItemStack stack = new ItemStack(Items.BANNER.white());
        stack.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers.Builder()
                .add(patterns.getOrThrow(BannerPatterns.BORDER), DyeColor.BLUE)
                .add(patterns.getOrThrow(BannerPatterns.FLOW), DyeColor.PURPLE)
                .build());
        return stack;
    }

    private static int layers(LandKit kit, BlockPos at) {
        return kit.level.getBlockEntity(at) instanceof BannerBlockEntity b ? b.getPatterns().layers().size() : -1;
    }

    @GameTest(maxTicks = 100)
    public void lordsAndStaffSetTheBannerAndTheFlagRedraws(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            HillBook h = rt.state.season.hill;
            helper.assertTrue(!h.running, "A hill is already running in the test world");
            ServerPlayer lord = kit.faction("BanFae");
            OrgId fae = kit.orgOf(lord);
            ServerPlayer op = kit.outsider();
            kit.server.getPlayerList().op(op.nameAndId(), java.util.Optional.of(
                    net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
            BlockPos flag = kit.pos(12, 0);
            try {
                kit.level.setBlockAndUpdate(flag, Blocks.AIR.defaultBlockState());
                helper.assertTrue(Hill.start(h, rt.knobs, rt.clock.now(), "Banner Hill", charter.mc.land.Protection.dimension(kit.level),
                        flag.getX(), flag.getY(), flag.getZ(), 30) == null, "The hill did not start");
                h.holder = fae;
                HillWorld.tend(kit.server);
                helper.assertTrue(kit.level.getBlockState(flag).is(WHITE) && layers(kit, flag) == 0,
                        "With no banner set the holder should fly plain white: " + kit.level.getBlockState(flag));

                // The Lord, holding Faeloria's banner.
                lord.setItemInHand(InteractionHand.MAIN_HAND, faeloria(kit));
                as(lord, "charter banner");
                String stored = rt.state.org(fae).orElseThrow().people.banner;
                helper.assertTrue(stored.contains("minecraft:border") && stored.contains("minecraft:flow"), "The Lord's banner was not stored: " + stored);
                helper.assertTrue(lord.getMainHandItem().is(Items.BANNER.white()), "The banner was taken from the Lord's hand");
                HillWorld.tend(kit.server);
                helper.assertTrue(kit.level.getBlockState(flag).is(WHITE) && layers(kit, flag) == 2,
                        "The hill's flag did not redraw in the new design: " + layers(kit, flag));

                // Staff, holding a plain red banner, for that kingdom.
                op.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BANNER.red()));
                as(op, "charter admin faction banner \"" + fae + "\"");
                HillWorld.tend(kit.server);
                helper.assertTrue(kit.level.getBlockState(flag).is(RED), "Staff's banner does not fly: " + kit.level.getBlockState(flag));

                // A member who is not the Lord cannot; nor can anyone with nothing in hand.
                ServerPlayer member = kit.outsider();
                kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack().withSuppressedOutput(),
                        "charter admin faction add \"" + fae + "\" " + member.getUUID());
                member.setItemInHand(InteractionHand.MAIN_HAND, faeloria(kit));
                as(member, "charter banner");
                helper.assertTrue(rt.state.org(fae).orElseThrow().people.banner.contains("red_banner"), "A member changed the kingdom's banner");
                lord.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                as(lord, "charter banner");
                helper.assertTrue(rt.state.org(fae).orElseThrow().people.banner.contains("red_banner"), "An empty hand changed the banner");

                // Clear: back to plain white.
                as(op, "charter admin faction banner \"" + fae + "\" clear");
                helper.assertTrue(rt.state.org(fae).orElseThrow().people.banner.isEmpty(), "Clear left a banner");
                HillWorld.tend(kit.server);
                helper.assertTrue(kit.level.getBlockState(flag).is(WHITE) && layers(kit, flag) == 0, "Clear did not fly plain white");
            } finally {
                kit.server.getPlayerList().deop(op.nameAndId());
                if (h.running) Hill.stop(h, rt.clock.now());
                HillWorld.tend(kit.server);
                rt.state.season.hill = new HillBook();
            }
        }
        helper.succeed();
    }
}
