package charter.mc.raid;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.guild.Guild;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Claim;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.granary.GranaryBook;
import charter.mc.land.Protection;
import charter.org.MemberRecord;
import charter.raid.Raid;
import charter.raid.RaidReasons;
import charter.raid.Raids;
import charter.raid.actions.StartRaid;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Mercenary raids in the world (docs/2026-11-07-mercenary-raids-study.md, owner decisions 2026-11-07). The rules are
 * core's {@link Raids}; this is the horn, the pass through protection, the count of what leaves a chest, the locks that
 * keep a raider on foot, and the boss bar.
 *
 * <ul>
 *   <li><b>The horn.</b> A mercenary blows any goat horn while standing on a kingdom's land. The first blow only says what
 *   it costs; a second within {@link #ARM_MILLIS} starts the raid.</li>
 *   <li><b>The pass.</b> While the window is open the raider may open any container on the kingdom's land except a
 *   granary or camp store, and break any block except a container, a lectern, the Nexus or a banner. A broken block drops
 *   nothing. Nothing else: no placing, no fire, no TNT, no fluids, no entities.</li>
 *   <li><b>The count.</b> Each click in a container menu is compared before and after; what left a container counts
 *   against the caps by kind, and a click that would break one is undone.</li>
 *   <li><b>The end.</b> Off the land is a clean escape. Death, arrest, the window running out, logging out or vanishing
 *   (another dimension, a jump no runner makes) lose the loot: what the ledger says was taken is taken back off them and
 *   dropped where they were.</li>
 * </ul>
 */
public final class RaidWorld {

    /** The first horn blow arms the second for this long. Longer than nothing, shorter than a goat horn's own cooldown. */
    public static final long ARM_MILLIS = 10_000;
    /** How often the raids are looked at, in ticks. */
    public static final int EVERY_TICKS = 10;
    /** Farther than this between two looks is not running: it is a teleport. */
    public static final double JUMP_BLOCKS = 32;
    /** Phase of Charter's use item check for raiders, ahead of every default phase handler (coin banking among them). */
    public static final Identifier USE_PHASE = Identifier.fromNamespaceAndPath("charter", "raid");

    private static final Map<UUID, Long> ARMED = new HashMap<>();
    private static final Map<UUID, Vec3> LAST = new HashMap<>();
    private static final Map<Long, ServerBossEvent> BARS = new HashMap<>();
    private static final Map<UUID, Before> CLICKS = new HashMap<>();
    private static final Set<UUID> ARRESTED = new LinkedHashSet<>();
    private static int ticks;

    /** What a container menu held before a click, to compare with after and to put back. */
    private record Before(List<Slot> slots, List<ItemStack> counted, List<ItemStack> inventory, ItemStack carried) {
    }

    private RaidWorld() {
    }

    public static void register() {
        // A guest pass of the raided kingdom is on hold while its holder raids it: the raid's own rules apply instead.
        charter.org.Guests.addPause((state, kingdom, guest, now) -> state.raids.of(guest).map(r -> r.kingdom.equals(kingdom)).orElse(false));
        UseItemCallback.EVENT.addPhaseOrdering(USE_PHASE, Event.DEFAULT_PHASE);
        UseItemCallback.EVENT.register(USE_PHASE, RaidWorld::useItem);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % EVERY_TICKS == 0) look(server);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer player) died(player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> loggedOut(handler.player));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (!CharterServer.running()) return;
            // An arrest is a history entry; the raid ends on the next look, outside the engine's own recording.
            CharterServer.runtime().state.history.listen(entry -> {
                if (entry.event() instanceof charter.contract.ContractEvents.Arrested a) ARRESTED.add(a.prisoner().value());
            });
        });
    }

    private static CharterRuntime rt() {
        return CharterServer.running() ? CharterServer.runtime() : null;
    }

    /** The raid this player is on, if any. */
    public static Raid raidOf(Player player) {
        CharterRuntime rt = rt();
        return rt == null ? null : rt.state.raids.of(new PlayerId(player.getUUID())).orElse(null);
    }

    /** True while this player is on a raid: only /charter runs, and nothing moves them. */
    public static boolean raiding(Player player) {
        return raidOf(player) != null;
    }

    /** The kingdom whose land this block is on, or null for open ground. */
    public static OrgId kingdomAt(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        Claim claim = Protection.claimAt(level, pos);
        return rt == null || claim == null ? null : Raids.kingdomOf(rt.state, claim.owner);
    }

    /** This player's raid when its window is open and the block is on the raided kingdom's land, else null. */
    private static Raid openRaidAt(Player player, Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        Raid raid = raidOf(player);
        if (rt == null || raid == null || !raid.open(rt.clock.now())) return null;
        if (!raid.dimension.equals(Protection.dimension(level))) return null;
        // Build viewing: no raid pass inside a keep.
        if (charter.mc.land.SpawnRules.viewingAt(level, pos) != null) return null;
        return raid.kingdom.equals(kingdomAt(level, pos)) ? raid : null;
    }

    // ---- the pass ----

    /**
     * True when a raider may break this block now: {@code raidBreakBlocks} on, inside the window, on the raided land, and
     * not a protected kind. With the knob off a raider opens containers and breaks nothing.
     */
    public static boolean mayBreak(Player player, Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        if (rt == null || !rt.knobs.raidBreakBlocks) return false;
        if (openRaidAt(player, level, pos) == null) return false;
        if (Protection.fixtureAt(level, pos) != null) return false;
        var state = level.getBlockState(pos);
        if (state.getBlock() instanceof LecternBlock) return false;
        if (state.is(net.minecraft.tags.BlockTags.BANNERS)) return false;
        // A container breaks open and spills everything: the raider must open it and take what the caps allow.
        BlockEntity be = level.getBlockEntity(pos);
        return !(be instanceof Container);
    }

    /**
     * A raider's break: the block goes, nothing drops. Griefing is allowed in the window; carrying the blocks off is not,
     * since a block of gold or diamond would otherwise leave the land past every cap.
     */
    public static void breakWithoutDrop(ServerPlayer player, Level level, BlockPos pos) {
        // What falls off with it (a door's other half, a torch, a rail, a sign) drops nothing either.
        charter.mc.land.LandDrops.without(() -> level.destroyBlock(pos, false, player));
    }

    /**
     * A raider's use of a block: PASS to open a container of the raided kingdom, FAIL for an ender chest anywhere during a
     * raid, null to leave it to the other rules.
     */
    public static InteractionResult useBlock(ServerPlayer player, Level level, InteractionHand hand, BlockHitResult hit) {
        Raid raid = raidOf(player);
        if (raid == null) return null;
        BlockPos pos = hit.getBlockPos();
        if (level.getBlockState(pos).getBlock() instanceof EnderChestBlock) {
            say(player, Text.get("raid.locked.ender_chest"));
            return InteractionResult.FAIL;
        }
        if (openRaidAt(player, level, pos) == null) return null;
        if (player.isSecondaryUseActive()) return null;
        if (!(level.getBlockEntity(pos) instanceof Container)) return null;
        if (granary(level, pos)) {
            say(player, Text.get("raid.granary"));
            return InteractionResult.FAIL;
        }
        return InteractionResult.PASS;
    }

    /** A granary chest or a camp store: the food a keep lives on is never raided. */
    public static boolean granary(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        if (rt == null) return false;
        return GranaryBook.of(rt.state).at(Protection.dimension(level), new GranaryBook.Pos(pos.getX(), pos.getY(), pos.getZ())) != null;
    }

    // ---- the horn and the item locks ----

    private static InteractionResult useItem(Player player, Level level, InteractionHand hand) {
        if (!(player instanceof ServerPlayer sp) || !CharterServer.running()) return InteractionResult.PASS;
        ItemStack stack = player.getItemInHand(hand);
        Raid raid = raidOf(sp);
        if (raid != null) {
            if (stack.is(Items.ENDER_PEARL) || stack.is(Items.CHORUS_FRUIT) || stack.is(Items.GOAT_HORN)) {
                say(sp, Text.get("raid.locked.item"));
                return InteractionResult.FAIL;
            }
            // Stolen goods stay goods until the raider is clear: no eating them, no banking a stolen coin.
            if (!stack.isEmpty() && raid.taken.containsKey(keyOf(stack))) {
                say(sp, Text.get("raid.locked.stolen"));
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        }
        if (!stack.is(Items.GOAT_HORN)) return InteractionResult.PASS;
        // Outside a held outpost in a season, the horn is the season's.
        InteractionResult season = charter.mc.season.SeasonWorld.blow(sp, level);
        if (season != null) return season;
        InteractionResult blown = blow(sp, level);
        return blown == null ? InteractionResult.PASS : blown;
    }

    /** A goat horn on someone's land: null when it is only a horn, else the verdict on the item use. */
    public static InteractionResult blow(ServerPlayer player, Level level) {
        CharterRuntime rt = rt();
        if (rt == null || !rt.knobs.raidEnabled) return null;
        PlayerId id = new PlayerId(player.getUUID());
        if (!Guild.mercenary(rt.state, id)) return null;
        OrgId kingdom = kingdomAt(level, player.blockPosition());
        if (kingdom == null) return null;
        long now = rt.clock.now();
        Reason problem = Raids.startProblem(rt.state, rt.knobs, now, id, kingdom);
        if (problem != null) {
            say(player, Chat.reason(problem));
            return InteractionResult.FAIL;
        }
        Long armed = ARMED.get(player.getUUID());
        if (armed == null || now - armed > ARM_MILLIS) {
            ARMED.put(player.getUUID(), now);
            player.sendSystemMessage(Component.literal(Text.get("raid.horn.confirm", "kingdom", rt.describe.org(kingdom),
                    "writ", charter.api.Coin.words(rt.knobs.raidWritMarks), "minutes", rt.knobs.raidWindowMinutes)).withStyle(ChatFormatting.GOLD));
            return InteractionResult.FAIL;
        }
        ARMED.remove(player.getUUID());
        Outcome done = rt.engine.run(new Actor.Player(id), new StartRaid(id, kingdom, Protection.dimension(level)));
        if (done instanceof Outcome.Refused refused) {
            say(player, Chat.reason(refused.reason()));
            return InteractionResult.FAIL;
        }
        started(player, rt.state.raids.of(id).orElseThrow());
        return InteractionResult.PASS;
    }

    private static void started(ServerPlayer player, Raid raid) {
        CharterRuntime rt = rt();
        LAST.put(player.getUUID(), player.position());
        player.removeEffect(MobEffects.INVISIBILITY);
        String kingdom = rt.describe.org(raid.kingdom);
        String text = raid.opensAt > raid.startedAt
                ? Text.get("raid.started.notice", "kingdom", kingdom, "minutes", rt.knobs.raidNoticeMinutes)
                : Text.get("raid.started", "kingdom", kingdom, "minutes", rt.knobs.raidWindowMinutes);
        player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GOLD));
        bar(player.level().getServer(), raid);
    }

    // ---- the count ----

    /** Before a click in a menu: when a raider has a container of blocks open, remember what everything held. */
    public static void beforeClick(AbstractContainerMenu menu, Player player) {
        if (!(player instanceof ServerPlayer sp) || menu == sp.inventoryMenu || raidOf(sp) == null) return;
        List<Slot> slots = new ArrayList<>();
        List<ItemStack> counted = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (!counts(slot.container)) continue;
            slots.add(slot);
            counted.add(slot.getItem().copy());
        }
        if (slots.isEmpty()) return;
        List<ItemStack> inventory = new ArrayList<>();
        for (int i = 0; i < sp.getInventory().getContainerSize(); i++) inventory.add(sp.getInventory().getItem(i).copy());
        CLICKS.put(sp.getUUID(), new Before(slots, counted, inventory, menu.getCarried().copy()));
    }

    /** After the click: what left a container goes on the ledger, or the click is undone when it breaks a cap. */
    public static void afterClick(AbstractContainerMenu menu, Player player) {
        if (!(player instanceof ServerPlayer sp)) return;
        Before before = CLICKS.remove(sp.getUUID());
        CharterRuntime rt = rt();
        Raid raid = raidOf(sp);
        if (before == null || rt == null || raid == null) return;
        Map<String, Long> was = new LinkedHashMap<>();
        Map<String, Long> now = new LinkedHashMap<>();
        Map<String, Integer> stacks = new LinkedHashMap<>();
        for (ItemStack s : before.counted()) tally(was, stacks, s);
        for (Slot slot : before.slots()) tally(now, stacks, slot.getItem());
        Map<String, Long> gone = new LinkedHashMap<>();
        was.forEach((key, n) -> {
            long left = n - now.getOrDefault(key, 0L);
            if (left > 0) gone.put(key, left);
        });
        if (gone.isEmpty()) return;
        Reason broken = Raids.wouldBreak(raid, rt.knobs, rt.clock.now(), gone, stacks);
        if (broken == null) {
            Raids.take(raid, gone, stacks);
            bar(sp.level().getServer(), raid);
            return;
        }
        // Undo the whole click: the container, the raider's inventory and what the cursor holds.
        for (int i = 0; i < before.slots().size(); i++) before.slots().get(i).set(before.counted().get(i).copy());
        for (int i = 0; i < before.inventory().size(); i++) sp.getInventory().setItem(i, before.inventory().get(i).copy());
        menu.setCarried(before.carried().copy());
        menu.broadcastFullState();
        sp.inventoryMenu.broadcastFullState();
        say(sp, Chat.reason(broken));
    }

    /** A container of blocks: a chest, a barrel, a double chest, a furnace. Not the player's own, not a crafting grid. */
    private static boolean counts(Container container) {
        return container instanceof BlockEntity || container instanceof CompoundContainer;
    }

    private static void tally(Map<String, Long> into, Map<String, Integer> stacks, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        String key = keyOf(stack);
        into.merge(key, (long) stack.getCount(), Long::sum);
        stacks.putIfAbsent(key, stack.getMaxStackSize());
    }

    /** The ledger key of a stack: its item id, and for a Charter Currency coin its denomination. */
    public static String keyOf(ItemStack stack) {
        return Raids.keyOf(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), coinOf(stack));
    }

    /** Charter Currency's coin marker ({@code chartercurrency.coin}), read without depending on that mod. */
    public static String coinOf(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return null;
        CompoundTag root = data.copyTag();
        if (!root.contains("chartercurrency")) return null;
        return root.getCompoundOrEmpty("chartercurrency").getString("coin").orElse(null);
    }

    // ---- the end ----

    /** One look at every raid: where the raider is, whether the window ran out, the locks and the bar. Public for the tests. */
    public static void look(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null) return;
        long now = rt.clock.now();
        for (Raid raid : List.copyOf(rt.state.raids.raids)) {
            ServerPlayer player = server.getPlayerList().getPlayer(raid.raider.value());
            if (player == null) {
                end(server, raid, Raids.End.LOGGED_OUT, null, null, null);
                continue;
            }
            if (ARRESTED.remove(player.getUUID())) {
                end(server, raid, Raids.End.ARRESTED, player, player.level(), player.position());
                continue;
            }
            Vec3 last = LAST.get(player.getUUID());
            String dim = Protection.dimension(player.level());
            if (!dim.equals(raid.dimension) || (last != null && player.position().distanceTo(last) > JUMP_BLOCKS)) {
                end(server, raid, Raids.End.FLED, player, levelOf(server, raid.dimension), last == null ? player.position() : last);
                continue;
            }
            if (!raid.kingdom.equals(kingdomAt(player.level(), player.blockPosition()))) {
                end(server, raid, Raids.End.ESCAPED, player, null, null);
                continue;
            }
            if (now >= raid.endsAt) {
                end(server, raid, Raids.End.TRAPPED, player, player.level(), player.position());
                continue;
            }
            locks(player);
            LAST.put(player.getUUID(), player.position());
            bar(server, raid);
        }
        ARRESTED.clear();
    }

    /** No hiding and no flying while on a raid: a raider walks out or does not get out. */
    private static void locks(ServerPlayer player) {
        if (player.hasEffect(MobEffects.INVISIBILITY)) player.removeEffect(MobEffects.INVISIBILITY);
        if (player.isFallFlying()) player.stopFallFlying();
        if (player.getAbilities().flying && !player.isCreative() && !player.isSpectator()) {
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
    }

    private static void died(ServerPlayer player) {
        Raid raid = raidOf(player);
        if (raid != null) end(player.level().getServer(), raid, Raids.End.CAUGHT, player, player.level(), player.position());
    }

    private static void loggedOut(ServerPlayer player) {
        Raid raid = raidOf(player);
        if (raid != null) end(player.level().getServer(), raid, Raids.End.LOGGED_OUT, player, player.level(), player.position());
    }

    /** The server is stopping: every raid ends with its loot and Writ kept, since nobody chose this. */
    public static void stopAll(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null || server == null) return;
        for (Raid raid : List.copyOf(rt.state.raids.raids)) end(server, raid, Raids.End.STOPPED, null, null, null);
    }

    /** Ends a raid for an operator (and the tests), the way a clean escape would when {@code how} keeps. */
    public static void end(MinecraftServer server, Raid raid, Raids.End how, ServerPlayer player, ServerLevel dropLevel, Vec3 dropAt) {
        CharterRuntime rt = rt();
        if (rt == null) return;
        if (how.dropsLoot() && player != null) dropLoot(player, raid, dropLevel == null ? player.level() : dropLevel, dropAt == null ? player.position() : dropAt);
        rt.engine.recordSystem(Raids.end(rt.state, rt.knobs, raid, how, rt.clock.now()));
        ServerBossEvent bar = BARS.remove(raid.id);
        if (bar != null) bar.removeAllPlayers();
        LAST.remove(raid.raider.value());
        CLICKS.remove(raid.raider.value());
    }

    /** Takes what the ledger says was stolen back off the raider and drops it at {@code at}. */
    static int dropLoot(ServerPlayer player, Raid raid, ServerLevel level, Vec3 at) {
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        ItemStack carried = player.inventoryMenu.getCarried();
        if (!carried.isEmpty()) {
            player.getInventory().add(carried);
            player.inventoryMenu.setCarried(ItemStack.EMPTY);
        }
        int dropped = 0;
        for (Map.Entry<String, Long> e : raid.taken.entrySet()) {
            long need = e.getValue();
            for (int i = 0; i < player.getInventory().getContainerSize() && need > 0; i++) {
                ItemStack stack = player.getInventory().getItem(i);
                if (stack.isEmpty() || !keyOf(stack).equals(e.getKey())) continue;
                ItemStack out = stack.split((int) Math.min(need, stack.getCount()));
                need -= out.getCount();
                dropped += out.getCount();
                ItemEntity item = new ItemEntity(level, at.x, at.y + 0.5, at.z, out);
                item.setDefaultPickUpDelay();
                level.addFreshEntity(item);
            }
        }
        player.getInventory().setChanged();
        return dropped;
    }

    private static ServerLevel levelOf(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (Protection.dimension(level).equals(dimension)) return level;
        }
        return server.overworld();
    }

    // ---- the boss bar ----

    /** The raid's bar: the raider sees their bag, every online member of the kingdom sees the raider and where they are. */
    private static void bar(MinecraftServer server, Raid raid) {
        CharterRuntime rt = rt();
        if (rt == null || server == null) return;
        ServerBossEvent bar = BARS.computeIfAbsent(raid.id, id -> new ServerBossEvent(UUID.randomUUID(),
                Component.literal(""), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS));
        long now = rt.clock.now();
        long total = Math.max(1, raid.endsAt - raid.startedAt);
        bar.setProgress((float) Math.max(0, Math.min(1, (raid.endsAt - now) / (double) total)));
        ServerPlayer raider = server.getPlayerList().getPlayer(raid.raider.value());
        String left = Chat.duration(Math.max(0, raid.endsAt - now));
        String near = raider == null ? "?" : ((raider.getBlockX() >> 4) << 4) + ", " + ((raider.getBlockZ() >> 4) << 4);
        bar.setName(Component.literal(Text.get("raid.bar", "raider", rt.describe.player(raid.raider), "kingdom", rt.describe.org(raid.kingdom),
                "time", left, "near", near, "slots", raid.slots(), "max", rt.knobs.raidMaxSlots)));
        Set<UUID> want = new LinkedHashSet<>();
        want.add(raid.raider.value());
        for (PlayerId member : members(rt, raid.kingdom)) want.add(member.value());
        for (ServerPlayer p : List.copyOf(bar.getPlayers())) {
            if (!want.contains(p.getUUID())) bar.removePlayer(p);
        }
        for (UUID u : want) {
            ServerPlayer p = server.getPlayerList().getPlayer(u);
            if (p != null) bar.addPlayer(p);
        }
    }

    /** Every member of a kingdom and the organizations below it. */
    public static Set<PlayerId> members(CharterRuntime rt, OrgId kingdom) {
        Set<PlayerId> out = new LinkedHashSet<>();
        OrgId root = rt.state.root(kingdom);
        for (MemberRecord m : rt.state.members(root)) out.add(m.player());
        for (OrgId below : rt.state.descendants(root)) {
            for (MemberRecord m : rt.state.members(below)) out.add(m.player());
        }
        return out;
    }

    private static void say(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.RED), true);
    }

    /** For the tests: forget what this player armed, so a horn blow starts from the confirm. */
    public static void forget(UUID player) {
        ARMED.remove(player);
        LAST.remove(player);
        CLICKS.remove(player);
    }

    /** For the tests: the raid's bar, if it has one. */
    public static ServerBossEvent barOf(Raid raid) {
        return BARS.get(raid.id);
    }

    /** For the tests: the refusal a horn would get now, without blowing it. */
    public static Reason wouldRefuse(ServerPlayer player) {
        CharterRuntime rt = rt();
        if (rt == null) return RaidReasons.SHUT;
        return Raids.startProblem(rt.state, rt.knobs, rt.clock.now(), new PlayerId(player.getUUID()), kingdomAt(player.level(), player.blockPosition()));
    }
}
