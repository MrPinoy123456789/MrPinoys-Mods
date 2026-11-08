package charter.mc;

import charter.config.Knobs;
import charter.config.NewcomerShieldRule;
import charter.config.NewcomerShieldRule.Stage;
import charter.config.NewcomerShieldRule.Step;
import charter.mc.land.LandItems;
import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;

/**
 * The newcomer shield on a Hard world ({@code newcomerShieldHours}, the rule in {@link NewcomerShieldRule}). A shielded
 * player meets the personal parts of Hard at Normal: the mixins named {@code Shield*} ask {@link #difficultyFor} in
 * place of the world's difficulty wherever vanilla reads it for one player (mob damage, starvation, cave spider, bee
 * and wither skull effects, zombie reinforcements, phantom group size). Everything else reads the world as usual.
 *
 * <p>The shield is held as the Greenhorn's Ribbon, handed out on the first check after a newcomer joins. Losing it
 * (dropped, stored, burnt, crafted away) ends the shield for good; dying does not, the ribbon comes back on respawn.
 * The stage is stored on the player and kept through death.
 */
public final class NewcomerShield {

    /** How often, in server ticks, every player's ribbon is checked. */
    public static final int EVERY_TICKS = 20;
    /** The {@link LandItems#KEY} kind of the ribbon. */
    public static final String KIND = "greenhorn_ribbon";

    private static final AttachmentType<String> STAGE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(CharterMod.MOD_ID, "newcomer_shield"),
            b -> b.persistent(Codec.STRING).copyOnDeath());
    /** Set when the ribbon was taken at death; the next check hands it back to the living player. */
    private static final AttachmentType<Boolean> OWED = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(CharterMod.MOD_ID, "newcomer_ribbon_owed"),
            b -> b.persistent(Codec.BOOL).copyOnDeath());

    /** Set by an operator ({@code /charter admin shield}): shielded while the ribbon is carried, whatever the hours. */
    private static final AttachmentType<Boolean> FORCED = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(CharterMod.MOD_ID, "newcomer_shield_forced"),
            b -> b.persistent(Codec.BOOL).copyOnDeath());

    private NewcomerShield() {
    }

    /** Whether an operator gave this player the shield. */
    public static boolean forced(ServerPlayer player) {
        return Boolean.TRUE.equals(player.getAttached(FORCED));
    }

    /** An operator gives the shield: a ribbon, no time limit, until it is lost or taken back. */
    public static void grant(ServerPlayer player) {
        player.setAttached(FORCED, true);
        setStage(player, Stage.GIVEN);
        if (!carries(player) && !give(player)) player.setAttached(OWED, true);
        tell(player, Text.get("shield.forced"), ChatFormatting.GREEN);
    }

    /** An operator takes the shield back: the ribbon goes and the world is Hard for them. */
    public static void revoke(ServerPlayer player) {
        player.removeAttached(FORCED);
        player.removeAttached(OWED);
        setStage(player, Stage.ENDED);
        takeAll(player);
        tell(player, Text.get("shield.taken"), ChatFormatting.GOLD);
    }

    static void register() {
        // Before the death loot drops: the ribbon never lies on the ground and comes back on respawn (or after a totem).
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player) takeAtDeath(player);
            return true;
        });
    }

    private static Knobs knobs() {
        return CharterServer.running() ? CharterServer.runtime().knobs : CharterMod.knobs();
    }

    // ---- the answer the mixins ask ----

    /** The difficulty vanilla should use for this entity: Normal for a shielded player on a Hard world. */
    public static Difficulty difficultyFor(Entity entity, Difficulty world) {
        if (world != Difficulty.HARD || !(entity instanceof ServerPlayer player)) return world;
        return shielded(player) ? Difficulty.NORMAL : world;
    }

    /**
     * The difficulty for a zombie's reinforcement call: Normal (no call) when a shielded player hit it, or, for a hit
     * with no attacker (fire, a fall), when its target is a shielded player.
     */
    public static Difficulty reinforcementDifficulty(net.minecraft.world.entity.Mob zombie,
                                                     net.minecraft.world.damagesource.DamageSource source, Difficulty world) {
        Entity who = source.getEntity() != null ? source.getEntity() : zombie.getTarget();
        return difficultyFor(who, world);
    }

    /** Whether this player is shielded right now. */
    public static boolean shielded(ServerPlayer player) {
        if (forced(player)) return stage(player) == Stage.GIVEN;
        return newJoiner(player) && NewcomerShieldRule.shielded(knobs(), stage(player), playTicks(player));
    }

    /** Whether this player first came after the shield went live ({@code newcomerShieldSince}); unknown counts as new. */
    public static boolean newJoiner(ServerPlayer player) {
        long first = CharterServer.running()
                ? CharterServer.runtime().state.knownPlayer(new charter.id.PlayerId(player.getUUID())).map(r -> r.firstSeen).orElse(0L)
                : 0L;
        return NewcomerShieldRule.newJoiner(knobs(), first);
    }

    public static long playTicks(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM, Stats.PLAY_TIME);
    }

    public static Stage stage(ServerPlayer player) {
        String s = player.getAttached(STAGE);
        if (s == null) return Stage.NONE;
        try {
            return Stage.valueOf(s);
        } catch (IllegalArgumentException e) {
            return Stage.NONE;
        }
    }

    private static void setStage(ServerPlayer player, Stage stage) {
        player.setAttached(STAGE, stage.name());
    }

    // ---- the check ----

    /** Checks every living player. Called from the Charter server tick every {@link #EVERY_TICKS} ticks. */
    static void apply(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) check(player);
    }

    /** One player's check. Public so a gametest can run it on the spot. */
    public static void check(ServerPlayer player) {
        if (!player.isAlive() || player.isRemoved()) return;
        Knobs k = knobs();
        if (Boolean.TRUE.equals(player.getAttached(OWED))) {
            // Owed after a death or a full inventory: hand it back, and judge nothing until it is back.
            if (stage(player) != Stage.GIVEN || carries(player) || give(player)) player.removeAttached(OWED);
            else return;
        }
        Stage stage = stage(player);
        if (forced(player)) {
            // Given by an operator: no hours, no cutoff. Only losing the ribbon ends it.
            if (stage == Stage.GIVEN && !carries(player)) {
                player.removeAttached(FORCED);
                setStage(player, Stage.ENDED);
                tell(player, Text.get("shield.lost"), ChatFormatting.GOLD);
            }
            return;
        }
        if (!newJoiner(player)) {
            // On the server before the shield went live: full Hard. A ribbon already handed out goes back, with one line.
            if (stage == Stage.ENDED) return;
            setStage(player, Stage.ENDED);
            if (carries(player)) takeAll(player);
            if (stage == Stage.GIVEN) tell(player, Text.get("shield.not_new"), ChatFormatting.GOLD);
            return;
        }
        Step step = NewcomerShieldRule.step(k, stage, playTicks(player), carries(player));
        switch (step) {
            case GIVE -> {
                setStage(player, Stage.GIVEN);
                if (!give(player)) player.setAttached(OWED, true);
                tell(player, Text.get("shield.given", "hours", k.newcomerShieldHours), ChatFormatting.GREEN);
            }
            case EXPIRE -> {
                setStage(player, Stage.ENDED);
                takeAll(player);
                tell(player, Text.get("shield.expired"), ChatFormatting.GOLD);
            }
            case LOST -> {
                setStage(player, Stage.ENDED);
                tell(player, Text.get("shield.lost"), ChatFormatting.GOLD);
            }
            case NOTHING -> {
                // A ribbon held by someone it does not shield is only paper: it goes, quietly.
                if (NewcomerShieldRule.enabled(k) && stage != Stage.GIVEN && carries(player)) takeAll(player);
            }
        }
    }

    /** At death: the ribbon leaves the inventory before the loot drops, and is owed back. */
    public static void takeAtDeath(ServerPlayer player) {
        if (stage(player) != Stage.GIVEN || !carries(player)) return;
        takeAll(player);
        player.setAttached(OWED, true);
    }

    private static void tell(ServerPlayer player, String text, ChatFormatting colour) {
        player.sendSystemMessage(Component.literal(text).withStyle(colour));
        player.sendSystemMessage(Component.literal(text).withStyle(colour), true);
    }

    // ---- the ribbon ----

    /** A new Greenhorn's Ribbon. */
    public static ItemStack ribbon() {
        ItemStack stack = new ItemStack(Items.PAPER);
        CompoundTag tag = new CompoundTag();
        tag.putString(LandItems.KEY, KIND);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.ITEM_MODEL, Identifier.withDefaultNamespace("lead"));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(Text.get("shield.ribbon.name"))
                .withStyle(style -> style.withColor(ChatFormatting.GREEN).withItalic(false)));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                (Component) Component.literal(Text.get("shield.ribbon.lore")).withStyle(ChatFormatting.GRAY),
                Component.literal(Text.get("shield.ribbon.lore_two")).withStyle(ChatFormatting.GRAY))));
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        return stack;
    }

    public static boolean isRibbon(ItemStack stack) {
        return stack != null && !stack.isEmpty() && KIND.equals(LandItems.kindOf(stack));
    }

    /** Hands out a ribbon. False when the inventory is full: it stays owed and the next check tries again. */
    private static boolean give(ServerPlayer player) {
        return player.getInventory().add(ribbon());
    }

    /**
     * Whether the player still has their ribbon: anywhere in their own inventory, worn, in the crafting grid, or on
     * the cursor while a screen is open. A ribbon put in a chest is not carried.
     */
    public static boolean carries(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) if (isRibbon(inventory.getItem(i))) return true;
        for (EquipmentSlot slot : EquipmentSlot.values()) if (isRibbon(player.getItemBySlot(slot))) return true;
        for (Slot slot : player.inventoryMenu.slots) if (isRibbon(slot.getItem())) return true;
        return isRibbon(player.containerMenu.getCarried()) || isRibbon(player.inventoryMenu.getCarried());
    }

    /** Removes every ribbon the player carries. */
    public static void takeAll(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (isRibbon(inventory.getItem(i))) inventory.setItem(i, ItemStack.EMPTY);
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (isRibbon(player.getItemBySlot(slot))) player.setItemSlot(slot, ItemStack.EMPTY);
        }
        for (Slot slot : player.inventoryMenu.slots) if (isRibbon(slot.getItem())) slot.set(ItemStack.EMPTY);
        if (isRibbon(player.containerMenu.getCarried())) player.containerMenu.setCarried(ItemStack.EMPTY);
        if (isRibbon(player.inventoryMenu.getCarried())) player.inventoryMenu.setCarried(ItemStack.EMPTY);
    }

    /** For tests: forgets the player's stage, as if they had never joined. */
    public static void forget(ServerPlayer player) {
        player.removeAttached(STAGE);
        player.removeAttached(OWED);
    }
}
