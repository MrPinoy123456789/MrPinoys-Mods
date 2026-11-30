package chartercurrency;

import chartercurrency.core.VoteBook;
import chartercurrency.core.VoteListener;
import chartercurrency.core.VoteProtocol;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Voting (owner, 2026-11-29): a counted vote pays a Vote Key (offline: at the next login), the same site again inside
 * 24 hours pays nothing, all shown sites in a day pay a bonus key, and a key opens the Vote Crate for one prize. Plus
 * the review fixes of 2026-11-29: unknown services pay nothing, Java and Bedrock names stay apart, one key file alone
 * is refused, keys come in stacks of 64, an off hand key opens the crate, and a real Votifier v2 connection.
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

    private static ItemStack firstKey(ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            if (Votes.isKey(p.getInventory().getItem(i))) return p.getInventory().getItem(i);
        }
        return ItemStack.EMPTY;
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
            long now = System.currentTimeMillis();
            String away = "VoteAway" + (now % 100000);
            String awayKey = VoteBook.nameKey(away);
            helper.assertTrue(votes.vote(new VoteProtocol.Vote("MCSL", away, "", ""), now)
                    && votes.book.owed(awayKey) == 1, "An offline vote was not owed");
            helper.assertTrue(!votes.vote(new VoteProtocol.Vote("mcsl", away, "", ""), now + 1000)
                    && votes.book.owed(awayKey) == 1, "A second vote on the same site inside 24 hours counted");
            helper.assertTrue(votes.site("minecraftservers.org").name.equals("MinecraftServers.org")
                            && votes.shownNames().equals(List.of("Minecraft-Server-List.com", "MinecraftServers.org", "Minecraft-MP.com")),
                    "The shipped sites did not match by service name");

            // Review H2: an unknown service name pays nothing and leaves no record.
            String forger = "VoteForger" + (now % 100000);
            for (int i = 0; i < 5; i++) {
                helper.assertTrue(!votes.vote(new VoteProtocol.Vote("made-up-" + i, forger, "", ""), now),
                        "A vote from an unknown service counted");
            }
            helper.assertTrue(!votes.book.knows(VoteBook.nameKey(forger)) && votes.book.owed(VoteBook.nameKey(forger)) == 0,
                    "An unknown service grew the vote records");

            // Login pays what is owed, in stacks of 64 (review M5).
            String mine = VoteBook.uuidKey(p.getUUID());
            votes.book.owe(mine, 130);
            votes.joined(p);
            int stacks = 0;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack st = p.getInventory().getItem(i);
                if (Votes.isKey(st)) {
                    stacks++;
                    helper.assertTrue(st.getCount() <= 64, "A key stack over 64");
                }
            }
            helper.assertTrue(keys(p) == 130 && stacks == 3 && votes.book.owed(mine) == 0,
                    "Owed keys were not paid at login in stacks: " + keys(p) + " in " + stacks);
            p.getInventory().clearContent();
            votes.giveKeys(p, 2);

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

            // The owner's prize kinds: an enchanted book, trimmed armour; a book whose enchantment no mod adds is never drawn.
            p.getInventory().clearContent();
            votes.giveKeys(p, 3);
            votes.prizes = List.of(new VoteBook.Prize(1, 0, 0, null, 1, null, "minecraft:wind_burst", 1, 1, null, true));
            votes.open(p, firstKey(p), helper.getLevel(), pos);
            boolean book = false;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack st = p.getInventory().getItem(i);
                var stored = st.get(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS);
                if (st.is(net.minecraft.world.item.Items.ENCHANTED_BOOK) && stored != null
                        && stored.getLevel(Votes.enchantment(helper.getLevel(), "minecraft:wind_burst")) == 1) book = true;
            }
            helper.assertTrue(book && keys(p) == 2, "The Wind Burst book was not given");
            votes.prizes = List.of(new VoteBook.Prize(1, 0, 0, null, 1, null, null, 0, 0, "diamond", false));
            votes.open(p, firstKey(p), helper.getLevel(), pos);
            boolean trimmed = false;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack st = p.getInventory().getItem(i);
                if (Votes.armourPieces("diamond").contains(st.getItem())
                        && st.get(net.minecraft.core.component.DataComponents.TRIM) != null) trimmed = true;
            }
            helper.assertTrue(trimmed && keys(p) == 1, "A trimmed diamond armour piece was not given");
            votes.prizes = List.of(new VoteBook.Prize(1, 0, 0, null, 1, null, "nomod:nothing", 1, 2, null, false));
            helper.assertTrue(votes.open(p, firstKey(p), helper.getLevel(), pos) == null && keys(p) == 1,
                    "A book with no such enchantment was drawn, or took a key");
            helper.assertTrue(Votes.defaultCrate().prizes.stream().mapToInt(l -> l.weight).sum() == 100
                            && Votes.defaultCrate().prizes.stream().noneMatch(l -> l.valor > 0),
                    "The owner's table does not add to 100, or has a Valor prize");
            p.getInventory().clearContent();
            votes.giveKeys(p, 1);
            key = firstKey(p);

            // An off hand key opens the crate through the real click, main hand empty.
            votes.prizes = List.of(new VoteBook.Prize(1, 10, 0, null, 1, "10 Sovereigns"));
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.OFF_HAND, Votes.key());
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),
                    net.minecraft.core.Direction.UP, pos, false);
            var result = net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.invoker()
                    .interact(p, helper.getLevel(), InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(result.consumesAction() && p.getOffhandItem().isEmpty(),
                    "An off hand key did not open the crate");
            votes.prizes = List.of();
            p.setItemInHand(InteractionHand.MAIN_HAND, Votes.key());
            helper.assertTrue(votes.open(p, p.getMainHandItem(), helper.getLevel(), pos) == null && keys(p) == 1,
                    "An empty crate took a key");
            votes.book.removeCrate(Votes.at(helper.getLevel(), pos));

            // The shipped config: all three sites in one day pays the bonus key, and the reminder stops.
            helper.assertTrue(votes.reminder(VoteBook.uuidKey(UUID.randomUUID()), now) != null
                    && votes.reminder(awayKey, now) != null, "The reminder missed a player with a site left");
            helper.assertTrue(votes.vote(new VoteProtocol.Vote("minecraftservers.org", away, "", ""), now + 2000)
                            && votes.book.owed(awayKey) == 2 && votes.reminder(awayKey, now + 2500) != null,
                    "Two of three sites paid the bonus, or the reminder stopped: " + votes.book.owed(awayKey));
            helper.assertTrue(votes.vote(new VoteProtocol.Vote("minecraft-mp.com", away, "", ""), now + 3000)
                            && votes.book.owed(awayKey) == 4 && votes.reminder(awayKey, now + 4000) == null,
                    "All three shipped sites did not pay a key and the bonus: " + votes.book.owed(awayKey));
        } finally {
            votes.prizes = before;
        }
        helper.succeed();
    }

    @GameTest
    public void aKeyInHandUsesBlocksAsAnyItemDoesAndNeverPlaces(GameTestHelper helper) {
        @SuppressWarnings("removal")
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, Votes.key());
        var level = helper.getLevel();
        // A door: the full vanilla click opens it with a key in hand.
        BlockPos door = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlock(door, Blocks.OAK_DOOR.defaultBlockState(), 2);
        level.setBlock(door.above(), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 2);
        var doorHit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(door),
                net.minecraft.core.Direction.NORTH, door, false);
        // Review HIGH: the early phase hands every non-crate block on, so Charter's land guard (default phase) decides.
        var early = net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.invoker()
                .interact(p, level, InteractionHand.MAIN_HAND, doorHit);
        helper.assertTrue(early == net.minecraft.world.InteractionResult.PASS, "A key on a plain block did not pass: " + early);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, doorHit);
        helper.assertTrue(level.getBlockState(door).getValue(net.minecraft.world.level.block.DoorBlock.OPEN),
                "A door did not open with a key in hand");
        // Stone: nothing to use, so vanilla would place the hook; the key is kept and nothing is placed.
        BlockPos stone = helper.absolutePos(new BlockPos(3, 2, 3));
        level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        var stoneHit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(stone)
                .add(0.5, 0, 0), net.minecraft.core.Direction.EAST, stone, false);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, stoneHit);
        helper.assertTrue(!level.getBlockState(stone.east()).is(Blocks.TRIPWIRE_HOOK) && keys(p) == 1,
                "A Vote Key was placed as a hook");
        helper.succeed();
    }

    @GameTest
    public void aVotePaysTenValorOnce(GameTestHelper helper) {
        Services s = Services.current;
        Votes votes = s.votes;
        long now = System.currentTimeMillis();
        helper.assertTrue(votes.config.valorPerVote == 10, "valorPerVote is not 10 by default");
        // Offline: the Valor is owed with the key, once a site a day.
        String away = "VoteVal" + (now % 1000000);
        String key = VoteBook.nameKey(away);
        votes.vote(new VoteProtocol.Vote("MCSL", away, "", ""), now);
        votes.vote(new VoteProtocol.Vote("MCSL", away, "", ""), now + 1000);
        helper.assertTrue(votes.book.owed(key) == 1 && votes.book.owedValor(key) == 10,
                "An offline vote did not owe 10 Valor once: " + votes.book.owedValor(key));
        // At login it is paid once, as a normal Valor deposit (lifetime Valor counts it).
        @SuppressWarnings("removal")
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.getInventory().clearContent();
        String mine = VoteBook.uuidKey(p.getUUID());
        votes.book.oweValor(mine, 10);
        long had = s.economy.getBalance(p.getUUID(), s.valor());
        long life = s.lifetimeValor.of(p.getUUID());
        votes.joined(p);
        votes.joined(p);
        helper.assertTrue(s.economy.getBalance(p.getUUID(), s.valor()) == had + 10 && votes.book.owedValor(mine) == 0
                        && s.lifetimeValor.of(p.getUUID()) == life + 10,
                "Owed vote Valor was not paid once at login");
        // Online: the same payout the vote makes at once.
        votes.payValor(p, 10);
        helper.assertTrue(s.economy.getBalance(p.getUUID(), s.valor()) == had + 20, "Vote Valor was not paid online");
        helper.assertTrue(Votes.bookName(Votes.enchantment(helper.getLevel(), "minecraft:wind_burst"), 1).equals("Wind Burst I")
                && Votes.bookName(Votes.enchantment(helper.getLevel(), "minecraft:sharpness"), 2).equals("Sharpness II"),
                "A book name is not plain words: " + Votes.bookName(Votes.enchantment(helper.getLevel(), "minecraft:wind_burst"), 1));
        helper.succeed();
    }

    @GameTest
    public void javaAndBedrockNamesStayApart(GameTestHelper helper) {
        Services s = Services.current;
        Votes votes = s.votes;
        long now = System.currentTimeMillis();
        String base = "Vb" + (now % 1000000);
        UUID java = UUID.randomUUID();
        UUID bedrock = UUID.randomUUID();
        s.names.see(java, base);
        s.names.see(bedrock, "." + base.toLowerCase());
        // "base" is the Java account; ".base" (with the dot) is the Bedrock one.
        votes.vote(new VoteProtocol.Vote("MCSL", base, "", ""), now);
        votes.vote(new VoteProtocol.Vote("MCSL", "." + base, "", ""), now);
        helper.assertTrue(votes.book.owed(VoteBook.uuidKey(java)) == 1 && votes.book.owed(VoteBook.uuidKey(bedrock)) == 1,
                "Java and Bedrock votes shared one record");
        // A Bedrock player who typed their name without the dot, with no Java account of that name.
        String solo = "Vs" + (now % 1000000);
        UUID soloId = UUID.randomUUID();
        s.names.see(soloId, "." + solo);
        votes.vote(new VoteProtocol.Vote("MCSL", solo, "", ""), now);
        helper.assertTrue(votes.book.owed(VoteBook.uuidKey(soloId)) == 1, "A dotless Bedrock vote did not find its account");
        helper.succeed();
    }

    @GameTest
    public void oneKeyFileAloneKeepsTheListenerOff(GameTestHelper helper) throws Exception {
        Path folder = Files.createTempDirectory("cc-vote-keys");
        Files.writeString(folder.resolve("public.key"), "AAAA\n");
        boolean refused = false;
        try {
            Votes.keys(folder);
        } catch (IllegalStateException e) {
            refused = true;
        }
        helper.assertTrue(refused && !Files.exists(folder.resolve("private.key"))
                        && Files.readString(folder.resolve("public.key")).equals("AAAA\n"),
                "One key file was replaced or a new pair was made");
        Path fresh = Files.createTempDirectory("cc-vote-keys-new");
        helper.assertTrue(Votes.keys(fresh) != null && Files.exists(fresh.resolve("private.key"))
                && Files.exists(fresh.resolve("public.key")), "A new pair was not made with both files missing");
        helper.succeed();
    }

    @GameTest
    public void aRealVotifierTwoConnectionCounts(GameTestHelper helper) throws Exception {
        java.util.concurrent.atomic.AtomicReference<VoteProtocol.Vote> got = new java.util.concurrent.atomic.AtomicReference<>();
        VoteListener l = new VoteListener("127.0.0.1", 0, VoteProtocol.newKeys().getPrivate(),
                java.util.Map.of("TestList", "tok"), got::set, line -> { });
        l.start();
        try (java.net.Socket c = new java.net.Socket("127.0.0.1", l.port)) {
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
    /**
     * Crate sparkle (owner, 2026-11-30): once a second, a crate with a player near sparkles; one with nobody within 24
     * blocks does not, and a crate in an unloaded chunk is skipped without loading it.
     */
    @GameTest
    public void aCrateSparklesOnlyWithAPlayerNear(GameTestHelper helper) {
        Votes votes = Services.current.votes;
        @SuppressWarnings("removal")
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        var level = helper.getLevel();
        BlockPos near = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos alone = near.above(40);
        BlockPos unloaded = new BlockPos(2_900_000, 64, 2_900_000);
        p.teleportTo(near.getX() + 0.5, near.getY() + 1, near.getZ() + 0.5);
        List<String> added = List.of(Votes.at(level, near), Votes.at(level, alone), Votes.at(level, unloaded));
        try {
            for (String at : added) votes.book.addCrate(at);
            var server = level.getServer();
            List<BlockPos> lit = votes.sparkle(server, 400);
            helper.assertTrue(lit.contains(near), "A crate with a player beside it did not sparkle");
            helper.assertTrue(!lit.contains(alone), "A crate with nobody within 24 blocks sparkled");
            helper.assertTrue(!lit.contains(unloaded) && !level.hasChunk(unloaded.getX() >> 4, unloaded.getZ() >> 4),
                    "A crate in an unloaded chunk sparkled or loaded its chunk");
            helper.assertTrue(votes.sparkle(server, 401).isEmpty(), "A crate sparkled between seconds");
        } finally {
            for (String at : added) votes.book.removeCrate(at);
        }
        helper.succeed();
    }
}
