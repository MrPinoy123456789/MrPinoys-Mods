package charter.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Every tuning value in DESIGN.md §24 and PLAN.md §9, with its default.
 *
 * <p>Plain public fields so the fabric side can fill it from
 * {@code config/charter/charter.json} without the rules model knowing about
 * JSON: a key missing from the file keeps the default written here.
 *
 * <p>Siege-time values (marked S) are scaled by {@link #timeScale}; wall-time
 * values (governance) are not. Knobs for features outside the first build
 * (settling, dormancy, imposed vassalage, indenture, war goals) are present so
 * the file does not change shape later; they do nothing yet.
 */
public final class Knobs {

    /** The two sets of values: {@link #shipped()} is for balance, {@link #test()} makes every timer short to test faster. */
    public static final String SHIPPED = "shipped";
    public static final String TEST = "test";

    /**
     * Which set the values started from. The config file names it; the loader starts from that set and then applies
     * whatever else the file says, so a key in the file always wins.
     */
    public String profile = SHIPPED;

    /** The balance values: what a real server runs on. */
    public static Knobs shipped() {
        return new Knobs();
    }

    /**
     * The shipped values, with the raiders' expiry and a few slow governance clocks (settling, join requests, breaking
     * away, the founding cooldown) short, so a feature can be tried in minutes. Siege time, a trip's wait, votes,
     * presence, the raiders' waves and crumble and the absent Lord's clock stay as shipped, since they are the part of the
     * balance a test must not change. Not for a real server.
     */
    public static Knobs test() {
        Knobs k = new Knobs();
        k.profile = TEST;
        k.npcExpireDays = 1;
        k.settleDays = 0;
        k.joinRequestDays = 1;
        k.breakawayHours = 1;
        k.foundSecedeCooldownDays = 0;
        // The shipped set has these off (owner, 2026-11-09); a test server wants the tools and open founding.
        k.devTools = true;
        k.playerFounding = true;
        k.keepClaims = true;
        return k;
    }

    /** The values of the named set; an unknown name is the shipped set. */
    public static Knobs forProfile(String name) {
        return TEST.equals(name) ? test() : shipped();
    }

    // ---- time ----
    /** Compresses every siege, spoilage, raising, grace and carry-in timer. */
    public double timeScale = 1.0;
    public List<String> claimDimensions = new ArrayList<>(List.of("minecraft:overworld"));
    /**
     * What a player under a throne challenge's item lock keeps (Thrones): an item id, a {@code #tag}, or an id ending
     * in {@code *} for a prefix. Armour being worn, food and Charter's bound items are always kept. Everything else is
     * set aside until the challenge ends. Shields are not on the owner's list; add {@code minecraft:shield} and the
     * Foundry wards here to keep them.
     */
    public List<String> throneKeepItems = new ArrayList<>(List.of(
            "#minecraft:swords", "#minecraft:axes", "#minecraft:spears", "#minecraft:arrows",
            "minecraft:bow", "minecraft:crossbow", "minecraft:trident", "minecraft:mace",
            "kingdoms:aurelia_oathblade_*", "kingdoms:azrak_pick_*", "kingdoms:azurius_trident_*", "kingdoms:goblin_snaghook_*", "kingdoms:skarn_harpoon_*", "kingdoms:drakari_claws_*",
            "kingdoms:everdelle_wand_*", "kingdoms:faeloria_staff_*", "kingdoms:arquebus", "kingdoms:brace_pike",
            "kingdoms:emberfall_bow", "kingdoms:glimmerlance", "kingdoms:gravewarden", "kingdoms:guardbreaker",
            "kingdoms:gutting_knife", "kingdoms:quake_maul", "kingdoms:rimeedge", "kingdoms:sticky_shiv",
            "kingdoms:stormlatch", "kingdoms:sunburst_arbalest", "kingdoms:thornglaive", "kingdoms:tide_net",
            "kingdoms:tidebreaker", "kingdoms:windbreak"));

    // ---- land and prices ----
    /** What a keep costs, in Marks (about 2048: five days of a ten member kingdom's Mint tax). Paid by the treasury through the payment port. */
    public int keepPriceMarks = 2048;
    /** Diamonds a founder carries and gives up to found a kingdom with the Charter book's Nexus (items, not a treasury). */
    public int keepPriceDiamonds = 64;
    public int keepCapacityClaims = 40;
    public int keepRangeHops = 8;
    public int campCapacityClaims = 4;
    public int campRangeHops = 2;
    public int claimsPerActiveMember = 6;
    /**
     * Whether a member who is not a Lord may leave their kingdom on their own (and start a breakaway). Owner, 2026-11-11:
     * off, so only a Lord leaves alone and everyone else is released by their Lord or staff. On brings the old way back.
     */
    public boolean membersCanLeave = false;
    /** Hours a member waits to ask to leave again after a Lord kept them (AskToLeave). Owner, 2026-11-12. */
    public int leaveRequestCooldownHours = 24;
    /** Whether players may send /tpa and /tpahere requests (owner, 2026-11-12). Off: the commands refuse. */
    public boolean tpaEnabled = true;
    /** Seconds a /tpa or /tpahere request waits for an answer before it lapses. */
    public int tpaRequestSeconds = 60;
    /**
     * Whether Charter keeps each kingdom's Lord in a LuckPerms group (owner, 2026-11-13), so Lord perks are granted to
     * the group. Off by default: create the group first, then turn this on. Turned off, Charter takes back out
     * everyone it put in. Nothing happens without LuckPerms.
     */
    public boolean lordGroupMirror = false;
    /** The LuckPerms group the Lords are kept in. Letters, digits, underscore and dash only. */
    public String lordGroupName = "lord";
    /**
     * Whether a player with no kingdom may choose to become a mercenary (owner, 2026-11-12: "temporarily (add a toggle)
     * remove the option to become a mercenary as we don't have the server population to justify them yet"). On is the
     * old way. Off: no new mercenaries, by choice or by leaving a kingdom; those who are mercenaries already stay so
     * until staff move them into a kingdom. Staff can still make one. A kingdomless race (the Shel'dorian, the Goblins)
     * can still be picked, as a guest waiting for a kingdom, not a mercenary (owner, "Let them be guests").
     */
    public boolean mercenaryChoiceEnabled = true;
    /**
     * Whether only a kingdom's Lords and staff may expel a member. Owner, 2026-11-11: on, so other offices and ranks with
     * the manage members power no longer can. Off brings the old way back.
     */
    public boolean expelLordsOnly = true;
    /** Claims a kingdom may buy with Renown in all (RenownLand). Owner's number (2026-11-11): 64, four buys of 16. */
    public int renownLandMaxClaims = 64;
    /** Claims in one Renown land buy, for the step form of the hook ({@code renown land grant <kingdom> <step>}). */
    public int renownLandClaimsPerStep = 16;
    public int keepGapChunks = 4;
    /** Chunks a keep's plot reaches from its core chunk each way: 1 is 3 by 3, 4 is 9 by 9. */
    public int keepRadiusChunks = 1;
    /** Whether players may found kingdoms and keeps themselves. Off (the default): only operators set kingdoms, through the admin commands. */
    public boolean playerFounding = false;
    /**
     * Whether the playtest and debugging commands exist: fast-forwarding time, backdating members, raising a camp at
     * once, hand-made kingdoms, a Nexus to hand out, notes, the supply and granary tools, and /charter page. Off by default;
     * the test profile turns it on.
     */
    public boolean devTools = false;
    /** Whether land can be claimed beside a keep. Off (the default): a keep is its plot and extra land comes only from outposts. */
    public boolean keepClaims = false;
    /**
     * Claims every player kingdom may place beside its keep for free while {@code keepClaims} is off (owner,
     * 2026-11-13), on top of land bought with Renown and apart from it. Admin, race only and NPC kingdoms get none.
     */
    public int freeKeepClaims = 1;
    /** Whether the game may generate structures (dungeons, villages) that overlap land a keep or outpost holds. Off keeps them out. */
    public boolean structuresInKingdoms = false;
    /** Blocks around a Nether portal, in the Nether, where players cannot hurt each other or wreck the portal. 0 is off. */
    public int netherPortalSafeRadius = 0;
    /** Seconds a player hit by or hitting another player stays in combat (no teleports, a body if they log out). 0 is off. */
    public int combatTagSeconds = 0;
    /** Seconds the body of a player who logged out in combat stands and can be killed for its loot. */
    public int combatBodySeconds = 30;

    // ---- capture (docs/2026-11-10-capture-and-cells.md, owner picks 2026-11-11) ----
    /** A kill that could end in a cell downs the player instead: hit to finish, sneak and hit to capture. Off by default. */
    public boolean captureEnabled = false;
    /** Seconds a downed player sits before bleeding out, a death credited to whoever downed them. */
    public int downSeconds = 30;
    /** Blocks a carried prisoner may be from the captor before being pulled back. */
    public int captureLeashBlocks = 5;
    /** Blocks past which a carried prisoner is put beside the captor at once. */
    public int captureSnapBlocks = 16;
    /** Minutes the captor has to walk the prisoner into a cell before they go free. */
    public int captureCarryMinutes = 10;
    /** Minutes of the sentence a delivery gives; a judge can change it within the confinement limits. */
    public int captureSentenceMinutes = 60;
    /**
     * Staff capture (owner, 2026-11-12): a member of an admin kingdom downs anyone with a killing blow, in any kingdom or
     * none and with no war, and a sneaking hit jails them at once in one of the admin kingdom's cells, with no carry.
     * Never where PvP is off (spawn, a portal zone). A staff down nobody jails gets up; nobody dies by it. The cooldown
     * and the weekly total do not stop staff, as with {@code admin imprison}; the sentence still counts toward the week.
     */
    public boolean captureStaffAnyone = true;
    /** Minutes of the sentence a staff capture gives; a judge or staff can change it later. */
    public int captureStaffSentenceMinutes = 60;
    /** Prisoners one cell takes from captures. */
    public int cellCapacity = 2;
    /** Blocks from one of the kingdom's keeps that a cell outside the keep may be. 0 keeps cells inside keeps only. */
    public int cellRangeBlocks = 512;
    /** Days a mercenary named a fugitive by a kingdom stays wanted by it. */
    public int fugitiveDays = 3;

    // ---- food (S) ----
    public double drainPerMouthPerHour = 10;
    public int minMouthsPerKeep = 3;
    public double storageLimitHours = 84;
    public double spoilagePerDayPreserved = 0.02;
    public double spoilagePerDayCooked = 0.10;
    public double spoilagePerDayFresh = 0.30;
    public double spoilagePerDayPastLimit = 0.50;
    public int granaryMaxChests = 8;

    // ---- one of each, and teleports (protected keeps, K3) ----
    /** Seconds a teleport waits, cancelled by moving or taking damage. */
    public int teleportWarmupSeconds = 5;
    /** Seconds before the same player may teleport again. */
    public int teleportCooldownSeconds = 30;
    /**
     * Dimensions /home, /keep, /outpost, /spawn and /hub work in. A journey needs both ends on this list, so it may cross
     * between them; anywhere else (another mod's dimension) cannot be left or reached this way.
     */
    public List<String> teleportDimensions = new ArrayList<>(List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"));
    /**
     * The Frontier (owner, 2026-11-21): a second overworld that resets every two weeks, PvP on as in the wild. Its
     * dimension id, such as {@code lostrealm:frontier}; empty means there is none and everything behaves as before. Only
     * {@code /frontier} goes in; every other journey may leave it for a dimension on {@link #teleportDimensions}. No
     * land, build area, capture or portal there.
     */
    public String frontierDimension = "";
    /** How far from the Frontier's centre {@code /frontier} lands a player, in blocks; its world border caps it too. */
    public int frontierRadius = 3000;

    /** Whether this dimension id is the Frontier. */
    public boolean frontier(String dimension) {
        return frontierDimension != null && !frontierDimension.isBlank() && frontierDimension.equals(dimension);
    }
    /** Food taken from an outpost's supply by each /outpost. */
    public int outpostTeleportFood = 1;
    /** Members a sub-faction needs before it may place an outpost. */
    public int outpostMinMembers = 2;
    /** Marks the first outpost of a nation holds as its deposit; each outpost held already adds the step. */
    public int outpostDepositMarks = 256;
    public int outpostDepositStepMarks = 128;
    /** Whether teleport pads show a ring of sparks to players nearby. */
    public boolean padParticles = true;
    /** Whether a pad chimes when a player steps on it and a pad trip makes a sound on arrival. */
    public boolean padSounds = true;
    /** Whether Charter terminals (blocks that open the Charter menu when right-clicked) show a few quiet sparks. */
    public boolean terminalCues = true;
    /** Whether founding or moving a keep puts a lectern terminal beside its Nexus. */
    public boolean keepTerminals = true;
    /**
     * Whether players who run the Charter Maps client mod are sent the kingdom map (held land, keeps, outposts) for
     * Xaero's World Map and Minimap. Players without the mod, and Bedrock players, are never sent anything either way.
     */
    public boolean mapSyncEnabled = true;
    /** Whether map markers (supply drops, {@code /charter admin mapmarker}) go out with the kingdom map. */
    public boolean mapSyncMarkers = true;
    /** Minutes a lifted Nexus lodestone may be carried before it goes back to where it stood. */
    public int nexusLiftMinutes = 10;
    /** Seconds a lifted Nexus waits for its carrier to come back after logging out before it goes back (0: at once). */
    public int nexusLiftLogoutSeconds = 0;

    // ---- keep upkeep (wall days; the granary is the upkeep) ----
    /** Days a full granary lasts. It drains by an even share each hour and nothing else changes the drain. */
    public int keepUpkeepDays = 14;
    /**
     * Effects a race gives the people who have it, by race node path (the kingdom's name lower case, as in race:azrak) to
     * effect ids. These are the race traits that used to come from the race trinkets: Merfolk (Azurius) breathe water and
     * swim like dolphins, Dwarves (Azrak) mine faster, the Fae (Faeloria) see in the dark. The Humans (Aurelia) have no
     * effect: their passive is better trade deals, which Foundry gives them (race_traits.json trade_discount), and the
     * Fairies (Everdelle) glide, which Foundry gives them too. An entry may start "water:" (only while in water),
     * "swim:" (only while swimming, arms paddling) or "under:" (only while the head is under water) and end "#" and an
     * amplifier. The Merfolk's Dolphin's Grace is swim only, so walking on the sea floor is land speed, not dolphin
     * speed, and they see in the dark under water.
     */
    public java.util.Map<String, List<String>> racePassives = new java.util.LinkedHashMap<>(java.util.Map.of(
            "azurius", List.of("minecraft:water_breathing", "swim:minecraft:dolphins_grace", "under:minecraft:night_vision"),
            "azrak", List.of("minecraft:haste"),
            "faeloria", List.of("minecraft:night_vision")));
    /**
     * Races whose people keep everything when they die: nothing drops and the inventory and experience come back on
     * respawn. Race node paths (the kingdom's name lower case, anything but letters and digits an underscore, as in
     * race:mossbeard_s_muddle). Empty: no race has it.
     */
    public java.util.List<String> racesKeepInventory = new java.util.ArrayList<>(java.util.List.of("mossbeard_s_muddle"));
    // ---- race combat passives (always on, kept mild; see docs/RACES.md) ----
    /** Master switch for the race combat passives below. Off: no race gets any of them. */
    public boolean raceCombat = true;
    /** Dwarf (Azrak) Bedrock Stance: knockback resistance, 0 to 1, while the player sneaks. */
    public double dwarfSneakKnockbackResist = 0.4;
    /** Merfolk (Azurius) Tidewrath: extra melee attack damage while the player is in water. */
    public double merfolkWaterDamageBonus = 1.5;
    /** Human (Aurelia) Rally: extra melee attack damage for each nearby member of the same kingdom. */
    public double humanRallyPerAlly = 0.5;
    /** Rally counts at most this many allies. */
    public int humanRallyMaxAllies = 3;
    /** Rally counts allies within this many blocks. */
    public double humanRallyRadius = 8;
    /** Fae (Faeloria) Glamour: hostile mobs farther than this many blocks lose their target. */
    public double faeGlamourRange = 6;
    /** Glamour stops this many ticks after the Fae last attacked, so a Fae who fights is seen. */
    public int faeGlamourGraceTicks = 200;
    /** Fairy (Everdelle) Featherlight: the chance, 0 to 1, to dodge one melee hit. Fairies also take no fall damage. */
    public double fairyDodgeChance = 0.08;
    // ---- goblins ----
    /** Goblin Cornered: extra melee attack damage for each recent attacker. 0.5 is Rally's own number, so neither out-hits the other. */
    public double goblinCorneredPerAttacker = 0.5;
    /** Cornered counts at most this many attackers. 3 caps it at +1.5, Rally's cap, half of Strength I. */
    public int goblinCorneredMaxAttackers = 3;
    /** Cornered remembers a hit this many ticks. 200 is 10 s: long enough to last a scrap, too short to carry into the next one. */
    public int goblinCorneredWindowTicks = 200;
    // ---- newcomer shield ----
    /**
     * Newcomer shield: for this many hours of play (the vanilla play time statistic) a player on a Hard world meets
     * the personal parts of Hard at Normal: mob damage, starvation, poison and wither times, zombie reinforcements and
     * phantom group size. They carry a Greenhorn's Ribbon; losing it ends the shield early, for good. Everything else
     * stays Hard. 0 turns the shield off. See {@link NewcomerShieldRule}.
     */
    public int newcomerShieldHours = 10;
    /**
     * Only players first seen at or after this moment (epoch milliseconds) are newcomers. Players already on the server
     * before it play full Hard. Default 2026-11-08 03:13 UTC, when the shield went live on the kingdom server (owner,
     * 2026-11-08: "Only new joiners"). 0 shields everyone under {@link #newcomerShieldHours}.
     */
    public long newcomerShieldSince = 1794107580000L;
    /**
     * Whether members of the same kingdom can hurt each other: by hand, with arrows, tridents and other projectiles,
     * with lit TNT and through tamed pets. Off: those hits do nothing. A player can still hurt themselves.
     */
    public boolean kingdomFriendlyFire = false;
    /**
     * Whether a player riding something that is being carried (by a carry mod, which switches the carried entity's
     * physics off) is set down at once, and a carried player sheds anyone riding on them. Stops the endless climb from
     * mounting a carried horse. Off: Charter does not interfere.
     */
    public boolean carryGuard = true;
    /** Whether players are told on the action bar when they cross into a kingdom, an outpost, held land or the wild. */
    public boolean entryMessages = true;
    /**
     * The colour of the [tag] before a player's name, by the kingdom's name in lower case, "mercenary" for mercenaries,
     * and "neutral" for others with a race and no kingdom (silver when missing). A kingdom with no entry gets no tag. Hex colours.
     */
    public java.util.Map<String, String> tagColors = new java.util.LinkedHashMap<>(java.util.Map.of(
            "everdelle", "#FF69B4", "azurius", "#89CFF0", "faeloria", "#A020F0",
            "azrak", "#FFD700", "aurelia", "#FF6A1A", "mercenary", "#8A0303",
            "mossbeard's muddle", "#388E3C"));
    /**
     * A shorter word for the [tag] than the kingdom's name, by the same lower case key as {@code tagColors}. A kingdom with
     * no entry shows its own name. The kingdom keeps its name everywhere else.
     */
    public java.util.Map<String, String> tagLabels = new java.util.LinkedHashMap<>(java.util.Map.of("mossbeard's muddle", "Moss"));
    /**
     * Whether a member's rank shows after their kingdom's tag, "[Faeloria] Queen Heather", over the head, in the tab
     * list and in chat. Only a kingdom whose Lord has edited its ranks shows them; until then the tag is as before.
     */
    public boolean showRankTags = true;
    /** Whether the rank also shows before a name in chat. Off: chat shows the kingdom tag only, the name tag keeps the rank. */
    public boolean rankInChat = true;
    /**
     * Whether a keep's members may build, break and use things in its core chunk like anywhere else in the keep. The Nexus
     * and the lectern stay protected either way (only the Lord lifts them). Off: the core chunk needs the power to place cores.
     */
    public boolean coreChunkMembersBuild = true;
    /** Whether a keep turns away players who are not its members, not at war with it and not operators. */
    public boolean closedKeeps = false;
    /**
     * Whether a player kingdom's outposts and its farm and road land turn away outsiders (owner, 2026-11-23). The same
     * rule as {@link #closedKeeps} for who may enter: members, guests with a live pass, those at war with the kingdom,
     * raiders on a raid of it, operators and admin kingdom members. Keeps follow {@link #closedKeeps} alone; admin and
     * NPC kingdoms' land is never covered. Off: anyone walks onto that land, as before.
     */
    public boolean outpostNoEntry = true;
    /**
     * Drops keep protection on every player kingdom's land (owner, 2026-11-27, for wars). The keep gate opens every
     * player kingdom's keep and land to outsiders, so {@link #closedKeeps} and {@link #outpostNoEntry} do not shut them
     * out there. Outsiders build, break, farm and use doors, levers and the like, as a guest holding every right but
     * chests. They never open, break, hurt or empty anything that holds items (containers, lecterns, decor shelves, item
     * frames, armour stands, chest carts, chested or saddled animals), never place TNT, rails, pistons, hoppers or
     * dispensers, and never touch a keep's core fixtures; a core chunk stays as {@link #coreChunkMembersBuild} says. On
     * that land nothing without an allowed player behind it hurts an item holder, frames never pop off, and dispensers,
     * droppers and crafters do not fire. Fire and explosions on blocks stay members only. Spawn, admin and NPC kingdom
     * land is untouched. Also flipped by {@code /charter admin protection on|off} until the next reload or restart. Off:
     * protection as before.
     */
    public boolean dropKeepProtection = false;

    /**
     * Whether a creeper's blast breaks blocks (owner, 2026-11-27: creepers still explode and hurt players but break no
     * blocks, anywhere). Off: no creeper, charged or not, breaks a block in any dimension or on any land; the damage and
     * knockback to players and mobs stay as vanilla. On: vanilla, under mobGriefing and land protection as before.
     */
    public boolean creeperBlockDamage = false;
    /**
     * Whether members of an admin kingdom (any rank) have the operator pass ({@code charter.bypass}) and may build, break
     * and use things on any kingdom's claims, so they can do admin work. Membership only, never standing on its land;
     * removal ends it at once. Off: only operators and permission holders have the pass, as before.
     */
    public boolean adminKingdomBypass = true;
    /**
     * Whether members of an admin kingdom (any rank) take no damage at all. Only {@code /kill} and falling out of the
     * world get through. Membership only, never standing on its land; removal ends it at once.
     */
    public boolean adminKingdomGodmode = true;
    /**
     * Whether only players holding {@code charter.locatorbar} (operators by default) see other players on the locator bar.
     * Everyone else still shows on an admin's bar. Only matters while the {@code locator_bar} game rule is on. Off: the
     * game rule alone decides, for everyone.
     */
    public boolean locatorBarAdminsOnly = true;
    /**
     * Xaero's fair play (owner, 2026-11-09): on joining, every player is sent Xaero's own system message code that turns
     * off its cave mode and entity radar, so nobody spots players through walls. Formatting codes only, so a player
     * without Xaero's maps sees nothing. Off: nothing is sent.
     */
    public boolean xaeroFairPlay = false;
    /** With {@code xaeroFairPlay} on, Xaero's cave mode still works in the Nether (its own code for that). */
    public boolean xaeroFairPlayNetherCaves = false;
    /**
     * A player with no kingdom and no race (neither a member nor a mercenary) may only look around: they cannot break,
     * place, use or attack anything, in the wild as well. Operators are exempt. They open the Charter book to choose.
     */
    public boolean requireAffiliation = true;
    /**
     * With requireAffiliation on, a player whose request to join a kingdom is pending may still break, place, use and
     * eat outside held land and outside spawn, so a small kingdom whose Lords are asleep does not strand them in spawn
     * for hours. Held land and spawn keep refusing them. Off keeps the applicant a drifter until a Lord says yes.
     */
    public boolean applicantsActInWild = true;
    /**
     * Bedrock players (through Floodgate) get the book as native forms with button icons. Off sends them the same
     * dialogs a Java player sees, translated by Geyser. A switch in case a Floodgate update breaks the forms.
     */
    public boolean bedrockNativeForms = true;
    /** Operators are given an Admin Book (the operators' menu as an item) when they join or respawn without one. */
    public boolean opsGetAdminBook = true;
    /** Whether every player sees a glowing line along nearby claim borders (every kind of claim) without holding anything. */
    public boolean keepBorderGlow = false;
    /**
     * Extra effects only for Bedrock players, by race node path. Bedrock has no Dolphin's Grace, so the Merfolk get
     * Speed II while they swim instead, with no icon and no particles. An entry is an effect id, optionally after
     * "water:" (only while the player is in water) or "swim:" (only while swimming) and before "#" and an amplifier:
     * {@code swim:minecraft:speed#1}.
     */
    public java.util.Map<String, List<String>> racePassivesBedrock = new java.util.LinkedHashMap<>(java.util.Map.of(
            "azurius", List.of("swim:minecraft:speed#1")));
    /** Whether a kingdom's deciders may change its form of government (Lordship, council, Commune). Off: only operators can. */
    public boolean leadersChangeGovernance = true;
    /** Whether anyone may be put into an office, or a new office made, by the people who hold power. Off: only operators, and the members' elections. */
    public boolean leadersAppointOffices = true;
    /** Whether a keep eats from its granary and lapses when it runs dry. Off: keeps need no food, and only outposts keep a store. */
    public boolean keepGranary = true;
    /** Days of food left at which every member is warned, largest first. */
    public int[] keepWarnDays = {7, 3, 1};
    /**
     * Whether explosions (TNT, creepers, fireballs, withers, end crystals, beds and respawn anchors, wind charges, any
     * modded source) may break or ignite blocks on claimed land: keeps, outposts and every other claim, whether or not the
     * claim is protected at the time. Off: no explosion changes a claimed block, the owner's own included. The wild is
     * unchanged, and so is the damage an explosion does to entities.
     */
    public boolean explosionsInKingdoms = false;
    /**
     * Whether fire may spread and burn blocks on claimed land: keeps, outposts and every other claim, whether or not the
     * claim is protected at the time and whoever lit the fire. Off: a fire on a claim burns where it stands and goes out;
     * it lights no block beside it and eats none, the owner's own fire included. Campfires, a fireplace on netherrack and a
     * member's flint and steel still work. On: fire spreads inside one owner's land as it does in the wild, never across a
     * border into another owner's. Either way only a member (or an attacker at the outpost a war names) can set fire on
     * protected land; fireballs, lightning and flaming arrows with no permitted player behind them light nothing there.
     */
    public boolean fireInKingdoms = false;

    // ---- the spawn: an admin kingdom's land ----
    /** Master switch for {@link #spawnRules}. Off: an admin kingdom's land is protected like any other kingdom's. */
    public boolean spawnRulesEnabled = true;
    /** What is switched off on an admin kingdom's land for everyone but operators. */
    public SpawnRuleSet spawnRules = new SpawnRuleSet();

    // ---- camps (S) ----
    public double campBurnPerHour = 30;
    public double campBurnCutOffPerHour = 60;

    // ---- presence ----
    public int presenceAfkMinutes = 5;
    /** How long a member must have belonged before they count as present in a war: three days when shipped. */
    public int presenceMinMemberSeconds = 259_200;
    public int teleportDetectBlocks = 16;

    // ---- siege timers (S) ----
    public double campRaisingHours = 2;
    /** Days after a war ends, by capture or lapse, before the same two nations may fight again. */
    public int truceDays = 3;
    public int bannerMoveCooldownMinutes = 30;
    public int orphanGraceMinutes = 30;
    /** The longest a treaty may grant access to a keep (BasisCaps). */
    public int occupationCapDays = 7;

    // ---- governance (wall time) ----
    public int settleDays = 3;
    public int absentLordDays = 7;
    public int voteEligibilityDays = 3;
    public int voteDurationHours = 48;
    // ---- NPC strongholds (wall time) ----
    /** Most strongholds (NPC keeps) standing at once. */
    public int npcMaxStrongholds = 4;
    /** Most outposts (NPC camps) standing at once. */
    public int npcMaxOutposts = 4;
    /** Real minutes between waves, and before a fallen or expired site is replaced elsewhere. */
    public int npcWaveMinutes = 5;
    /** Real seconds after a wave is wiped out before the next spawns, instead of waiting out the interval. */
    public int npcWaveAfterClearSeconds = 30;
    /** A site nobody fought for this many real days is cleaned up and replaced. */
    public int npcExpireDays = 10;
    /** Server ticks between the layers of a falling site's crumble, from the top down. */
    public int npcCrumbleTicksPerLayer = 4;
    /** A new site stands at least this many chunks from any player claim and any online player. */
    public int npcPlayerClearChunks = 8;
    /** Tiers by distance from the world spawn, in chunks: near is below the first, middle below the second, else far. */
    public int npcNearChunks = 40;
    public int npcMiddleChunks = 120;
    /** Granary share at spawn, near, middle, far. */
    public double[] npcGranaryShare = {0.30, 0.50, 0.70};
    /** Raiders a stronghold may have alive at once, near, middle, far, and an outpost. */
    public int[] npcPoolByTier = {3, 5, 8};
    public int[] npcOutpostPool = {1, 2, 3};
    /** Raiders a site can still spawn, over its whole life, near, middle, far. Each raider costs one. */
    public int[] npcSupplyStronghold = {24, 48, 96};
    public int[] npcSupplyOutpost = {6, 9, 12};
    /** Marks a stronghold's treasury starts with, near, middle, far. The share set by npcPlunderShare is plundered when it falls. */
    public int[] npcTreasuryMarks = {528, 1056, 2112};
    /** The share of a fallen stronghold's treasury the winner takes, 0 to 1. The rest stays with the dissolved site. */
    public double npcPlunderShare = 1.0;
    /** How long a faction that voted to break away has to place its Nexus, and a group has to gather, before it lapses. */
    public int breakawayHours = 24;
    /** How long a request to join a faction waits for an answer before it lapses. */
    public int joinRequestDays = 7;
    /** Most seats an office may have. */
    public int maxSeats = 7;
    /** How long a vote among the seats of a council stays open. */
    public int seatVoteHours = 24;
    public int activeWindowDays = 14;
    public int foundSecedeCooldownDays = 7;
    /** How long a mercenary waits before taking a different race. */
    public int mercChangeDays = 7;
    public int dormancyDays = 30;
    /**
     * What a Lordship's Lord may spend in one action without a vote, in Marks. Negative means no limit, which is the
     * default for now; the dial stays here for when a limit is wanted. Read when a Lordship is founded, so a kingdom keeps the
     * limit it was founded with.
     */
    public int lordSpendLimitMarks = -1;
    public int orgNameMaxLength = 32;

    // ---- justice and contracts ----
    public int confinementMinMinutes = 60;
    public int confinementMaxHours = 24;
    /** The longest an executed player waits to respawn: 24 hours (owner, 2026-11-09; it was 60 minutes). */
    public int executionRespawnDelayMaxMinutes = 24 * 60;
    public int banishmentMaxHours = 24;
    /** The longest a Lord may mute one of their own citizens. */
    public int lordMuteMaxMinutes = 60;
    /** The longest a Lord may suspend one of their own citizens from the kingdom's land. */
    public int lordSuspendMaxHours = 12;
    public int weeklyPunishmentCapHours = 24;
    public int sameFactionSamePlayerCooldownDays = 3;
    public int custodyFineCapMarks = 512;
    /** Marks a kingdom pays, for each hour of a sentence still to run, to buy one of its own members out of it (at most custodyFineCapMarks). */
    public int bailMarksPerHour = 32;
    public int custodyLapseMinutes = 5;
    public int imposedVassalageCapDays = 14;
    public boolean scaleSentencesWithTimeScale = false;
    public boolean labourTerms = false;
    public int indentureCapDays = 7;
    /** Wars a nation may hold at once. */
    public int warGoalsPerWar = 2;
    /** Hours of siege time between a declaration and the first moment capture may begin. */
    public int warGoalNoticeHours = 12;
    /** Hours of war immunity a Renown purchase gives (WarImmunity). Owner's number (2026-11-11): 48. */
    public int immunityHours = 48;
    /** Days before a kingdom may buy war immunity again, counted from when the last one ended. Owner's number: 14. */
    public int immunityCooldownDays = 14;
    /** Hours after a war or beef war is declared on a kingdom in which it may not buy war immunity. Owner's number: 24. */
    public int immunityRecentDeclareHours = 24;
    /** Hours of siege time a goal lasts from its declaration before it lapses. */
    public int warGoalHours = 48;
    /** Minutes the attackers must hold an outpost's chunk, with no defender anywhere in the outpost, to capture it. */
    public int outpostCaptureMinutes = 10;
    /**
     * Percent of the target outpost's deposit the attackers stake when they declare a war. They get it back if they
     * capture the outpost or the target is lost some other way; they forfeit it to the defenders if the war lapses.
     * Owner's number (2026-11-04): half, so a war nobody turns up for costs real coin. Tune with {@code outpostDepositMarks}.
     */
    public int warStakePercent = 50;
    /**
     * Members of the attacking nation who must be standing in the outpost's chunk for the capture clock to run.
     * Owner's number (2026-11-04): 1, because it is the easiest rule to explain. The audit proposed 2 so one player
     * cannot take an outpost alone. This is the number most likely to need changing for balance after the first real
     * war; watch who wins and how many were present before raising it.
     */
    public int warMinAttackers = 1;
    /**
     * Hours of siege time in which unattended capture progress halves (unattended means fewer than
     * {@code warMinAttackers} attackers present). Owner's number (2026-11-04): one hour, so three minutes a day over
     * several days never adds up to a capture.
     */
    public double warDecayHalfLifeHours = 1.0;
    /** Minutes after a capture in which only the captors may plant an outpost in that chunk. */
    public int outpostWinnerWindowMinutes = 30;
    /** Days a new keep's empty granary cannot lapse it. */
    public int keepNewGraceDays = 14;

    // ---- signals, logging, ticking ----
    public int smokeColumnRangeBlocks = 256;
    public int offlineMessagesKept = 20;
    public boolean siegeLog = true;
    public int siegeLogRetentionDays = 30;
    public int simStepTicks = 100;

    // ---- world hints (docs/2026-11-04-world-hints-and-primer-tab.md) ----
    /**
     * The block id of a wild lodestone (Pocket Dungeons' entrance), for the hint that says what one is when a player
     * first comes near. Blank turns that hint off. A keep's own Nexus lodestone is never counted, whatever the id.
     */
    public String wildLodestoneBlock = "";
    /**
     * The item id of a Gold Sovereign coin (Charter Currency's), for the hint that says what one is when a treasury first
     * pays a player, and for noticing the first one spent. Blank turns that hint off.
     */
    public String sovereignItem = "";

    // ---- the Chronicle in the world (M13) ----
    /** Whether books also tell admin events, with the clerk's voice (PLAN.md section 3). Off keeps test scenarios out of the story. */
    public boolean chronicleShowAdmin = false;
    /**
     * Whether lecterns in a keep's core chunk, and Realm Chronicle lecterns, hold the Chronicle as a written book that
     * comes back when taken. Off (owner, 2026-11-13: the lectern books are annoying): no lectern is filled, and the
     * Chronicle books Charter put on lecterns are taken off. The Chronicle is still read from the Charter menu,
     * {@code /charter chronicle} and the Discord feed.
     */
    public boolean chronicleLecterns = false;
    /**
     * Whether an old Primer lectern's book (Foundry's {@code foundry_primer_lectern} tag) still hands out race Primers
     * when right-clicked. Off (owner, 2026-11-13): a right-click takes that book off the lectern and hands nothing.
     */
    public boolean primerLecternBooks = false;
    /**
     * Whether the told Chronicle is also appended to {@code <world>/charter/chronicle-feed.jsonl}, one JSON object per
     * happening, for whoever drafts the Discord Chronicle (docs/2026-11-04-chronicle-design.md 5.1). Admin and quiet
     * entries never reach it.
     */
    public boolean chronicleFeed = true;

    // ---- the Mercenary Guild (docs/2026-11-05-mercenary-guild-phase-1.md); amounts in Marks, 64 to the Sovereign ----
    /** Off until an operator opens the Guild. Off stops new contracts and payment for results; refunds and cancels still run. */
    public boolean guildEnabled = false;
    /**
     * The most one contract may hold: 64 Sovereigns, two keeps' worth. The Lord's own limit defaults to none
     * ({@link #lordSpendLimitMarks}), so this is the real ceiling on what one post can lock up.
     */
    public long guildMaxContractMarks = 4096;
    /**
     * The most one mercenary can earn in a day: 32 Sovereigns, one keep's worth. Limits what a Lord can move to an alt in
     * a day, and a share may not exceed it, so a big contract has to be split across real mercenaries.
     */
    public long guildMaxEarnPerDayMarks = 2048;
    /** Hours a player must be known to the server and a mercenary before they may sign, so an alt made for the job waits. */
    public int guildMinMercHours = 72;
    /** Days after leaving a kingdom before a player may take that kingdom's contracts, so a Lord cannot pay a friend who stepped out. */
    public int guildFormerMemberDays = 14;
    /** The longest term: a war's whole length ({@link #warGoalHours}), since a contract ends with its war anyway. */
    public int guildMaxTermHours = 48;
    /** Mercenaries on one contract. */
    public int guildMaxSlots = 8;
    /** Contracts one kingdom may have open at once, so a treasury cannot be parked in escrow. */
    public int guildMaxOpenContractsPerKingdom = 3;
    /** Contracts one mercenary may work at once. */
    public int guildActiveContractsPerMerc = 1;
    /** Minutes before the same victim counts again, for any mercenary. Stops spawn kill farming. */
    public int guildKillCooldownMinutes = 30;
    /** Percent of a share one counted kill pays: 20 is five kills for the whole share. */
    public int guildKillSharePercent = 20;
    /** Percent of a share one counted outpost cap pays the mercenaries of an outpost contract in the plot: 25 is four caps. */
    public int guildOutpostCapSharePercent = 25;
    /**
     * Percent of {@link #outpostCaptureMinutes} a mercenary must have stood in the banner chunk for the capture to count
     * for them. Half, so someone who walks in at the end is paid nothing.
     */
    public int guildCapturePresencePercent = 50;
    /** Honour for each contract honoured (a share paid in full). */
    public int guildHonourPerContract = 1;
    /**
     * Percent kept when a contract is cancelled. 0 for now: only results may pay a mercenary, so a fee could only destroy
     * coin, and that is the owner's call (design note, decision 2). Unfilled slots come back at once either way.
     */
    public int guildCancelFeePercent = 0;

    // ---- mercenary raids (docs/2026-11-07-mercenary-raids-study.md, the Raid Horn); amounts in Marks ----
    /** Off until an operator opens raiding. Off stops new raids; a raid already running plays out. */
    public boolean raidEnabled = false;
    /** Minutes between the horn and the first chest. 0: the raid starts with the horn and the alert goes out at once. */
    public int raidNoticeMinutes = 0;
    /** Minutes the raider may take and break once the raid has started. Still on the land when it runs out, the loot is dropped. */
    public int raidWindowMinutes = 15;
    /** True lets a raider break blocks in the window (never a container, lectern, banner or the Nexus; nothing drops). False: open containers only. */
    public boolean raidBreakBlocks = false;
    /** Most item stacks one raid may take, counted as they leave the chest by kind and stack size (one chest row). */
    public int raidMaxSlots = 9;
    /** Most coin and gold one raid may take, in Marks: 30 Sovereigns, three ingots. Gold counts as a Mint would strike it. */
    public long raidMaxCoinMarks = 1920;
    /** Most power items one raid may take: diamonds, netherite, enchanted books, totems, maces, heavy cores. */
    public int raidMaxPowerItems = 4;
    /** The Writ: what a raider stakes at the horn, 10 Sovereigns. Back on a clean escape, to the kingdom otherwise. */
    public long raidWritMarks = 640;
    /** Hours a kingdom cannot be raided after a raid that took something. */
    public int raidShieldHours = 72;
    /** Hours after a raid that took nothing, so a friendly horn cannot buy a long shield. */
    public int raidEmptyShieldHours = 24;
    /** Days before the same raider may raid the same kingdom again. */
    public int raidSameTargetDays = 7;
    /** Hours between any two raids by the same raider. */
    public int raidPerRaiderHours = 24;
    /** Days a new keep is safe from raids, counted from when its Nexus went down. */
    public int raidNewKeepGraceDays = 14;
    /** Hours a player must be known and a mercenary before they may raid (the Guild's rule, {@link #guildMinMercHours}). */
    public int raidMinMercHours = 72;
    /** Days after leaving a kingdom before a player may raid it. */
    public int raidFormerMemberDays = 14;
    /** Honour a raider gains (or loses, below 0) when a raid ends any way but a clean escape. Undecided, so 0. */
    public int raidHonourOnCapture = 0;

    // ---- the outpost season (docs/2026-11-08-outpost-season-design.md, build spec); wall time, amounts as named ----
    /** Off until an operator opens the season system. Off changes nothing; on, a season still needs /charter admin season start. */
    public boolean seasonEnabled = false;
    /** Outposts standing at once, drawn from the operators' spots each day. */
    public int seasonOutposts = 5;

    // ---- King of the Hill (charter.season.hill.Hill; owner, 2026-11-14 event) ----
    /** Minutes a hill runs to the bell, when staff give none. */
    public int hillMinutes = 30;
    /** Most minutes of overtime after the bell; at the end most time wins. */
    public int hillOvertimeMinutes = 15;
    /** Blocks from the hill's flag (plus 6) within which the flag's dig speed applies. */
    public int hillNearBlocks = 12;
    /**
     * Seconds to break the hill's flag, whatever the player holds (owner, 2026-11-16: 3). Outposts keep
     * {@code seasonFlagBreakSeconds}. 0 lets the flag break as any banner does.
     */
    public double hillFlagBreakSeconds = 3;
    /** Blocks from the flag within which players see the hill's bar. */
    public int hillAreaBlocks = 96;

    // ---- Juggernaut (charter.season.juggernaut.Juggernaut; owner, 2026-11-19) ----
    /** Minutes a Juggernaut round runs to the bell once the host is first killed, when staff give none. */
    public int juggernautMinutes = 20;
    /** Most minutes of overtime after the bell; at the end most time wins. */
    public int juggernautOvertimeMinutes = 10;
    /** Max health added to the Juggernaut (20 is ten more hearts). */
    public double juggernautExtraHealth = 20;
    /** Melee damage added to the Juggernaut, as a share (0.5 is half again). */
    public double juggernautDamageBonus = 0.5;
    /** Size added to the Juggernaut, as a share of their size (0.25 is a quarter bigger), on top of a race's own size. */
    public double juggernautScale = 0.25;
    /** Reach on players and mobs added to the Juggernaut, as a share (0.2 is a fifth more), for the bigger body. Block reach stays. */
    public double juggernautReachBonus = 0.2;
    // ---- Friendly PvP build areas (charter.mc.land.FriendlyAreas; owner, 2026-11-26) ----
    /** Seconds a player knocked out in a Friendly PvP area stays frozen. 0 lets them straight back up. */
    public int friendlyDownSeconds = 10;
    /** Chunks from an outpost's flag chunk to its plot edge: 1 makes a 3 by 3 plot. */
    public int seasonPlotRadius = 1;
    /** Days a season runs; it ends at the daily count on or after this. */
    public int seasonDays = 28;
    /** UTC hour of the daily count and reshuffle. */
    public int seasonCountHourUtc = 21;
    /** Hours between garrisons waking after the reshuffle: one outpost wakes each time. 0 wakes them all at once. */
    public int seasonWaveHours = 4;
    /** Minutes of Herald warning before an outpost wakes. */
    public int seasonWakeWarnMinutes = 30;
    /** Blocks a spot must keep from any keep's core chunk, and from every other spot. */
    public int seasonSpotKeepGapBlocks = 300;
    public int seasonSpotGapBlocks = 400;
    /** Seconds a side must stand in the ring round the flag, unhurt by a player, to cap it. */
    public int outpostCapSeconds = 10;
    /** Blocks from the flag that count as the ring, and that nobody may build or break in. */
    public int outpostRingBlocks = 3;
    public int outpostBuildLockBlocks = 6;
    /** Minutes a capped flag turns before it is the capturer's. It pauses with no capturer in the plot. */
    public int outpostTurnMinutes = 3;
    /** Minutes from the horn to the gate opening, and how long the gate then stays open. */
    public int outpostAssaultNoticeMinutes = 10;
    public int outpostAssaultWindowMinutes = 10;
    /** Minutes nobody may horn an outpost after an assault on it closes. */
    public int outpostHornLockMinutes = 60;
    /** Minutes before the daily count with no horn: the notice plus thirty. */
    public int outpostQuietMinutesBeforeCount = 40;
    /** What blowing the horn stakes, in Sovereigns: back on any cap, to the defenders otherwise. */
    public int outpostHornStakeSovereigns = 10;
    /**
     * Warning by who is home (owner, 2026-11-12): a horn blown with fewer than {@link #outpostAssaultHomeDefenders}
     * defenders online gives {@link #outpostAssaultNoticeAwayMinutes} of notice instead, and the gate opens
     * {@code outpostAssaultNoticeMinutes} after enough of them come online.
     */
    public int outpostAssaultNoticeAwayMinutes = 90;
    public int outpostAssaultHomeDefenders = 2;
    /** Horns each kingdom may blow per day, reset at the daily count; one that takes the outpost comes back. 0 is no limit. */
    public int outpostHornsPerDay = 3;
    /** Most season points a kingdom may get from war effort in one season. */
    public int seasonEffortPointsCap = 6;
    /** Chunks outside the plot edge the horn may be blown from. */
    public int outpostHornReachChunks = 2;
    /** Sovereigns an outpost pays its holder's treasury per hour held, accrued by the minute. */
    public int outpostHourlySovereigns = 20;
    /** Valor a successful cap pays each player of the capturing side in the plot; half for a neutral outpost. */
    public int outpostCapValor = 10;
    /** Most cap Valor one player earns in a day. */
    public int outpostCapValorDaily = 30;
    /** A held cap pays Valor only if the loser held it this long and the capturers have not taken it from them within the hours. */
    public int outpostCapMinHeldMinutes = 60;
    public int outpostRetakeLockHours = 6;
    /** Kingdoms at the bottom of the season table that get full Valor on neutral caps. */
    public int seasonUnderdogs = 2;
    /** Season points for the day's places by hours held, first place first. */
    public int[] seasonPlacePoints = {5, 3, 2, 1, 0};
    /** Season prizes by place, first place first. */
    public int[] seasonRenown = {1000, 500, 250};
    public int[] seasonCoinSovereigns = {5000, 2500, 1000};
    public int[] seasonMemberValor = {100, 50, 25};
    /** Counted caps a member needs in the season to share the member Valor. */
    public int seasonMemberMinCaps = 3;
    /**
     * Console commands that pay Valor and Renown (Charter Currency). {player}, {kingdom}, {amount} and {source} are filled
     * in; {source} is outpost_cap for a cap and season_place_1 to 3 for the season prizes, each an earn source in earn.json.
     */
    public String seasonValorCommand = "chartercurrency earn {player} {source} {amount}";
    public String seasonRenownCommand = "chartercurrency renown add \"{kingdom}\" {amount}";
    /**
     * True (the default): breaking an outpost's flag takes it, and the flag stands again at once in the capturers' own
     * banner. A held flag breaks only for an enemy whose gate is open. False: the older rule, standing in the ring round
     * the flag for {@code outpostCapSeconds} and the turn.
     */
    public boolean outpostCaptureByBreak = true;
    /**
     * Blocks round the flag paved in stone bricks and cleared of anything to hide behind. 0 (the default) places only the
     * banner and touches nothing else, so a flag can stand in a ruin or a village without harm. 4 was the first build's pad.
     */
    public int seasonFlagPadBlocks = 0;
    /**
     * Seconds breaking an outpost's flag takes, the same with any tool or a bare fist (owner, 2026-11-09): between
     * cobblestone and obsidian with a good pick. 0 leaves the banner's own vanilla time (almost instant).
     */
    public double seasonFlagBreakSeconds = 5;
    /**
     * Seconds a side must hold an outpost after breaking its flag (owner, 2026-11-09, a battleground node): the break
     * starts a capture that counts only while that side has players in the plot, and the flag hangs grey until it ends.
     * The holders break the grey flag to snap it back; another side breaks it to start again for itself. 0 takes the
     * outpost at the break, the first rule.
     */
    public int seasonBreakHoldSeconds = 60;

    /**
     * The Crown Mace (owner, 2026-11-09): a season won mints one for the winner's ruler, kept on its holder, never
     * dropped, handed on and recalled by the ruler, retired as a trophy when the next season ends. Off mints none and
     * leaves maces already made as they are.
     */
    public boolean crownMaceEnabled = false;
    /** The Foundry item a live Crown Mace is made of. Missing from the registry, the mace stays owed and is logged. */
    public String crownMaceItem = "kingdoms:crown_mace";
    /** The Foundry item a retired Crown Mace becomes: the same look, no powers. */
    public String crownMaceRetiredItem = "kingdoms:crown_mace_retired";
    /** How long a war hour lasts when an operator starts one without saying (owner, 2026-11-09). */
    public int battleMinutes = 60;
    /** Valor to every member who stood on the field during a war hour (source battle_fought), the losers too (Pay the Turnout). */
    public int battleValorFought = 10;
    /** Valor on top to the winning kingdom's members who stood on the field (source battle_won). */
    public int battleValorWon = 10;
    /**
     * Pay the Turnout (owner, 2026-11-10), for outpost assaults: Valor to every player of either side who stood in the
     * plot at least {@code turnoutMinSeconds} after the gate opened (source battle_fought), and more to the side that won
     * (source battle_won): the attackers if they took it, the defenders if they kept it. The cap Valor stays on top.
     */
    public int assaultValorFought = 10;
    public int assaultValorWon = 10;
    public int turnoutMinSeconds = 120;
    /**
     * Renown to each kingdom that turned up to a war hour or an assault: so much per member who counts, at most the cap,
     * and more for a win. A member counts after {@code turnoutMemberDays} in the kingdom; mercenaries never do. Nothing at
     * all is paid unless both sides turned up.
     */
    public int turnoutRenownEach = 5;
    public int turnoutRenownCap = 50;
    public int turnoutRenownWon = 25;
    /** No longer read: the war roster's {@link #warMemberDays} decides. Kept so an old charter.json still loads. */
    public int turnoutMemberDays = 7;
    /**
     * The console command for turnout Renown: earned Renown in Charter Currency, so it counts on /renown top. {kingdom},
     * {amount} and {source} are filled in. Empty pays it through {@code seasonRenownCommand} instead.
     */
    public String turnoutRenownCommand = "chartercurrency renown earn \"{kingdom}\" {amount} {source}";
    /**
     * The battlefield's edge glows (the kingdom border's line) while a war hour or a beef war holds it. True shows it
     * all the time.
     */
    public boolean battleBorderIdle = false;
    /** Seconds after a hit from another player in which /battle will not carry you away. */
    public int battleCombatSeconds = 10;

    // ---- the war week (owner, 2026-11-10; see WarWeek) ----
    /**
     * The war week. Off changes nothing. On: Monday to Thursday the outpost game, Friday the outpost finale, Saturday
     * declared kingdom wars, Sunday a rest from war rewards. Times are local to {@code scheduleZone}.
     */
    public boolean weekScheduleEnabled = false;
    public String scheduleZone = "America/Los_Angeles";
    /** With the week on, the daily count follows this local time instead of {@code seasonCountHourUtc}. */
    public String seasonCountLocal = "13:00";
    /**
     * The outpost game: horns, captures, the day's hours and the hourly coin run only from the start to the end. The
     * count at the start reshuffles (with {@code seasonDailyNeutral}); the one at the end scores but keeps the outposts
     * for the finale. Outside it and the finale, the outposts stand still and their holders keep them.
     */
    public String outpostWeekStart = "MON 13:00";
    public String outpostWeekEnd = "FRI 13:00";
    /** The finale: one evening of faster, dearer horns, scored on the hours held in it and on who holds what at the bell. */
    public String finaleWindow = "FRI 15:00-20:00";
    /** Minutes before the finale that the Chronicle calls it. */
    public int finaleWarnMinutes = 30;
    public int finaleHornStakeSovereigns = 20;
    public int finaleAssaultNoticeMinutes = 5;
    public int finaleHornLockMinutes = 20;
    /** Season points for the finale's places by hours held in the window, first place first: double a day. */
    public int[] finalePlacePoints = {10, 6, 4, 2, 0};
    /** Season points for each outpost a kingdom holds at the bell. */
    public int finaleBellPoints = 2;
    /** Sovereigns paid once to the holder's treasury for each outpost held at the bell. */
    public int finaleBellSovereigns = 100;
    /** Earned Renown to the night's top three by finale points (source finale_place_N). */
    public int[] finaleRenown = {100, 50, 25};
    /** Saturday's window: a declared war's capture clock runs only in it, and a war still open when it closes lapses. */
    public String warWindow = "SAT 12:00-20:00";
    /** When wars may be declared: the 12 hours' notice ends before Saturday's window. */
    public String warDeclareFrom = "THU 00:00";
    public String warDeclareTo = "SAT 00:00";
    /**
     * Saturday beef wars (owner, 2026-11-10): one kingdom declares on another (Thursday to Friday, {@code warDeclareFrom}
     * to {@code warDeclareTo}) for one of these Saturday slots; the defender accepts or backs down. Both stake the same
     * from their treasury, and the last kingdom standing on the war hour field takes the pot.
     */
    public String[] beefSlots = {"SAT 12:00", "SAT 13:30", "SAT 15:00", "SAT 18:30"};
    public int beefStakeSovereigns = 5000;
    /** Backing down (or not answering in time) pays the attacker this percent of the stake, from what the treasury holds. */
    public int beefBackDownPercent = 10;
    public int beefMusterMinutes = 10;
    public int beefFightMinutes = 30;
    /** Mercenaries who may fight on each side. */
    public int beefMercsPerSide = 2;
    /** No longer read: the war roster's {@link #warMemberDays} decides. Kept so an old charter.json still loads. */
    public int beefMemberDays = 7;
    /**
     * The war roster (owner, 2026-11-12): days a member must have been in their kingdom before they fight for it, in
     * the war hour, beef wars and throne challenges, outposts, wars and the Five Gates. A new kingdom is also safe from
     * horns and declarations for this long. Moves inside one kingdom never reset it. 0 turns the rule off.
     */
    public int warMemberDays = 7;
    /** Earned Renown to the winner, which counts on /renown top. */
    public int beefRenown = 100;
    public int beefTruceDays = 3;
    /** Minutes before a fight that both kingdoms are told. */
    public int[] beefWarnMinutes = {15, 5};

    // ---- the duel arena (owner, 2026-11-14): one pit, two gates, a coin stake ----
    /** Whether the duel arena runs: sneak and right-click a gate to take red or blue. Off: the gates are plain gates. */
    public boolean duelsEnabled = true;
    /** Minutes a duel may last; then it is a draw and the stakes go back. */
    public int duelMinutes = 5;
    /**
     * Whether a won friendly (no coin, no terms) also gets a #stakes post, just its result and id (owner, 2026-11-16:
     * "add an option to post friendlies"). Off posts as before. It marks duels fought while it is on; old ones are never
     * posted after. Draws are never posted; back downs are posted either way.
     */
    public boolean duelPostFriendlies = false;
    /**
     * Seconds a duellist whose connection dropped mid fight has to rejoin (owner, 2026-11-15: "grace to rejoin"). The
     * fight pauses meanwhile. Once per player per duel; 0 turns the grace off, so a drop is a loss at once.
     */
    public int duelRejoinSeconds = 30;
    /**
     * MineSkin API key for click mannequin skins given as a MineSkin link (owner, 2026-11-27). Blank sends none (MineSkin
     * lists the key as optional for reading a skin); set one from account.mineskin.org if reads are refused or rate limited.
     */
    public String mineskinApiKey = "";
    /** The dimension the arena stands in. */
    public String duelDimension = "minecraft:overworld";
    /** The pit, as two corners {x1, y1, z1, x2, y2, z2}: duellists who leave it lose, anyone else in it during a duel is walked out. */
    public int[] duelPit = {33, 64, 193, 47, 90, 207};
    /** The red gate (sneak and right-click it to fight as red) and the block red stands on at the start. */
    public int[] duelRedGate = {40, 65, 193};
    public int[] duelRedStart = {40, 64, 196};
    /** The blue gate and the block blue stands on at the start. */
    public int[] duelBlueGate = {40, 65, 207};
    public int[] duelBlueStart = {40, 64, 204};
    /** Days an operator may start a war hour without forcing it. */
    public String[] battleDays = {"SAT"};
    /** The day of rest: no bounty claims, posts or clocks, no war rewards. Normal PvP stays. */
    public String restDay = "SUN";

    /**
     * No nether portal links into an outpost plot while a season runs (review 2026-11-08, finding 5). A trip from the
     * Nether never builds a frame in a plot or within 16 blocks of one, and never comes out of a portal already standing
     * inside one; with nowhere else to go, the trip does not happen. False lets portals work as in vanilla.
     */
    public boolean seasonNoPortalsInPlots = true;
    /**
     * Guards a neutral outpost's garrison has in all (owner, 2026-11-09: "they seem infinite"). At most eight stand at
     * once; each one killed counts down, and none spawns once it reaches 0. It fills again only when the outpost goes
     * neutral anew: a reshuffle, a wake, or a neutral capture that gave up. 0 means no garrison at all.
     */
    public int seasonGarrisonTotal = 12;
    /** Whether a season's start turns the kingdoms' planted outposts into spots. False keeps the pool to the operators' spots. */
    public boolean seasonConvertPlanted = true;
    /**
     * True: the daily count puts every outpost back neutral on a fresh spot (the first build). False (the default, owner
     * 2026-11-09): the count still scores and pays the day, but every outpost stays where it stands with its holder.
     */
    public boolean seasonDailyNeutral = false;
    /**
     * A permission node Charter grants live to every member of a kingdom that holds a season outpost (sub-factions
     * included) and to its contracted mercenaries, while the flag is theirs and not turning. Empty grants nothing. A
     * permissions mod's own grant of the node still works beside it.
     */
    public String seasonHolderNode = "kingdoms:war_drum";

    // ---- the bounty board (docs/2026-11-08-bounty-system.md); amounts in Marks, 64 to the Sovereign ----
    /** Off until an operator opens the board. Off stops posts, claims and the survival clock; refunds and expiry still run. */
    public boolean bountyEnabled = false;
    /** The largest bounty on a player, and the most one claim takes from them, as a percent of their own bank. */
    public int bountyCapPercent = 25;
    /** The smallest bounty: 1 Sovereign. */
    public long bountyMinMarks = 64;
    /** Percent of a bounty the poster pays on top as a fee. It goes to nobody. */
    public int bountyFeePercent = 10;
    /** Minutes the target must spend online, active and outside the spawn safe zone to survive and keep half. */
    public int bountySurviveMinutes = 180;
    /** Days a bounty stays up before it runs out and the poster gets it back. */
    public int bountyWindowDays = 7;
    /** Days after a claim before anyone may post on that player again, so nobody is bankrupted by bounty after bounty. */
    public int bountyCooldownDays = 3;
    /** Hours the server must have known a player before they can carry a bounty, so a newcomer is not hunted on day one. */
    public int bountyMinKnownHours = 48;
    /** The Hunter's Compass points at the middle of the square of this many blocks the target stands in. */
    public int bountyCompassGridBlocks = 128;

    /** Dimensions of this namespace are never a teleport's start or end, even when listed: Pocket Dungeons runs must be left its own way. */
    public static final String NO_TELEPORT_NAMESPACE = "pocketdungeons:";

    /** Whether a teleport may go from one dimension to the other: both on the list, neither a Pocket Dungeons one. */
    public static boolean teleportAllowed(List<String> dimensions, String from, String to) {
        if (dimensions == null || from == null || to == null) return false;
        if (from.startsWith(NO_TELEPORT_NAMESPACE) || to.startsWith(NO_TELEPORT_NAMESPACE)) return false;
        return dimensions.contains(from) && dimensions.contains(to);
    }

    /**
     * As {@link #teleportAllowed(List, String, String)}, with the Frontier: no journey ends there (only {@code /frontier}
     * goes in, by its own path), and any journey may leave it for a listed dimension.
     */
    public static boolean teleportAllowed(List<String> dimensions, String frontier, String from, String to) {
        boolean on = frontier != null && !frontier.isBlank();
        if (on && frontier.equals(to)) return false;
        if (on && frontier.equals(from)) return dimensions != null && to != null && !to.startsWith(NO_TELEPORT_NAMESPACE) && dimensions.contains(to);
        return teleportAllowed(dimensions, from, to);
    }

    /**
     * Problems that would make the rules misbehave, one plain sentence each. An
     * empty list means the knobs are usable. The fabric side logs these and falls
     * back to defaults rather than running with a broken value.
     */
    public List<String> problems() {
        List<String> out = new ArrayList<>();
        if (!(timeScale > 0)) out.add("timeScale must be above 0.");
        if (claimDimensions == null || claimDimensions.isEmpty()) out.add("claimDimensions must name at least one dimension.");
        if (teleportDimensions == null || teleportDimensions.isEmpty()) out.add("teleportDimensions must name at least one dimension.");
        if (frontierRadius < 64) out.add("frontierRadius must be at least 64.");
        if (frontier("minecraft:overworld")) out.add("frontierDimension cannot be the overworld.");
        if (minMouthsPerKeep < 1) out.add("minMouthsPerKeep must be at least 1.");
        if (!(storageLimitHours > 0)) out.add("storageLimitHours must be above 0.");
        if (!(drainPerMouthPerHour > 0)) out.add("drainPerMouthPerHour must be above 0.");
        if (granaryMaxChests < 1) out.add("granaryMaxChests must be at least 1.");
        if (confinementMinMinutes > confinementMaxHours * 60) out.add("confinementMinMinutes is longer than confinementMaxHours.");
        if (simStepTicks < 1) out.add("simStepTicks must be at least 1.");
        if (voteDurationHours < 1) out.add("voteDurationHours must be at least 1.");
        if (keepRadiusChunks < 1) out.add("keepRadiusChunks must be at least 1.");
        if (spawnRules == null) out.add("spawnRules must be a section of rules, not null.");
        if (nexusLiftMinutes < 1) out.add("nexusLiftMinutes must be at least 1.");
        if (nexusLiftLogoutSeconds < 0) out.add("nexusLiftLogoutSeconds must not be negative.");
        if (guildCancelFeePercent < 0 || guildCancelFeePercent > 100) out.add("guildCancelFeePercent must be 0 to 100.");
        if (guildKillSharePercent < 1) out.add("guildKillSharePercent must be at least 1.");
        if (guildOutpostCapSharePercent < 1) out.add("guildOutpostCapSharePercent must be at least 1.");
        if (guildCapturePresencePercent < 1 || guildCapturePresencePercent > 100) out.add("guildCapturePresencePercent must be 1 to 100.");
        if (guildActiveContractsPerMerc < 1) out.add("guildActiveContractsPerMerc must be at least 1.");
        if (downSeconds < 1) out.add("downSeconds must be at least 1.");
        if (captureLeashBlocks < 2) out.add("captureLeashBlocks must be at least 2.");
        if (captureStaffSentenceMinutes < 1) out.add("captureStaffSentenceMinutes must be at least 1.");
        if (duelMinutes < 1) out.add("duelMinutes must be at least 1.");
        if (duelRejoinSeconds < 0 || duelRejoinSeconds > 300) out.add("duelRejoinSeconds must be 0 to 300.");
        if (duelPit == null || duelPit.length != 6) out.add("duelPit must be six numbers: x1, y1, z1, x2, y2, z2.");
        for (int[] spot : new int[][] {duelRedGate, duelRedStart, duelBlueGate, duelBlueStart}) {
            if (spot == null || spot.length != 3) out.add("duelRedGate, duelRedStart, duelBlueGate and duelBlueStart must each be three numbers: x, y, z.");
        }
        if (duelPit != null && duelPit.length == 6) {
            // A start outside the pit would lose the duel the moment it began (audit 2026-11-15, 6). A player stands one
            // block above the start block, so that block must be in the pit too.
            if (!inDuelPit(duelRedStart, 1)) out.add("duelRedStart must be inside duelPit, with the block above it.");
            if (!inDuelPit(duelBlueStart, 1)) out.add("duelBlueStart must be inside duelPit, with the block above it.");
        }
        if (captureSnapBlocks <= captureLeashBlocks) out.add("captureSnapBlocks must be more than captureLeashBlocks.");
        if (captureCarryMinutes < 1) out.add("captureCarryMinutes must be at least 1.");
        if (captureSentenceMinutes < 1) out.add("captureSentenceMinutes must be at least 1.");
        if (cellCapacity < 1) out.add("cellCapacity must be at least 1.");
        if (cellRangeBlocks < 0) out.add("cellRangeBlocks cannot be negative.");
        if (fugitiveDays < 1) out.add("fugitiveDays must be at least 1.");
        if (raidNoticeMinutes < 0) out.add("raidNoticeMinutes cannot be negative.");
        if (raidWindowMinutes < 1) out.add("raidWindowMinutes must be at least 1.");
        if (raidMaxSlots < 0 || raidMaxCoinMarks < 0 || raidMaxPowerItems < 0) out.add("raid caps cannot be negative.");
        if (raidWritMarks < 0) out.add("raidWritMarks cannot be negative.");
        if (raidShieldHours < 0 || raidEmptyShieldHours < 0 || raidSameTargetDays < 0 || raidPerRaiderHours < 0
                || raidNewKeepGraceDays < 0 || raidMinMercHours < 0 || raidFormerMemberDays < 0) out.add("raid cooldowns cannot be negative.");
        if (seasonOutposts < 1) out.add("seasonOutposts must be at least 1.");
        if (seasonFlagPadBlocks < 0 || seasonFlagPadBlocks > 8) out.add("seasonFlagPadBlocks must be 0 to 8.");
        if (!(seasonFlagBreakSeconds >= 0) || seasonFlagBreakSeconds > 600) out.add("seasonFlagBreakSeconds must be 0 to 600.");
        if (!(hillFlagBreakSeconds >= 0) || hillFlagBreakSeconds > 600) out.add("hillFlagBreakSeconds must be 0 to 600.");
        if (seasonBreakHoldSeconds < 0 || seasonBreakHoldSeconds > 3600) out.add("seasonBreakHoldSeconds must be 0 to 3600.");
        if (seasonGarrisonTotal < 0 || seasonGarrisonTotal > 1000) out.add("seasonGarrisonTotal must be 0 to 1000.");
        if (seasonHolderNode == null || !seasonHolderNode.isEmpty() && !seasonHolderNode.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            out.add("seasonHolderNode must be empty or a node like kingdoms:war_drum.");
        }
        if (seasonPlotRadius < 0 || seasonPlotRadius > 4) out.add("seasonPlotRadius must be 0 to 4.");
        if (seasonDays < 1) out.add("seasonDays must be at least 1.");
        if (seasonCountHourUtc < 0 || seasonCountHourUtc > 23) out.add("seasonCountHourUtc must be 0 to 23.");
        if (seasonWaveHours < 0 || seasonWakeWarnMinutes < 0) out.add("seasonWaveHours and seasonWakeWarnMinutes cannot be negative.");
        if (outpostCapSeconds < 1 || outpostTurnMinutes < 1) out.add("outpostCapSeconds and outpostTurnMinutes must be at least 1.");
        if (outpostAssaultNoticeMinutes < 0 || outpostAssaultWindowMinutes < 1) out.add("the outpost notice cannot be negative and the window must be at least 1.");
        if (outpostQuietMinutesBeforeCount < 0 || outpostHornLockMinutes < 0) out.add("outpost quiet and lock minutes cannot be negative.");
        if (assaultValorFought < 0 || assaultValorWon < 0 || turnoutMinSeconds < 0 || turnoutRenownEach < 0 || turnoutRenownCap < 0
                || turnoutRenownWon < 0 || turnoutMemberDays < 0) out.add("turnout amounts cannot be negative.");
        if (warMemberDays < 0) out.add("warMemberDays cannot be negative.");
        if (outpostAssaultNoticeAwayMinutes < 0 || outpostAssaultHomeDefenders < 0 || outpostHornsPerDay < 0 || seasonEffortPointsCap < 0) {
            out.add("the away notice, home defenders, horns a day and the effort cap cannot be negative.");
        }
        if (juggernautMinutes < 1 || juggernautOvertimeMinutes < 0
                || !(juggernautExtraHealth >= 0) || juggernautExtraHealth > 1000 || !(juggernautDamageBonus >= 0) || juggernautDamageBonus > 10
                || !(juggernautScale >= 0) || juggernautScale > 2 || !(juggernautReachBonus >= 0) || juggernautReachBonus > 2) {
            out.add("juggernaut minutes must be at least 1; overtime, extra health (to 1000) and damage bonus (to 10), scale and reach (to 2) not negative.");
        }
        if (friendlyDownSeconds < 0) out.add("friendlyDownSeconds cannot be negative.");
        if (hillMinutes < 1 || hillOvertimeMinutes < 0 || hillNearBlocks < 1 || hillAreaBlocks < 1) {
            out.add("hill minutes and blocks must be at least 1, overtime and hold seconds not negative.");
        }
        if (outpostHornStakeSovereigns < 0 || outpostHourlySovereigns < 0 || outpostCapValor < 0 || outpostCapValorDaily < 0) out.add("outpost amounts cannot be negative.");
        if (outpostRingBlocks < 1 || outpostBuildLockBlocks < outpostRingBlocks) out.add("outpostRingBlocks must be at least 1 and outpostBuildLockBlocks at least as big.");
        if (seasonPlacePoints == null || seasonRenown == null || seasonCoinSovereigns == null || seasonMemberValor == null) out.add("season point and prize lists cannot be null.");
        if (bountyCapPercent < 1 || bountyCapPercent > 100) out.add("bountyCapPercent must be 1 to 100.");
        String week = charter.season.WarWeek.problem(this);
        if (week != null) out.add(week);
        if (bountyFeePercent < 0 || bountyFeePercent > 100) out.add("bountyFeePercent must be 0 to 100.");
        if (bountySurviveMinutes < 1) out.add("bountySurviveMinutes must be at least 1.");
        if (bountyWindowDays < 1) out.add("bountyWindowDays must be at least 1.");
        if (bountyCompassGridBlocks < 1) out.add("bountyCompassGridBlocks must be at least 1.");
        return out;
    }

    /** Whether this block, and the {@code above} blocks over it, lie inside {@link #duelPit}. */
    boolean inDuelPit(int[] spot, int above) {
        if (spot == null || spot.length != 3) return true;
        int[] p = duelPit;
        return spot[0] >= Math.min(p[0], p[3]) && spot[0] <= Math.max(p[0], p[3])
                && spot[1] >= Math.min(p[1], p[4]) && spot[1] + above <= Math.max(p[1], p[4])
                && spot[2] >= Math.min(p[2], p[5]) && spot[2] <= Math.max(p[2], p[5]);
    }

    /**
     * Puts every knob a {@link #problems} line names back to its value in {@code defaults}, and says what it did, one
     * line per knob. A line about two knobs ("confinementMinMinutes is longer than confinementMaxHours") resets both, so
     * either one being wrong clears it. One bad value then costs only the knobs it touches, not every knob (review
     * 2026-11-08, H3). Null if the problems do not clear, which only a broken default could cause; the caller then runs
     * on defaults.
     */
    public List<String> resetProblems(Knobs defaults) {
        List<String> said = new ArrayList<>();
        for (int pass = 0; pass < 4; pass++) {
            List<String> problems = problems();
            if (problems.isEmpty()) return said;
            for (String problem : problems) {
                boolean named = false;
                for (String word : problem.split("[^A-Za-z0-9_]+")) {
                    if (word.isEmpty() || !Character.isLowerCase(word.charAt(0))) continue;
                    java.lang.reflect.Field field;
                    try {
                        field = Knobs.class.getField(word);
                    } catch (NoSuchFieldException notAKnob) {
                        continue;
                    }
                    try {
                        Object value = field.get(defaults);
                        field.set(this, value);
                        said.add(problem + " Using the default " + word + ", " + value + ".");
                        named = true;
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        return null;
                    }
                }
                if (!named) return null;
            }
        }
        return problems().isEmpty() ? said : null;
    }

    /** Keys in a config file that name no knob, a misspelling most likely ("devtools"): they would be ignored silently. */
    public static List<String> unknownKeys(java.util.Collection<String> keys) {
        List<String> out = new ArrayList<>();
        for (String key : keys) {
            try {
                Knobs.class.getField(key);
            } catch (NoSuchFieldException e) {
                out.add(key);
            }
        }
        return out;
    }
}
