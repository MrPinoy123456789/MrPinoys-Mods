package foundry.mc;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/**
 * The Drakari's Venomfang Claws (owner, 2026-11-27): a right click coats the claws with a crafted venom, the one in the
 * off hand or else the first in the bag, spending one vial. The coating is a flag on the claws ({@code viper},
 * {@code crippling} or {@code numbing}, ArmsRuntime) that the next landed Venom Strike spends; while coated, a right
 * click spends nothing. Server thread only.
 */
public final class Venoms {
    /** Each venom: its item and the claws' flag it sets. */
    public record Venom(String item, String flag, String name) {}

    public static final List<Venom> ALL = List.of(
            new Venom("kingdoms:viper_venom", "viper", "Viper Venom"),
            new Venom("kingdoms:crippling_venom", "crippling", "Crippling Venom"),
            new Venom("kingdoms:numbing_venom", "numbing", "Numbing Venom"));

    private Venoms() {}

    /** The venom this stack is, or null. */
    static Venom of(ItemStack stack) {
        if (!(stack.getItem() instanceof FoundryItem f)) return null;
        for (Venom v : ALL) if (v.item().equals(f.contentId())) return v;
        return null;
    }

    /** The venom the claws carry now, or null. */
    public static Venom coating(ServerPlayer player, String claws) {
        for (Venom v : ALL) if (ArmsRuntime.flag(player, claws, v.flag())) return v;
        return null;
    }

    /** Coats these claws (the {@code coat_venom} action); true when a vial was spent. Public for a test. */
    public static boolean coat(ServerPlayer player, String claws) {
        Venom have = coating(player, claws);
        if (have != null) {
            player.sendSystemMessage(Component.literal("Already coated: " + have.name()), true);
            return false;
        }
        ItemStack vial = player.getOffhandItem();
        Venom venom = of(vial);
        if (venom == null) {
            vial = ItemStack.EMPTY;
            for (ItemStack s : player.getInventory().getNonEquipmentItems()) {
                if (of(s) != null) {
                    vial = s;
                    venom = of(s);
                    break;
                }
            }
        }
        if (venom == null) {
            player.sendSystemMessage(Component.literal("No venom. Craft a vial first."), true);
            return false;
        }
        if (!player.getAbilities().instabuild) vial.shrink(1);
        ArmsRuntime.setFlag(player, claws, venom.flag(), true);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BOTTLE_EMPTY, SoundSource.PLAYERS, 0.8f, 0.8f);
        player.sendSystemMessage(Component.literal("Coated: " + venom.name()), true);
        return true;
    }
}
