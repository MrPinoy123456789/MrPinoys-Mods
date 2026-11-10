package charter.mc.season.crown;

import charter.history.HistoryEvent;
import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.season.crown.CrownMaces;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Crown Mace in the world (rules in {@link CrownMaces}). Once a second every online player's inventory and cursor
 * are looked through: a stale copy is taken away, an extra copy of the real one too, a copy whose season was beaten
 * becomes the retired trophy, and a holder due a copy gets one. A live mace is a bound item ({@code BoundItems}): no
 * chest, frame, bundle, hopper or drop. On death its copy falls and is discarded, and the holder is given a fresh one.
 */
public final class CrownMaceWorld {

    /** The custom data key: {season, mark, retired}. */
    public static final String KEY = "charter_crown";
    private static final int EVERY_TICKS = 20;
    private static int ticks;
    private static final Set<String> WARNED = new HashSet<>();

    private CrownMaceWorld() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % EVERY_TICKS == 0) tend(server);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!CharterServer.running()) return;
            CharterRuntime rt = CharterServer.runtime();
            if (rt == null) return;
            if (entity instanceof ServerPlayer dead) {
                CrownMaces.died(rt.state, new PlayerId(dead.getUUID()));
                if (source.getEntity() instanceof ServerPlayer killer && killer != dead) {
                    int[] live = liveOf(killer.getMainHandItem());
                    if (live != null) {
                        CrownMaces.ofSeason(rt.state, live[0]).ifPresent(m -> rt.engine.recordSystem(List.of(new SeasonEvents.CrownMaceKill(
                                rt.clock.now(), m.season, m.kingdom, new PlayerId(killer.getUUID()), new PlayerId(dead.getUUID())))));
                    }
                }
            }
        });
    }

    /** A live (not retired) Crown Mace copy, real or stale: bound, so it never leaves its carrier's own slots. */
    public static boolean isLive(ItemStack stack) {
        return liveOf(stack) != null;
    }

    /** {season, mark} of a live copy, or null for anything else (a retired trophy included). */
    static int[] liveOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag().getCompoundOrEmpty(KEY);
        if (tag.isEmpty() || tag.getBooleanOr("retired", false)) return null;
        return new int[]{tag.getIntOr("season", 0), tag.getIntOr("mark", 0)};
    }

    /** Runs once a second, and from tests. */
    public static void tend(MinecraftServer server) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        if (rt == null || rt.state.season.maces.isEmpty()) return;
        List<HistoryEvent> events = new ArrayList<>(CrownMaces.keepUp(rt.state, rt.clock.now()));
        if (!events.isEmpty()) rt.engine.recordSystem(events);
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) look(rt, player);
    }

    /** One player's copies put right, then a copy given if one is owed. */
    public static void look(CharterRuntime rt, ServerPlayer player) {
        PlayerId id = new PlayerId(player.getUUID());
        Inventory inv = player.getInventory();
        boolean kept = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            Fix fix = check(rt, id, inv.getItem(i), kept);
            if (fix == null) continue;
            if (fix.keep()) kept = true;
            else inv.setItem(i, fix.put());
        }
        Fix fix = check(rt, id, player.containerMenu.getCarried(), kept);
        if (fix != null && !fix.keep()) player.containerMenu.setCarried(fix.put());
        deliver(rt, player, id);
    }

    /** Keep the slot as it is (the one real copy), or put {@code put} in it. */
    private record Fix(boolean keep, ItemStack put) {
    }

    /** Null to leave the slot alone (no live mace in it), else what to do with it. */
    private static Fix check(CharterRuntime rt, PlayerId id, ItemStack stack, boolean alreadyKept) {
        int[] live = liveOf(stack);
        if (live == null) return null;
        return switch (CrownMaces.seen(rt.state, live[0], live[1], id)) {
            case KEEP -> alreadyKept ? new Fix(false, ItemStack.EMPTY) : new Fix(true, null);
            case TAKE_AWAY -> new Fix(false, ItemStack.EMPTY);
            case MAKE_RETIRED -> new Fix(false, CrownMaces.ofSeason(rt.state, live[0]).map(m -> {
                ItemStack trophy = make(rt, m);
                return trophy == null ? ItemStack.EMPTY : trophy;
            }).orElse(ItemStack.EMPTY));
        };
    }

    private static void deliver(CharterRuntime rt, ServerPlayer player, PlayerId id) {
        var owed = CrownMaces.deliver(rt.state, id);
        if (owed.isEmpty()) return;
        SeasonBook.CrownMace m = owed.get();
        ItemStack stack = make(rt, m);
        if (stack == null) {
            CrownMaces.undeliver(rt.state, m);
            return;
        }
        if (player.getInventory().getFreeSlot() < 0) {
            CrownMaces.undeliver(rt.state, m);
            player.sendSystemMessage(Component.literal(Text.get("crown.full")).withStyle(ChatFormatting.GOLD), true);
            return;
        }
        player.getInventory().add(stack);
        player.sendSystemMessage(Component.literal(Text.get(m.retired ? "crown.arrived_retired" : "crown.arrived"))
                .withStyle(ChatFormatting.GOLD));
    }

    /** The stack for this mace now, or null when its item is not in the registry (Foundry content missing). */
    static ItemStack make(CharterRuntime rt, SeasonBook.CrownMace m) {
        String itemId = m.retired ? rt.knobs.crownMaceRetiredItem : rt.knobs.crownMaceItem;
        Item item = null;
        try {
            item = BuiltInRegistries.ITEM.getValue(Identifier.parse(itemId));
        } catch (RuntimeException ignored) {
            // a malformed id reads as missing
        }
        if (item == null || item == Items.AIR) {
            if (WARNED.add(itemId)) CharterMod.LOG.warn("Crown Mace: no item {} in the registry; the mace stays owed", itemId);
            return null;
        }
        ItemStack stack = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putInt("season", m.season);
        tag.putInt("mark", m.mark);
        tag.putBoolean("retired", m.retired);
        tag.putString("kingdom", m.kingdom.toString());
        CompoundTag root = new CompoundTag();
        root.put(KEY, tag);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        String kingdom = rt.describe.org(m.kingdom);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(Text.get(m.retired ? "crown.item.name_retired" : "crown.item.name",
                "season", m.season)).withStyle(style -> style.withColor(ChatFormatting.GOLD).withItalic(false)));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal(Text.get("crown.item.won", "kingdom", kingdom)).withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(false)));
        lore.add(Component.literal(Text.get(m.retired ? "crown.item.retired" : "crown.item.call"))
                .withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(false)));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        return stack;
    }
}
