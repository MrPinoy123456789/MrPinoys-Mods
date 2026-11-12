package charter.mc.pad;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Claim;
import charter.mc.CharterMod;
import charter.mc.CharterPerms;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.justice.Jail;
import charter.mc.land.Protection;
import charter.org.MemberRecord;
import charter.org.Organization;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * The gate pads of the Five Gates (Pocket Dungeons decision 2026-11-06). Charter decides who may step through and asks
 * Pocket Dungeons by console command, so neither mod needs the other: on a server without it, a gate is just shut.
 *
 * <p>A FIGHT pad belongs to the land under it. In a kingdom's keep it takes that kingdom's members to their side. At the
 * hub, which is the admin kingdom's land, it signs on mercenaries and Goblins, who belong to no kingdom. A WATCH pad takes
 * anyone to the roof. Operators and the admin kingdom may watch and may not fight.
 */
final class Gates {

    private static final String ARENA = "dungeon admin arena ";

    /** What a pad would do for a player: a line that refuses them, or the command to run. */
    private record Answer(String refusal, String command) {
        static Answer no(String key) {
            return new Answer(Text.get(key), null);
        }
    }

    private Gates() {
    }

    /** Why this player cannot use this pad now, or null. */
    static String refusal(ServerPlayer player, PadBook.Pad pad) {
        return answer(player, pad).refusal();
    }

    /**
     * Runs the pad for this player, asked again because the wait may have changed things. Returns null when they went, a
     * refusal to show, or nothing to show when Pocket Dungeons said no and has told them why itself.
     */
    static String enter(ServerPlayer player, PadBook.Pad pad) {
        Answer answer = answer(player, pad);
        if (answer.refusal() != null) return answer.refusal();
        MinecraftServer server = player.level().getServer();
        try {
            // Pocket Dungeons tells the player itself why it said no: the gates are shut, their side is full.
            return server.getCommands().getDispatcher().execute(answer.command(), server.createCommandSourceStack()) > 0 ? null : "";
        } catch (CommandSyntaxException | RuntimeException e) {
            CharterMod.LOG.warn("Gate pad: '{}' failed: {}", answer.command(), e.getMessage());
            return Text.get("gate.shut");
        }
    }

    private static Answer answer(ServerPlayer player, PadBook.Pad pad) {
        if (!CharterServer.running()) return Answer.no("teleport.not_running");
        CharterRuntime rt = CharterServer.runtime();
        PlayerId id = new PlayerId(player.getUUID());
        // The pads come here without the command gate, and a gate must not be a way out of jail.
        if (Jail.held(id)) return Answer.no("teleport.held");
        MinecraftServer server = player.level().getServer();
        if (server.getCommands().getDispatcher().getRoot().getChild("dungeon") == null) return Answer.no("gate.shut");
        String self = player.getStringUUID();
        if (pad.kind() == PadBook.Kind.WATCH) return new Answer(null, ARENA + "watch " + self);

        Optional<Organization> mine = rt.state.membership(id).map(MemberRecord::org)
                .flatMap(org -> rt.state.org(rt.state.root(org)));
        if (CharterPerms.bypass(player) || mine.map(org -> org.adminKingdom).orElse(false)) return Answer.no("gate.staff");
        Organization land = landUnder(rt, player, pad);
        if (land == null) return Answer.no("gate.shut");
        if (land.adminKingdom) {
            if (mine.isEmpty() && rt.state.season.rosterDeny.contains(id)) return new Answer(charter.mc.cmd.Chat.reason(charter.season.Roster.BENCHED), null);
            return mine.isPresent() ? Answer.no("gate.use_your_keep") : new Answer(null, ARENA + "signon " + self);
        }
        if (mine.isEmpty() || !mine.get().id.equals(land.id)) return Answer.no("gate.not_yours");
        charter.engine.Reason tooNew = charter.season.Roster.refusal(rt.state, rt.knobs, rt.clock.now(), id);
        if (tooNew != null) return new Answer(charter.mc.cmd.Chat.reason(tooNew), null);
        return new Answer(null, ARENA + "enlist " + self + " " + land.name());
    }

    /** The kingdom of the land under the pad. */
    private static Organization landUnder(CharterRuntime rt, ServerPlayer player, PadBook.Pad pad) {
        ServerLevel level = player.level();
        PadBook.Spot spot = pad.spot();
        Claim claim = Protection.claimAt(level, new BlockPos(spot.x(), spot.y(), spot.z()));
        if (claim == null) return null;
        OrgId root = rt.state.root(claim.owner);
        return rt.state.org(root).orElse(null);
    }
}
