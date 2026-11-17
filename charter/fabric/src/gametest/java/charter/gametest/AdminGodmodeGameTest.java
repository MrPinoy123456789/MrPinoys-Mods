package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.AdminGodmode;
import charter.org.actions.AddMember;
import charter.org.actions.Leave;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/**
 * A member of an admin kingdom takes no damage while {@code adminKingdomGodmode} is on; {@code /kill} still reaches
 * them. A member of an ordinary kingdom is hurt as usual, and leaving the admin kingdom or turning the knob off ends it.
 */
public final class AdminGodmodeGameTest {

    @GameTest(maxTicks = 100)
    public void anAdminKingdomMemberTakesNoDamage(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer staffLord = kit.faction("Gods");
        var staff = kit.rt.state.org(kit.orgOf(staffLord)).orElseThrow();
        try {
            staff.adminKingdom = true;
            ServerPlayer plain = kit.faction("Mortal");
            ServerPlayer staffer = kit.outsider();
            PlayerId stafferId = new PlayerId(staffer.getUUID());
            kit.rt.state.touch(stafferId, "deity", kit.rt.clock.now());
            helper.assertTrue(kit.rt.engine.run(new Actor.Admin("test"), new AddMember(staff.id, stafferId)).done(),
                    "The staffer did not join the admin kingdom");
            var sources = kit.level.damageSources();
            staffer.setGameMode(GameType.SURVIVAL);
            helper.assertTrue(AdminGodmode.shields(staffer, sources.generic()) && AdminGodmode.shields(staffLord, sources.fall())
                    && AdminGodmode.shields(staffer, sources.mobAttack(plain)) && AdminGodmode.shields(staffer, sources.lava())
                    && AdminGodmode.shields(staffer, sources.starve()), "An admin kingdom member is not shielded");
            float health = staffer.getHealth();
            helper.assertTrue(!staffer.hurtServer(kit.level, sources.generic(), 4.0F) && staffer.getHealth() == health,
                    "An admin kingdom member was hurt");
            helper.assertTrue(!AdminGodmode.shields(plain, sources.generic()), "An ordinary kingdom's Lord is shielded");
            helper.assertTrue(!AdminGodmode.shields(staffer, sources.genericKill()), "Godmode stopped /kill");

            kit.rt.knobs.adminKingdomGodmode = false;
            helper.assertTrue(!AdminGodmode.shields(staffer, sources.generic()), "With the knob off the member is still shielded");
            kit.rt.knobs.adminKingdomGodmode = true;

            helper.assertTrue(kit.rt.engine.run(new Actor.Admin("test"), new Leave(stafferId)).done(), "The staffer could not leave");
            helper.assertTrue(!AdminGodmode.shields(staffer, sources.generic()), "Godmode outlived membership of the admin kingdom");
            helper.succeed();
        } finally {
            kit.rt.knobs.adminKingdomGodmode = true;
            staff.adminKingdom = false;
            kit.close();
        }
    }

    /**
     * Owner, 2026-11-17: "can we make it toggle-able with ./god?". A member turns their own godmode off and on with /god;
     * the choice is saved; only admin kingdom members may run it; the knob still switches it off for everyone.
     */
    @GameTest(maxTicks = 100)
    public void aStafferSwitchesTheirOwnGodmodeWithGod(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer staffLord = kit.faction("Toggle");
        var staff = kit.rt.state.org(kit.orgOf(staffLord)).orElseThrow();
        ServerPlayer staffer = kit.outsider();
        var dispatcher = kit.server.getCommands().getDispatcher();
        try {
            staff.adminKingdom = true;
            PlayerId stafferId = new PlayerId(staffer.getUUID());
            kit.rt.state.touch(stafferId, "toggler", kit.rt.clock.now());
            helper.assertTrue(kit.rt.engine.run(new Actor.Admin("test"), new AddMember(staff.id, stafferId)).done(),
                    "The staffer did not join the admin kingdom");
            staffer.setGameMode(GameType.SURVIVAL);
            staffer.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
            var sources = kit.level.damageSources();
            ServerPlayer plain = kit.faction("Plain");
            helper.assertTrue(AdminGodmode.protectedPlayer(staffer), "Godmode is not on by default");

            // Off: an ordinary player for damage, a player's hit included.
            helper.assertTrue(dispatcher.execute("god", staffer.createCommandSourceStack()) == 1, "/god did not run for a staffer");
            helper.assertTrue(!AdminGodmode.protectedPlayer(staffer)
                    && ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(staffer, sources.playerAttack(plain), 2f),
                    "With godmode off a player's hit is still refused");
            float was = staffer.getHealth();
            staffer.hurtServer(kit.level, sources.generic(), 4f);
            helper.assertTrue(staffer.getHealth() < was, "With godmode off the staffer was not hurt");

            // Saved: read back, still off.
            AdminGodmode.load(kit.server);
            helper.assertTrue(!AdminGodmode.protectedPlayer(staffer), "The choice did not survive a reload");

            // On again: no hit lands.
            helper.assertTrue(dispatcher.execute("god", staffer.createCommandSourceStack()) == 1, "/god did not run again");
            helper.assertTrue(AdminGodmode.protectedPlayer(staffer), "/god did not turn godmode back on");
            float now = staffer.getHealth();
            helper.assertTrue(!staffer.hurtServer(kit.level, sources.generic(), 4f) && staffer.getHealth() == now,
                    "With godmode on the staffer was hurt");
            AdminGodmode.load(kit.server);
            helper.assertTrue(AdminGodmode.protectedPlayer(staffer), "Turning it back on did not survive a reload");

            // Not staff: the command is not theirs.
            helper.assertTrue(!AdminGodmode.mayUse(plain.createCommandSourceStack()), "A player outside an admin kingdom may use /god");
            boolean refused = false;
            try {
                dispatcher.execute("god", plain.createCommandSourceStack());
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                refused = true;
            }
            helper.assertTrue(refused, "/god ran for a player outside an admin kingdom");

            // The knob is the master switch.
            kit.rt.knobs.adminKingdomGodmode = false;
            helper.assertTrue(AdminGodmode.toggle(staffer).equals(charter.mc.Text.get("god.knob_off")) && !AdminGodmode.protectedPlayer(staffer),
                    "With the knob off /god did not say so");
            kit.rt.knobs.adminKingdomGodmode = true;
            helper.assertTrue(AdminGodmode.protectedPlayer(staffer), "The knob off changed the staffer's own choice");
            helper.succeed();
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new AssertionError(e);
        } finally {
            kit.rt.knobs.adminKingdomGodmode = true;
            if (AdminGodmode.staff(staffer) && !AdminGodmode.protectedPlayer(staffer)) AdminGodmode.toggle(staffer);
            staff.adminKingdom = false;
            kit.close();
        }
    }
}
