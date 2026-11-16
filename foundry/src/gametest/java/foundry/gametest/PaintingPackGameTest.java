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

    /**
     * The Races of the Realm set (owner, 2026-11-16) repaints 22 vanilla paintings: same id, size and art path, a new title
     * and no author, the new art in the jar's pack at vanilla density. Three show Mojang's own art moved from another
     * painting (Burning Skull, Graham, Pigscene) and keep its title and author. Every other vanilla painting is untouched.
     */
    @GameTest
    public void theRealmSetRepaintsVanillaPaintings(GameTestHelper helper) throws Exception {
        var lookup = helper.getLevel().registryAccess().lookupOrThrow(Registries.PAINTING_VARIANT);
        String[][] repainted = {{"aztec", "The Dryad", "1", "1"}, {"wanderer", "Harvest Watch", "1", "2"}, {"pool", "Siren Shore", "2", "1"},
                {"baroque", "Tide Queen", "2", "2"}, {"changing", "The Arquebus", "4", "2"}, {"pointer", "Dusk Dragon", "4", "4"}};
        int count = 0;
        for (String[] r : repainted) {
            var v = lookup.getOrThrow(ResourceKey.create(Registries.PAINTING_VARIANT, Identifier.parse("minecraft:" + r[0]))).value();
            helper.assertTrue(v.assetId().equals(Identifier.parse("minecraft:" + r[0])), r[0] + " has another art path " + v.assetId());
            helper.assertTrue(v.width() == Integer.parseInt(r[2]) && v.height() == Integer.parseInt(r[3]), r[0] + " changed size");
            helper.assertTrue(v.title().map(t -> t.getString().equals(r[1])).orElse(false), r[0] + " is titled " + v.title());
            helper.assertTrue(v.author().isEmpty(), r[0] + " still names the old author");
        }
        String dir = "assets/minecraft/textures/painting/";
        for (String name : new String[] {"kebab", "aztec", "alban", "meditative", "wanderer", "graham", "prairie_ride", "pool", "courbet",
                "sunset", "baroque", "humble", "match", "bust", "changing", "finding", "lowmist", "passage", "orb", "unpacked",
                "pointer", "pigscene"}) {
            var v = lookup.getOrThrow(ResourceKey.create(Registries.PAINTING_VARIANT, Identifier.parse("minecraft:" + name))).value();
            try (var in = PaintingPackGameTest.class.getClassLoader().getResourceAsStream(dir + name + ".png")) {
                helper.assertTrue(in != null, "no new art for " + name);
                var img = javax.imageio.ImageIO.read(in);
                helper.assertTrue(img.getWidth() == 16 * v.width() && img.getHeight() == 16 * v.height(), name + " art is not 16 pixels a block");
            }
            count++;
        }
        helper.assertValueEqual(count, 22, "repainted paintings");
        String[][] moved = {{"kebab", "burning_skull"}, {"prairie_ride", "graham"}, {"unpacked", "pigscene"}};
        for (String[] m : moved) {
            var v = lookup.getOrThrow(ResourceKey.create(Registries.PAINTING_VARIANT, Identifier.parse("minecraft:" + m[0]))).value();
            var title = v.title().map(t -> t.getContents()).orElse(null);
            helper.assertTrue(title instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                    && tr.getKey().equals("painting.minecraft." + m[1] + ".title") && v.author().isPresent(),
                    m[0] + " should carry " + m[1] + "'s title and author, has " + v.title());
        }
        var sea = lookup.getOrThrow(ResourceKey.create(Registries.PAINTING_VARIANT, Identifier.parse("minecraft:sea"))).value();
        helper.assertTrue(sea.author().isPresent(), "Sea should be vanilla again");
        var bomb = lookup.getOrThrow(ResourceKey.create(Registries.PAINTING_VARIANT, Identifier.parse("minecraft:bomb"))).value();
        helper.assertTrue(bomb.author().isPresent(), "an unrepainted vanilla painting lost its author");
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
