package foundry.mc;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.tags.PaintingVariantTags;
import net.minecraft.world.entity.decoration.painting.PaintingVariant;

/**
 * Bedrock stand-ins for the Kingdoms painting pack (owner, 2026-11-16: the pack "should also work for bedrock"; chose a
 * vanilla stand-in). Bedrock's painting set is fixed and Geyser drops a painting whose Java variant it does not know, so
 * a Bedrock player would see an empty wall. Instead, when a painting is shown to a Bedrock player, a variant from
 * outside the minecraft namespace is swapped for a placeable vanilla one of the same size, picked from its id so the
 * same painting always shows the same stand-in. Java players see the real art. Only the first sight of a painting is
 * changed (its pairing data); a variant changed later by command reaches Bedrock unchanged.
 */
public final class PaintingStandIns {
    private PaintingStandIns() {}

    /** The vanilla variant a Bedrock player sees for this one, or the variant itself when it is vanilla or has no match. */
    public static Holder<PaintingVariant> standIn(Holder<PaintingVariant> variant, HolderLookup.Provider registries) {
        var key = variant.unwrapKey().orElse(null);
        if (key == null || key.identifier().getNamespace().equals("minecraft")) return variant;
        PaintingVariant v = variant.value();
        List<Holder<PaintingVariant>> same = new ArrayList<>();
        registries.lookupOrThrow(Registries.PAINTING_VARIANT).get(PaintingVariantTags.PLACEABLE).ifPresent(tag -> tag.forEach(h -> {
            var k = h.unwrapKey().orElse(null);
            if (k != null && k.identifier().getNamespace().equals("minecraft") && h.value().width() == v.width()
                    && h.value().height() == v.height()) same.add(h);
        }));
        if (same.isEmpty()) return variant;
        same.sort(java.util.Comparator.comparing(h -> h.unwrapKey().orElseThrow().identifier().toString()));
        return same.get(Math.floorMod(key.identifier().toString().hashCode(), same.size()));
    }

    /** The packet with any painting variant swapped for its stand-in; the same packet when nothing changes. */
    @SuppressWarnings("unchecked")
    public static Packet<ClientGamePacketListener> forBedrock(Packet<ClientGamePacketListener> packet, HolderLookup.Provider registries) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            List<Packet<? super ClientGamePacketListener>> parts = new ArrayList<>();
            boolean changed = false;
            for (var part : bundle.subPackets()) {
                var swapped = forBedrock((Packet<ClientGamePacketListener>) part, registries);
                changed |= swapped != part;
                parts.add(swapped);
            }
            return changed ? new ClientboundBundlePacket(parts) : packet;
        }
        if (!(packet instanceof ClientboundSetEntityDataPacket data)) return packet;
        List<SynchedEntityData.DataValue<?>> values = new ArrayList<>(data.packedItems());
        boolean changed = false;
        for (int i = 0; i < values.size(); i++) {
            var value = values.get(i);
            if (value.serializer() != EntityDataSerializers.PAINTING_VARIANT) continue;
            var variant = (Holder<PaintingVariant>) value.value();
            var shown = standIn(variant, registries);
            if (shown != variant) {
                values.set(i, new SynchedEntityData.DataValue<>(value.id(), EntityDataSerializers.PAINTING_VARIANT, shown));
                changed = true;
            }
        }
        return changed ? new ClientboundSetEntityDataPacket(data.id(), values) : packet;
    }
}
