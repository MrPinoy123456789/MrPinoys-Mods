package foundry.mc;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import foundry.core.mechanics.MechanicDef;
import foundry.core.mechanics.Trigger;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;

/**
 * The one item class every data-driven item uses. All behaviour comes from the definition, never from a
 * per-item subclass. Vanilla clients see {@code base} plus an item model reference from the resource pack.
 */
final class FoundryItem extends SimplePolymerItem {
    private final Identifier clientModel;

    private final String contentId;
    private final foundry.core.Ident ident;
    /**
     * A mace base is a real mace (the Crown Mace): vanilla's smash, its fall damage bonus, Density, its knockback ring
     * and its damage type all come from vanilla's own MaceItem, which keeps no state of its own, so this item lends it
     * each blow. Every other base swings as a plain item.
     */
    private final boolean mace;
    /**
     * Whether it may ride inside another item's contents (a bundle, a shulker box), as its base item may: a shulker box
     * base cannot (the Treasure Shulk, a voyage's locked reward, owner 2026-11-26), as vanilla refuses a shulker in a
     * shulker. Every other base fits as before.
     */
    private final boolean fitsInContainers;

    FoundryItem(Item.Properties properties, Item base, Identifier clientModel, foundry.core.Ident ident) {
        super(properties, base);
        this.mace = base == net.minecraft.world.item.Items.MACE;
        this.fitsInContainers = base.canFitInsideContainerItems();
        this.clientModel = clientModel;
        this.ident = ident;
        this.contentId = ident.toString();
    }

    /** Read from the live content set each time, so a successful /foundry reload changes mechanics without a restart. */
    private List<MechanicDef> mechanics() {
        var def = FoundryMod.loaded().items().get(ident);
        return def == null ? List.of() : def.mechanics();
    }

    @Override
    public boolean canFitInsideContainerItems() {
        return fitsInContainers;
    }

    /** True when this item's base is a vanilla mace (ElytraSmash judges its blows as it judges the mace's). */
    boolean maceBase() {
        return mace;
    }

    /** The content id this item was registered for. */
    String contentId() {
        return contentId;
    }

    /** The live definition, or null while it is missing from the content set. */
    foundry.core.ItemDef def() {
        return FoundryMod.loaded().items().get(ident);
    }

    /** Runs this item's mechanics for a trigger raised outside the item hooks (a left click swing). */
    boolean fire(Trigger trigger, ServerPlayer player, LivingEntity hit) {
        if (!Gate.allowed(player, def())) return false;
        return MechanicHost.fire(trigger, contentId, mechanics(), player, hit);
    }

    /** A raised shield of this item blocked {@code attacker}: runs on_block, telling it whether the hit was a melee blow. */
    boolean fireBlock(ServerPlayer player, LivingEntity attacker, boolean melee) {
        if (!Gate.allowed(player, def())) return false;
        return MechanicHost.fire(Trigger.ON_BLOCK, "", contentId, mechanics(), player, attacker, null, melee);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer sp) Swings.suppress(sp);
        // the Merfolk trinkets that become blocks (the Singing Shell set down)
        InteractionResult placed = MerfolkBlocks.useOn(contentId, context);
        if (placed != null) return placed;
        var furniture = Furniture.forItem(ident);
        // A click on a chest, a door or a lectern belongs to the block. It reaches the item only when the block let it
        // through (a sneak, a lectern with no book): then the weapon does what vanilla does, and no power fires. Noted,
        // so the item use a client sends after it is left alone too.
        if (furniture == null && context.getPlayer() instanceof ServerPlayer sp
                && UseGuard.interactiveBlock(context.getLevel(), context.getClickedPos(), context.getLevel().getBlockState(context.getClickedPos()))) {
            UseGuard.interacted(sp);
            return super.useOn(context);
        }
        if (context.getPlayer() instanceof ServerPlayer locked && !Gate.check(locked, def())) return InteractionResult.FAIL;
        if (furniture != null && Furniture.place(context, furniture)) return InteractionResult.SUCCESS;
        // An axe base strips a log, scrapes copper or takes wax off first, as the vanilla axe does, for Java and Bedrock
        // alike; a block it cannot change falls through to the item's powers.
        if (furniture == null && context.getItemInHand().has(net.minecraft.core.component.DataComponents.BLOCK_TRANSFORMER)) {
            InteractionResult changed = super.useOn(context);
            if (changed.consumesAction()) return changed;
        }
        // A Bedrock player's right click on a block reaches the server only as a click on that block: Geyser sends no
        // separate use, so a staff aimed at the ground or a wall did nothing. Java clients send the use as well, after
        // this, so for them the block click stays a plain block click.
        if (furniture == null && context.getPlayer() instanceof ServerPlayer sp && foundry.core.Floodgate.isBedrock(sp.getUUID())) {
            InteractionResult used = bedrockUse(sp, context.getHand());
            if (used != null) {
                USED_ON.put(sp.getUUID(), (long) sp.level().getServer().getTickCount());
                return used;
            }
        }
        return super.useOn(context);
    }

    /** When a Bedrock player's block click last ran this item's use, so a use in the same tick is not run twice. */
    private static final java.util.Map<java.util.UUID, Long> USED_ON = new java.util.HashMap<>();

    /**
     * A use by a Bedrock player: a charged mechanic starts a cast that fires by itself after its charge time (Charging),
     * anything else fires at once. Null when the item has nothing to do on use.
     */
    private InteractionResult bedrockUse(ServerPlayer sp, InteractionHand hand) {
        var list = mechanics();
        boolean fresh = Charging.press(sp);
        if (Charging.casting(sp.getUUID())) return InteractionResult.CONSUME;
        int armed = MechanicHost.armedCharge(contentId, list, sp);
        if (armed >= 0) return cast(sp, armed, hand);
        if (MechanicHost.fire(Trigger.ON_USE, contentId, list, sp, null, fresh)) return InteractionResult.SUCCESS;
        if (hasCharge() && fresh) AbilityBar.poke(sp);
        return null;
    }

    /** Starts a cast of the charged mechanic at {@code armed}: it fires by itself after its full charge (Charging.tick). */
    private InteractionResult cast(ServerPlayer sp, int armed, InteractionHand hand) {
        var m = GunPowers.quickened(sp, contentId, mechanics().get(armed));
        Charging.cast(sp, new Charging.Cast(contentId, armed, sp.level().getServer().getTickCount() + m.chargeTicks(), hand));
        // the charge meter is the answer to the tap: it fills while the cast counts down
        Charging.startMeter(sp, contentId, armed);
        return InteractionResult.CONSUME;
    }

    /**
     * Whether the copy of this item sent to {@code viewer} may be drawn like a bow. A Java client draws on every right
     * click of a drawable item, slowing the player, so the draw is offered only while a right click would start a hold:
     * a charged power is off recharge and the player's sneak matches its is_sneaking condition (or a hold is under
     * way). Bedrock never draws (a tap casts), so for Bedrock it stays as it was: on while the charged power is ready.
     */
    boolean drawShown(ServerPlayer viewer) {
        if (!hasCharge()) return false;
        var list = mechanics();
        if (Charging.holding(viewer.getUUID())) return true;
        if (MechanicHost.chargeRecharging(contentId, list, viewer)) return false;
        if (foundry.core.Floodgate.isBedrock(viewer.getUUID())) return true;
        // only while a hold could start for them now: sneak as it asks, a gun not yet loaded with gunpowder to hand
        return MechanicHost.armedCharge(contentId, list, viewer) >= 0;
    }

    /** Fires the charged mechanic a Bedrock cast armed (Charging.tick). True when it ran. */
    boolean fireCast(ServerPlayer sp, int index) {
        if (!Gate.allowed(sp, def())) return false;
        return MechanicHost.fireCharged(contentId, mechanics(), index, sp);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // Powers kept to the main hand (the Rune Knuckles' Guard, the Axe of Dwarven Lords; owner, 2026-11-18): in the off
        // hand a right click does nothing and passes, so the use is left to the other hand (food, a shield, a block).
        var own = def();
        if (hand == InteractionHand.OFF_HAND && own != null && own.gear() != null && own.gear().mainHandOnly()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer sp) {
            // Right click makes the server swing the arm; that swing is not a left click.
            Swings.suppress(sp);
            boolean bedrock = foundry.core.Floodgate.isBedrock(sp.getUUID());
            // a held guard on Bedrock is a toggle: Geyser cannot be counted on to hold a custom item up (Guards)
            if (bedrock && own != null && own.guard() != null && Gate.allowed(sp, own)) {
                Guards.toggle(sp, contentId);
                return InteractionResult.SUCCESS;
            }
            if (bedrock) {
                Long at = USED_ON.remove(sp.getUUID());
                if (at != null && at == sp.level().getServer().getTickCount()) return InteractionResult.CONSUME;
            }
            // A right click meant for a chest, a door, a villager or a boat in reach is theirs: no power, no hold, no
            // cast, and it does not count as a press (UseGuard).
            if (UseGuard.meantForTarget(sp)) return super.use(level, player, hand);
            if (!Gate.check(sp, def())) return InteractionResult.FAIL;
            if (bedrock) {
                InteractionResult used = bedrockUse(sp, hand);
                return used != null && !(used == InteractionResult.SUCCESS && shield(player, hand)) ? used : super.use(level, player, hand);
            }
            var list = mechanics();
            boolean fresh = Charging.press(sp);
            if (Charging.casting(sp.getUUID())) return InteractionResult.CONSUME;
            // A charged mechanic starts a hold, and fires when it is released after long enough. When the client was
            // only just offered the draw (it pressed sneak a moment ago) it may not be drawing and would never let go,
            // so that press casts instead, firing by itself at full charge.
            int armed = MechanicHost.armedCharge(contentId, list, sp);
            if (armed >= 0) {
                if (!Charging.drawSettled(sp, contentId)) return cast(sp, armed, hand);
                Charging.begin(sp, new Charging.Hold(contentId, armed, sp.level().getServer().getTickCount(),
                        GunPowers.quickened(sp, contentId, list.get(armed)).chargeTicks()));
                sp.startUsingItem(hand);
                Charging.startMeter(sp, contentId, armed);
                return InteractionResult.CONSUME;
            }
            // A shield's power (the Stoneward's Dig In) goes with raising it, as the client already does
            if (MechanicHost.fire(Trigger.ON_USE, contentId, list, sp, null, fresh)) {
                return shield(player, hand) ? super.use(level, player, hand) : InteractionResult.SUCCESS;
            }
            // Nothing could run (a charged ability recharging): answer a new press with the ability line.
            if (hasCharge() && fresh) AbilityBar.poke(sp);
        }
        return super.use(level, player, hand);
    }

    /**
     * An item that has moved (replaced_by) turns into its new self in the player's inventory, the same count and
     * components, the first tick it is carried. Containers are not searched; the stack changes when a player picks it up.
     */
    @Override
    public void inventoryTick(ItemStack stack, net.minecraft.server.level.ServerLevel level, net.minecraft.world.entity.Entity entity,
                              net.minecraft.world.entity.EquipmentSlot slot) {
        var def = def();
        if (def != null && def.replacedBy() != null && entity instanceof ServerPlayer player) {
            Item next = FoundryItems.get(def.replacedBy());
            if (next != null && next != this) {
                var inv = player.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    if (inv.getItem(i) == stack) {
                        inv.setItem(i, stack.transmuteCopy(next, stack.getCount()));
                        FoundryMod.LOG.info("Foundry: {}'s {} became {}", player.getGameProfile().name(), contentId, def.replacedBy());
                        return;
                    }
                }
            }
        }
        super.inventoryTick(stack, level, entity, slot);
    }

    /** True when the stack in that hand blocks like a shield (a shield base item). */
    private static boolean shield(Player player, InteractionHand hand) {
        return player.getItemInHand(hand).get(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS) != null;
    }

    /** True for a caster: its left click casts (on_swing) and it has no hit of its own (on_hit_entity). */
    boolean castsOnAttack() {
        var list = mechanics();
        return list.stream().anyMatch(m -> m.trigger() == Trigger.ON_SWING)
                && list.stream().noneMatch(m -> m.trigger() == Trigger.ON_HIT_ENTITY);
    }

    /** Whether the copy for the player this packet goes to may be drawn (see drawShown); true when nobody is known. */
    private boolean drawFor(PacketContext context) {
        if (context == null) return true;
        var profile = context.get(PacketContext.GAME_PROFILE);
        var server = context.get(PacketContext.SERVER_INSTANCE);
        if (profile == null || server == null) return true;
        ServerPlayer viewer = server.getPlayerList().getPlayer(profile.id());
        return viewer == null || drawShown(viewer);
    }

    /** Whether the player this packet goes to may use the item (true when nobody is known, as in drawFor). */
    private static boolean usableFor(PacketContext context, foundry.core.ItemDef def) {
        if (context == null) return true;
        var profile = context.get(PacketContext.GAME_PROFILE);
        var server = context.get(PacketContext.SERVER_INSTANCE);
        if (profile == null || server == null) return true;
        ServerPlayer viewer = server.getPlayerList().getPlayer(profile.id());
        return viewer == null || Gate.allowed(viewer, def);
    }

    boolean hasCharge() {
        return mechanics().stream().anyMatch(MechanicDef::charged);
    }

    /**
     * A Foundry item that holds items (the Singing Shell's discs) and is destroyed as a dropped item (lava, fire, cactus)
     * spills them where it was, as a shulker box does.
     */
    @Override
    public void onDestroyed(net.minecraft.world.entity.item.ItemEntity entity) {
        var contents = entity.getItem().get(net.minecraft.core.component.DataComponents.CONTAINER);
        if (contents != null) {
            entity.getItem().set(net.minecraft.core.component.DataComponents.CONTAINER,
                    net.minecraft.world.item.component.ItemContainerContents.EMPTY);
            net.minecraft.world.item.ItemUtils.onContainerDestroyed(entity, contents.nonEmptyItemCopyStream());
        }
        super.onDestroyed(entity);
    }

    private static <T> void copy(net.minecraft.core.component.DataComponentType<T> type, ItemStack from, ItemStack to) {
        T value = from.get(type);
        if (value != null) to.set(type, value);
        else to.remove(type);
    }

    /**
     * Eaten or drunk to the end (an item with a consume field, the race crafts of 2026-11-20): vanilla feeds and uses it
     * up, then its on_consume mechanics run for the player.
     */
    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        var own = def();
        ItemStack left = super.finishUsingItem(stack, level, entity);
        if (own != null && own.consume() != null && entity instanceof ServerPlayer sp) {
            MechanicHost.fire(Trigger.ON_CONSUME, contentId, mechanics(), sp, null);
        }
        return left;
    }

    /** A held item has no end: the player decides when to let go. Items with no charged mechanic are untouched. */
    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return hasCharge() ? 72000 : super.getUseDuration(stack, entity);
    }

    @Override
    public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remainingTicks) {
        if (!(entity instanceof ServerPlayer sp)) return false;
        var hold = Charging.end(sp);
        if (hold == null || !hold.contentId().equals(contentId)) return false;
        // the hold is over: the meter goes before anything the release says or fires
        Charging.clearMeter(sp);
        long held = sp.level().getServer().getTickCount() - hold.startTick();
        var list = mechanics();
        if (hold.index() < 0 || hold.index() >= list.size()) return false;
        var m = GunPowers.quickened(sp, contentId, list.get(hold.index()));
        if (held < m.releaseTicks()) {
            sp.sendSystemMessage(net.minecraft.network.chat.Component.literal("Hold longer"), true);
            return false;
        }
        // A mechanic that allows an early release runs at part charge; any other has waited its full charge here.
        return MechanicHost.fireCharged(contentId, list, hold.index(), sp, m.chargeOf(held));
    }

    /** What the client is told to show: a bow draw for a charged item, and the melee numbers the server uses. */
    private static final net.minecraft.world.item.component.Consumable CHARGE_LOOK =
            net.minecraft.world.item.component.Consumable.builder()
                    .consumeSeconds(3600f)
                    .animation(net.minecraft.world.item.ItemUseAnimation.BOW)
                    .sound(net.minecraft.core.Holder.direct(net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
                            Identifier.parse("minecraft:intentionally_empty"))))
                    .hasConsumeParticles(false)
                    .build();

    @Override
    public void modifyBasePolymerItemStack(ItemStack out, ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        super.modifyBasePolymerItemStack(out, stack, context, lookup);
        var def = FoundryMod.loaded().items().get(ident);
        // a writable item (the Message in a Bottle): the client opens its own writing screen from its copy
        var writable = stack.get(net.minecraft.core.component.DataComponents.WRITABLE_BOOK_CONTENT);
        if (writable != null) out.set(net.minecraft.core.component.DataComponents.WRITABLE_BOOK_CONTENT, writable);
        // a goat horn base (the Shoal Conch): without its instrument the client plays no horn of its own and starts no
        // 7 second cooldown; it still sends the use, and the server plays the conch's own call
        if (out.has(net.minecraft.core.component.DataComponents.INSTRUMENT)) out.remove(net.minecraft.core.component.DataComponents.INSTRUMENT);
        if (def != null && def.hasMeleeStats()) {
            var attributes = stack.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS);
            if (attributes != null) out.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, attributes);
        }
        // gear of its own material (Runesteel): the client draws its own worn look and lists its own armour numbers, and
        // a netherite base shown to the client is not fire resistant when the gear is not
        if (def != null && def.gear() != null) {
            var attributes = stack.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS);
            if (attributes != null) out.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, attributes);
            var equippable = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
            if (equippable != null) out.set(net.minecraft.core.component.DataComponents.EQUIPPABLE, equippable);
            if (!def.gear().fireproof()) out.remove(net.minecraft.core.component.DataComponents.DAMAGE_RESISTANT);
        }
        // The client predicts mining from its own copy, so it gets the same tool as the server (a war pick of rank 3 mines
        // as diamond on screen too, not as its stone pickaxe base).
        var tool = stack.get(net.minecraft.core.component.DataComponents.TOOL);
        // Only for a player who may use it: a locked pick shows as a bare handed item to anyone else, so their client does
        // not predict a dig the server refuses (Gate refuses it either way).
        if (def != null && def.tool() != null && tool != null && usableFor(context, def)) {
            out.set(net.minecraft.core.component.DataComponents.TOOL, tool);
        } else if (def != null && def.tool() != null) {
            out.remove(net.minecraft.core.component.DataComponents.TOOL);
        }
        // Held for a "long" time on the client, so it never finishes by itself; the server decides at release. While the
        // charged ability recharges for the player this copy is for, it is left off, so their client draws no pose for a
        // press that cannot do anything (AbilityBar resends the inventory when it starts and when it is back).
        if (hasCharge() && drawFor(context)) out.set(net.minecraft.core.component.DataComponents.CONSUMABLE, CHARGE_LOOK);
        // a held guard: the client raises it as a shield and slows as the server expects
        if (def != null && def.guard() != null) copy(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS, stack, out);
        // something to eat or drink: the client times and draws the same eat or drink the server runs
        if (def != null && def.consume() != null) {
            for (var type : java.util.List.<net.minecraft.core.component.DataComponentType<?>>of(
                    net.minecraft.core.component.DataComponents.CONSUMABLE, net.minecraft.core.component.DataComponents.FOOD,
                    net.minecraft.core.component.DataComponents.USE_REMAINDER)) {
                copy(type, stack, out);
            }
        }
    }

    /**
     * The blow's bonus, the slot a mace's smash uses: an item with a crash action (the Tidebreaker) adds its water
     * momentum here, before armour, Breach and a critical judge the blow (Tidewater). Every other item adds nothing.
     */
    @Override
    public float getAttackDamageBonus(net.minecraft.world.entity.Entity target, float damage,
                                      net.minecraft.world.damagesource.DamageSource source) {
        float bonus = super.getAttackDamageBonus(target, damage, source);
        if (mace && smashes(source.getDirectEntity())) {
            bonus += net.minecraft.world.item.Items.MACE.getAttackDamageBonus(target, damage, source);
        }
        if (source.getDirectEntity() instanceof ServerPlayer sp && sp.getMainHandItem().getItem() == this && Gate.allowed(sp, def())) {
            var crash = Tidewater.crashOf(sp.getMainHandItem());
            if (crash != null) bonus += Tidewater.strike(sp, crash, target, source);
            // the Quake Maul's swing takes Density (ArmourPierce): half a damage a level
            bonus += ArmourPierce.densityBonus(sp.level(), sp.getMainHandItem());
        }
        return bonus;
    }

    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (mace && smashes(attacker)) {
            net.minecraft.world.item.Items.MACE.hurtEnemy(stack, target, attacker);
        } else {
            super.hurtEnemy(stack, target, attacker);
        }
        if (attacker instanceof ServerPlayer sp && Gate.allowed(sp, def())) {
            MechanicHost.fire(Trigger.ON_HIT_ENTITY, contentId, mechanics(), sp, target);
            MeleeEnchants.punch(sp, stack, target);
        }
    }

    @Override
    public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (mace && smashes(attacker)) {
            net.minecraft.world.item.Items.MACE.postHurtEnemy(stack, target, attacker);
        } else {
            super.postHurtEnemy(stack, target, attacker);
        }
    }

    @Override
    public net.minecraft.world.damagesource.DamageSource getItemDamageSource(LivingEntity attacker) {
        return mace && smashes(attacker) ? net.minecraft.world.item.Items.MACE.getItemDamageSource(attacker)
                : super.getItemDamageSource(attacker);
    }

    /** A mace base smashes for whoever may wield it (a locked one swings plain); a mob holding it always may. */
    private boolean smashes(net.minecraft.world.entity.Entity attacker) {
        return !(attacker instanceof ServerPlayer sp) || Gate.allowed(sp, def());
    }

    @Override
    public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        // a served head copy (a race look on a Runesteel helmet, HeadVisual) keeps the combined model it was given; with
        // the item's own model the client drew the helmet's icon floating over the head (owner, 2026-11-18)
        if (HeadVisual.isMarked(stack)) {
            Identifier own = stack.get(net.minecraft.core.component.DataComponents.ITEM_MODEL);
            if (own != null) return own;
        }
        return clientModel != null ? clientModel : super.getPolymerItemModel(stack, context, lookup);
    }
}
