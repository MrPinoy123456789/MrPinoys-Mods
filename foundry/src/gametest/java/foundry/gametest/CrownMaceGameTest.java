package foundry.gametest;

import foundry.mc.MechanicHost;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The Crown Mace (docs/2026-11-09-crown-mace.md on feature/crown-mace-design): a real mace's smash and its Royal Glow.
 * Crown's Call was cut in the two ability plan (owner, 2026-11-14: "remove crowns call"), so the live mace and the
 * retired trophy call nothing.
 */
public final class CrownMaceGameTest {
    private static final String CROWN = "kingdoms:crown_mace";
    private static final String RETIRED = "kingdoms:crown_mace_retired";

    /** Kingdoms for these tests, by player; anyone else is asked of the lookup that was there before. */
    private static final Map<java.util.UUID, String> KINGDOMS = new ConcurrentHashMap<>();

    static {
        var before = MechanicHost.kingdomOf;
        MechanicHost.kingdomOf = p -> KINGDOMS.containsKey(p.getUUID()) ? Optional.of(KINGDOMS.get(p.getUUID())) : before.apply(p);
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double z, String held) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (held != null) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(held)));
        return player;
    }

    /** Sneak and right click, or a plain one, with an ally near: no call since 2026-11-14, nobody gets anything. */
    @GameTest(maxTicks = 20)
    public void theCrownMaceCallsNothing(GameTestHelper helper) {
        var holder = player(helper, 1.5, 1.5, CROWN);
        var ally = player(helper, 4.5, 1.5, null);
        KINGDOMS.put(holder.getUUID(), "Aurelia");
        KINGDOMS.put(ally.getUUID(), "Aurelia");
        item(CROWN).use(helper.getLevel(), holder, InteractionHand.MAIN_HAND);
        holder.setShiftKeyDown(true);
        item(CROWN).use(helper.getLevel(), holder, InteractionHand.MAIN_HAND);
        helper.assertFalse(ally.hasEffect(MobEffects.SPEED) || ally.hasEffect(MobEffects.RESISTANCE)
                || holder.hasEffect(MobEffects.SPEED), "the Crown Mace still called");
        helper.assertTrue(foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse(CROWN)).mechanics().stream()
                .anyMatch(m -> "Royal Glow".equals(m.name())), "it keeps its Royal Glow");
        helper.succeed();
    }

    /** A real mace: the same numbers and tool rule as vanilla's, and the same smash bonus from a fall. */
    @GameTest(maxTicks = 20)
    public void theCrownMaceSmashesLikeAMace(GameTestHelper helper) {
        var holder = player(helper, 1.5, 1.5, CROWN);
        Mob dummy = (Mob) helper.spawn(EntityTypes.HUSK, new Vec3(2.5, 2, 2.5));
        dummy.setNoAi(true);
        var crown = holder.getMainHandItem();
        for (String id : new String[] {CROWN, RETIRED}) {
            var stack = new ItemStack(item(id));
            helper.assertValueEqual(stack.get(DataComponents.ATTRIBUTE_MODIFIERS), MaceItem.createAttributes(), id + " has the mace's damage and speed");
            helper.assertTrue(stack.has(DataComponents.TOOL), id + " has the mace's tool rule");
            helper.assertFalse(stack.isDamageableItem(), id + " never wears out");
        }
        var source = helper.getLevel().damageSources().playerAttack(holder);
        helper.assertValueEqual(item(CROWN).getAttackDamageBonus(dummy, 6f, source), 0f, "no bonus standing still");
        holder.fallDistance = 6.0;
        float bonus = item(CROWN).getAttackDamageBonus(dummy, 6f, source);
        helper.assertTrue(bonus > 0f, "a fall of 6 blocks adds a smash bonus");
        helper.assertValueEqual(bonus, Items.MACE.getAttackDamageBonus(dummy, 6f, source), "the smash bonus is vanilla's");
        helper.assertTrue(crown.getItem().getItemDamageSource(holder) != null, "a smash has a damage source");
        helper.succeed();
    }

    /** The retired trophy has the live one's look and no powers: a sneak right click beside an ally does nothing. */
    @GameTest(maxTicks = 20)
    public void aRetiredCrownMaceIsQuiet(GameTestHelper helper) {
        var holder = player(helper, 1.5, 1.5, RETIRED);
        var ally = player(helper, 4.5, 1.5, null);
        KINGDOMS.put(holder.getUUID(), "Azurius");
        KINGDOMS.put(ally.getUUID(), "Azurius");
        holder.setShiftKeyDown(true);
        item(RETIRED).use(helper.getLevel(), holder, InteractionHand.MAIN_HAND);
        helper.assertFalse(ally.hasEffect(MobEffects.SPEED) || holder.hasEffect(MobEffects.SPEED), "a retired mace called");
        helper.succeed();
    }
}
