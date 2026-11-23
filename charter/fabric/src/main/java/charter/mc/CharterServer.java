package charter.mc;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.store.Persistence;
import charter.time.Durations;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.Map;

/**
 * Makes core live in a server (M7): opens the world's state on start, drives the
 * sim and the governance tick, saves with the world, and greets returning players
 * with what they missed.
 *
 * <p><b>The siege clock pauses while the server is down</b> (D14): the sim only
 * ever advances by real time measured between two of its own steps, and the
 * first step after a start measures from the start, never from the last save.
 */
public final class CharterServer {

    /** A gap longer than this between steps (a freeze, a debugger) counts as this much. */
    public static final long MAX_STEP_MILLIS = Durations.MINUTE;

    private static CharterRuntime runtime;
    private static MinecraftServer server;
    private static long lastStepMillis;
    private static long ticks;

    private CharterServer() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(CharterServer::start);
        ServerTickEvents.END_SERVER_TICK.register(CharterServer::tick);
        RaceCombatPassives.register();
        LocatorBar.register();
        LocateMarker.register();
        // After the markers: a fresh Frontier drops the ones that pointed into the old one.
        Frontier.register();
        FriendlyFire.register();
        charter.mc.land.PortalSafeZone.register();
        charter.mc.combat.CombatLog.register();
        charter.mc.combat.Capture.register();
        charter.mc.duel.Duels.register();
        charter.mc.throne.ThroneLock.register();
        AdminGodmode.register();
        CarryGuard.register();
        ServerLifecycleEvents.AFTER_SAVE.register((s, flush, force) -> save());
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> stop());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> join(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> {
            charter.mc.land.KeepGate.forget(handler.player.getUUID());
            charter.mc.book.NewcomerPages.forgetTitle(handler.player.getUUID());
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (runtime != null) charter.mc.book.AdminBook.ensure(newPlayer);
        });
    }

    /** The running world's Charter. Only while a server is running. */
    public static CharterRuntime runtime() {
        if (runtime == null) throw new IllegalStateException("Charter is not running");
        return runtime;
    }

    public static boolean running() {
        return runtime != null;
    }

    /** The running server, or null. */
    public static MinecraftServer server() {
        return server;
    }

    public static Path charterDir(MinecraftServer s) {
        return s.getWorldPath(LevelResource.ROOT).resolve(CharterMod.MOD_ID);
    }

    private static void start(MinecraftServer s) {
        Persistence.register();
        server = s;
        runtime = CharterRuntime.open(charterDir(s), CharterMod.knobs(), System::currentTimeMillis, new Messenger(),
                CharterMod.LOG::info, CharterMod.LOG::warn);
        PaymentLookup.install(runtime.state, runtime.clock, CharterMod.LOG::info, CharterMod.LOG::warn);
        lastStepMillis = runtime.clock.now();
        ticks = 0;
        runtime.areas.flush();
        CharterMod.LOG.info("Charter state ready: {} organization(s), {} claim(s), siege clock at {} ms",
                runtime.state.orgs().size(), runtime.state.claims().size(), runtime.state.siegeClock.now());
    }

    private static void tick(MinecraftServer s) {
        if (runtime == null) return;
        // Escrow is coin, so it is not left waiting for the world save (audit CF-2): at most one save a tick.
        if (runtime.state.raids.takeDirty()) {
            runtime.state.payment.flush();
            runtime.save();
        }
        if (runtime.state.season.takeDirty()) {
            runtime.state.payment.flush();
            runtime.save();
        }
        if (runtime.state.guild.takeDirty() | runtime.state.bounties.takeDirty()) {
            runtime.state.payment.flush();
            runtime.save();
        }
        runtime.areas.flush();
        ticks++;
        charter.mc.map.MapSync.tick(s, runtime, ticks);
        if (ticks % RacePassives.EVERY_TICKS == 0) RacePassives.apply(s, runtime);
        if (ticks % RacePassives.WATER_EVERY_TICKS == 0) RacePassives.applyWater(s, runtime);
        if (ticks % RaceCombatPassives.EVERY_TICKS == 0) RaceCombatPassives.apply(s, runtime);
        else RaceCombatPassives.applyMining(s, runtime);
        if (ticks % Tags.EVERY_TICKS == 0) Tags.apply(s, runtime);
        if (ticks % LocatorBar.EVERY_TICKS == 0) LocatorBar.apply(s);
        if (ticks % NewcomerShield.EVERY_TICKS == 0) NewcomerShield.apply(s);
        if ((runtime.knobs.closedKeeps || runtime.knobs.outpostNoEntry) && ticks % charter.mc.land.KeepGate.EVERY_TICKS == 0) {
            charter.mc.land.KeepGate.apply(s, runtime, ticks);
        }
        if (runtime.knobs.keepBorderGlow && ticks % charter.mc.land.KeepBorders.EVERY_TICKS == 0) charter.mc.land.KeepBorders.apply(s, runtime);
        if (ticks % 20 == 0) charter.mc.book.BookMod.policeAll(s);
        if (ticks % 100 == 50) charter.mc.book.BookMod.refreshAll(s);
        if (ticks % Math.max(1, runtime.knobs.simStepTicks) != 0) return;
        step();
    }

    /** One sim step: seen players, then siege time by real time elapsed, then governance. */
    static void step() {
        long started = System.nanoTime();
        long now = runtime.clock.now();
        long elapsed = Math.max(0, Math.min(MAX_STEP_MILLIS, now - lastStepMillis));
        lastStepMillis = now;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            runtime.state.touch(new PlayerId(player.getUUID()), player.getPlainTextName(), now);
        }
        charter.mc.war.SiegeWorld.beforeStep(server, runtime);
        charter.mc.granary.Granaries.around(() -> runtime.sim.step(elapsed));
        LoadMeter.step(System.nanoTime() - started);
    }

    private static void save() {
        if (runtime != null) runtime.save();
    }

    private static void stop() {
        if (runtime == null) return;
        // A raid cannot outlive the server: it ends with its loot and Writ kept, before the save.
        charter.mc.raid.RaidWorld.stopAll(server);
        charter.mc.map.MapSync.stop();
        runtime.save();
        runtime.close();
        runtime = null;
        server = null;
    }

    private static void join(ServerPlayer player) {
        if (runtime == null) return;
        PlayerId id = new PlayerId(player.getUUID());
        // Before the touch: the last time seen is when they left, which says whether the Frontier reset since.
        Frontier.joined(player, runtime);
        runtime.state.touch(id, player.getPlainTextName(), runtime.clock.now());
        var waiting = runtime.mail.take(id);
        if (!waiting.isEmpty()) {
            player.sendSystemMessage(Component.literal(Text.get("mail.header", "count", waiting.size())).withStyle(ChatFormatting.GOLD));
            charter.chronicle.Calendar days = new charter.chronicle.Calendar(0, charter.time.Durations.DAY);
            for (Mail.Message m : waiting) {
                player.sendSystemMessage(Component.literal("  " + Text.get("mail.line", "age", days.ago(runtime.clock.now(), m.at()), "text", m.text()))
                        .withStyle(ChatFormatting.GRAY));
            }
        }
        give(player);
        charter.mc.book.BookMod.onJoin(player);
        charter.mc.book.NewcomerPages.welcomeTitle(player);
        charter.mc.map.MapSync.join(player);
        charter.mc.hints.Hints.joined(player);
    }

    /** Hands over whatever the treasury owes this player; what does not fit stays owed. */
    public static void give(ServerPlayer player) {
        PlayerId id = new PlayerId(player.getUUID());
        Map<String, Integer> owed = runtime.mail.takeOwed(id);
        boolean leftOver = false;
        for (Map.Entry<String, Integer> e : owed.entrySet()) {
            Item item = item(e.getKey());
            int left = e.getValue();
            while (left > 0) {
                int n = Math.min(left, item.getDefaultMaxStackSize());
                ItemStack stack = new ItemStack(item, n);
                player.getInventory().add(stack);
                int placed = n - stack.getCount();
                left -= placed;
                if (stack.getCount() > 0) break;
            }
            if (left > 0) {
                runtime.mail.owe(id, e.getKey(), left);
                leftOver = true;
            }
        }
        if (leftOver) player.sendSystemMessage(Component.literal(Text.get("vault.owed_left")).withStyle(ChatFormatting.YELLOW));
    }

    public static Item item(String id) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
        return item == null ? Items.AIR : item;
    }

    public static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** Notices through the live player list. */
    private static final class Messenger implements Notices.Messenger {
        @Override
        public boolean online(PlayerId player) {
            return server != null && server.getPlayerList().getPlayer(player.value()) != null;
        }

        @Override
        public boolean payOut(OrgId org, PlayerId to, long marks) {
            if (server == null) return false;
            String name = runtime.state.knownPlayer(to).map(p -> p.name).orElse("");
            boolean paid = Treasury.payOut(server, org, to, name, marks, online(to));
            // The first coin a treasury pays a player is where the Sovereign hint belongs.
            ServerPlayer p = paid ? server.getPlayerList().getPlayer(to.value()) : null;
            if (p != null) charter.mc.hints.Hints.paid(p);
            return paid;
        }

        @Override
        public void send(PlayerId player, String text) {
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(player.value());
            if (p != null) p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.AQUA));
        }

        @Override
        public void askedToJoin(PlayerId player, String text) {
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(player.value());
            if (p == null) return;
            p.sendSystemMessage(Component.literal(text + " ").withStyle(ChatFormatting.AQUA)
                    .append(charter.mc.cmd.Chat.act(p, Text.get("book.button.open_faction"), Text.get("book.button.open_faction_hover"),
                            charter.mc.book.MemberPages::openFaction)));
        }

        @Override
        public void alert(PlayerId player, String text) {
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(player.value());
            if (p == null) return;
            p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GOLD));
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(5, 50, 15));
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(Component.literal(text).withStyle(ChatFormatting.GOLD)));
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(Component.literal(Text.get("notice.alert_title"))));
            // A quiet confirmation, not a fanfare (docs/DESIGN.md §4.8: volume 0.15 to 0.4).
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL,
                    net.minecraft.sounds.SoundSource.MASTER, p.getX(), p.getY(), p.getZ(), 0.3F, 1.0F, p.getRandom().nextLong()));
        }

        @Override
        public void hint(PlayerId player, String text) {
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(player.value());
            if (p != null) p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GOLD), true);
        }

        @Override
        public void deliver(PlayerId player) {
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(player.value());
            if (p != null && runtime != null) give(p);
        }
    }
}
