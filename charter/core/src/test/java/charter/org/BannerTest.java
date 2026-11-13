package charter.org;

import charter.Fixture;
import charter.gov.Preset;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.SetBanner;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** A kingdom's banner (owner, 2026-11-12): staff or the Lord set it; a member, a sub-faction or junk cannot. */
public final class BannerTest {

    private static final PlayerId LORD = player("BanLord");
    private static final PlayerId BOB = player("BanBob");
    private static final String FAELORIA = "{\"item\":\"minecraft:white_banner\",\"patterns\":[{\"color\":\"blue\",\"pattern\":\"minecraft:border\"}]}";

    private BannerTest() {
    }

    public static void run() {
        Fixture f = new Fixture();
        OrgId org = f.found("Banland", Preset.LORDSHIP, LORD, BOB);
        Organization o = f.state.org(org).orElseThrow();
        eq("banner: a new kingdom flies none", "", o.people.banner);
        check("banner: the Lord sets it", f.as(LORD, new SetBanner(org, FAELORIA)).done());
        eq("banner: it is stored", FAELORIA, o.people.banner);
        check("banner: the chronicle has it", f.state.history.of(OrgEvents.BannerSet.class).stream().anyMatch(e -> e.raised()));
        eq("banner: the same one again is refused", SetBanner.SAME.key(), f.as(LORD, new SetBanner(org, FAELORIA)).reasonKey());
        check("banner: a member cannot", f.as(BOB, new SetBanner(org, "{\"item\":\"minecraft:red_banner\"}")).refused());
        eq("banner: junk is refused", SetBanner.BAD.key(), f.admin(new SetBanner(org, "not json")).reasonKey());
        eq("banner: and so is too long", SetBanner.BAD.key(), f.admin(new SetBanner(org, "{" + "x".repeat(SetBanner.MAX_LENGTH))).reasonKey());
        f.as(LORD, new charter.org.actions.CreateSubOrg(org, "Banguard", Preset.LORDSHIP, BOB));
        OrgId sub = f.state.orgNamed("Banguard").orElseThrow().id;
        eq("banner: a sub-faction flies its kingdom's", SetBanner.NOT_KINGDOM.key(), f.admin(new SetBanner(sub, FAELORIA)).reasonKey());
        check("banner: staff clear it", f.admin(new SetBanner(org, "")).done() && o.people.banner.isEmpty());
        check("banner: the clearing is told", f.state.history.of(OrgEvents.BannerSet.class).stream().anyMatch(e -> e.cleared()));
    }
}
