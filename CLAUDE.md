# House conventions

Applies to every mod in this workspace. Read it before writing anything a person
will read.

## Writing

Before writing anything a person reads, load the `player-text` skill. It holds the
house punctuation rule (no em dashes, no double hyphens, everywhere) and the voice.

## Lemon and shared playtest tooling

- `lemon/` is an independent server-side Fabric mod. Run `./gradlew.bat build`
  there for its pure tests, gametests and jar. It has no game-mod dependencies.
- Pocket Dungeons reaches Lemon only through registered commands and the
  `lemon.part` scoreboard tag. Its default test suite runs without the Lemon jar.
  To test with it, build Lemon first and pass
  `-PlemonTestJar=../lemon/build/libs/MrPinoys_Lemon-0.1.0.jar` to PD's gametest run.
- Shared RCON, Kinetic, MCP and event-filter tools live in `tools/playtest/`.
  `playtest.mjs` is canonical; `pdserver.mjs` forwards to it. Node regressions:
  `node --test tools/playtest/*.test.mjs` from the workspace root.
- Lemon runtime configuration is `config/lemon/lemon.json`. Its journal is
  `<world>/lemon/journal/<UTC date>/<uuid>.jsonl`, separate from game journals.
  The generic interviewer runbook is `lemon/docs/LEMON_AGENT.md`.
- A PD test-server deployment ships both PD and Lemon jars. Implementation work
  does not authorize deployment or restart. Follow the deploy skill's approvals.
- If the Windows ship launcher fails in `JansiLoader.cleanup` with a heap error,
  use a small dedicated temp directory via `PD_TMP` and a larger launcher heap via
  `JAVA_OPTS=-Xmx512m`; do not delete shared temp files or change project policies.

## Gametest entity queries

`ServerLevel.getChunk` loads blocks, not necessarily the chunk's entity sections.
Before immediately counting spawned mobs, load every touched chunk (including
spawn-ring overshoot) and call `level.waitForEntities(chunkPos, 0)`. Repeat before
a delayed spawn if the chunks could unload. Scope entity counts and cleanup to
the owning floor, not just a shared mob-kind tag.

`GameTestInfo.succeed` removes entities inside that test's structure bounds,
including another test's mobs. Keep long-lived arena fixtures outside neighbouring
harness cleanup bounds, and give independently stamped navigation cases separate
cells rather than reusing one cell's terrain and path cache in the same tick.
Chunk-scoped helpers such as `AoETelegraph.clear` require distinct chunks for
concurrent fixtures; different origin tiles inside one chunk are not isolated.

## The shipped kingdom server

`d212ecae` is the owner's live Charter, Lemon and Foundry server (Minecraft 26.3, with Bedrock through Geyser). Read
`docs/KINGDOM_SERVER.md` for how it is set up, and use the `deploy-shipped-server` skill to deploy
(`tools/playtest/shipped-deploy.mjs`). Never deploy Pocket Dungeons there, never upload a jar built for another
Minecraft version, and never use `minecraft:stick` as a Foundry base item. Master is the 26.3 line; the older 26.2
worktrees (`charter-book-plan`, `foundry`) are superseded.
