package chartercurrency;

import chartercurrency.core.VoteBook;
import chartercurrency.core.VoteProtocol;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * Voting (owner, 2026-11-29): a counted vote pays a Vote Key (offline: at the next login), the same site again inside
 * 24 hours pays nothing, and a key opens the Vote Crate for one prize. Also a real Votifier v2 connection on a free
 * port, end to end.
 */
public final class VoteGameTest {

    private static int keys(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (Votes.isKey(s)) n += s.getCount();
        }
        return n;
    }

    @GameTest
    public void aVotePaysAKeyAndTheKeyOpensTheCrate(GameTestHelper helper) {
        Services s = Services.current;
        Votes votes = s.votes;
        @SuppressWarnings("removal")
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        List<VoteBook.Prize> before = votes.prizes;
        try {
            // Offline: a name nobody online has is owed its key, once a site a day.
            long now = System.currentTimeMillis();
            String away = "VoteAway" + (now % 100000);
            helper.assertTrue(votes.vote(new VoteProtocol.Vote("MCSL", away, "", ""), now)
                            && votes.book.owed(away) == 1, "An offline vote was not owed");
            helper.assertTrue(!votes.vote(new VoteProtocol.Vote("Mcsl", away, "", ""), now + 1000)
                            && votes.book.owed(away) == 1, "A second vote on the same site inside 24 hours counted");
            helper.assertTrue(votes.siteKey("mcsl").equals("Minecraft-Server-List.com")
                    && votes.siteKey("minecraftservers.org").equals("MinecraftServers.org")
                    && votes.siteKey("Some Other List").equals("service:some other list")
                    && votes.shownNames().equals(List.of("Minecraft-Server-List.com", "MinecraftServers.org", "Minecraft-MP.com")),
                    "Sites did not match by exact service name, or a site with no url showed");
            // An unknown list still pays, once a day, and counts toward no site.
            helper.assertTrue(votes.vote(new VoteProtocol.Vote("Some Other List", away, "", ""), now)
                    && votes.book.owed(away) == 2, "An unknown list's vote did not pay");

            // Login pays what is owed to this name.
            votes.book.owe(p.getName().getString(), 2);
            votes.joined(p);
            helper.assertTrue(keys(p) == 2 && votes.book.owed(p.getName().getString()) == 0,
                    "Owed keys were not paid at login: " + keys(p));

            // The crate: one key, one prize, the key gone.
            BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 1));
            helper.getLevel().setBlockAndUpdate(pos, Blocks.ENDER_CHEST.defaultBlockState());
            votes.book.addCrate(Votes.at(helper.getLevel(), pos));
            votes.prizes = List.of(new VoteBook.Prize(1, 10, 0, null, 1, "10 Sovereigns"));
            long had = s.economy.getBalance(p.getUUID(), s.coin());
            ItemStack key = null;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (Votes.isKey(p.getInventory().getItem(i))) key = p.getInventory().getItem(i);
            }
            VoteBook.Prize got = votes.open(p, key, helper.getLevel(), pos);
            helper.assertTrue(got != null && keys(p) == 1
                            && s.economy.getBalance(p.getUUID(), s.coin()) == had + 10 * 64,
                    "The crate did not take one key and pay 10 Sovereigns");
            votes.prizes = List.of(new VoteBook.Prize(1, 0, 0, "minecraft:name_tag", 1, "a Name Tag"));
            votes.open(p, key, helper.getLevel(), pos);
            helper.assertTrue(keys(p) == 0 && p.getInventory().countItem(net.minecraft.world.item.Items.NAME_TAG) == 1,
                    "An item prize was not given");
            votes.prizes = List.of();
            p.setItemInHand(InteractionHand.MAIN_HAND, Votes.key());
            helper.assertTrue(votes.open(p, p.getMainHandItem(), helper.getLevel(), pos) == null && keys(p) == 1,
                    "An empty crate took a key");
            helper.assertTrue(votes.reminder(p.getName().getString() + "x", now) != null
                    && votes.reminder(away, now) != null, "The reminder missed a player with a site left");
            // The shipped config: all three sites in one day pays the bonus key, and the reminder stops.
            helper.assertTrue(votes.vote(new VoteProtocol.Vote("minecraftservers.org", away, "", ""), now + 2000)
                            && votes.book.owed(away) == 3 && votes.reminder(away, now + 2500) != null,
                    "Two of three sites paid the bonus, or the reminder stopped: " + votes.book.owed(away));
            helper.assertTrue(votes.vote(new VoteProtocol.Vote("minecraft-mp.com", away, "", ""), now + 3000)
                            && votes.book.owed(away) == 5 && votes.reminder(away, now + 4000) == null,
                    "All three shipped sites did not pay a key and the bonus: " + votes.book.owed(away));
            votes.book.removeCrate(Votes.at(helper.getLevel(), pos));

            // All sites in one day: one bonus key, once; never with a single site.
            Votes.Config was = votes.config;
            Votes.Config two = new Votes.Config();
            two.sites.add(new Votes.Site("Alpha", "https://a.example/vote", "alpha.example"));
            two.sites.add(new Votes.Site("Beta", "https://b.example/vote", "beta.example"));
            two.sites.add(new Votes.Site("Hidden", "", "hidden.example"));
            votes.config = two;
            try {
                String bonus = "VoteBonus" + (now % 100000);
                votes.vote(new VoteProtocol.Vote("alpha.example", bonus, "", ""), now);
                helper.assertTrue(votes.book.owed(bonus) == 1, "One site paid more than a key");
                votes.vote(new VoteProtocol.Vote("beta.example", bonus, "", ""), now + 1000);
                helper.assertTrue(votes.book.owed(bonus) == 3, "All sites in a day did not pay the bonus key: " + votes.book.owed(bonus));
                helper.assertTrue(votes.reminder(bonus, now + 2000) == null, "The reminder went to a player done for the day");
            } finally {
                votes.config = was;
            }
        } finally {
            votes.prizes = before;
        }
        helper.succeed();
    }

    @GameTest
    public void aRealVotifierTwoConnectionCounts(GameTestHelper helper) throws Exception {
        java.util.concurrent.atomic.AtomicReference<VoteProtocol.Vote> got = new java.util.concurrent.atomic.AtomicReference<>();
        Votes.Listener l = new Votes.Listener("127.0.0.1", 0, VoteProtocol.newKeys().getPrivate(),
                java.util.Map.of("default", "tok"), got::set);
        l.start();
        try (java.net.Socket c = new java.net.Socket("127.0.0.1", l.boundPort())) {
            c.setSoTimeout(5000);
            var in = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            String hello = in.readLine();
            String challenge = hello.split(" ")[2];
            String payload = "{\"serviceName\":\"TestList\",\"username\":\"Zed\",\"address\":\"1.1.1.1\",\"timestamp\":1,"
                    + "\"challenge\":\"" + challenge + "\"}";
            String sig = java.util.Base64.getEncoder().encodeToString(VoteProtocol.hmac("tok", payload));
            byte[] body = ("{\"payload\":\"" + VoteProtocol.escape(payload) + "\",\"signature\":\"" + sig + "\"}")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            var out = new java.io.DataOutputStream(c.getOutputStream());
            out.writeShort(VoteProtocol.V2_MAGIC);
            out.writeShort(body.length);
            out.write(body);
            out.flush();
            String reply = in.readLine();
            helper.assertTrue(reply != null && reply.contains("\"ok\""), "The listener did not answer ok: " + reply);
        } finally {
            l.close();
        }
        helper.succeedWhen(() -> helper.assertTrue(got.get() != null && got.get().username().equals("Zed"),
                "The vote did not arrive"));
    }
}
