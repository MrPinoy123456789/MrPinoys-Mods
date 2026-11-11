package charter.mc.land;

import charter.id.ChunkKey;
import charter.id.CoreId;
import charter.land.Core;
import charter.land.LandGraph;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * A keep's core chunk follows its Nexus (owner, 2026-11-11, "Move only the core"): when the lodestone is moved or set
 * down inside its own keep, the core chunk becomes the Nexus's chunk and the old one an ordinary keep chunk. The
 * 13x13 plot, its middle ({@code Core.center}), every claim, the hops and the borders stay where they are.
 */
public final class KeepCore {

    private KeepCore() {
    }

    /** The Nexus of {@code keepId} now stands at {@code pos}: the core chunk moves there if it is one of the keep's. */
    public static boolean follow(CharterRuntime rt, Level level, CoreId keepId, BlockPos pos) {
        Core keep = rt.state.core(keepId).orElse(null);
        if (keep == null || !keep.isKeep()) return false;
        ChunkKey chunk = Placement.chunkOf(level, pos);
        ChunkKey old = new LandGraph(rt.state, rt.knobs).moveCoreChunk(keep, chunk);
        if (old == null) return false;
        rt.claims.refresh(old);
        rt.claims.refresh(chunk);
        rt.save();
        CharterMod.LOG.info("[Keep] {}'s core chunk moved from {},{} to {},{} with its Nexus",
                rt.describe.org(keep.owner), old.x(), old.z(), chunk.x(), chunk.z());
        return true;
    }

    /** A keep whose Nexus stands in its plot but outside its core chunk (from before the core followed the Nexus). */
    public record Stray(Core keep, ChunkKey core, ChunkKey nexus) {
    }

    public static List<Stray> strays(CharterRuntime rt) {
        List<Stray> out = new ArrayList<>();
        Fixtures fixtures = Fixtures.of(rt.state);
        for (Core keep : rt.state.cores()) {
            if (!keep.isKeep()) continue;
            Fixtures.Fixture nexus = fixtures.first(keep.id, Fixtures.Kind.NEXUS);
            if (nexus == null) continue;
            ChunkKey at = new ChunkKey(nexus.dimension(), nexus.x() >> 4, nexus.z() >> 4);
            ChunkKey core = LandGraph.coreChunk(rt.state, keep);
            if (at.equals(core)) continue;
            boolean inPlot = rt.state.claimAt(at).map(c -> keep.id.equals(c.core()) && c.fixed()).orElse(false);
            if (inPlot) out.add(new Stray(keep, core, at));
        }
        return out;
    }

    /** Moves every stray keep's core chunk to its Nexus. Returns how many moved. */
    public static int fixStrays(CharterRuntime rt) {
        int n = 0;
        for (Stray s : strays(rt)) {
            ChunkKey old = new LandGraph(rt.state, rt.knobs).moveCoreChunk(s.keep(), s.nexus());
            if (old == null) continue;
            rt.claims.refresh(old);
            rt.claims.refresh(s.nexus());
            n++;
        }
        if (n > 0) rt.save();
        return n;
    }
}
