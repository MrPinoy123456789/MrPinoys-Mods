package fortune.mc;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.Supplier;

/**
 * The Fortune Machine as an item, the way Charter's nexus and war banner are: a vanilla gold block carrying a
 * {@code fortune} tag in {@code custom_data}, a name, lore and glint, so vanilla and Bedrock clients need nothing.
 * Placing it registers the block where it actually lands ({@link #place}, called from the block item mixin); an
 * operator breaking a machine gets the item back and the machine is unregistered, anyone else is refused.
 */
public final class MachineItem {

    static final String KEY = "fortune";
    static final String MACHINE = "machine";

    private MachineItem() {
    }

    public static ItemStack create() {
        ItemStack stack = new ItemStack(Items.GOLD_BLOCK);
        CompoundTag tag = new CompoundTag();
        tag.putString(KEY, MACHINE);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Fortune Machine")
                .withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GOLD)));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                Messages.lore("Place it where people gather. Right-click it to spin.", ChatFormatting.GRAY),
                Messages.lore("An operator who breaks it gets it back.", ChatFormatting.DARK_GRAY))));
        return stack;
    }

    public static boolean is(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && MACHINE.equals(data.copyTag().getStringOr(KEY, ""));
    }

    /** Wraps a block item placement: a Fortune Machine item registers the block it became. Anything else passes. */
    public static InteractionResult place(BlockPlaceContext ctx, Supplier<InteractionResult> original) {
        Level level = ctx.getLevel();
        if (level.isClientSide() || !is(ctx.getItemInHand())) return original.get();
        FortuneService service = Fortune.service();
        InteractionResult result = original.get();
        if (service == null || !result.consumesAction()) return result;
        BlockPos pos = ctx.getClickedPos();
        service.addMachine(level, pos);
        if (ctx.getPlayer() instanceof ServerPlayer player) {
            player.sendSystemMessage(Messages.good("Fortune Machine placed at " + pos.getX() + ", " + pos.getY() + ", "
                    + pos.getZ() + ". Right-click it to spin."));
        }
        return result;
    }

    /** Extra players allowed to pick machines up, for gametests (a mock player cannot be made an operator there). */
    private static volatile java.util.function.Predicate<ServerPlayer> alsoAllowed = p -> false;

    /** Operators (or holders of {@code fortune:admin}) may pick a machine up. */
    public static boolean mayPickUp(ServerPlayer player) {
        return alsoAllowed.test(player) || FortuneCommands.isAdmin(player.createCommandSourceStack());
    }

    /** For gametests only. */
    public static void allowForTests(java.util.function.Predicate<ServerPlayer> allowed) {
        alsoAllowed = allowed;
    }

    /**
     * The break event's answer for a machine block: false (cancel the vanilla break) whenever the block is a machine.
     * An operator's break takes the block away, unregisters it and hands the item back; anyone else is told it stays.
     */
    static boolean beforeBreak(Level level, ServerPlayer player, BlockPos pos, BlockState state) {
        FortuneService service = Fortune.service();
        if (service == null || !service.machines().isMachine(level, pos)) return true;
        if (!mayPickUp(player)) {
            player.sendSystemMessage(Messages.bad("This Fortune Machine stays put. Ask an operator to move it."));
            return false;
        }
        service.removeMachine(level, pos);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        if (!player.getInventory().add(create())) player.drop(create(), false, net.minecraft.util.Prediction.SERVER_ONLY);
        player.sendSystemMessage(Messages.good("Fortune Machine picked up. Place it somewhere else to set it up again."));
        return false;
    }
}
