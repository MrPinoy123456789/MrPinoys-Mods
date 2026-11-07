package fortune.mc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Fortune Machine blocks, as Charter's terminals: any block an operator registers. Right-click opens the machine.
 * Each one sparkles in colours that cycle round it (coloured dust, plus the end rod sparks Geyser already shows for
 * Charter's pads), so it reads as a slot machine from across the hub. No floating label: display entities break
 * Geyser. Saved in the world's {@code fortune/machines.json} on every change.
 */
final class Machines {

    private static final int SPARK_EVERY = 8;
    private static final int END_ROD_EVERY = 40;
    /** Gold, red, orange, lime, aqua, blue, magenta: the sparkle walks this ring, a step per burst. */
    private static final int[] COLOURS = {0xFFD700, 0xFF3B3B, 0xFF9A1F, 0x7CFF4F, 0x3FE8FF, 0x4F6BFF, 0xE04FFF};
    private static final double SPARK_RANGE = 24;

    private final FortuneService service;
    private final FortuneStore store;

    Machines(FortuneService service, FortuneStore store) {
        this.service = service;
        this.store = store;
    }

    static String dimension(Level level) {
        return level.dimension().identifier().toString();
    }

    boolean isMachine(Level level, BlockPos pos) {
        return find(level, pos).isPresent();
    }

    Optional<FortuneStore.MachineSpot> find(Level level, BlockPos pos) {
        String dim = dimension(level);
        for (FortuneStore.MachineSpot spot : store.machines()) {
            if (spot.at(dim, pos.getX(), pos.getY(), pos.getZ())) return Optional.of(spot);
        }
        return Optional.empty();
    }

    /** False when that block is already a machine. */
    boolean add(Level level, BlockPos pos) {
        if (isMachine(level, pos)) return false;
        store.machines().add(new FortuneStore.MachineSpot(dimension(level), pos.getX(), pos.getY(), pos.getZ()));
        store.saveMachines();
        return true;
    }

    boolean remove(Level level, BlockPos pos) {
        Optional<FortuneStore.MachineSpot> spot = find(level, pos);
        if (spot.isEmpty()) return false;
        store.machines().remove(spot.get());
        store.saveMachines();
        return true;
    }

    List<FortuneStore.MachineSpot> all() {
        return new ArrayList<>(store.machines());
    }

    /**
     * One burst: three motes of neighbouring colours on a slowly turning ring round the block, each burst a step on
     * from the last, and the end rod sparks every couple of seconds.
     */
    static void sparkle(ServerLevel level, FortuneStore.MachineSpot spot, int tick) {
        int step = tick / SPARK_EVERY;
        for (int i = 0; i < 3; i++) {
            int colour = COLOURS[(step + i * 2) % COLOURS.length];
            double angle = (step * 0.7) + i * (Math.PI * 2 / 3);
            double x = spot.x + 0.5 + Math.cos(angle) * 0.7;
            double z = spot.z + 0.5 + Math.sin(angle) * 0.7;
            level.sendParticles(new DustParticleOptions(colour, 1.1f), x, spot.y + 0.6 + (i * 0.25), z, 2, 0.05, 0.1, 0.05, 0);
        }
        if (tick % END_ROD_EVERY == 0) {
            level.sendParticles(ParticleTypes.END_ROD, spot.x + 0.5, spot.y + 1.2, spot.z + 0.5, 3, 0.25, 0.2, 0.25, 0.01);
        }
    }

    void tick(MinecraftServer server) {
        if (server.getTickCount() % SPARK_EVERY != 0 || store.machines().isEmpty()) return;
        for (FortuneStore.MachineSpot spot : store.machines()) {
            Identifier dim = Identifier.tryParse(spot.dimension);
            if (dim == null) continue;
            for (ServerLevel level : server.getAllLevels()) {
                if (!level.dimension().identifier().equals(dim)) continue;
                double x = spot.x + 0.5;
                double y = spot.y + 1.2;
                double z = spot.z + 0.5;
                boolean watched = false;
                for (ServerPlayer p : level.players()) {
                    if (p.distanceToSqr(x, y, z) < SPARK_RANGE * SPARK_RANGE) {
                        watched = true;
                        break;
                    }
                }
                if (watched) sparkle(level, spot, server.getTickCount());
            }
        }
    }
}
