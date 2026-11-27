package foundry.mc;

import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import foundry.core.WornPlacement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * {@code /skin}: a small chest menu (Geyser shows it to Bedrock players as a chest, so a tap works there too) with the
 * race's own look and every skin the player owns for their race. Tapping one wears it; the pick is saved
 * ({@link SkinPicks}) and only owned skins are offered or honoured. Like the Forge, no slot holds a real item.
 * Owner, 2026-11-27: "skins (like different beard colours for dwarves) should be swappable between what they own".
 */
public final class SkinMenu extends SimpleGui {
    /** A press closer than this to the last one (ticks) is the same tap arriving twice, as Geyser can send it. */
    static final int DEBOUNCE = 4;
    /** Options fill rows 2 and 3. */
    public static final int FIRST_SLOT = 9, MAX_OPTIONS = 18;

    /** One choice: the pick it saves ({@link WornPlacement#RACE_LOOK} or a skin node) and the item it shows. */
    public record Option(String pick, String item) {}

    private long lastPress = -100;

    private SkinMenu(ServerPlayer player) {
        super(MenuType.GENERIC_9x3, player, false);
        setTitle(Component.literal("Your look"));
        draw();
    }

    /** A menu drawn for a player but not opened (tests). */
    public static SkinMenu of(ServerPlayer player) {
        return new SkinMenu(player);
    }

    /** The player's race node and looks, or null for a player of no race. */
    static Map.Entry<String, List<WornPlacement.RaceLook>> raceOf(ServerPlayer player) {
        for (var race : WornDisplays.table().races().entrySet()) {
            if (Gate.hasNode(player, race.getKey()) && !race.getValue().isEmpty()) return race;
        }
        return null;
    }

    /** What the menu offers this player: the race's own look first, then each owned skin for the race. */
    public static List<Option> options(ServerPlayer player) {
        var race = raceOf(player);
        if (race == null) return List.of();
        var table = WornDisplays.table();
        String first = race.getValue().get(0).item();
        List<Option> out = new ArrayList<>();
        out.add(new Option(WornPlacement.RACE_LOOK, first));
        for (String node : table.ownedSkins(n -> Gate.hasNode(player, n), race.getValue())) {
            Map<String, String> swaps = table.skins().get(node);
            String shown = swaps.getOrDefault(first, swaps.values().iterator().next());
            out.add(new Option(node, shown));
        }
        return out;
    }

    /** The option this player shows now (their pick, or what they show without one). */
    public static String wearing(ServerPlayer player) {
        var race = raceOf(player);
        if (race == null) return null;
        var table = WornDisplays.table();
        String pick = SkinPicks.get(player.level().getServer(), player.getUUID());
        if (WornPlacement.RACE_LOOK.equals(pick)) return WornPlacement.RACE_LOOK;
        var owned = table.ownedSkins(n -> Gate.hasNode(player, n), race.getValue());
        if (pick != null && owned.contains(pick)) return pick;
        // no pick: the first skin node held that swaps the race's first look, as worn_displays.json does
        String first = race.getValue().get(0).item();
        String shown = table.lookFor(n -> Gate.hasNode(player, n), first);
        for (String node : owned) if (shown.equals(table.skins().get(node).get(first))) return node;
        return WornPlacement.RACE_LOOK;
    }

    /** Wears an offered option; false (and nothing changes) when it is not one this player may pick. */
    public static boolean choose(ServerPlayer player, String pick) {
        Option chosen = null;
        for (Option o : options(player)) if (o.pick().equals(pick)) chosen = o;
        if (chosen == null) return false;
        SkinPicks.set(player.level().getServer(), player.getUUID(), pick);
        WornDisplays.refresh(player);
        player.sendSystemMessage(Component.literal("Wearing " + name(chosen)).withStyle(ChatFormatting.GREEN), true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.8f, 1.0f);
        return true;
    }

    private static ItemStack icon(Option o) {
        var ident = foundry.core.Ident.parse(o.item());
        var item = ident == null ? null : FoundryItems.get(ident);
        return item == null ? new ItemStack(Items.PAPER) : new ItemStack(item);
    }

    private static String name(Option o) {
        return icon(o).getHoverName().getString();
    }

    /** True when this slot holds a button (tests). */
    public boolean drawn(int slot) {
        var element = getGuiElement(slot);
        return element != null && !element.getItemStack().isEmpty();
    }

    boolean press() {
        long now = player.level().getServer().getTickCount();
        if (now - lastPress < DEBOUNCE) return false;
        lastPress = now;
        return true;
    }

    void draw() {
        for (int i = 0; i < 27; i++) clearSlot(i);
        setSlot(4, new GuiElementBuilder(Items.ARMOR_STAND).setName(Component.literal("Pick a look").withStyle(ChatFormatting.GOLD))
                .addLoreLine(Component.literal("Looks only. Your race stays.").withStyle(ChatFormatting.DARK_GRAY)));
        String now = wearing(player);
        var options = options(player);
        for (int n = 0; n < options.size() && n < MAX_OPTIONS; n++) {
            Option o = options.get(n);
            boolean on = o.pick().equals(now);
            var b = GuiElementBuilder.from(icon(o)).setName(Component.literal(name(o))
                    .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
            b.setLore(List.of(
                    Component.literal(WornPlacement.RACE_LOOK.equals(o.pick()) ? "Race look" : "Skin you own").withStyle(ChatFormatting.GRAY),
                    on ? Component.literal("Wearing").withStyle(ChatFormatting.GREEN)
                            : Component.literal("Tap to wear").withStyle(ChatFormatting.DARK_GRAY)));
            b.glow(on);
            b.setCallback((i, t, a, g) -> {
                if (!press()) return;
                if (choose(player, o.pick())) draw();
            });
            setSlot(FIRST_SLOT + n, b);
        }
    }

    /** {@code /skin}, for everyone: opens the menu, or says why there is nothing to pick. */
    static void registerCommand() {
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(net.minecraft.commands.Commands.literal("skin")
                        .executes(ctx -> open(ctx.getSource().getPlayerOrException()))));
    }

    static int open(ServerPlayer player) {
        if (raceOf(player) == null) {
            player.sendSystemMessage(Component.literal("Pick a race first.").withStyle(ChatFormatting.GRAY));
            return 0;
        }
        if (options(player).size() < 2) {
            player.sendSystemMessage(Component.literal("No skins yet. Get them in the shop for Valor.").withStyle(ChatFormatting.GRAY));
            return 0;
        }
        new SkinMenu(player).open();
        return 1;
    }
}
