package charter.mc;

import charter.config.Knobs;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Charter: organizations, keeps and camps, and land taken by supply-line sieges.
 *
 * <p>The rules live in the {@code :core} module with nothing but the JDK on its
 * classpath. This module observes the world and applies what core decides; a
 * handler here never computes a rule (PLAN.md §2.3).
 *
 * <p>Each milestone adds its own {@code register} call below and nothing else
 * to this file, so parallel work does not collide here.
 */
public final class CharterMod implements ModInitializer {

    public static final String MOD_ID = "charter";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    private static Knobs knobs = new Knobs();

    @Override
    public void onInitialize() {
        Path configDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        knobs = CharterConfig.readOrCreate(configDir, LOG::info, LOG::warn);
        Text.load(configDir, LOG::info, LOG::warn);

        // M7: the store's type names, the live server (load, tick, save), the commands.
        charter.mc.store.Persistence.register();
        CharterServer.register();
        charter.mc.cmd.CharterCommands.register();
        // M8: land, protection and the signals (the Mixins register through charter.mixins.json).
        charter.mc.land.LandMod.register();
        // M9: granary and camp store chests, the screen, the food table.
        charter.mc.granary.Granaries.register();
        // M11: the siege in the world: presence, the fall, plunder, occupation, alerts.
        charter.mc.war.SiegeWorld.register();
        // M12: justice in the world: arrest, cells, sentences, execution, banishment.
        charter.mc.justice.JusticeMod.register();
        // M13: the Chronicle in the world: charter lecterns, the Realm Chronicle, its voice file.
        charter.mc.chronicle.Chronicles.register();
        // The raiders' strongholds and outposts, and their admin commands.
        charter.mc.cmd.Teleports.register();
        charter.mc.npc.NpcWorld.register();
        charter.mc.npc.NpcCommands.register();
        // The Charter book and the founding Nexus.
        charter.mc.book.BookMod.register();
        // Kingdom membership as the permission node race:<kingdom>, for other mods' race items.
        charter.mc.RaceNodes.register();
        // Lords moderate their own citizens (mute, suspend, kick); operators give a Lord an hour of read only Ledger.
        charter.mc.cmd.LordCommands.register();
        charter.mc.moderation.LordModeration.register();
        // Discord: linked accounts, join requests answered from Discord (off until discord.json enables it).
        charter.mc.discord.DiscordBridge.register();
        // Teleport pads: walk onto one in the spawn town to go to your keep, for players who cannot type.
        charter.mc.pad.Pads.register();
        // Terminals: right-click one (a lectern, a keep's Nexus) to open the Charter menu without the book.
        charter.mc.terminal.Terminals.register();
        // The Mercenary Guild: contract boards, and the hook that tells the rules about a kill.
        charter.mc.guild.GuildBoards.register();
        // Mercenary raids: the horn, the pass through protection, the count of what leaves a chest, the locks.
        charter.mc.raid.RaidWorld.register();
        // The outpost season: the flag platforms, the plot gate, the ring, the horn outside the edge, the garrison.
        charter.mc.season.SeasonWorld.register();
        charter.mc.season.HolderNode.register();
        charter.mc.season.FlagDig.register();
        // The bounty board: the kill hook, the survival clock, the Hunter's Compass and /bounty.
        charter.mc.bounty.BountyBoard.register();
        charter.mc.season.WarTable.register();
        charter.mc.season.crown.CrownMaceWorld.register();
        charter.mc.season.battle.BattleWorld.register();
        // The kingdom map for Xaero's maps, sent only to players who run the Charter Maps client mod.
        charter.mc.map.MapSync.register();
        // World hints (one action bar line the first time a mechanic applies), the Primer page and the keep lecterns.
        charter.mc.hints.HintsMod.register();
        // The newcomer shield: on a Hard world, the first hours of play meet mobs at Normal while the Greenhorn's Ribbon is kept.
        NewcomerShield.register();
        // Click mannequins: staff place one at spawn and it runs a command (like /discord) for whoever clicks it.
        charter.mc.mannequin.ClickMannequins.register();
        // Image signs: staff put a web link on a picture in item frames; a click gives it in chat.
        charter.mc.frame.ImageLinks.register();

        LOG.info("Charter initialised (server-side only), time scale {}", knobs.timeScale);
    }

    public static Knobs knobs() {
        return knobs;
    }
}
