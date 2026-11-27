package charter.org;

import charter.Fixture;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.AddMember;
import charter.org.actions.Admit;
import charter.org.actions.Apply;
import charter.org.actions.AppointLeader;
import charter.org.actions.ChooseMercenaryRace;
import charter.org.actions.CreateKingdom;
import charter.org.actions.CreateRace;
import charter.org.actions.Leave;
import charter.org.actions.PickTag;
import charter.org.actions.SetRace;
import charter.org.actions.TakeKingdomRace;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/**
 * Race: a mercenary takes one; joining a kingdom that is not mixed makes you of its race; a mixed kingdom lets you keep
 * yours, and a race with no kingdom is kept in any kingdom; leaving does not change a race; admin kingdoms cannot be chosen.
 */
public final class MercenaryTest {

    static final PlayerId RIA = player("Ria");
    static final PlayerId LEO = player("Leo");

    private MercenaryTest() {
    }

    public static void run() {
        aMercenaryTakesARace();
        adminAndMissingKingdomsAreRefused();
        theRaceCannotBeChanged();
        membersCannotChoose();
        joiningGivesTheKingdomsRace();
        joiningAnotherKingdomChangesTheRace();
        aMixedKingdomTakesAnyRace();
        leavingKeepsTheRace();
        operatorsSetTheRace();
        operatorsCanSetAndRemoveARace();
        aFormerMemberCanBeAMercenaryOfTheirRace();
        aRaceHasANameOfItsOwn();
        aRaceWithNoKingdomIsForMercenariesOnly();
        aRaceWithNoKingdomIsKeptInAnyKingdom();
        aMemberTakesTheirKingdomsRace();
        anOpenRaceIsKeptLikeAKingdomlessOne();
        aMercenaryNeedsALinkButAKingdomlessRaceDoesNot();
        aNeutralPicksTheirTag();
    }

    private static OrgId kingdom(Fixture f, String name, int x) {
        f.knobs.keepRadiusChunks = 1;
        check("setup: the operators set " + name, f.admin(new CreateKingdom(name, new ChunkKey("minecraft:overworld", x, 0))).done());
        return f.state.orgNamed(name).orElseThrow().id;
    }

    /** Puts a player into a kingdom through asking and the Lord's welcome, the way the book does it for an operator. */
    private static void enter(Fixture f, PlayerId who, OrgId org) {
        f.seen(who);
        check("setup: " + who + " asks", f.as(who, new Apply(who, org)).done());
        check("setup: " + who + " is admitted", f.admin(new Admit(org, who)).done());
    }

    private static OrgId goblins(Fixture f) {
        check("setup: the operators add the race", f.admin(new CreateRace("Goblin")).done());
        return f.state.orgNamed("Goblin").orElseThrow().id;
    }

    static void aRaceWithNoKingdomIsForMercenariesOnly() {
        Fixture f = new Fixture();
        OrgId goblin = goblins(f);
        f.seen(RIA);
        f.seen(LEO);
        check("13: only operators add a race", !f.as(RIA, new CreateRace("Kobold")).done());
        check("13: it is marked", f.org(goblin).raceOnly);
        check("13: it has no land", f.state.cores().stream().noneMatch(c -> c.owner.equals(goblin)));
        check("13: a mercenary can take it", f.as(RIA, new ChooseMercenaryRace(RIA, goblin)).done());
        eq("13: it is their race", goblin, f.state.raceOf(RIA).orElseThrow());
        eq("13: its label is its name", "Goblin", f.state.raceLabel(goblin));
        check("13: asking to join is refused", !f.as(LEO, new Apply(LEO, goblin)).done());
        check("13: an operator cannot add a member", !f.admin(new AddMember(goblin, LEO)).done());
        check("13: an operator cannot seat a Lord", !f.admin(new AppointLeader(goblin, LEO)).done());
        check("13: an operator can set the race", f.admin(new SetRace(LEO, goblin)).done());
        check("13: and nobody ended up a member", f.state.members(goblin).isEmpty());
    }

    /** Owner, 2026-11-14: a Goblin or Shel'dorian can be a full member of a kingdom and keep their race. */
    static void aRaceWithNoKingdomIsKeptInAnyKingdom() {
        Fixture f = new Fixture();
        OrgId goblin = goblins(f);
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        f.seen(RIA);
        check("14: Ria goes Goblin", f.as(RIA, new ChooseMercenaryRace(RIA, goblin)).done());
        enter(f, RIA, azrak);
        check("14: she is a full member of a kingdom that is not mixed", f.state.isMember(RIA, azrak));
        eq("14: and still a Goblin", goblin, f.state.raceOf(RIA).orElseThrow());
        check("14: she leaves", f.as(RIA, new Leave(RIA)).done());
        eq("14: still a Goblin", goblin, f.state.raceOf(RIA).orElseThrow());
        enter(f, RIA, aurelia);
        eq("14: another kingdom keeps her Goblin too", goblin, f.state.raceOf(RIA).orElseThrow());
        // A kingdom's own race still changes on joining a kingdom that is not mixed.
        f.seen(LEO);
        check("14: Leo goes Azrak", f.as(LEO, new ChooseMercenaryRace(LEO, azrak)).done());
        enter(f, LEO, aurelia);
        eq("14: a kingdom's race still becomes the new kingdom's", aurelia, f.state.raceOf(LEO).orElseThrow());
    }

    static void aMercenaryTakesARace() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        f.seen(RIA);
        check("1: Ria takes the race", f.as(RIA, new ChooseMercenaryRace(RIA, azrak)).done());
        eq("1: it is Azrak", azrak, f.state.raceOf(RIA).orElseThrow());
        check("1: she belongs to nothing", f.state.membership(RIA).isEmpty());
        eq("1: nobody can choose for someone else", "not_you", f.as(LEO, new ChooseMercenaryRace(RIA, azrak)).reasonKey());
    }

    static void adminAndMissingKingdomsAreRefused() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId elder = kingdom(f, "Hey Dol Hollow", 10);
        f.org(elder).adminKingdom = true;
        f.seen(RIA);
        eq("2: an admin race cannot be taken", "merc_not_a_race", f.as(RIA, new ChooseMercenaryRace(RIA, elder)).reasonKey());
        check("2: an ordinary race can", f.as(RIA, new ChooseMercenaryRace(RIA, azrak)).done());
        eq("2: a missing kingdom is refused", "merc_not_a_race",
                f.as(LEO, new ChooseMercenaryRace(LEO, new OrgId(new java.util.UUID(1, 2)))).reasonKey());
    }

    static void theRaceCannotBeChanged() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        f.seen(RIA);
        f.as(RIA, new ChooseMercenaryRace(RIA, azrak));
        eq("3: changing is refused", "race_chosen", f.as(RIA, new ChooseMercenaryRace(RIA, aurelia)).reasonKey());
        f.passDays(365, RIA);
        eq("3: a year later it is still refused", "race_chosen", f.as(RIA, new ChooseMercenaryRace(RIA, aurelia)).reasonKey());
        check("3: the race she has is always allowed", f.as(RIA, new ChooseMercenaryRace(RIA, azrak)).done());
        check("3: an operator may change it", f.admin(new ChooseMercenaryRace(RIA, aurelia)).done());
        eq("3: now Aurelia", aurelia, f.state.raceOf(RIA).orElseThrow());
    }

    static void membersCannotChoose() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        enter(f, LEO, azrak);
        eq("4: a member is refused", "merc_in_org", f.as(LEO, new ChooseMercenaryRace(LEO, aurelia)).reasonKey());
    }

    static void joiningGivesTheKingdomsRace() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        enter(f, LEO, azrak);
        eq("5: a member has their kingdom's race", azrak, f.state.raceOf(LEO).orElseThrow());
        eq("5: and it is recorded", azrak, f.state.knownPlayer(LEO).orElseThrow().race);
    }

    static void joiningAnotherKingdomChangesTheRace() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        f.seen(RIA);
        f.as(RIA, new ChooseMercenaryRace(RIA, azrak));
        enter(f, RIA, aurelia);
        eq("6: joining another kingdom makes her of its race", aurelia, f.state.raceOf(RIA).orElseThrow());
        eq("6: and it is recorded", aurelia, f.state.knownPlayer(RIA).orElseThrow().race);
        eq("6: she cannot choose again", "merc_in_org", f.as(RIA, new ChooseMercenaryRace(RIA, azrak)).reasonKey());
    }

    static void aMixedKingdomTakesAnyRace() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        f.seen(RIA);
        f.as(RIA, new ChooseMercenaryRace(RIA, azrak));
        f.org(aurelia).mixedRace = true;
        enter(f, RIA, aurelia);
        check("7: she is a member", f.state.isMember(RIA, aurelia));
        eq("7: her race is still Azrak", azrak, f.state.raceOf(RIA).orElseThrow());
        f.org(aurelia).mixedRace = false;
        check("7: closing the kingdom does not remove her", f.state.isMember(RIA, aurelia));
        eq("7: nor change her race", azrak, f.state.raceOf(RIA).orElseThrow());
    }

    static void leavingKeepsTheRace() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        enter(f, LEO, azrak);
        check("8: Leo leaves", f.as(LEO, new Leave(LEO)).done());
        eq("8: still Azrak", azrak, f.state.raceOf(LEO).orElseThrow());
        eq("8: and he cannot choose again", "race_chosen", f.as(LEO, new ChooseMercenaryRace(LEO, aurelia)).reasonKey());
        enter(f, LEO, aurelia);
        eq("8: joining Aurelia makes him of Aurelia", aurelia, f.state.raceOf(LEO).orElseThrow());
    }

    static void operatorsSetTheRace() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        f.seen(RIA);
        f.as(RIA, new ChooseMercenaryRace(RIA, azrak));
        check("9: an operator may change a race", f.admin(new ChooseMercenaryRace(RIA, aurelia)).done());
        eq("9: now Aurelia", aurelia, f.state.raceOf(RIA).orElseThrow());
    }

    static void operatorsCanSetAndRemoveARace() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        OrgId elder = kingdom(f, "Hey Dol Hollow", 20);
        f.org(elder).adminKingdom = true;
        enter(f, LEO, azrak);
        eq("10: a player cannot set a race", "not_you", f.as(LEO, new SetRace(LEO, aurelia)).reasonKey());
        check("10: an operator sets a member's race", f.admin(new SetRace(LEO, aurelia)).done());
        eq("10: now Aurelia", aurelia, f.state.raceOf(LEO).orElseThrow());
        check("10: he is still in Azrak", f.state.isMember(LEO, azrak));
        check("10: an operator may give an admin race", f.admin(new SetRace(LEO, elder)).done());
        eq("10: a missing kingdom is refused", "merc_not_a_race",
                f.admin(new SetRace(LEO, new OrgId(new java.util.UUID(3, 4)))).reasonKey());
        check("10: an operator removes the race", f.admin(new SetRace(LEO, null)).done());
        check("10: he has none, though he belongs to Azrak", f.state.raceOf(LEO).isEmpty());
        check("10: leaving does not give it back", f.as(LEO, new Leave(LEO)).done() && f.state.raceOf(LEO).isEmpty());
        check("10: now he may choose one", f.as(LEO, new ChooseMercenaryRace(LEO, azrak)).done());
        eq("10: Azrak", azrak, f.state.raceOf(LEO).orElseThrow());
        f.admin(new SetRace(LEO, null));
        enter(f, LEO, aurelia);
        eq("10: joining a kingdom gives a raceless player its race", aurelia, f.state.raceOf(LEO).orElseThrow());
    }

    static void aFormerMemberCanBeAMercenaryOfTheirRace() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        enter(f, LEO, azrak);
        f.as(LEO, new Leave(LEO));
        check("11: he may be a mercenary of the race he has", f.as(LEO, new ChooseMercenaryRace(LEO, azrak)).done());
        eq("11: but not another", "race_chosen", f.as(LEO, new ChooseMercenaryRace(LEO, aurelia)).reasonKey());
        f.org(azrak).adminKingdom = true;
        check("11: even when the race is an admin race", f.as(LEO, new ChooseMercenaryRace(LEO, azrak)).done());
    }

    static void aRaceHasANameOfItsOwn() {
        Fixture f = new Fixture();
        OrgId azrak = kingdom(f, "Azrak", 0);
        eq("12: without a race name it is the kingdom's name", "Azrak", f.state.raceLabel(azrak));
        f.org(azrak).raceName = "Dwarf";
        eq("12: with one it is the race's name", "Dwarf", f.state.raceLabel(azrak));
        eq("12: its plural reads right", "Dwarves", f.org(azrak).racePlural());
        f.org(azrak).raceName = "";
        eq("12: with no race name the plural keeps the kingdom's name", "Azrak", f.org(azrak).racePlural());
    }

    /** 15: a member who kept another race takes the kingdom's, once and for good (owner, 2026-11-26). */
    static void aMemberTakesTheirKingdomsRace() {
        Fixture f = new Fixture();
        OrgId goblin = goblins(f);
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        OrgId elder = kingdom(f, "Hey Dol Hollow", 20);
        f.seen(RIA);
        eq("15: a player in no kingdom has none to take", "not_a_member", f.as(RIA, new TakeKingdomRace(RIA)).reasonKey());
        check("15: Ria goes Goblin", f.as(RIA, new ChooseMercenaryRace(RIA, goblin)).done());
        enter(f, RIA, azrak);
        eq("15: Azrak's race is offered to her", azrak, TakeKingdomRace.offered(f.state, RIA).orElseThrow());
        eq("15: nobody takes it for her", "not_you", f.as(LEO, new TakeKingdomRace(RIA)).reasonKey());
        check("15: she takes it", f.as(RIA, new TakeKingdomRace(RIA)).done());
        eq("15: she is a Dwarf of Azrak now", azrak, f.state.raceOf(RIA).orElseThrow());
        check("15: and still a member", f.state.isMember(RIA, azrak));
        check("15: nothing more is offered", TakeKingdomRace.offered(f.state, RIA).isEmpty());
        eq("15: taking it again is refused", "race_not_taken", f.as(RIA, new TakeKingdomRace(RIA)).reasonKey());
        check("15: she leaves", f.as(RIA, new Leave(RIA)).done());
        eq("15: she keeps Azrak's race", azrak, f.state.raceOf(RIA).orElseThrow());
        eq("15: and cannot go back to Goblin", "race_chosen", f.as(RIA, new ChooseMercenaryRace(RIA, goblin)).reasonKey());
        // A kingdom open to every race offers its own too.
        f.org(aurelia).mixedRace = true;
        enter(f, RIA, aurelia);
        eq("15: in mixed Aurelia she is still a Dwarf", azrak, f.state.raceOf(RIA).orElseThrow());
        check("15: and may take Aurelia's", f.as(RIA, new TakeKingdomRace(RIA)).done());
        eq("15: she is of Aurelia now", aurelia, f.state.raceOf(RIA).orElseThrow());
        // A member of a kingdom that is not mixed already has its race.
        enter(f, LEO, azrak);
        eq("15: Leo has Azrak's race already", "race_not_taken", f.as(LEO, new TakeKingdomRace(LEO)).reasonKey());
        // A kingdom the operators keep for themselves has no race to take.
        PlayerId kai = player("Kai");
        f.seen(kai);
        check("setup: Kai goes Goblin", f.as(kai, new ChooseMercenaryRace(kai, goblin)).done());
        check("setup: staff put Kai in their own kingdom", f.admin(new AddMember(elder, kai)).done());
        f.org(elder).adminKingdom = true;
        eq("15: an admin kingdom's race is not offered", "race_not_taken", f.as(kai, new TakeKingdomRace(kai)).reasonKey());
        eq("15: Kai stays a Goblin", goblin, f.state.raceOf(kai).orElseThrow());
    }

    /** 16: Human, Aurelia's race, opened to newcomers: kept in any kingdom, but not by those who got it by joining. */
    static void anOpenRaceIsKeptLikeAKingdomlessOne() {
        Fixture f = new Fixture();
        OrgId aurelia = kingdom(f, "Aurelia", 0);
        OrgId azrak = kingdom(f, "Azrak", 10);
        f.org(aurelia).raceName = "Human";
        f.knobs.mercenaryChoiceEnabled = false;
        f.seen(RIA);
        eq("16: closed, Aurelia's race is no pick", "merc_closed", f.as(RIA, new ChooseMercenaryRace(RIA, aurelia)).reasonKey());
        f.org(aurelia).openRace = true;
        check("16: open, Ria picks Human", f.as(RIA, new ChooseMercenaryRace(RIA, aurelia)).done());
        check("16: she is a guest, not a member", f.state.membership(RIA).isEmpty());
        enter(f, RIA, azrak);
        eq("16: Azrak takes her in and she stays Human", aurelia, f.state.raceOf(RIA).orElseThrow());
        eq("16: Azrak's race is offered to her", azrak, TakeKingdomRace.offered(f.state, RIA).orElseThrow());
        check("16: she leaves", f.as(RIA, new Leave(RIA)).done());
        enter(f, RIA, aurelia);
        eq("16: in Aurelia she is Human", aurelia, f.state.raceOf(RIA).orElseThrow());
        check("16: and there is nothing to take", TakeKingdomRace.offered(f.state, RIA).isEmpty());
        // Someone who got Human by joining Aurelia changes race on joining elsewhere, as before.
        enter(f, LEO, aurelia);
        check("16: Leo leaves Aurelia", f.as(LEO, new Leave(LEO)).done());
        enter(f, LEO, azrak);
        eq("16: a member's Human still becomes Azrak's race", azrak, f.state.raceOf(LEO).orElseThrow());
        // Taking a kingdom's race ends the keeping.
        PlayerId kai = player("Kai");
        f.seen(kai);
        check("16: Kai picks Human", f.as(kai, new ChooseMercenaryRace(kai, aurelia)).done());
        enter(f, kai, azrak);
        check("16: and takes Azrak's race", f.as(kai, new TakeKingdomRace(kai)).done());
        check("16: Kai leaves", f.as(kai, new Leave(kai)).done());
        enter(f, kai, aurelia);
        eq("16: then joining Aurelia makes him Human again, as anyone", aurelia, f.state.raceOf(kai).orElseThrow());
    }

    /** 17: becoming a mercenary needs a linked Discord; a kingdomless race is open before linking (owner, 2026-11-26). */
    static void aMercenaryNeedsALinkButAKingdomlessRaceDoesNot() {
        Fixture f = new Fixture();
        f.knobs.mercenaryChoiceEnabled = true;
        OrgId goblin = goblins(f);
        OrgId azrak = kingdom(f, "Azrak", 0);
        OrgId aurelia = kingdom(f, "Aurelia", 10);
        f.org(aurelia).openRace = true;
        java.util.Set<PlayerId> linked = new java.util.HashSet<>();
        f.state.joinGate = linked::contains;
        f.seen(RIA);
        eq("17: unlinked, no mercenary race", "not_linked", f.as(RIA, new ChooseMercenaryRace(RIA, azrak)).reasonKey());
        check("17: but Goblin is open", f.as(RIA, new ChooseMercenaryRace(RIA, goblin)).done());
        check("17: and makes a guest, not a mercenary", !charter.guild.Guild.mercenary(f.state, RIA));
        f.seen(LEO);
        check("17: Human is open before linking too", f.as(LEO, new ChooseMercenaryRace(LEO, aurelia)).done());
        check("17: Leo is no mercenary either", !charter.guild.Guild.mercenary(f.state, LEO));
        PlayerId kai = player("Kai");
        f.seen(kai);
        linked.add(kai);
        check("17: linked, a mercenary race is fine", f.as(kai, new ChooseMercenaryRace(kai, azrak)).done());
        check("17: and makes a mercenary", charter.guild.Guild.mercenary(f.state, kai));
        // A former member taking up their own race as a mercenary needs the link as well.
        PlayerId mo = player("Mo");
        linked.add(mo);
        enter(f, mo, azrak);
        check("17: Mo leaves", f.as(mo, new Leave(mo)).done());
        linked.remove(mo);
        eq("17: unlinked, not even their own race", "not_linked", f.as(mo, new ChooseMercenaryRace(mo, azrak)).reasonKey());
        check("17: staff need no link", f.admin(new ChooseMercenaryRace(mo, azrak)).done());
    }

    /** 18: a Neutral picks [Mercenary] or [Neutral]; it stays a tag, and mercenaries and members have no pick. */
    static void aNeutralPicksTheirTag() {
        Fixture f = new Fixture();
        OrgId goblin = goblins(f);
        OrgId azrak = kingdom(f, "Azrak", 0);
        // Mercenaries closed: a kingdomless race makes a Neutral.
        f.knobs.mercenaryChoiceEnabled = false;
        f.seen(RIA);
        check("18: Ria picks Goblin", f.as(RIA, new ChooseMercenaryRace(RIA, goblin)).done());
        check("18: she is a Neutral", charter.guild.Guild.neutral(f.state, RIA));
        check("18: shown as Neutral by default", !charter.guild.Guild.showsMercenary(f.state, RIA));
        eq("18: nobody picks for her", "not_you", f.as(LEO, new PickTag(RIA, true)).reasonKey());
        check("18: she picks Mercenary", f.as(RIA, new PickTag(RIA, true)).done());
        check("18: the pick is kept", f.state.player(RIA).showMercenary);
        check("18: she shows as Mercenary", charter.guild.Guild.showsMercenary(f.state, RIA));
        check("18: but is still no mercenary", !charter.guild.Guild.mercenary(f.state, RIA) && charter.guild.Guild.neutral(f.state, RIA));
        check("18: she picks Neutral again", f.as(RIA, new PickTag(RIA, false)).done());
        check("18: and shows as Neutral", !charter.guild.Guild.showsMercenary(f.state, RIA));
        // A real mercenary has nothing to pick.
        f.knobs.mercenaryChoiceEnabled = true;
        f.seen(LEO);
        check("18: Leo becomes a mercenary", f.as(LEO, new ChooseMercenaryRace(LEO, azrak)).done());
        check("18: a mercenary is not a Neutral", !charter.guild.Guild.neutral(f.state, LEO));
        eq("18: a mercenary has no pick", "not_neutral", f.as(LEO, new PickTag(LEO, false)).reasonKey());
        check("18: and shows as Mercenary", charter.guild.Guild.showsMercenary(f.state, LEO));
        // A member has no pick either, and a pick made as a Neutral never shows while in a kingdom.
        check("18: Ria picks Mercenary", f.as(RIA, new PickTag(RIA, true)).done());
        enter(f, RIA, azrak);
        eq("18: a member has no pick", "not_neutral", f.as(RIA, new PickTag(RIA, false)).reasonKey());
        check("18: a member shows no unattached tag", !charter.guild.Guild.showsMercenary(f.state, RIA));
    }
}
