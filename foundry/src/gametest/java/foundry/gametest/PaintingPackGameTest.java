package foundry.gametest;

import foundry.mc.PaintingStandIns;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.tags.PaintingVariantTags;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.decoration.painting.PaintingVariant;
import net.minecraft.world.level.block.Blocks;

/**
 * The Kingdoms painting pack (owner, 2026-11-16): 52 painting variants in the normal pool beside every vanilla one, their
 * art in the jar's pack, and a Bedrock player shown a vanilla painting of the same size instead of an empty wall.
 */
public final class PaintingPackGameTest {
    private static final int PAINTINGS = 52;

    private static List<Holder.Reference<PaintingVariant>> ours(GameTestHelper helper) {
        List<Holder.Reference<PaintingVariant>> list = new ArrayList<>();
        helper.getLevel().registryAccess().lookupOrThrow(Registries.PAINTING_VARIANT).listElements()
                .filter(h -> h.key().identifier().getNamespace().equals("kingdoms")).forEach(list::add);
        return list;
    }

    @GameTest
    public void thePaintingsAreInTheNormalPoolWithTheirArt(GameTestHelper helper) throws Exception {
        var paintings = ours(helper);
        helper.assertValueEqual(paintings.size(), PAINTINGS, "kingdoms painting variants");
        for (var h : paintings) {
            var v = h.value();
            helper.assertTrue(v.width() == v.height() && v.width() >= 2 && v.width() <= 4, h.key() + " is " + v.width() + " by " + v.height());
            helper.assertTrue(h.is(PaintingVariantTags.PLACEABLE), h.key() + " is not in the normal pool");
            helper.assertTrue(v.title().isPresent() && !v.title().get().getString().isBlank(), h.key() + " has no title");
            String art = "assets/" + v.assetId().getNamespace() + "/textures/painting/" + v.assetId().getPath() + ".png";
            try (var in = PaintingPackGameTest.class.getClassLoader().getResourceAsStream(art)) {
                helper.assertTrue(in != null, "no art at " + art);
                var img = javax.imageio.ImageIO.read(in);
                helper.assertTrue(img.getWidth() == 16 * v.width() && img.getHeight() == 16 * v.height(),
                        art + " is " + img.getWidth() + " by " + img.getHeight() + ", not 16 pixels a block");
            }
        }
        // vanilla paintings stay in the pool
        var lookup = helper.getLevel().registryAccess().lookupOrThrow(Registries.PAINTING_VARIANT);
        for (String id : new String[] {"minecraft:kebab", "minecraft:pointer", "minecraft:bouquet", "minecraft:dennis"}) {
            helper.assertTrue(lookup.getOrThrow(ResourceKey.create(Registries.PAINTING_VARIANT, Identifier.parse(id))).is(PaintingVariantTags.PLACEABLE),
                    id + " left the pool");
        }
        helper.succeed();
    }

    @GameTest
    public void bedrockPlayersSeeAVanillaPaintingOfTheSameSize(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        for (var h : ours(helper)) {
            var shown = PaintingStandIns.standIn(h, registries);
            var key = shown.unwrapKey().orElseThrow().identifier();
            helper.assertTrue(key.getNamespace().equals("minecraft") && shown.is(PaintingVariantTags.PLACEABLE),
                    h.key() + " stands in as " + key);
            helper.assertTrue(shown.value().width() == h.value().width() && shown.value().height() == h.value().height(),
                    h.key() + " stands in as " + key + " of another size");
            helper.assertTrue(PaintingStandIns.standIn(h, registries) == shown, h.key() + " picks a different stand in each time");
        }
        var kebab = registries.lookupOrThrow(Registries.PAINTING_VARIANT).getOrThrow(ResourceKey.create(Registries.PAINTING_VARIANT, Identifier.parse("minecraft:kebab")));
        helper.assertTrue(PaintingStandIns.standIn(kebab, registries) == kebab, "a vanilla painting was swapped");

        // a placed custom painting, shown to a Bedrock player and to a Java one
        var mine = ours(helper).getFirst();
        helper.setBlock(new BlockPos(1, 2, 2), Blocks.STONE);
        var painting = new Painting(helper.getLevel(), helper.absolutePos(new BlockPos(1, 2, 1)), Direction.NORTH, mine);
        var server = new ServerEntity(helper.getLevel(), painting, net.minecraft.world.entity.UpdateInterval.periodic(painting.getType().updateInterval()), false, new ServerEntity.Synchronizer() {
            @Override public void sendToTrackingPlayers(Packet<? super ClientGamePacketListener> packet) {}
            @Override public void sendToTrackingPlayersAndSelf(Packet<? super ClientGamePacketListener> packet) {}
            @Override public void sendToTrackingPlayersFiltered(Packet<? super ClientGamePacketListener> packet, java.util.function.Predicate<net.minecraft.server.level.ServerPlayer> filter) {}
        });
        var bedrock = helper.makeMockServerPlayerInLevel();
        var java = helper.makeMockServerPlayerInLevel();
        foundry.core.Floodgate.treatAsBedrock(bedrock.getUUID(), true);
        try {
            Holder<?> seenByBedrock = variantSent(server, bedrock), seenByJava = variantSent(server, java);
            helper.assertTrue(seenByJava == mine, "a Java player saw " + seenByJava);
            helper.assertTrue(seenByBedrock == PaintingStandIns.standIn(mine, registries), "a Bedrock player saw " + seenByBedrock);
        } finally {
            foundry.core.Floodgate.treatAsBedrock(bedrock.getUUID(), false);
        }
        helper.succeed();
    }

    /** The painting variant in the pairing data a player is sent, or null. */
    private static Holder<?> variantSent(ServerEntity server, net.minecraft.server.level.ServerPlayer player) {
        List<Packet<?>> sent = new ArrayList<>();
        server.sendPairingData(player, sent::add);
        for (int i = 0; i < sent.size(); i++) {
            if (sent.get(i) instanceof ClientboundBundlePacket bundle) bundle.subPackets().forEach(sent::add);
            if (sent.get(i) instanceof ClientboundSetEntityDataPacket data) {
                for (var value : data.packedItems()) {
                    if (value.serializer() == EntityDataSerializers.PAINTING_VARIANT) return (Holder<?>) value.value();
                }
            }
        }
        return null;
    }
}
