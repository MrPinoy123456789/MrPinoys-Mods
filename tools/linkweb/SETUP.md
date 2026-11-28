# One click Discord linking: setup

A small Cloudflare Worker. In game, `/charter discord link` (and the login steps and the book's Discord page) now
shows a personal link beside the old code:

```
LINK YOUR DISCORD
• https://<link page>/K7QM3XPA
```

The player opens it, presses **Sign in with Discord**, and Discord sends them back. The Worker adds them to our
Discord server in the same click, and Charter finishes the link (the 20 Valor, roles, a DM from Charter Bot) within a few
seconds. The old code and `/link` keep working.

Nothing here is deployed. These are the steps, in order, for the master session with the owner.

## How it fits together

- The Worker serves the pages and keeps short lived tokens in one Durable Object, so a token Charter just made works
  on the very next page load. (Workers KV can take up to a minute to show a new key elsewhere in the world, which
  would show a fresh link as "ran out".)
- Charter only ever calls out to the Worker, with a shared secret: it registers each new token, polls every three
  seconds while a token is out (never while none is), and acknowledges what it handled. Nothing connects in to the
  game server.
- A token is 8 characters with no 0, O, 1 or I and lives as long as a link code (`linkCodeMinutes`, 10 by default, an
  hour at most). Each token links once. A player who asks again within half its life sees the same link; after that
  they get a new one, and the older link still works until it runs out.
- The Sign in button only works from the player's own page (a POST checked for coming from the same site), so a
  link posted somewhere else cannot skip the page that shows whose account it is.
- A Discord account already linked to another player is never taken over from the web: Charter Bot DMs them to
  /unlink first. The old /link path still replaces links as before.
- A player who already has a Discord linked is never switched quietly, even by their own link leaking: the game says
  "<name> wants to replace your linked Discord <old>. Type /charter discord confirm to allow it." They have 10 minutes.
  Every web link also says in game which Discord got linked ("Linked to Discord <name>.").
- A finished link is applied once. Charter remembers handled links for two days, across restarts
  (`<world>/charter/discord-weblink.json`), so a replay never sends a second DM or brings back an old link.
- Adding the player to our Discord: if Discord refuses (a banned account, for example), nothing is linked. If
  Discord is busy or down, the link still counts and the page shows the invite instead of "check your DMs".
- If Charter restarts while a player is signing in, the first poll after the start asks for every finished link
  waiting, so it is picked up within seconds. Finished links wait on the Worker for a day.

## 1. Discord developer portal (the owner)

Use the same application as Charter Bot.

1. https://discord.com/developers/applications, pick Charter Bot's application.
2. **General Information**: copy the **Application ID**. It goes in `DISCORD_CLIENT_ID` below.
3. **OAuth2**: under **Client Secret** press **Reset Secret** and copy it. It goes in `DISCORD_CLIENT_SECRET`. Resetting
   does not touch the bot token, but **it ends the old client secret at once**: anything else that signs people in
   with this application (a website, another bot panel) stops working until it gets the new one. If something already
   uses the client secret, reuse that value instead of resetting.
4. **OAuth2**, **Redirects**: add exactly `<PUBLIC_URL>/callback`, for example
   `https://lostrealm-link.example.workers.dev/callback`. Save.
5. In our Discord server, Charter Bot's role needs **Create Invite** (Discord's rule for adding members with `guilds.join`).

Scopes asked for: `identify guilds.join`. No email.

## 2. Cloudflare (master session)

From `tools/linkweb/`:

1. Edit `wrangler.toml` `[vars]`:
   - `PUBLIC_URL`: the address players will type, no slash at the end.
   - `DISCORD_CLIENT_ID`: the Application ID.
   - `DISCORD_GUILD_ID`: our Discord server id.
   - `INVITE_URL`, `SERVER_NAME`: already filled in.
2. `npx wrangler deploy`. This creates the Worker and its Durable Object (`LinkStore`, from the `[[migrations]]`
   block). Until the secrets are set, Charter's calls are refused and players only see the code, so it is safe.
3. The three secrets (each asks for the value; never put them in a file):

   ```
   npx wrangler secret put DISCORD_CLIENT_SECRET
   npx wrangler secret put DISCORD_BOT_TOKEN
   npx wrangler secret put LINK_SECRET
   ```

   - `DISCORD_BOT_TOKEN`: Charter Bot's bot token, the same one Charter uses.
   - `LINK_SECRET`: a new long random string, for example from
     `node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"`. Charter gets the same value.
   Secrets take effect at once; no second deploy is needed.

**A short address helps Bedrock players**, who have to type the link. `*.workers.dev` names carry the account's
subdomain and get long. If a domain is on the account, add a custom domain to the Worker (Workers, the Worker,
Settings, Domains and Routes, Add, Custom domain, such as `link.<domain>`), then use it in `PUBLIC_URL`, the Discord
redirect and `webLinkUrl`.

Check it: open `<PUBLIC_URL>/` in a browser. It should say "Link your Discord".

**Slow down floods.** The page only takes tokens Charter made, but a rate limit stops someone hammering it. In the
Cloudflare dashboard (the zone of the custom domain, Security, WAF, Rate limiting rules), add one rule: URI path starts
with `/go/` or equals `/callback`, 20 requests per 1 minute per IP, action Block for 10 minutes. This needs the custom
domain; a `*.workers.dev` address cannot take WAF rules.

**Test one full sign in before players see it.** Set `webLinkUrl` and `webLinkSecret` on a test server first (or on
the live one while `linkRequiredToJoin` is off, and keep the old code steps), then, with a spare Discord account:

1. In game on a spare player, `/charter discord link`, open the link, press Sign in with Discord.
2. The page says "You are linked". Within a few seconds the game says "Linked to Discord <name>." and Charter Bot DMs
   the spare account.
3. `/charter admin discord who <player>` shows the spare account's id.
4. Unlink the spare player afterwards (`/charter admin discord unlink <player>`).

If any step fails, blank `webLinkUrl` again (`/charter admin reload`) and players are back to the code only.

## 3. Charter (`config/charter/discord.json` on the game server)

Three new fields. Blank leaves one click linking off and nothing changes.

| Field | Value |
|---|---|
| `webLinkUrl` | the same as `PUBLIC_URL`, such as `https://link.example.com` |
| `webLinkSecret` | the same value as `LINK_SECRET`. Or leave it blank and set the `CHARTER_WEB_LINK_SECRET` environment variable instead |
| `ticketsChannelId` | `1565428554118860840` (Help, #tickets), named in the DM as where to get help. Blank drops that line |

All three are read when used, so `/charter admin reload` turns it on without a restart once the new jar is live.

## The DM

After a web link Charter Bot sends:

> You're linked to Steve, and 20 Valor is in your bank. Next: type /charter in game and ask to join a kingdom. Never
> share a code or your email with anyone. Problems? Open a ticket in #tickets.

The Valor part appears only when the reward really paid just then (the player is online and Currency took it). A
player already in a kingdom does not get the "Next" part.

## Tests

```
node --test tools/linkweb/test/*.test.mjs
```

No packages needed. Charter's side is covered by `WebLinkTest` (plain) and `WebLinkGameTest` in the Charter build.
