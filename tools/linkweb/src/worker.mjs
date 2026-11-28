// The Lost Realm: one click Discord linking.
//
// Charter (the kingdoms mod) gives a player a short link such as https://link.example/K7QM3XPA. The page shows
// their name and a "Sign in with Discord" button. Discord sends them back here; we add them to our Discord server
// with the bot token and keep the finished link until Charter, polling with the shared secret, picks it up and
// links the account in game exactly like a good /link.
//
// Everything runs inside one Durable Object, so a token Charter just registered is there for the player's very
// next page load, and a finished link is there for Charter's very next poll. Workers KV can take up to a minute
// to show a new key in another location, which is the whole round trip here.
//
// The handler is plain JavaScript with its storage and fetch passed in, so test/worker.test.mjs runs it in Node.

import { page, playerPage, linkedPage } from './pages.mjs';

/** No 0, O, 1 or I, the same as Charter's link codes: Bedrock players type the link by hand. */
export const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
export const TOKEN_LENGTH = 8;
const TOKEN_RE = new RegExp(`^[${ALPHABET}]{${TOKEN_LENGTH}}$`);
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const NAME_RE = /^[^\u0000-\u001f<>]{1,40}$/;

/** A sign in started on the button must come back within this long. */
export const STATE_MILLIS = 10 * 60_000;
/** Longest a token Charter registers may live. */
export const MAX_TOKEN_MILLIS = 60 * 60_000;
/** A claim left by a return that never finished (the Worker stopped mid way) is let go after this long. */
export const CLAIM_MILLIS = 2 * 60_000;
/** A finished link waits this long for Charter to fetch it. */
export const DONE_MILLIS = 24 * 60 * 60_000;
const COOKIE = 'lr_state';
const DISCORD = 'https://discord.com/api/v10';

/** Upper case with spaces and dashes taken out, or null when it cannot be a token. */
export function normaliseToken(typed) {
  if (typeof typed !== 'string') return null;
  const t = typed.replace(/[\s-]/g, '').toUpperCase();
  return TOKEN_RE.test(t) ? t : null;
}

/** Equal strings in time that does not depend on where they differ. */
export function sameSecret(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length === 0) return false;
  const x = new TextEncoder().encode(a);
  const y = new TextEncoder().encode(b);
  let diff = x.length ^ y.length;
  for (let i = 0; i < Math.max(x.length, y.length); i++) diff |= (x[i] ?? 0) ^ (y[i] ?? 0);
  return diff === 0;
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
}

function html(body, status = 200, headers = {}) {
  return new Response(body, {
    status,
    headers: {
      'content-type': 'text/html; charset=utf-8',
      'cache-control': 'no-store',
      'referrer-policy': 'no-referrer',
      // Never inside another site's frame: a hidden frame could trick a click on Sign in.
      'x-frame-options': 'DENY',
      'content-security-policy': "frame-ancestors 'none'",
      ...headers,
    },
  });
}

function randomHex(bytes) {
  const b = new Uint8Array(bytes);
  crypto.getRandomValues(b);
  return [...b].map((v) => v.toString(16).padStart(2, '0')).join('');
}

function cookie(request, name) {
  const header = request.headers.get('cookie') || '';
  for (const part of header.split(';')) {
    const [k, ...v] = part.trim().split('=');
    if (k === name) return v.join('=');
  }
  return null;
}

function base(env) {
  return String(env.PUBLIC_URL || '').replace(/\/+$/, '');
}

function authorised(request, env) {
  const header = request.headers.get('authorization') || '';
  const given = header.startsWith('Bearer ') ? header.slice(7) : '';
  return sameSecret(given, env.LINK_SECRET || '');
}

async function body(request) {
  try {
    return await request.json();
  } catch {
    return null;
  }
}

/** Tokens from a request body, normalised, at most 50. */
function tokensOf(b) {
  if (!b || !Array.isArray(b.tokens)) return [];
  return [...new Set(b.tokens.map(normaliseToken).filter(Boolean))].slice(0, 50);
}

/** Drops records past their expiry. Only Charter's registers add keys, so the store stays a few dozen keys. */
export async function sweep(store, now) {
  for (const [key, value] of await store.list()) {
    // A token is kept a while past its end: a sign in started just before may still come back.
    const end = key.startsWith('t:') ? value?.expiresAt + STATE_MILLIS : value?.expiresAt;
    if (typeof end === 'number' && end <= now) await store.delete(key);
    // A player's pointer goes with the finished link it points at.
    if (key.startsWith('p:') && !(await store.get('d:' + value))) await store.delete(key);
  }
}

// ---- Charter's API ----

async function register(request, env, store, now) {
  const b = await body(request);
  const token = normaliseToken(b?.token);
  if (!token || !UUID_RE.test(b?.uuid || '') || !NAME_RE.test(b?.name || '') || !Number.isInteger(b?.ttlSeconds)) {
    return json({ error: 'bad request' }, 400);
  }
  // A lifetime, not a time of day: the game server's clock may be off.
  if (b.ttlSeconds < 60 || b.ttlSeconds * 1000 > MAX_TOKEN_MILLIS) return json({ error: 'ttlSeconds must be 60 to 3600' }, 400);
  const old = await store.get('t:' + token);
  if (old && (old.used || claimed(old, now) || old.uuid.toLowerCase() !== b.uuid.toLowerCase())) return json({ error: 'token taken' }, 409);
  await sweep(store, now);
  await store.put('t:' + token, { uuid: b.uuid.toLowerCase(), name: b.name, expiresAt: now + b.ttlSeconds * 1000, used: false });
  return json({ ok: true });
}

/** Player UUIDs from a request body, lower case, at most 50. */
function uuidsOf(b) {
  if (!b || !Array.isArray(b.uuids)) return [];
  return [...new Set(b.uuids.filter((u) => typeof u === 'string' && UUID_RE.test(u)).map((u) => u.toLowerCase()))].slice(0, 50);
}

/**
 * Which finished: by token, and by player for a link finished before Charter restarted (Charter then no longer knows
 * the old token, but asks about the player again). {@code all: true} (Charter's first poll after it starts) returns
 * every finished link waiting, so one finished during a restart is not left until that player asks again.
 */
async function done(request, store) {
  const b = await body(request);
  const tokens = new Set(tokensOf(b));
  for (const uuid of uuidsOf(b)) {
    const token = await store.get('p:' + uuid);
    if (token) tokens.add(token);
  }
  if (b?.all === true) {
    for (const [key] of await store.list()) if (key.startsWith('d:')) tokens.add(key.slice(2));
  }
  const out = [];
  for (const token of tokens) {
    const d = await store.get('d:' + token);
    if (d) out.push({ token, uuid: d.uuid, name: d.name, discord: d.discord, username: d.username || '' });
  }
  return json({ done: out });
}

async function ack(request, store) {
  const tokens = tokensOf(await body(request));
  for (const token of tokens) {
    const d = await store.get('d:' + token);
    if (d && (await store.get('p:' + d.uuid)) === token) await store.delete('p:' + d.uuid);
    await store.delete('d:' + token);
  }
  // The tokens really forgotten, so Charter only stops resending those (a list over 50 is cut short).
  return json({ ok: true, acked: tokens });
}

// ---- the player's pages ----

/** The token's record when it can still be used: 'missing', 'used' or the record. A sign in under way counts as used. */
function claimed(t, now) {
  return typeof t.claimedAt === 'number' && t.claimedAt + CLAIM_MILLIS > now;
}

async function live(store, token, now, graceMillis = 0) {
  const t = token && (await store.get('t:' + token));
  if (!t || t.expiresAt + graceMillis <= now) return 'missing';
  if (t.used || claimed(t, now)) return 'used';
  return t;
}

function gone(state, env) {
  if (state === 'used') {
    return html(page(env, 'This link was used already', 'In game, type /charter discord link to check you are linked.'), 410);
  }
  return html(page(env, 'This link ran out', 'In game, type /charter discord link for a new one.'), 404);
}

async function show(token, env, store, now) {
  const t = await live(store, token, now);
  if (typeof t === 'string') return gone(t, env);
  return html(playerPage(env, t.name, t.uuid, `${base(env)}/go/${token}`));
}

/**
 * The button only works from our own page: a link or form on another site straight to /go would skip the page that
 * shows whose account this is, and could get someone to link their Discord to a stranger's player.
 */
function fromOurPage(request, env) {
  const site = request.headers.get('sec-fetch-site');
  if (site) return site === 'same-origin';
  const origin = request.headers.get('origin');
  try {
    return !!origin && origin === new URL(base(env)).origin;
  } catch {
    return false;
  }
}

async function go(request, token, env, store, now) {
  if (!fromOurPage(request, env)) {
    return html(page(env, 'Open your own link', 'In game, type /charter discord link and open the link it shows.'), 403);
  }
  const t = await live(store, token, now);
  if (typeof t === 'string') return gone(t, env);
  // One sign in per token at a time, kept in the token itself: pressing again reuses it and writes nothing.
  let nonce = t.nonce;
  if (!nonce || !(t.nonceExpiresAt > now)) {
    nonce = randomHex(16);
    await store.put('t:' + token, { ...t, nonce, nonceExpiresAt: now + STATE_MILLIS });
  }
  const url = new URL('https://discord.com/oauth2/authorize');
  url.searchParams.set('client_id', env.DISCORD_CLIENT_ID);
  url.searchParams.set('response_type', 'code');
  url.searchParams.set('scope', 'identify guilds.join');
  url.searchParams.set('redirect_uri', `${base(env)}/callback`);
  url.searchParams.set('state', `${token}.${nonce}`);
  return new Response(null, {
    status: 303,
    headers: {
      location: url.toString(),
      'set-cookie': `${COOKIE}=${nonce}; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=${STATE_MILLIS / 1000}`,
      'cache-control': 'no-store',
    },
  });
}

const CLEAR_COOKIE = { 'set-cookie': `${COOKIE}=; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=0` };

function oops(env) {
  return html(page(env, 'Something went wrong', 'Discord did not let us finish. Open the link from the game again.'), 502, CLEAR_COOKIE);
}

/** The token and the nonce in a state, or null. */
function parseState(state) {
  const m = /^([A-Z0-9]{8})\.([0-9a-f]{32})$/.exec(state || '');
  return m && normaliseToken(m[1]) ? { token: m[1], nonce: m[2] } : null;
}

/**
 * Tokens whose return is being handled right now. Every request runs in the one Durable Object, so this check, made
 * before anything is awaited, stops two returns for one token from both getting past the read of the token.
 */
const inFlight = new Set();

async function callback(request, url, env, store, now, fetchImpl) {
  if (url.searchParams.get('error')) {
    return html(page(env, 'Not linked', 'No problem. Open the link again when you are ready.'), 200, CLEAR_COOKIE);
  }
  const s = parseState(url.searchParams.get('state'));
  if (s && inFlight.has(s.token)) return gone('used', env);
  if (s) inFlight.add(s.token);
  try {
    return await finish(request, url, env, store, now, fetchImpl, s);
  } finally {
    if (s) inFlight.delete(s.token);
  }
}

async function finish(request, url, env, store, now, fetchImpl, s) {
  const t = s ? await live(store, s.token, now, STATE_MILLIS) : 'missing';
  if (t === 'used') return gone(t, env);
  // The state must be the one we gave this browser for this token: a sign in someone else started cannot finish here.
  if (typeof t === 'string' || !t.nonce || !(t.nonceExpiresAt > now) || !sameSecret(t.nonce, s.nonce)
      || !sameSecret(cookie(request, COOKIE) || '', s.nonce)) {
    return html(page(env, 'This sign in ran out', 'Open the link from the game again.'), 400, CLEAR_COOKIE);
  }
  // Claimed before any call out: a second return for the same token, even one racing this, finds it used.
  const { nonce: _n, nonceExpiresAt: _e, claimedAt: _c, ...record } = t;
  await store.put('t:' + s.token, { ...record, claimedAt: now });
  const release = () => store.put('t:' + s.token, record);
  const code = url.searchParams.get('code');
  if (!code) {
    await release();
    return oops(env);
  }

  let user;
  let accessToken;
  try {
    const tokenRes = await fetchImpl(`${DISCORD}/oauth2/token`, {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        client_id: env.DISCORD_CLIENT_ID,
        client_secret: env.DISCORD_CLIENT_SECRET,
        grant_type: 'authorization_code',
        code,
        redirect_uri: `${base(env)}/callback`,
      }).toString(),
    });
    if (tokenRes.ok) accessToken = (await tokenRes.json()).access_token;
    const meRes = accessToken ? await fetchImpl(`${DISCORD}/users/@me`, { headers: { authorization: `Bearer ${accessToken}` } }) : null;
    if (meRes && meRes.ok) user = await meRes.json();
  } catch {
    user = null;
  }
  if (!user || !/^\d{17,20}$/.test(String(user.id))) {
    await release();
    return oops(env);
  }

  // Into our Discord server in the same click: 201 joined, 204 was already in. Discord refusing (a ban, say) means no
  // link, since /link would need them in our Discord too. Discord being down or busy still links, with the invite.
  let status = 0;
  try {
    const put = await fetchImpl(`${DISCORD}/guilds/${env.DISCORD_GUILD_ID}/members/${user.id}`, {
      method: 'PUT',
      headers: { authorization: `Bot ${env.DISCORD_BOT_TOKEN}`, 'content-type': 'application/json' },
      body: JSON.stringify({ access_token: accessToken }),
    });
    status = put.status;
  } catch {
    status = 0;
  }
  const joined = status === 201 || status === 204;
  if (!joined && status >= 400 && status < 500 && status !== 429) {
    await release();
    return html(page(env, 'Not linked', 'We could not add this Discord account to our server, so it was not linked.'), 403, CLEAR_COOKIE);
  }

  await store.put('t:' + s.token, { ...record, used: true });
  const username = typeof user.username === 'string' && /^[a-z0-9_.]{2,32}$/.test(user.username) ? user.username : '';
  await store.put('d:' + s.token, { uuid: t.uuid, name: t.name, discord: String(user.id), username, at: now, expiresAt: now + DONE_MILLIS });
  await store.put('p:' + t.uuid, s.token);
  return html(linkedPage(env, t.name, joined), 200, CLEAR_COOKIE);
}

/**
 * Answers one request. {@code store} has async get(key), put(key, value), delete(key) and list() (pairs of key and
 * value); {@code fetchImpl} is fetch, swapped in tests.
 */
export async function handle(request, env, store, { now = Date.now(), fetchImpl = fetch } = {}) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, '') || '/';

  if (path.startsWith('/api/')) {
    if (request.method !== 'POST') return json({ error: 'POST only' }, 405);
    if (!env.LINK_SECRET) return json({ error: 'not set up' }, 503);
    if (!authorised(request, env)) return json({ error: 'bad secret' }, 401);
    if (path === '/api/register') return register(request, env, store, now);
    if (path === '/api/done') return done(request, store);
    if (path === '/api/ack') return ack(request, store);
    return json({ error: 'not found' }, 404);
  }
  if (path.startsWith('/go/')) {
    if (request.method !== 'POST') return new Response('POST only', { status: 405 });
    return go(request, normaliseToken(path.slice(4)), env, store, now);
  }
  if (request.method !== 'GET') return new Response('GET only', { status: 405 });
  if (path === '/') return html(page(env, 'Link your Discord', 'In game, type /charter discord link for your own link.'));
  if (path === '/callback') return callback(request, url, env, store, now, fetchImpl);
  let typed;
  try {
    typed = decodeURIComponent(path.slice(1));
  } catch {
    typed = '';
  }
  const token = normaliseToken(typed);
  if (token) return show(token, env, store, now);
  return html(page(env, 'Nothing here', 'In game, type /charter discord link for your own link.'), 404);
}

/** Durable Object storage as the handler's store. */
function storeOf(storage) {
  return {
    get: (k) => storage.get(k),
    put: (k, v) => storage.put(k, v),
    delete: (k) => storage.delete(k),
    list: async () => [...(await storage.list())],
  };
}

/** Whether a request needs the store: the API, the button, the return and token pages. Anything else is answered at once. */
export function needsStore(request) {
  const path = new URL(request.url).pathname.replace(/\/+$/, '') || '/';
  if (path.startsWith('/api/') || path.startsWith('/go/') || path === '/callback') return true;
  let typed;
  try {
    typed = decodeURIComponent(path.slice(1));
  } catch {
    return false;
  }
  return normaliseToken(typed) !== null;
}

const DAY_MILLIS = 24 * 60 * 60_000;

/** The one Durable Object every request runs in. A daily alarm clears out old records even when no one registers. */
export class LinkStore {
  constructor(state, env) {
    this.storage = state.storage;
    this.store = storeOf(state.storage);
    this.env = env;
  }

  async fetch(request) {
    if ((await this.storage.getAlarm()) == null) await this.storage.setAlarm(Date.now() + DAY_MILLIS);
    return handle(request, this.env, this.store);
  }

  async alarm() {
    await sweep(this.store, Date.now());
    await this.storage.setAlarm(Date.now() + DAY_MILLIS);
  }
}

export default {
  fetch(request, env) {
    // The home page, favicon and stray paths never wake the Durable Object.
    if (!needsStore(request)) return handle(request, env, null);
    const stub = env.LINKS.get(env.LINKS.idFromName('main'));
    return stub.fetch(request);
  },
};
