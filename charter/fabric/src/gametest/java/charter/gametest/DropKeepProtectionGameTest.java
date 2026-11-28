package charter.gametest;

import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.ReloadCommands;
import charter.mc.land.KeepGate;
import charter.mc.land.GuestActs;
import charter.mc.land.Protection;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Keep protection dropped (owner, 2026-11-27: "a switch where I can drop keep protection", "just no chest access"). With
 * {@code dropKeepProtection} on, a stranger and another kingdom's Lord may walk into a closed keep, build, break and use
 * levers on a kingdom's land, and still never open, break or set a hopper under anything that holds items, nor touch the
 * Nexus. Off: protection as before. {@code /charter admin protection on|off} flips it.
 */
public final class DropKeepProtectionGameTest {

    private static InteractionResult use(LandKit kit, ServerPlayer player, BlockPos pos, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        return UseBlockCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, hit);
    }

    private static InteractionResult hit(LandKit kit, ServerPlayer player, BlockPos pos) {
        return AttackBlockCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, pos, Direction.UP);
    }

    private static InteractionResult useEntity(LandKit kit, ServerPlayer player, Entity entity) {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        return UseEntityCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, entity, null);
    }

    private static InteractionResult hitEntity(LandKit kit, ServerPlayer player, Entity entity) {
        return AttackEntityCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, entity, null);
    }

    private static <T extends Entity> T spawn(LandKit kit, T entity, BlockPos at) {
        entity.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        kit.level.addFreshEntity(entity);
        return entity;
    }

    /** Loads the entity sections of the chunk under this block, so a fresh entity is seen on this tick. */
    private static void loadEntities(LandKit kit, BlockPos pos) {
        ChunkPos chunk = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
        kit.level.getChunk(chunk.x(), chunk.z());
        kit.level.waitForEntities(chunk, 0);
    }

    /**
     * Review 2026-11-27 ("fix the leaks now"): frames, armour stands, chest carts and chested donkeys hold items, so an
     * outsider may neither use nor hurt one while protection is dropped, nor break the wall a frame hangs on.
     */
    @GameTest(maxTicks = 200)
    public void itemHoldersStayLockedWhileDropped(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        List<Entity> spawned = new ArrayList<>();
        try {
            ServerPlayer lord = kit.faction("Hold");
            kit.keep(lord);
            BlockPos wall = kit.pos(4, 0);
            kit.level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            loadEntities(kit, wall);
            ItemFrame frame = new ItemFrame(kit.level, wall.east(), Direction.EAST);
            kit.level.addFreshEntity(frame);
            frame.setItem(new ItemStack(Items.DIAMOND));
            spawned.add(frame);
            ArmorStand stand = spawn(kit, new ArmorStand(kit.level, 0, 0, 0), kit.pos(8, 2));
            stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            spawned.add(stand);
            Entity cart = spawn(kit, EntityTypes.CHEST_MINECART.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(10, 2));
            spawned.add(cart);
            var donkey = spawn(kit, EntityTypes.DONKEY.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(12, 2));
            donkey.setTamed(true);
            donkey.setChest(true);
            spawned.add(donkey);
            Entity plainCart = spawn(kit, EntityTypes.MINECART.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(14, 2));
            spawned.add(plainCart);

            kit.rt.knobs.dropKeepProtection = true;
            ServerPlayer stranger = kit.outsider();
            List<String> wrong = new ArrayList<>();
            for (Entity e : List.of(frame, stand, cart, donkey)) {
                String what = e.getType().getDescriptionId();
                if (!GuestActs.holdsItems(e)) wrong.add(what + " does not hold items");
                if (useEntity(kit, stranger, e) != InteractionResult.FAIL) wrong.add("used " + what);
                if (hitEntity(kit, stranger, e) != InteractionResult.FAIL) wrong.add("hit " + what);
            }
            if (frame.hurtServer(kit.level, kit.level.damageSources().playerAttack(stranger), 1f)) wrong.add("hurt the frame");
            if (stand.hurtServer(kit.level, kit.level.damageSources().playerAttack(stranger), 1f)) wrong.add("hurt the armour stand");
            if (useEntity(kit, stranger, plainCart) != InteractionResult.FAIL) wrong.add("rode a plain cart");
            if (hit(kit, stranger, wall) != InteractionResult.FAIL) wrong.add("started breaking a frame's wall");
            stranger.gameMode.destroyBlock(wall);
            if (!kit.level.getBlockState(wall).is(Blocks.STONE)) wrong.add("broke a frame's wall");
            loadEntities(kit, wall);
            if (frame.isRemoved() || !frame.getItem().is(Items.DIAMOND)) wrong.add("the frame or its diamond came off");
            if (stand.isRemoved() || stand.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) wrong.add("the helmet came off");
            if (useEntity(kit, lord, frame) != InteractionResult.PASS) wrong.add("the Lord could not use their own frame");
            helper.assertTrue(wrong.isEmpty(), "Item holders leaked with protection dropped: " + wrong);

            kit.rt.knobs.dropKeepProtection = false;
            helper.assertTrue(useEntity(kit, stranger, plainCart) == InteractionResult.FAIL, "With protection on a stranger rode a cart");
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            for (Entity e : spawned) e.discard();
            kit.close();
        }
    }

    /**
     * TNT, rails, pistons, blocks that move items and full buckets are refused to outsiders while protection is dropped.
     * Blocks and doors work, in the ring and in the core chunk while members may build there.
     */
    @GameTest(maxTicks = 200)
    public void raidBlocksRefusedButBuildingWorksInTheCore(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        boolean core = kit.rt.knobs.coreChunkMembersBuild;
        try {
            ServerPlayer lord = kit.faction("Raid");
            kit.keep(lord);
            BlockPos rail = kit.pos(8, 6);
            kit.level.setBlockAndUpdate(rail, Blocks.RAIL.defaultBlockState());
            BlockPos door = kit.pos(6, 6);
            kit.level.setBlockAndUpdate(door, Blocks.OAK_DOOR.defaultBlockState());
            kit.level.setBlockAndUpdate(door.above(), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            BlockPos lectern = kit.pos(2, 6);
            kit.level.setBlockAndUpdate(lectern, Blocks.LECTERN.defaultBlockState());

            kit.rt.knobs.dropKeepProtection = true;
            kit.rt.knobs.coreChunkMembersBuild = true;
            ServerPlayer stranger = kit.outsider();
            List<String> wrong = new ArrayList<>();
            int dx = 2;
            for (var item : List.of(Items.TNT, Items.RAIL, Items.POWERED_RAIL, Items.DETECTOR_RAIL, Items.ACTIVATOR_RAIL,
                    Items.HOPPER, Items.DISPENSER, Items.DROPPER, Items.PISTON, Items.STICKY_PISTON)) {
                BlockPos at = kit.pos(dx, -6);
                kit.placeOn(stranger, new ItemStack(item), at);
                if (!kit.level.getBlockState(at).isAir()) wrong.add("placed " + item);
                dx++;
            }
            if (use(kit, stranger, rail, new ItemStack(Items.TNT_MINECART)) != InteractionResult.FAIL) wrong.add("set a TNT cart on a rail");
            if (use(kit, stranger, rail, new ItemStack(Items.HOPPER_MINECART)) != InteractionResult.FAIL) wrong.add("set a hopper cart on a rail");
            if (use(kit, stranger, door, ItemStack.EMPTY) != InteractionResult.PASS) wrong.add("could not open a door");
            if (!GuestActs.holdsItems(kit.level, lectern)) wrong.add("a lectern does not hold items");
            if (use(kit, stranger, lectern, ItemStack.EMPTY) != InteractionResult.FAIL) wrong.add("used a lectern");
            // In the keep's core chunk (east of the ring) while members may build there.
            BlockPos inCore = kit.pos(20, 4);
            kit.placeOn(stranger, new ItemStack(Items.COBBLESTONE), inCore);
            if (!kit.level.getBlockState(inCore).is(Blocks.COBBLESTONE)) wrong.add("could not place cobblestone in the core chunk");
            if (hit(kit, stranger, inCore) != InteractionResult.PASS) wrong.add("could not hit cobblestone in the core chunk");
            stranger.gameMode.destroyBlock(inCore);
            if (!kit.level.getBlockState(inCore).isAir()) wrong.add("could not break cobblestone in the core chunk");
            // A water bucket poured straight down in the ring.
            BlockPos pool = kit.pos(4, 2);
            stranger.teleportTo(pool.getX() + 0.5, kit.y, pool.getZ() + 0.5);
            stranger.setXRot(90f);
            stranger.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
            if (UseItemCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND) != InteractionResult.FAIL) {
                wrong.add("poured water");
            }
            // The core chunk stays shut to outsiders when its own members may not build there.
            kit.rt.knobs.coreChunkMembersBuild = false;
            BlockPos shut = kit.pos(22, 4);
            kit.placeOn(stranger, new ItemStack(Items.COBBLESTONE), shut);
            if (!kit.level.getBlockState(shut).isAir()) wrong.add("built in a core chunk its members may not build in");
            helper.assertTrue(wrong.isEmpty(), "Dropped protection was wrong: " + wrong);

            kit.rt.knobs.dropKeepProtection = false;
            kit.rt.knobs.coreChunkMembersBuild = true;
            helper.assertTrue(use(kit, stranger, door, ItemStack.EMPTY) == InteractionResult.FAIL, "With protection on a stranger opened a door");
            stranger.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
            helper.assertTrue(UseItemCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND) == InteractionResult.FAIL,
                    "With protection on a stranger poured water");
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            kit.rt.knobs.coreChunkMembersBuild = core;
            kit.close();
        }
    }

    /** Admin and NPC kingdoms' land keeps its protection with the switch off. */
    @GameTest(maxTicks = 100)
    public void adminAndNpcLandStayProtected(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        ServerPlayer lord = kit.faction("Crown");
        var org = kit.rt.state.org(kit.orgOf(lord)).orElseThrow();
        boolean admin = org.adminKingdom;
        boolean npc = org.npc;
        try {
            kit.keep(lord);
            BlockPos wall = kit.pos(6, 4);
            kit.level.setBlockAndUpdate(wall, Blocks.COBBLESTONE.defaultBlockState());
            kit.rt.knobs.dropKeepProtection = true;
            ServerPlayer stranger = kit.outsider();
            // The player kingdom first: SpawnRules caches which kingdoms are admin ones.
            helper.assertTrue(hit(kit, stranger, wall) == InteractionResult.PASS, "A stranger could not break a player kingdom's wall");
            org.npc = true;
            helper.assertTrue(hit(kit, stranger, wall) == InteractionResult.FAIL, "A stranger broke an NPC kingdom's wall");
            org.npc = false;
            org.adminKingdom = true;
            helper.assertTrue(hit(kit, stranger, wall) == InteractionResult.FAIL, "A stranger broke an admin kingdom's wall");
            helper.succeed();
        } finally {
            org.adminKingdom = admin;
            org.npc = npc;
            kit.rt.knobs.dropKeepProtection = was;
            kit.close();
        }
    }

    @GameTest(maxTicks = 200)
    public void outsidersBuildAndBreakButNeverOpenChests(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        try {
            ServerPlayer lord = kit.faction("Open");
            kit.keep(lord);
            // All in the keep's ring chunk, east of the border.
            BlockPos lever = kit.pos(4, -4);
            kit.level.setBlockAndUpdate(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
            BlockPos chest = kit.pos(6, -4);
            kit.level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            BlockPos barrel = kit.pos(6, -6);
            kit.level.setBlockAndUpdate(barrel, Blocks.BARREL.defaultBlockState());
            BlockPos furnace = kit.pos(6, -2);
            kit.level.setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState());
            kit.level.setChunkForced(chest.getX() >> 4, chest.getZ() >> 4, true);

            kit.rt.knobs.dropKeepProtection = true;
            ServerPlayer stranger = kit.outsider();
            ServerPlayer foe = kit.faction("Foe");
            List<String> wrong = new ArrayList<>();
            int row = 0;
            for (ServerPlayer p : List.of(stranger, foe)) {
                String who = p == stranger ? "a stranger" : "another kingdom's Lord";
                if (use(kit, p, lever, ItemStack.EMPTY) != InteractionResult.PASS) wrong.add(who + " could not pull a lever");
                if (use(kit, p, chest, ItemStack.EMPTY) != InteractionResult.FAIL) wrong.add(who + " opened a chest");
                if (use(kit, p, barrel, ItemStack.EMPTY) != InteractionResult.FAIL) wrong.add(who + " opened a barrel");
                if (use(kit, p, furnace, ItemStack.EMPTY) != InteractionResult.FAIL) wrong.add(who + " opened a furnace");
                p.gameMode.destroyBlock(chest);
                if (!kit.level.getBlockState(chest).is(Blocks.CHEST)) wrong.add(who + " broke a chest");
                BlockPos hopper = kit.pos(8 + row * 2, -4);
                kit.placeOn(p, new ItemStack(Items.HOPPER), hopper);
                if (kit.level.getBlockState(hopper).is(Blocks.HOPPER)) wrong.add(who + " placed a hopper");
                BlockPos stone = kit.pos(4 + row * 2, 4);
                kit.placeOn(p, new ItemStack(Items.COBBLESTONE), stone);
                if (!kit.level.getBlockState(stone).is(Blocks.COBBLESTONE)) wrong.add(who + " could not place cobblestone");
                if (hit(kit, p, stone) != InteractionResult.PASS) wrong.add(who + " could not break cobblestone");
                p.gameMode.destroyBlock(stone);
                if (!kit.level.getBlockState(stone).isAir()) wrong.add(who + " did not break the cobblestone");
                var nexus = kit.level.getBlockState(kit.nexusPos());
                p.gameMode.destroyBlock(kit.nexusPos());
                if (!kit.level.getBlockState(kit.nexusPos()).equals(nexus)) wrong.add(who + " broke the Nexus");
                row++;
            }
            helper.assertTrue(Protection.coreFixture(kit.level, kit.nexusPos()), "The Nexus is not a core fixture");
            helper.assertTrue(wrong.isEmpty(), "Dropped protection was wrong: " + wrong);

            // Off again: the stranger is a stranger.
            kit.rt.knobs.dropKeepProtection = false;
            helper.assertTrue(use(kit, stranger, lever, ItemStack.EMPTY) == InteractionResult.FAIL, "With protection on a stranger pulled a lever");
            BlockPos wall = kit.pos(10, 4);
            kit.level.setBlockAndUpdate(wall, Blocks.COBBLESTONE.defaultBlockState());
            helper.assertTrue(hit(kit, stranger, wall) == InteractionResult.FAIL, "With protection on a stranger broke cobblestone");
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            kit.close();
        }
    }

    @GameTest(maxTicks = 100)
    public void aClosedKeepLetsOutsidersInWhileDropped(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        boolean closed = kit.rt.knobs.closedKeeps;
        try {
            kit.rt.knobs.closedKeeps = true;
            ServerPlayer lord = kit.faction("Gate");
            kit.keep(lord);
            String dimension = Protection.dimension(kit.level);
            var ref = kit.rt.claims.at(dimension, kit.nexusPos().getX() >> 4, kit.nexusPos().getZ() >> 4);

            kit.rt.knobs.dropKeepProtection = true;
            helper.assertTrue(!KeepGate.covers(kit.rt, ref), "A closed keep is still shut with protection dropped");
            ServerPlayer visitor = kit.outsider();
            visitor.teleportTo(kit.nexusPos().getX() + 2, kit.y, kit.nexusPos().getZ() + 2);
            KeepGate.check(visitor, kit.rt);
            helper.assertTrue(kit.rt.claims.at(dimension, visitor.chunkPosition().x(), visitor.chunkPosition().z()) != null,
                    "An outsider was put out of a keep with protection dropped: " + visitor.position());

            kit.rt.knobs.dropKeepProtection = false;
            helper.assertTrue(KeepGate.covers(kit.rt, ref), "A closed keep opened with protection on");
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            kit.rt.knobs.closedKeeps = closed;
            kit.close();
        }
    }

    @GameTest(maxTicks = 100)
    public void theAdminCommandFlipsIt(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        try {
            var console = kit.server.createCommandSourceStack();
            var commands = kit.server.getCommands();
            kit.rt.knobs.dropKeepProtection = false;
            commands.performPrefixedCommand(console, "charter admin protection off");
            helper.assertTrue(kit.rt.knobs.dropKeepProtection, "protection off did not drop keep protection");
            commands.performPrefixedCommand(console, "charter admin protection");
            helper.assertTrue(kit.rt.knobs.dropKeepProtection, "asking the state changed it");
            commands.performPrefixedCommand(console, "charter admin protection on");
            helper.assertTrue(!kit.rt.knobs.dropKeepProtection, "protection on did not bring keep protection back");
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            kit.close();
        }
    }

    /**
     * Review 2 of 2026-11-27: with protection dropped a frame never pops off (a block in its space, its wall gone), and
     * nothing but an allowed player hurts an armour stand, a chested donkey or a chest cart. A frame on open ground
     * west of the border still pops, so the check really ran. Everything runs in one tick: the switch is global and
     * other tests run beside this one.
     */
    @GameTest(maxTicks = 100)
    public void framesHoldAndOnlyPlayersHurtItemHolders(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        List<Entity> spawned = new ArrayList<>();
        try {
            ServerPlayer lord = kit.faction("Pop");
            kit.keep(lord);
            BlockPos wallA = kit.pos(4, 0);
            BlockPos wallB = kit.pos(4, 4);
            BlockPos wallC = kit.pos(-8, 0);
            List<ItemFrame> frames = new ArrayList<>();
            for (BlockPos wall : List.of(wallA, wallB, wallC)) {
                kit.level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
                loadEntities(kit, wall);
                ItemFrame frame = new ItemFrame(kit.level, wall.east(), Direction.EAST);
                kit.level.addFreshEntity(frame);
                frame.setItem(new ItemStack(Items.DIAMOND));
                frames.add(frame);
                spawned.add(frame);
            }
            ArmorStand stand = spawn(kit, new ArmorStand(kit.level, 0, 0, 0), kit.pos(8, 2));
            stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            spawned.add(stand);
            Entity cart = spawn(kit, EntityTypes.CHEST_MINECART.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(10, 2));
            spawned.add(cart);
            var donkey = spawn(kit, EntityTypes.DONKEY.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(12, 2));
            donkey.setTamed(true);
            donkey.setChest(true);
            spawned.add(donkey);

            kit.rt.knobs.dropKeepProtection = true;
            var damage = kit.level.damageSources();
            List<String> wrong = new ArrayList<>();
            if (stand.hurtServer(kit.level, damage.generic(), 2f)) wrong.add("no player hurt the armour stand");
            if (stand.hurtServer(kit.level, damage.inFire(), 2f)) wrong.add("a campfire hurt the armour stand");
            if (donkey.hurtServer(kit.level, damage.cactus(), 2f)) wrong.add("cactus hurt the chested donkey");
            if (cart.hurtServer(kit.level, damage.generic(), 50f)) wrong.add("no player broke the chest cart");
            // A block set in frame A's space; frame B's wall moved away, as a piston or falling sand would.
            kit.level.setBlockAndUpdate(wallA.east(), Blocks.STONE.defaultBlockState());
            kit.level.setBlockAndUpdate(wallB, Blocks.AIR.defaultBlockState());
            kit.level.setBlockAndUpdate(wallC.east(), Blocks.STONE.defaultBlockState());
            // The frame's own tick checks its spot every 100 ticks; run it past that while the switch is on.
            for (ItemFrame f : frames) {
                for (int t = 0; t < 101 && !f.isRemoved(); t++) f.tick();
            }
            for (int i = 0; i < 2; i++) {
                ItemFrame f = frames.get(i);
                if (f.isRemoved() || !f.getItem().is(Items.DIAMOND)) wrong.add("frame " + (char) ('A' + i) + " popped off");
            }
            if (!frames.get(2).isRemoved()) wrong.add("the frame on open ground did not pop, so the check never ran");
            if (stand.isRemoved() || donkey.isRemoved() || cart.isRemoved()) wrong.add("an item holder is gone");
            helper.assertTrue(wrong.isEmpty(), "Item holders with protection dropped: " + wrong);
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            for (Entity e : spawned) e.discard();
            kit.close();
        }
    }

    /**
     * A kingdom's dispensers and droppers do not fire while protection is dropped, so a lever does not spill them. One
     * on open ground still fires. The decor shelf counts as holding items by its name alone.
     */
    @GameTest(maxTicks = 100)
    public void kingdomDispensersHoldFireWhileDropped(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        try {
            ServerPlayer lord = kit.faction("Spill");
            kit.keep(lord);
            helper.assertTrue(GuestActs.decorHolder(Identifier.fromNamespaceAndPath("decor", "shelf")), "A decor shelf does not hold items");
            helper.assertTrue(!GuestActs.decorHolder(Identifier.fromNamespaceAndPath("minecraft", "sign")), "A sign holds items");
            kit.rt.knobs.dropKeepProtection = true;
            BlockPos dispenser = kit.pos(4, -6);
            BlockPos dropper = kit.pos(8, -6);
            BlockPos open = kit.pos(-8, -6);
            List<BlockPos> all = List.of(dispenser, dropper, open);
            for (BlockPos at : all) {
                var block = at == dispenser ? Blocks.DISPENSER : Blocks.DROPPER;
                kit.level.setBlockAndUpdate(at, block.defaultBlockState().setValue(DispenserBlock.FACING, Direction.UP));
                if (kit.level.getBlockEntity(at) instanceof DispenserBlockEntity box) box.setItem(0, new ItemStack(Items.DIAMOND));
            }
            // Fire each one the way its scheduled tick would after a lever pull.
            for (BlockPos at : all) kit.level.getBlockState(at).tick(kit.level, at, kit.level.getRandom());
            List<String> wrong = new ArrayList<>();
            for (BlockPos at : all) {
                boolean full = kit.level.getBlockEntity(at) instanceof DispenserBlockEntity box && !box.getItem(0).isEmpty();
                if (at != open && !full) wrong.add((at == dispenser ? "the dispenser" : "the dropper") + " fired");
                if (at == open && full) wrong.add("the dropper on open ground did not fire, so the check never ran");
            }
            helper.assertTrue(wrong.isEmpty(), "Dispensers with protection dropped: " + wrong);
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            kit.close();
        }
    }

    /** A reload that flips the switch from charter.json says so in its own line. */
    @GameTest(maxTicks = 20)
    public void aReloadSaysWhenItFlipsTheSwitch(GameTestHelper helper) throws Exception {
        var live = CharterServer.runtime().knobs;
        boolean was = live.dropKeepProtection;
        Path dir = CharterServer.charterDir(helper.getLevel().getServer()).resolve("reload-protection-" + System.nanoTime());
        Files.createDirectories(dir);
        var gson = new com.google.gson.Gson();
        try {
            live.dropKeepProtection = true;
            var json = gson.toJsonTree(live).getAsJsonObject();
            json.addProperty("dropKeepProtection", false);
            Files.writeString(dir.resolve("charter.json"), gson.toJson(json), StandardCharsets.UTF_8);
            ReloadCommands.Result back = ReloadCommands.run(dir, live);
            helper.assertTrue(!live.dropKeepProtection && back.lines().contains(Text.get("admin.reload.protection_on")),
                    "The reload did not say it put protection back on: " + back.lines());
            json.addProperty("dropKeepProtection", true);
            Files.writeString(dir.resolve("charter.json"), gson.toJson(json), StandardCharsets.UTF_8);
            ReloadCommands.Result off = ReloadCommands.run(dir, live);
            helper.assertTrue(live.dropKeepProtection && off.lines().contains(Text.get("admin.reload.protection_off")),
                    "The reload did not say it dropped protection: " + off.lines());
            ReloadCommands.Result same = ReloadCommands.run(dir, live);
            helper.assertTrue(same.lines().stream().noneMatch(l -> l.equals(Text.get("admin.reload.protection_off"))),
                    "A reload that changed nothing still spoke of the switch: " + same.lines());
            helper.succeed();
        } finally {
            live.dropKeepProtection = was;
        }
    }

    /**
     * Owner, 2026-11-27 ("No drops", "Block it"): with protection dropped an outsider's broken block drops nothing, and
     * they may not lead an animal, ride, hit, place or push a boat or a cart there. A member's break still drops.
     */
    @GameTest(maxTicks = 100)
    public void outsidersBreakWithoutDropsAndCarryNothingOff(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        List<Entity> spawned = new ArrayList<>();
        try {
            ServerPlayer lord = kit.faction("Haul");
            kit.keep(lord);
            BlockPos mine = kit.pos(4, -2);
            BlockPos theirs = kit.pos(10, -2);
            kit.level.setBlockAndUpdate(mine, Blocks.DIRT.defaultBlockState());
            kit.level.setBlockAndUpdate(theirs, Blocks.DIRT.defaultBlockState());
            BlockPos rail = kit.pos(8, 6);
            kit.level.setBlockAndUpdate(rail, Blocks.RAIL.defaultBlockState());
            loadEntities(kit, mine);
            var cow = spawn(kit, EntityTypes.COW.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(12, 4));
            spawned.add(cow);
            Entity cart = spawn(kit, EntityTypes.MINECART.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(14, 4));
            spawned.add(cart);
            Entity boat = spawn(kit, EntityTypes.OAK_BOAT.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(6, 4));
            spawned.add(boat);

            kit.rt.knobs.dropKeepProtection = true;
            ServerPlayer stranger = kit.outsider();
            List<String> wrong = new ArrayList<>();
            stranger.gameMode.destroyBlock(mine);
            if (!kit.level.getBlockState(mine).isAir()) wrong.add("could not break dirt");
            if (!kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(mine).inflate(2)).isEmpty()) wrong.add("the broken dirt dropped");
            lord.gameMode.destroyBlock(theirs);
            if (kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(theirs).inflate(2)).isEmpty()) wrong.add("the Lord's break dropped nothing");
            stranger.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD));
            if (UseEntityCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND, cow, null) != InteractionResult.FAIL) {
                wrong.add("put a lead on a cow");
            }
            if (useEntity(kit, stranger, cow) != InteractionResult.PASS) wrong.add("could not feed or touch a cow with an empty hand");
            if (useEntity(kit, stranger, cart) != InteractionResult.FAIL) wrong.add("rode a cart");
            if (useEntity(kit, stranger, boat) != InteractionResult.FAIL) wrong.add("got in a boat");
            if (hitEntity(kit, stranger, cart) != InteractionResult.FAIL) wrong.add("hit a cart");
            if (use(kit, stranger, rail, new ItemStack(Items.MINECART)) != InteractionResult.FAIL) wrong.add("set a cart on a rail");
            BlockPos dock = kit.pos(4, 2);
            stranger.teleportTo(dock.getX() + 0.5, kit.y, dock.getZ() + 0.5);
            stranger.setXRot(90f);
            stranger.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_BOAT));
            if (UseItemCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND) != InteractionResult.FAIL) wrong.add("set down a boat");
            cart.setDeltaMovement(Vec3.ZERO);
            cart.push(stranger);
            boat.setDeltaMovement(Vec3.ZERO);
            boat.push(stranger);
            if (cart.getDeltaMovement().lengthSqr() > 0 || boat.getDeltaMovement().lengthSqr() > 0) wrong.add("pushed a cart or a boat");
            if (useEntity(kit, lord, cart) != InteractionResult.PASS) wrong.add("the Lord could not ride their own cart");
            helper.assertTrue(wrong.isEmpty(), "Outsiders with protection dropped: " + wrong);
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            for (Entity e : spawned) e.discard();
            kit.close();
        }
    }

    /**
     * Review 3 of 2026-11-27: with protection dropped a saddled horse and a chest cart on a kingdom's land cannot be moved
     * off it (a lure, a push, water and powered rails all move a thing through the same move). A cow can, and so can the
     * horse with protection on, so the rule really ran.
     */
    @GameTest(maxTicks = 100)
    public void itemHoldersCannotLeaveDroppedLand(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        List<Entity> spawned = new ArrayList<>();
        try {
            ServerPlayer lord = kit.faction("Corral");
            kit.keep(lord);
            loadEntities(kit, kit.pos(1, 0));
            loadEntities(kit, kit.pos(-4, 0));
            var horse = spawn(kit, EntityTypes.HORSE.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(1, 4));
            horse.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            spawned.add(horse);
            Entity cart = spawn(kit, EntityTypes.CHEST_MINECART.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(1, -4));
            spawned.add(cart);
            var cow = spawn(kit, EntityTypes.COW.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(1, 0));
            spawned.add(cow);

            kit.rt.knobs.dropKeepProtection = true;
            List<String> wrong = new ArrayList<>();
            Vec3 west = new Vec3(-4, 0, 0);
            horse.move(MoverType.SELF, west);
            cart.move(MoverType.SELF, west);
            cow.move(MoverType.SELF, west);
            if (horse.getX() < kit.border) wrong.add("the saddled horse left the land");
            if (cart.getX() < kit.border) wrong.add("the chest cart left the land");
            if (cow.getX() >= kit.border) wrong.add("the cow could not leave, so the move never ran");
            kit.rt.knobs.dropKeepProtection = false;
            horse.move(MoverType.SELF, west);
            if (horse.getX() >= kit.border) wrong.add("with protection on the horse could not move");
            helper.assertTrue(wrong.isEmpty(), "Item holders with protection dropped: " + wrong);
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            for (Entity e : spawned) e.discard();
            kit.close();
        }
    }

    /**
     * Review 3: an outsider cannot pick up a mob or a block with a carry mod's sneaking empty hand, and the things that
     * fall off with a broken block (a torch, a door's other half) drop nothing.
     */
    @GameTest(maxTicks = 100)
    public void noCarryingAndNoNeighbourDrops(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        List<Entity> spawned = new ArrayList<>();
        try {
            ServerPlayer lord = kit.faction("Carry");
            kit.keep(lord);
            BlockPos ground = kit.pos(4, -2);
            kit.level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            kit.level.setBlockAndUpdate(ground.above(), Blocks.TORCH.defaultBlockState());
            BlockPos door = kit.pos(8, -2);
            kit.level.setBlockAndUpdate(door, Blocks.OAK_DOOR.defaultBlockState());
            kit.level.setBlockAndUpdate(door.above(), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            BlockPos crate = kit.pos(12, -2);
            kit.level.setBlockAndUpdate(crate, Blocks.DIRT.defaultBlockState());
            loadEntities(kit, ground);
            var cow = spawn(kit, EntityTypes.COW.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(12, 4));
            spawned.add(cow);

            kit.rt.knobs.dropKeepProtection = true;
            ServerPlayer stranger = kit.outsider();
            List<String> wrong = new ArrayList<>();
            stranger.setShiftKeyDown(true);
            if (useEntity(kit, stranger, cow) != InteractionResult.FAIL) wrong.add("picked up a cow with a sneaking empty hand");
            if (use(kit, stranger, crate, ItemStack.EMPTY) != InteractionResult.FAIL) wrong.add("picked up a block with a sneaking empty hand");
            stranger.setShiftKeyDown(false);
            if (useEntity(kit, stranger, cow) != InteractionResult.PASS) wrong.add("could not touch a cow standing up");
            stranger.gameMode.destroyBlock(ground);
            if (!kit.level.getBlockState(ground.above()).isAir()) wrong.add("the torch stayed on air");
            if (!kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(ground).inflate(3)).isEmpty()) wrong.add("the dirt or its torch dropped");
            stranger.gameMode.destroyBlock(door.above());
            if (!kit.level.getBlockState(door).isAir()) wrong.add("the door's lower half stayed");
            if (!kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(door).inflate(3)).isEmpty()) wrong.add("the door dropped");
            helper.assertTrue(wrong.isEmpty(), "Outsiders with protection dropped: " + wrong);
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            for (Entity e : spawned) e.discard();
            kit.close();
        }
    }

    /**
     * Review 3: a kingdom's crafter does not fire while protection is dropped (one on open ground still crafts), and
     * neither a creeper nor a TNT blast with nobody behind it hurts or flings an armour stand or a chest cart.
     */
    @GameTest(maxTicks = 100)
    public void craftersHoldAndBlastsSpareItemHolders(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        List<Entity> spawned = new ArrayList<>();
        try {
            ServerPlayer lord = kit.faction("Blast");
            kit.keep(lord);
            BlockPos crafter = kit.pos(12, -6);
            BlockPos open = kit.pos(-12, -6);
            for (BlockPos at : List.of(crafter, open)) {
                kit.level.setBlockAndUpdate(at, Blocks.CRAFTER.defaultBlockState());
                if (kit.level.getBlockEntity(at) instanceof CrafterBlockEntity box) box.setItem(0, new ItemStack(Items.OAK_LOG));
            }
            loadEntities(kit, kit.pos(6, 2));
            ArmorStand stand = spawn(kit, new ArmorStand(kit.level, 0, 0, 0), kit.pos(6, 2));
            stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            spawned.add(stand);
            Entity cart = spawn(kit, EntityTypes.CHEST_MINECART.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(8, 2));
            spawned.add(cart);

            kit.rt.knobs.dropKeepProtection = true;
            List<String> wrong = new ArrayList<>();
            for (BlockPos at : List.of(crafter, open)) kit.level.getBlockState(at).tick(kit.level, at, kit.level.getRandom());
            boolean kept = kit.level.getBlockEntity(crafter) instanceof CrafterBlockEntity box && box.getItem(0).is(Items.OAK_LOG);
            boolean used = kit.level.getBlockEntity(open) instanceof CrafterBlockEntity box2 && box2.getItem(0).isEmpty();
            if (!kept) wrong.add("the kingdom's crafter fired");
            if (!used) wrong.add("the crafter on open ground did not craft, so the check never ran");

            var creeper = spawn(kit, EntityTypes.CREEPER.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(7, 4));
            spawned.add(creeper);
            creeper.ignite();
            for (int t = 0; t < 60 && !creeper.isRemoved(); t++) creeper.tick();
            if (!creeper.isRemoved()) wrong.add("the creeper did not blow");
            PrimedTnt tnt = new PrimedTnt(kit.level, kit.pos(7, 0).getX() + 0.5, kit.y, kit.pos(7, 0).getZ() + 0.5, null);
            kit.level.explode(tnt, tnt.getX(), tnt.getY(), tnt.getZ(), 4f, Level.ExplosionInteraction.TNT);
            if (stand.isRemoved() || stand.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) wrong.add("a blast broke the armour stand");
            if (cart.isRemoved()) wrong.add("a blast broke the chest cart");
            helper.assertTrue(wrong.isEmpty(), "With protection dropped: " + wrong);
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            for (Entity e : spawned) e.discard();
            kit.close();
        }
    }

    /**
     * Review 4 of 2026-11-27: a tamed, saddled horse whose owner is an online member is still held when nobody of the
     * kingdom rides or leads it, a cart carrying a saddled pig is held, and neither goes through a portal. The Lord
     * riding their own horse takes it off the land.
     */
    @GameTest(maxTicks = 100)
    public void ownedHorsesAndLoadedCartsStayAndUseNoPortal(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        List<Entity> spawned = new ArrayList<>();
        try {
            ServerPlayer lord = kit.faction("Stable");
            kit.keep(lord);
            loadEntities(kit, kit.pos(1, 0));
            loadEntities(kit, kit.pos(-4, 0));
            var lured = spawn(kit, EntityTypes.HORSE.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(1, 4));
            lured.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            lured.setTamed(true);
            lured.setOwner(lord);
            spawned.add(lured);
            Entity cart = spawn(kit, EntityTypes.MINECART.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(1, -4));
            spawned.add(cart);
            var pig = spawn(kit, EntityTypes.PIG.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(1, -4));
            pig.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            pig.startRiding(cart, true, false);
            spawned.add(pig);
            var ridden = spawn(kit, EntityTypes.HORSE.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(1, 0));
            ridden.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            ridden.setTamed(true);
            ridden.setOwner(lord);
            spawned.add(ridden);
            lord.teleportTo(ridden.getX(), ridden.getY(), ridden.getZ());
            lord.startRiding(ridden, true, false);

            kit.rt.knobs.dropKeepProtection = true;
            List<String> wrong = new ArrayList<>();
            if (!pig.isPassenger()) wrong.add("the pig is not in the cart");
            if (ridden.getControllingPassenger() != lord) wrong.add("the Lord is not riding their horse");
            Vec3 west = new Vec3(-4, 0, 0);
            if (lured.canUsePortal(false)) wrong.add("the member's horse could use a portal");
            if (cart.canUsePortal(true)) wrong.add("the cart with a saddled pig could use a portal");
            lured.move(MoverType.SELF, west);
            cart.move(MoverType.SELF, west);
            ridden.move(MoverType.SELF, west);
            if (lured.getX() < kit.border) wrong.add("a member's tamed horse was moved off the land with no member on it");
            if (cart.getX() < kit.border) wrong.add("the cart with a saddled pig left the land");
            if (ridden.getX() >= kit.border) wrong.add("the Lord could not ride their own horse off the land");
            kit.rt.knobs.dropKeepProtection = false;
            if (!cart.canUsePortal(true)) wrong.add("with protection on the cart could not use a portal");
            helper.assertTrue(wrong.isEmpty(), "Held things with protection dropped: " + wrong);
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            for (Entity e : spawned) {
                e.ejectPassengers();
                e.discard();
            }
            kit.close();
        }
    }
}
