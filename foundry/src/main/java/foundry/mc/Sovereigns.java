package foundry.mc;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/**
 * Gold Sovereigns as real coin, the same stacks the Mint makes. Foundry does not depend on Charter Currency, so the
 * stack comes from Currency's own {@code CoinStacks.make} (found by name when Currency is loaded), with its marker,
 * name, lore and look. Without Currency (tests) it is a gold nugget with the same marker and name; Currency brings the
 * lore and look up to date once it is carried. Server thread only.
 */
public final class Sovereigns {
    /** What one elytra is worth (owner, 2026-11-10). */
    public static final int PER_ELYTRA = 100;

    private static boolean looked;
    private static Method make;
    private static Object denomination;
    private static Object currency;

    private Sovereigns() {}

    /** {@code count} Gold Sovereigns in stacks of at most 64. */
    public static List<ItemStack> stacks(int count) {
        List<ItemStack> out = new ArrayList<>();
        ItemStack one = one();
        int left = count;
        while (left > 0) {
            int n = Math.min(left, one.getMaxStackSize());
            out.add(one.copyWithCount(n));
            left -= n;
        }
        return out;
    }

    /** One Gold Sovereign. */
    public static ItemStack one() {
        lookUp();
        if (make != null) {
            try {
                return (ItemStack) make.invoke(null, denomination, currency, 1);
            } catch (Exception e) {
                FoundryMod.LOG.warn("Foundry: could not make a Gold Sovereign through Charter Currency ({}); using the marker only.", e.toString());
                make = null;
            }
        }
        ItemStack coin = new ItemStack(Items.GOLD_NUGGET);
        CompoundTag inner = new CompoundTag();
        inner.putString("coin", "gold");
        CompoundTag root = new CompoundTag();
        root.put("chartercurrency", inner);
        coin.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        coin.set(DataComponents.ITEM_NAME, Component.literal("Gold Sovereign"));
        return coin;
    }

    /** True for a Gold Sovereign (the marker is what Currency counts). */
    public static boolean is(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.GOLD_NUGGET)) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return false;
        return "gold".equals(data.copyTag().getCompoundOrEmpty("chartercurrency").getStringOr("coin", ""));
    }

    private static void lookUp() {
        if (looked) return;
        try {
            Class<?> api = Class.forName("chartercurrency.EconomyApi");
            Object registry = api.getMethod("currencies").invoke(null);
            if (registry == null) return; // Currency not started yet: try again on the next coin
            Object coin = registry.getClass().getMethod("coin").invoke(registry);
            for (Object d : (List<?>) coin.getClass().getMethod("denominations").invoke(coin)) {
                if ("gold".equals(d.getClass().getMethod("id").invoke(d))) {
                    Method m = Class.forName("chartercurrency.CoinStacks").getDeclaredMethod("make", d.getClass(), coin.getClass(), int.class);
                    m.setAccessible(true);
                    make = m;
                    denomination = d;
                    currency = coin;
                    looked = true;
                    return;
                }
            }
            looked = true;
        } catch (ClassNotFoundException e) {
            looked = true; // no Charter Currency: the marker only
        } catch (Exception e) {
            looked = true;
            FoundryMod.LOG.warn("Foundry: could not find Charter Currency's coin maker ({}); Gold Sovereigns carry the marker only.", e.toString());
        }
    }

    /** For tests and a reload: look Currency up again on the next coin. */
    static void reset() {
        looked = false;
        make = null;
    }
}
