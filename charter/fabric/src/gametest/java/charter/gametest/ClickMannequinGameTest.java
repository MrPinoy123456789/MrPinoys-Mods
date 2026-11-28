package charter.gametest;

import charter.mc.Text;
import charter.mc.mannequin.ClickMannequins;
import charter.mc.mannequin.MannequinSkins;
import charter.mc.mixin.MannequinAccess;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.Set;

/**
 * Click mannequins (owner, 2026-11-27): staff place one, a click runs its command as the clicking player with that
 * player's own permissions, once a second, and nobody can hurt, move or burn it. It comes back after a save and a
 * reload, and only {@code remove} takes it away. The command here is the test only {@code /clickprobe}.
 */
public final class ClickMannequinGameTest {

    private static ServerPlayer operator(LandKit kit) {
        ServerPlayer p = kit.outsider();
        kit.server.getPlayerList().op(p.nameAndId(), java.util.Optional.of(
                net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
        return p;
    }

    private static void deop(LandKit kit, ServerPlayer p) {
        kit.server.getPlayerList().deop(p.nameAndId());
    }

    /** A staff member standing at a spot, facing a way. */
    private static void stand(LandKit kit, ServerPlayer p, double x, double z, float yaw) {
        p.teleportTo(kit.level, x, kit.y, z, Set.of(), yaw, 0.0F, true);
    }

    private static List<Mannequin> near(LandKit kit, double x, double z) {
        return kit.level.getEntitiesOfClass(Mannequin.class, new AABB(x - 2, kit.y - 2, z - 2, x + 2, kit.y + 3, z + 2),
                ClickMannequins::isClick);
    }

    private static void run(LandKit kit, ServerPlayer p, String command) {
        kit.server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), command);
    }

    @GameTest(maxTicks = 100)
    public void addPlacesOneWhereStaffStandFacingTheirWay(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer staff = operator(kit);
            double x = kit.border - 10.5, z = kit.zc + 0.5;
            stand(kit, staff, x, z, 90.0F);
            run(kit, staff, "charter admin mannequin add Steve /clickprobe placed");
            deop(kit, staff);
            List<Mannequin> found = near(kit, x, z);
            helper.assertTrue(found.size() == 1, "add did not place one click mannequin: " + found.size());
            Mannequin m = found.get(0);
            var spot = ClickMannequins.spot(m);
            helper.assertTrue(spot != null && spot.command.equals("clickprobe placed"), "The command was not stored without its slash");
            helper.assertTrue(Math.abs(m.getX() - x) < 0.01 && Math.abs(m.getZ() - z) < 0.01 && Math.abs(m.getY() - kit.y) < 0.01,
                    "It is not where the staff member stood: " + m.position());
            helper.assertTrue(Math.abs(Mth.wrapDegrees(m.getYRot() - 90.0F)) < 0.5F, "It does not face the staff member's way: " + m.getYRot());
            helper.assertTrue(m.getCustomName() != null && m.getCustomName().getString().equals("/CLICKPROBE PLACED"),
                    "The default title is not the command in capitals with a slash: " + m.getCustomName());
            helper.assertTrue(m.isCustomNameVisible(), "The title is hidden");
            var style = m.getCustomName().getStyle();
            helper.assertTrue(style.isBold() && style.getColor() != null
                            && style.getColor().equals(net.minecraft.network.chat.TextColor.fromLegacyFormat(ChatFormatting.AQUA)), "The title is not aqua and bold");
            var access = (MannequinAccess) m;
            helper.assertTrue(access.charter$description().getString().equals(Text.get("mannequin.subtitle_default")),
                    "The subtitle is not (click): " + access.charter$description().getString());
            helper.assertTrue(access.charter$immovable() && m.isNoGravity() && m.isInvulnerable(), "It is not immovable, floating and invulnerable");
            var profile = m.get(DataComponents.PROFILE);
            helper.assertTrue(profile != null && profile.name().orElse("").equals("Steve"), "The skin is not the named player's");
            ClickMannequins.remove(m);
            helper.succeed();
        }
    }

    /**
     * Runs {@code setup} now and {@code later} after a delay. The kit closes whatever happens: when setup throws, or
     * after the later checks pass or fail.
     */
    private static void delayed(GameTestHelper helper, int ticks, java.util.function.Function<LandKit, Runnable> setup) {
        LandKit kit = new LandKit(helper);
        Runnable later;
        try {
            later = setup.apply(kit);
        } catch (RuntimeException e) {
            kit.close();
            throw e;
        }
        helper.runAfterDelay(ticks, () -> {
            try {
                later.run();
            } finally {
                kit.close();
            }
        });
    }

    @GameTest(maxTicks = 200)
    public void aClickRunsTheCommandAsThePlayerOnceASecond(GameTestHelper helper) {
        delayed(helper, ClickMannequins.COOLDOWN_TICKS + 2, kit -> {
        ServerPlayer staff = operator(kit);
        stand(kit, staff, kit.border - 10.5, kit.zc + 0.5, 0.0F);
        Mannequin m = ClickMannequins.add(staff, "Steve", "clickprobe click");
        deop(kit, staff);
        ServerPlayer plain = kit.outsider();
        ClickProbe.RAN.removeIf(r -> r.word().equals("click"));
        ClickMannequins.resetCooldowns();

        InteractionResult first = UseEntityCallback.EVENT.invoker().interact(plain, kit.level, InteractionHand.MAIN_HAND, m, null);
        helper.assertTrue(first == InteractionResult.SUCCESS, "A right click on it was not handled: " + first);
        List<ClickProbe.Ran> runs = ClickProbe.runs("click");
        helper.assertTrue(runs.size() == 1, "A right click did not run the command once: " + runs.size());
        helper.assertTrue(plain.getUUID().equals(runs.get(0).entity()), "The command did not run as the clicking player");
        helper.assertTrue(!runs.get(0).admin(), "The command ran with operator permissions for a plain player");

        // A right click can arrive twice, and the off hand fires too: neither runs it again inside the second.
        UseEntityCallback.EVENT.invoker().interact(plain, kit.level, InteractionHand.MAIN_HAND, m, null);
        UseEntityCallback.EVENT.invoker().interact(plain, kit.level, InteractionHand.OFF_HAND, m, null);
        helper.assertTrue(ClickProbe.runs("click").size() == 1, "A second click inside the cooldown ran the command again");

        return () -> {
          try {
            float health = m.getHealth();
            InteractionResult hit = AttackEntityCallback.EVENT.invoker().interact(plain, kit.level, InteractionHand.MAIN_HAND, m, null);
            helper.assertTrue(hit != InteractionResult.PASS, "A left click on it went on to an attack");
            helper.assertTrue(ClickProbe.runs("click").size() == 2, "A left click after the cooldown did not run the command");
            helper.assertTrue(m.isAlive() && m.getHealth() == health, "A left click hurt it");
            helper.succeed();
          } finally {
            ClickMannequins.remove(m);
          }
        };
        });
    }

    @GameTest(maxTicks = 200)
    public void playersCannotHurtMoveOrBurnIt(GameTestHelper helper) {
        delayed(helper, 3, kit -> {
        ServerPlayer staff = operator(kit);
        double x = kit.border - 10.5, z = kit.zc + 0.5;
        stand(kit, staff, x, z, 0.0F);
        Mannequin m = ClickMannequins.add(staff, "Steve", "clickprobe safe");
        deop(kit, staff);
        ServerPlayer plain = kit.outsider();
        float health = m.getHealth();
        helper.assertTrue(!m.hurtServer(kit.level, kit.level.damageSources().playerAttack(plain), 10.0F), "A player's hit hurt it");
        plain.setGameMode(GameType.CREATIVE);
        helper.assertTrue(!m.hurtServer(kit.level, kit.level.damageSources().playerAttack(plain), 10.0F), "A creative player's hit hurt it");
        helper.assertTrue(!m.hurtServer(kit.level, kit.level.damageSources().inFire(), 10.0F), "Fire hurt it");
        helper.assertTrue(m.getHealth() == health, "It lost health");
        m.push(2.0, 0.5, 0.0);
        m.setPos(x + 3, kit.y + 1, z);
        m.igniteForSeconds(5);
        // An empty boat seats a pushable mob that bumps into it: it gets out at once.
        var boat = EntityTypes.OAK_BOAT.create(kit.level, EntitySpawnReason.COMMAND);
        boat.snapTo(x + 3, kit.y, z, 0.0F, 0.0F);
        kit.level.addFreshEntity(boat);
        m.startRiding(boat, true, false);
        helper.assertTrue(m.isPassenger(), "The test boat did not seat it");
        return () -> {
          try {
            helper.assertTrue(!m.isPassenger(), "It is still sitting in a boat");
            helper.assertTrue(m.position().distanceToSqr(x, kit.y, z) < 1.0E-4, "It was moved off its spot: " + m.position());
            helper.assertTrue(!m.isOnFire(), "It is still burning");
            helper.assertTrue(m.isAlive() && !m.isRemoved(), "It is gone");
            helper.succeed();
          } finally {
            boat.discard();
            ClickMannequins.remove(m);
          }
        };
        });
    }

    @GameTest(maxTicks = 100)
    public void removeByNumberTakesOneStaffCannotSee(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer staff = operator(kit);
            stand(kit, staff, kit.border - 10.5, kit.zc + 0.5, 0.0F);
            Mannequin m = ClickMannequins.add(staff, "Steve", "clickprobe numbered");
            int number = ClickMannequins.spots().stream().map(sp -> sp.id).toList().indexOf(m.getUUID().toString()) + 1;
            // Turned away from it, so nothing is looked at: the number alone finds it.
            stand(kit, staff, kit.border - 10.5, kit.zc + 5.5, 0.0F);
            run(kit, staff, "charter admin mannequin remove " + number);
            deop(kit, staff);
            helper.assertTrue(m.isRemoved() && ClickMannequins.spot(m) == null, "remove " + number + " did not take it away");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void staffSetTheLinesAndRemoveTheOneTheyLookAt(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer staff = operator(kit);
            double x = kit.border - 10.5, z = kit.zc + 0.5;
            stand(kit, staff, x, z, 0.0F);
            Mannequin m = ClickMannequins.add(staff, "Steve", "clickprobe lines");
            int before = ClickMannequins.spots().size();
            // Three blocks south of it, facing north at it.
            stand(kit, staff, x, z + 3, 180.0F);
            helper.assertTrue(ClickMannequins.lookedAt(staff) == m, "The mannequin in front of the staff member is not the one looked at");
            run(kit, staff, "charter admin mannequin title Join the Discord");
            run(kit, staff, "charter admin mannequin subtitle tap me");
            helper.assertTrue(m.getCustomName().getString().equals("Join the Discord"), "title did not set the title: " + m.getCustomName().getString());
            helper.assertTrue(((MannequinAccess) m).charter$description().getString().equals("tap me"), "subtitle did not set the subtitle");
            helper.assertTrue(ClickMannequins.spot(m).title.equals("Join the Discord"), "The title was not saved");

            ServerPlayer plain = kit.outsider();
            stand(kit, plain, x, z + 3, 180.0F);
            run(kit, plain, "charter admin mannequin remove");
            helper.assertTrue(!m.isRemoved(), "A player who is not staff removed it");

            run(kit, staff, "charter admin mannequin remove");
            helper.assertTrue(m.isRemoved(), "remove did not take it away");
            helper.assertTrue(ClickMannequins.spot(m) == null && ClickMannequins.spots().size() == before - 1, "remove left it in the saved list");
            deop(kit, staff);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void itComesBackAfterASaveAndAReload(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer staff = operator(kit);
            stand(kit, staff, kit.border - 10.5, kit.zc + 0.5, 45.0F);
            Mannequin m = ClickMannequins.add(staff, "Steve", "clickprobe saved");
            ClickMannequins.setSubtitle(m, "tap");
            Mannequin gone = ClickMannequins.add(staff, "Steve", "clickprobe gone");
            deop(kit, staff);

            CompoundTag saved = saveOf(kit, m);
            CompoundTag goneSaved = saveOf(kit, gone);
            // The chunk unloads (the entity leaves the world) and the server restarts (the list is read again).
            m.discard();
            ClickMannequins.remove(gone);
            ClickMannequins.load(kit.server);

            Entity back = loadOf(kit, saved);
            helper.assertTrue(back instanceof Mannequin, "The saved mannequin did not load back");
            Mannequin b = (Mannequin) back;
            helper.assertTrue(b.getUUID().equals(m.getUUID()) && ClickMannequins.isClick(b), "It came back as another entity");
            helper.assertTrue(!b.isRemoved() && ClickMannequins.spot(b) != null, "The loaded mannequin is not listed");
            helper.assertTrue(b.getCustomName().getString().equals("/CLICKPROBE SAVED"), "The title did not survive");
            helper.assertTrue(((MannequinAccess) b).charter$description().getString().equals("tap"), "The subtitle did not survive");
            helper.assertTrue(((MannequinAccess) b).charter$immovable() && b.isNoGravity() && b.isInvulnerable(), "The flags did not survive");
            helper.assertTrue(Math.abs(Mth.wrapDegrees(b.getYRot() - 45.0F)) < 0.5F, "The facing did not survive");

            ServerPlayer plain = kit.outsider();
            ClickProbe.RAN.removeIf(r -> r.word().equals("saved"));
            ClickMannequins.resetCooldowns();
            UseEntityCallback.EVENT.invoker().interact(plain, kit.level, InteractionHand.MAIN_HAND, b, null);
            helper.assertTrue(ClickProbe.runs("saved").size() == 1, "A click on the reloaded mannequin did not run its command");

            // One removed while it was away comes back unlisted, and goes.
            Entity ghost = loadOf(kit, goneSaved);
            helper.assertTrue(ghost == null || ghost.isRemoved(), "A removed mannequin came back when its chunk loaded");
            ClickMannequins.remove(b);
            helper.succeed();
        }
    }

    private static final String VALUE = "ewogICJ0ZXh0dXJlcyIgOiB7CiAgICAiU0tJTiIgOiB7ICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvdGVzdCIgfQogIH0KfQ==";
    private static final String SIGNATURE = "c2lnbmVkLWJ5LXRoZS10ZXN0";

    @GameTest(maxTicks = 100)
    public void aMineSkinOrPlayerSkinGoesOnAnyMannequin(GameTestHelper helper) {
        helper.assertTrue("0123456789abcdef0123456789abcdef".equals(MannequinSkins.mineskinId("https://mineskin.org/skins/0123456789abcdef0123456789abcdef")),
                "A MineSkin link did not give its id");
        helper.assertTrue("0123456789abcdef0123456789abcdef".equals(MannequinSkins.mineskinId("01234567-89ab-cdef-0123-456789abcdef")),
                "A dashed MineSkin id did not give its id");
        helper.assertTrue(MannequinSkins.mineskinId("Steve") == null && MannequinSkins.valid("Steve"), "A player name was not taken as one");
        helper.assertTrue(!MannequinSkins.valid("https://mineskin.org/skins/") && !MannequinSkins.valid("no such name!"), "A bad reference was taken");
        String body = "{\"skin\":{\"uuid\":\"x\",\"texture\":{\"data\":{\"value\":\"" + VALUE + "\",\"signature\":\"" + SIGNATURE + "\"}}}}";
        String[] texture = MannequinSkins.texture(body);
        helper.assertTrue(texture != null && texture[0].equals(VALUE) && texture[1].equals(SIGNATURE), "The MineSkin answer was not read");

        try (LandKit kit = new LandKit(helper)) {
            // A plain vanilla mannequin, as the casino has: not Charter's, and its clicks are not ours.
            double x = kit.border - 10.5, z = kit.zc + 0.5;
            Mannequin plainOne = EntityTypes.MANNEQUIN.create(kit.level, EntitySpawnReason.COMMAND);
            plainOne.snapTo(x, kit.y, z, 0.0F, 0.0F);
            kit.level.addFreshEntity(plainOne);
            ServerPlayer staff = operator(kit);
            stand(kit, staff, x, z + 3, 180.0F);
            helper.assertTrue(ClickMannequins.lookedAt(staff, e -> e instanceof Mannequin) == plainOne, "The vanilla mannequin is not the one looked at");

            MannequinSkins.applyTexture(plainOne, VALUE, SIGNATURE);
            var props = plainOne.get(DataComponents.PROFILE).partialProfile().properties().get("textures");
            helper.assertTrue(props.size() == 1, "The mannequin has no textures property");
            var property = props.iterator().next();
            helper.assertTrue(property.value().equals(VALUE) && SIGNATURE.equals(property.signature()), "The texture value or signature is wrong");

            run(kit, staff, "charter admin mannequin skin Alex");
            helper.assertTrue(plainOne.get(DataComponents.PROFILE).name().orElse("").equals("Alex"), "skin did not set a player name skin on a vanilla mannequin");
            helper.assertTrue(!ClickMannequins.isClick(plainOne), "skin made a vanilla mannequin a click mannequin");
            helper.assertTrue(!ClickMannequins.click(kit.outsider(), plainOne), "A click on a vanilla mannequin ran a command");
            deop(kit, staff);
            plainOne.discard();
            helper.succeed();
        }
    }

    private static CompoundTag saveOf(LandKit kit, Mannequin m) {
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, kit.level.registryAccess());
        m.save(out);
        return out.buildResult();
    }

    /** Loads a saved entity into the world as a chunk load does; null if it did not enter. */
    private static Entity loadOf(LandKit kit, CompoundTag tag) {
        Entity e = EntityType.loadEntityRecursive(TagValueInput.create(ProblemReporter.DISCARDING, kit.level.registryAccess(), tag),
                kit.level, EntitySpawnReason.LOAD, entity -> entity);
        if (e == null) return null;
        kit.level.addFreshEntity(e);
        return e;
    }
}
