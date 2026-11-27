package charter;

/**
 * The core test suite, run by {@code gradlew coreTest}. Each test class has a
 * static {@code run()} and is listed here, one line each; a class missing from
 * this list never runs. Exits non-zero on any failure so {@code check} fails.
 */
public final class CoreSuite {

    private CoreSuite() {
    }

    public static void main(String[] args) {
        charter.config.KnobsTest.run();
        charter.org.RaceNamesTest.run();
        charter.config.RaceCombatTest.run();
        charter.config.SpawnPolicyTest.run();
        charter.config.NewcomerShieldRuleTest.run();
        charter.gov.GovernanceTest.run();
        charter.gov.SeatsTest.run();
        charter.gov.TwoLordsTest.run();
        charter.moderation.LordModerationTest.run();
        charter.gov.StandingTest.run();
        charter.org.JoinRequestTest.run();
        charter.org.MercenaryTest.run();
        charter.org.AddMemberTest.run();
        charter.contract.AdminExecuteTest.run();
        charter.org.RankTest.run();
        charter.org.SeatTitleTest.run();
        charter.org.GuestTest.run();
        charter.land.MoveKeepTest.run();
        charter.land.GrowKeepTest.run();
        charter.land.ShrinkKeepTest.run();
        charter.gov.GovernanceLockTest.run();
        charter.org.FoundKeepTest.run();
        charter.org.BreakawayTest.run();
        charter.org.DissolveOrgTest.run();
        charter.siege.NpcTest.run();
        charter.siege.NpcPlacementTest.run();
        charter.siege.NpcWaveTest.run();
        charter.siege.WarTest.run();
        charter.siege.GuildTest.run();
        charter.siege.RaidTest.run();
        charter.siege.SeasonTest.run();
        charter.siege.WarWeekTest.run();
        charter.siege.RosterTest.run();
        charter.siege.HillTest.run();
        charter.siege.JuggernautTest.run();
        charter.siege.ChampionClearTest.run();
        charter.siege.ThreeFlagsTest.run();
        charter.siege.WarImmunityTest.run();
        charter.org.ReleaseTest.run();
        charter.grant.PersonalGrantsTest.run();
        charter.org.MercenaryToggleTest.run();
        charter.org.LeaveRequestTest.run();
        charter.org.BannerTest.run();
        charter.siege.StaffPrisonerTest.run();
        charter.tpa.TpaBookTest.run();
        charter.bounty.BountyTest.run();
        charter.grant.AuthorityTest.run();
        charter.land.LandTest.run();
        charter.food.FoodTest.run();
        charter.api.CoinTest.run();
        charter.chronicle.ChronicleTest.run();
        charter.chronicle.ChronicleStoryTest.run();
        charter.chronicle.ChronicleEditionTest.run();
        charter.siege.SiegeTest.run();
        charter.contract.ContractTest.run();
        charter.api.PaymentPortTest.run();
        charter.InvariantTest.run();

        System.out.println("core: " + Check.passed() + " passed, " + Check.failures().size() + " failed");
        for (String failure : Check.failures()) {
            System.out.println("  FAIL " + failure);
        }
        if (!Check.failures().isEmpty()) {
            System.exit(1);
        }
    }
}
