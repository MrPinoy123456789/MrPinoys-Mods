// node --test tools/linkweb/test/*.test.mjs  (no packages needed)
import test from 'node:test';
import assert from 'node:assert/strict';
import worker, { handle, normaliseToken, sameSecret, needsStore, LinkStore, STATE_MILLIS, CLAIM_MILLIS } from '../src/worker.mjs';
import { escape } from '../src/pages.mjs';

const SECRET = 'shared-secret-for-tests';
const ENV = {
  PUBLIC_URL: 'https://link.test',
  DISCORD_CLIENT_ID: '1111',
  DISCORD_CLIENT_SECRET: 'client-secret',
  DISCORD_BOT_TOKEN: 'bot-token',
  DISCORD_GUILD_ID: '2222',
  LINK_SECRET: SECRET,
  INVITE_URL: 'https://discord.gg/abc',
};
const UUID = '0f8d2c4e-1a2b-4c3d-8e9f-0123456789ab';
const DISCORD_ID = '123456789012345678';
const T0 = 1_800_000_000_000;

function memStore() {
  const m = new Map();
  return {
    m,
    get: async (k) => (m.has(k) ? structuredClone(m.get(k)) : undefined),
    put: async (k, v) => void m.set(k, structuredClone(v)),
    delete: async (k) => m.delete(k),
    list: async () => [...m.entries()].sort(([a], [b]) => (a < b ? -1 : 1)),
  };
}

/** A fake Discord: records each call and answers like the real API. {@code gate} delays every answer until it resolves. */
function fakeDiscord({ tokenOk = true, joinStatus = 201, id = DISCORD_ID, gate = null } = {}) {
  const calls = [];
  const fetchImpl = async (url, init = {}) => {
    calls.push({ url: String(url), init });
    if (gate) await gate;
    if (String(url).endsWith('/oauth2/token')) {
      return tokenOk ? Response.json({ access_token: 'user-access' }) : new Response('{}', { status: 400 });
    }
    if (String(url).endsWith('/users/@me')) return Response.json({ id, username: 'steve' });
    if (String(url).includes('/guilds/')) return new Response(null, { status: joinStatus });
    return new Response('nope', { status: 404 });
  };
  return { calls, fetchImpl };
}

function api(path, bodyObj, secret = SECRET) {
  return new Request('https://link.test' + path, {
    method: 'POST',
    headers: { authorization: `Bearer ${secret}`, 'content-type': 'application/json' },
    body: JSON.stringify(bodyObj),
  });
}

function get(path, cookie) {
  return new Request('https://link.test' + path, { headers: cookie ? { cookie } : {} });
}

/** The button: a POST from our own page. */
function press(token, site = 'same-origin') {
  return new Request('https://link.test/go/' + token, { method: 'POST', headers: site ? { 'sec-fetch-site': site } : {} });
}

async function registered(store, token = 'K7QM3XPA', now = T0) {
  const r = await handle(api('/api/register', { token, uuid: UUID, name: 'Steve', ttlSeconds: 600 }), ENV, store, { now });
  assert.equal(r.status, 200);
  return token;
}

/** Presses the button: returns the state and the cookie the browser keeps. */
async function signIn(store, token, now = T0) {
  const r = await handle(press(token), ENV, store, { now });
  assert.equal(r.status, 303);
  const location = new URL(r.headers.get('location'));
  assert.equal(location.origin + location.pathname, 'https://discord.com/oauth2/authorize');
  assert.equal(location.searchParams.get('scope'), 'identify guilds.join');
  assert.equal(location.searchParams.get('redirect_uri'), 'https://link.test/callback');
  const state = location.searchParams.get('state');
  assert.match(state, /^[A-Z0-9]{8}\.[0-9a-f]{32}$/);
  const cookie = r.headers.get('set-cookie').split(';')[0];
  assert.ok(!cookie.includes(token), 'the cookie holds only the random part');
  return { state, cookie };
}

function back(state, cookie, code = 'abc') {
  return get(`/callback?code=${code}&state=${encodeURIComponent(state)}`, cookie);
}

async function doneFor(store, body) {
  const r = await handle(api('/api/done', body), ENV, store, { now: T0 + 5000 });
  return (await r.json()).done;
}

test('tokens: case and dashes do not matter, look-alikes are refused', () => {
  assert.equal(normaliseToken('k7qm-3xpa'), 'K7QM3XPA');
  assert.equal(normaliseToken('K7QM3XP0'), null);
  assert.equal(normaliseToken('SHORT'), null);
  assert.equal(normaliseToken(undefined), null);
});

test('secrets compare whole', () => {
  assert.ok(sameSecret('abc', 'abc'));
  assert.ok(!sameSecret('abc', 'abd'));
  assert.ok(!sameSecret('abc', 'abcd'));
  assert.ok(!sameSecret('', ''));
});

test('a bad or missing secret is refused on every API call', async () => {
  const store = memStore();
  for (const path of ['/api/register', '/api/done', '/api/ack']) {
    const r = await handle(api(path, { tokens: [] }, 'wrong'), ENV, store, { now: T0 });
    assert.equal(r.status, 401, path);
  }
  const noSecret = await handle(api('/api/done', { tokens: [] }), { ...ENV, LINK_SECRET: '' }, store, { now: T0 });
  assert.equal(noSecret.status, 503, 'with no secret set up nothing gets in');
  assert.equal(store.m.size, 0);
});

test('register checks what Charter sends, and takes a lifetime, not a clock time', async () => {
  const store = memStore();
  const bad = await handle(api('/api/register', { token: 'K7QM3XPA', uuid: 'nope', name: 'Steve', ttlSeconds: 600 }), ENV, store, { now: T0 });
  assert.equal(bad.status, 400);
  const tooLong = await handle(api('/api/register', { token: 'K7QM3XPA', uuid: UUID, name: 'Steve', ttlSeconds: 3601 }), ENV, store, { now: T0 });
  assert.equal(tooLong.status, 400);
  const clockTime = await handle(api('/api/register', { token: 'K7QM3XPA', uuid: UUID, name: 'Steve', expiresAt: T0 + 60_000 }), ENV, store, { now: T0 });
  assert.equal(clockTime.status, 400);
  await registered(store);
  assert.equal(store.m.get('t:K7QM3XPA').expiresAt, T0 + 600_000, 'the end is the Worker\'s own clock');
  const other = await handle(api('/api/register', { token: 'K7QM3XPA', uuid: '1f8d2c4e-1a2b-4c3d-8e9f-0123456789ab', name: 'Alex', ttlSeconds: 600 }), ENV, store, { now: T0 });
  assert.equal(other.status, 409, 'a token held by one player is not handed to another');
});

test('the player page shows the name, escaped, and the Discord button as a form', async () => {
  const store = memStore();
  await registered(store);
  const r = await handle(get('/k7qm3xpa'), ENV, store, { now: T0 });
  assert.equal(r.status, 200);
  const text = await r.text();
  assert.match(text, /Link your account/);
  assert.match(text, /Steve/);
  assert.match(text, /<form method="post" action="https:\/\/link\.test\/go\/K7QM3XPA">/);
  assert.match(text, /Sign in with Discord/);
  assert.match(text, /mc-heads\.net\/avatar\/0f8d2c4e1a2b4c3d8e9f0123456789ab/);
  assert.equal(escape('<b>"x"</b>'), '&lt;b&gt;&quot;x&quot;&lt;/b&gt;');
});

test('a link or form on another site cannot press the button', async () => {
  const store = memStore();
  const token = await registered(store);
  const link = await handle(get('/go/' + token), ENV, store, { now: T0 });
  assert.equal(link.status, 405, 'a plain link to /go does nothing');
  const crossSite = await handle(press(token, 'cross-site'), ENV, store, { now: T0 });
  assert.equal(crossSite.status, 403);
  const noHeaders = await handle(press(token, null), ENV, store, { now: T0 });
  assert.equal(noHeaders.status, 403, 'no Sec-Fetch-Site and no Origin is refused');
  const oldBrowser = new Request('https://link.test/go/' + token, { method: 'POST', headers: { origin: 'https://link.test' } });
  assert.equal((await handle(oldBrowser, ENV, store, { now: T0 })).status, 303, 'an older browser sending our Origin works');
  const foreign = new Request('https://link.test/go/' + token, { method: 'POST', headers: { origin: 'https://evil.test' } });
  assert.equal((await handle(foreign, ENV, store, { now: T0 })).status, 403);
});

test('pressing again reuses the sign in and writes nothing new', async () => {
  const store = memStore();
  const token = await registered(store);
  const a = await signIn(store, token);
  const size = store.m.size;
  for (let i = 0; i < 20; i++) await signIn(store, token, T0 + i);
  const b = await signIn(store, token, T0 + 100);
  assert.equal(a.state, b.state);
  assert.equal(store.m.size, size, 'no key per press');
});

test('an expired token shows "ran out", on the page and on the button', async () => {
  const store = memStore();
  await registered(store);
  const later = T0 + 10 * 60_000 + 1;
  const pageRes = await handle(get('/K7QM3XPA'), ENV, store, { now: later });
  assert.equal(pageRes.status, 404);
  assert.match(await pageRes.text(), /This link ran out/);
  const goRes = await handle(press('K7QM3XPA'), ENV, store, { now: later });
  assert.equal(goRes.status, 404);
  const unknown = await handle(get('/ABCDEFGH'), ENV, store, { now: T0 });
  assert.equal(unknown.status, 404);
  const badPercent = await handle(get('/%E0'), ENV, store, { now: T0 });
  assert.equal(badPercent.status, 404, 'a broken percent sign is a plain 404, not a crash');
});

test('a good sign in joins the server, links, and Charter fetches and acknowledges it', async () => {
  const store = memStore();
  const token = await registered(store);
  const { state, cookie } = await signIn(store, token);
  const discord = fakeDiscord();
  const r = await handle(back(state, cookie), ENV, store, { now: T0 + 1000, fetchImpl: discord.fetchImpl });
  assert.equal(r.status, 200);
  const text = await r.text();
  assert.match(text, /You are linked/);
  assert.match(text, /Steve is now linked to your Discord\. Check your Discord DMs\./);
  assert.doesNotMatch(text, /discord\.gg/, 'no invite when the join worked');

  const exchange = discord.calls[0];
  assert.match(exchange.init.body, /client_secret=client-secret/);
  assert.match(exchange.init.body, /redirect_uri=https%3A%2F%2Flink\.test%2Fcallback/);
  const join = discord.calls.find((c) => c.url.includes('/guilds/'));
  assert.equal(join.url, `https://discord.com/api/v10/guilds/2222/members/${DISCORD_ID}`);
  assert.equal(join.init.method, 'PUT');
  assert.equal(join.init.headers.authorization, 'Bot bot-token');
  assert.deepEqual(JSON.parse(join.init.body), { access_token: 'user-access' });

  assert.deepEqual(await doneFor(store, { tokens: [token, 'ZZZZZZZZ'] }), [{ token, uuid: UUID, name: 'Steve', discord: DISCORD_ID, username: 'steve' }]);
  await handle(api('/api/ack', { tokens: [token] }), ENV, store, { now: T0 + 6000 });
  assert.deepEqual(await doneFor(store, { tokens: [token] }), [], 'acknowledged links are gone');
});

test('a reused token is refused after it linked', async () => {
  const store = memStore();
  const token = await registered(store);
  const first = await signIn(store, token);
  const discord = fakeDiscord();
  await handle(back(first.state, first.cookie), ENV, store, { now: T0 + 1000, fetchImpl: discord.fetchImpl });

  const again = await handle(get('/' + token), ENV, store, { now: T0 + 2000 });
  assert.equal(again.status, 410);
  assert.match(await again.text(), /used already/);
  assert.equal((await handle(press(token), ENV, store, { now: T0 + 2000 })).status, 410);
  const replay = await handle(back(first.state, first.cookie), ENV, store, { now: T0 + 2000, fetchImpl: discord.fetchImpl });
  assert.equal(replay.status, 410, 'the same Discord return cannot be played twice');
  const reRegister = await handle(api('/api/register', { token, uuid: UUID, name: 'Steve', ttlSeconds: 600 }), ENV, store, { now: T0 + 2000 });
  assert.equal(reRegister.status, 409, 'a used token is never live again');
});

test('two returns racing for one token: only the first links', async () => {
  const store = memStore();
  const token = await registered(store);
  const { state, cookie } = await signIn(store, token);
  let open;
  const gate = new Promise((r) => (open = r));
  const a = handle(back(state, cookie, 'one'), ENV, store, { now: T0 + 1000, fetchImpl: fakeDiscord({ gate }).fetchImpl });
  const b = handle(back(state, cookie, 'two'), ENV, store, { now: T0 + 1000, fetchImpl: fakeDiscord({ gate, id: '999999999999999999' }).fetchImpl });
  open();
  const [ra, rb] = await Promise.all([a, b]);
  assert.deepEqual([ra.status, rb.status].sort(), [200, 410]);
  const done = await doneFor(store, { tokens: [token] });
  assert.equal(done.length, 1);
  assert.equal(done[0].discord, DISCORD_ID, 'the first return wins and is not overwritten');
});

test('the callback needs the cookie from the same browser', async () => {
  const store = memStore();
  const token = await registered(store);
  const { state } = await signIn(store, token);
  const discord = fakeDiscord();
  const noCookie = await handle(back(state), ENV, store, { now: T0 + 1000, fetchImpl: discord.fetchImpl });
  assert.equal(noCookie.status, 400);
  const wrong = await handle(back(state, 'lr_state=deadbeef'), ENV, store, { now: T0 + 1000, fetchImpl: discord.fetchImpl });
  assert.equal(wrong.status, 400);
  const madeUp = await handle(back(`${token}.${'a'.repeat(32)}`, `lr_state=${'a'.repeat(32)}`), ENV, store, { now: T0 + 1000, fetchImpl: discord.fetchImpl });
  assert.equal(madeUp.status, 400, 'a state we never gave out is refused even with a matching cookie');
  assert.equal(discord.calls.length, 0, 'Discord is never asked for a stranger\'s code');
});

test('a sign in started before expiry may finish just after it, but not after the state runs out', async () => {
  const store = memStore();
  const token = await registered(store);
  const { state, cookie } = await signIn(store, token, T0 + 9 * 60_000);
  // Another player's register sweeps in between; the token must survive its grace.
  await handle(api('/api/register', { token: 'ABCDEFGH', uuid: '1f8d2c4e-1a2b-4c3d-8e9f-0123456789ab', name: 'Alex', ttlSeconds: 600 }), ENV, store, { now: T0 + 10 * 60_000 + 1 });
  const late = await handle(back(state, cookie), ENV, store, { now: T0 + 11 * 60_000, fetchImpl: fakeDiscord().fetchImpl });
  assert.equal(late.status, 200);

  const store2 = memStore();
  const token2 = await registered(store2);
  const s2 = await signIn(store2, token2);
  const tooLate = await handle(back(s2.state, s2.cookie), ENV, store2, { now: T0 + STATE_MILLIS + 1, fetchImpl: fakeDiscord().fetchImpl });
  assert.equal(tooLate.status, 400);
});

test('Discord saying no shows a plain error, links nothing, and the link can be tried again', async () => {
  const store = memStore();
  const token = await registered(store);
  const { state, cookie } = await signIn(store, token);
  const r = await handle(back(state, cookie), ENV, store, { now: T0 + 1000, fetchImpl: fakeDiscord({ tokenOk: false }).fetchImpl });
  assert.equal(r.status, 502);
  assert.deepEqual(await doneFor(store, { tokens: [token] }), []);
  assert.equal((await handle(get('/' + token), ENV, store, { now: T0 + 2000 })).status, 200);
  const retry = await signIn(store, token, T0 + 2000);
  const ok = await handle(back(retry.state, retry.cookie), ENV, store, { now: T0 + 3000, fetchImpl: fakeDiscord().fetchImpl });
  assert.equal(ok.status, 200);
});

test('pressing Cancel on Discord links nothing', async () => {
  const store = memStore();
  const token = await registered(store);
  const { state, cookie } = await signIn(store, token);
  const r = await handle(get(`/callback?error=access_denied&state=${state}`, cookie), ENV, store, { now: T0 + 1000 });
  assert.equal(r.status, 200);
  assert.match(await r.text(), /Not linked/);
  assert.deepEqual(await doneFor(store, { tokens: [token] }), []);
});

test('a Discord account our server refuses (a ban) is not linked', async () => {
  for (const status of [403, 400]) {
    const store = memStore();
    const token = await registered(store);
    const { state, cookie } = await signIn(store, token);
    const r = await handle(back(state, cookie), ENV, store, { now: T0 + 1000, fetchImpl: fakeDiscord({ joinStatus: status }).fetchImpl });
    assert.equal(r.status, 403, String(status));
    assert.match(await r.text(), /not linked/);
    assert.deepEqual(await doneFor(store, { tokens: [token], uuids: [UUID], all: true }), []);
  }
});

test('Discord being busy or down still links, and shows the invite instead of "check your DMs"', async () => {
  for (const status of [429, 500, 503]) {
    const store = memStore();
    const token = await registered(store);
    const { state, cookie } = await signIn(store, token);
    const r = await handle(back(state, cookie), ENV, store, { now: T0 + 1000, fetchImpl: fakeDiscord({ joinStatus: status }).fetchImpl });
    assert.equal(r.status, 200, String(status));
    const text = await r.text();
    assert.match(text, /discord\.gg\/abc/);
    assert.doesNotMatch(text, /Check your Discord DMs/);
    assert.equal((await doneFor(store, { tokens: [token] })).length, 1);
  }
});

test('a link finished before Charter restarted is found by the player, or by the first poll after start', async () => {
  const store = memStore();
  const token = await registered(store);
  const { state, cookie } = await signIn(store, token);
  await handle(back(state, cookie), ENV, store, { now: T0 + 1000, fetchImpl: fakeDiscord().fetchImpl });
  const expected = [{ token, uuid: UUID, name: 'Steve', discord: DISCORD_ID, username: 'steve' }];
  assert.deepEqual(await doneFor(store, { tokens: ['NEWT2222'], uuids: [UUID.toUpperCase()] }), expected);
  assert.deepEqual(await doneFor(store, { tokens: [], all: true }), expected);
  await handle(api('/api/ack', { tokens: [token] }), ENV, store, { now: T0 + 6000 });
  assert.deepEqual(await doneFor(store, { tokens: [], uuids: [UUID], all: true }), []);
  assert.ok(![...store.m.keys()].some((k) => k.startsWith('p:')), 'the pointer goes with the acknowledged link');
});

test('only Charter adds keys: pages and returns leave the store bounded', async () => {
  const store = memStore();
  const token = await registered(store);
  for (let i = 0; i < 50; i++) {
    await handle(get('/' + token), ENV, store, { now: T0 + i });
    await handle(press(token), ENV, store, { now: T0 + i });
    await handle(get(`/callback?code=x&state=${token}.${'b'.repeat(32)}`, 'lr_state=' + 'b'.repeat(32)), ENV, store, { now: T0 + i });
  }
  assert.equal(store.m.size, 1);
  await handle(api('/api/register', { token: 'ABCDEFGH', uuid: UUID, name: 'Steve', ttlSeconds: 60 }), ENV, store, { now: T0 + 30 * 60_000 });
  assert.deepEqual([...store.m.keys()], ['t:ABCDEFGH'], 'the sweep drops tokens past their grace');
});

test('no page text uses an em dash or a double hyphen', async () => {
  const fs = await import('node:fs/promises');
  for (const f of ['../src/pages.mjs', '../src/worker.mjs']) {
    const src = await fs.readFile(new URL(f, import.meta.url), 'utf8');
    assert.ok(!src.includes('—'), f);
  }
});

test('the ack answers with the tokens it really forgot', async () => {
  const store = memStore();
  const many = Array.from({ length: 60 }, (_, i) => 'AAAA' + 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'[i % 32] + 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'[Math.floor(i / 32)] + 'AA');
  const r = await handle(api('/api/ack', { tokens: many }), ENV, store, { now: T0 });
  const acked = (await r.json()).acked;
  assert.equal(acked.length, 50, 'cut at 50, and Charter is told which');
  assert.deepEqual(acked, many.slice(0, 50));
});

test('a claim left by a return that never finished is let go after a while', async () => {
  const store = memStore();
  const token = await registered(store);
  const { state, cookie } = await signIn(store, token);
  const rec = store.m.get('t:' + token);
  store.m.set('t:' + token, { ...rec, claimedAt: T0 + 1000 });
  assert.equal((await handle(get('/' + token), ENV, store, { now: T0 + 2000 })).status, 410, 'held while the claim is fresh');
  assert.equal((await handle(get('/' + token), ENV, store, { now: T0 + 1000 + CLAIM_MILLIS })).status, 200, 'free again after the timeout');
  const ok = await handle(back(state, cookie), ENV, store, { now: T0 + 1000 + CLAIM_MILLIS, fetchImpl: fakeDiscord().fetchImpl });
  assert.equal(ok.status, 200);
});

test('pages refuse to be framed', async () => {
  const store = memStore();
  await registered(store);
  for (const path of ['/K7QM3XPA', '/', '/nothing']) {
    const r = await handle(get(path), ENV, store, { now: T0 });
    assert.equal(r.headers.get('x-frame-options'), 'DENY', path);
    assert.match(r.headers.get('content-security-policy'), /frame-ancestors 'none'/, path);
  }
});

test('the home page and stray paths never touch the Durable Object', async () => {
  assert.ok(!needsStore(get('/')) && !needsStore(get('/favicon.ico')) && !needsStore(get('/%E0')) && !needsStore(get('/robots.txt')));
  assert.ok(needsStore(get('/K7QM3XPA')) && needsStore(get('/k7qm-3xpa')) && needsStore(press('K7QM3XPA')) && needsStore(get('/callback?x=1'))
    && needsStore(api('/api/done', {})));
  const env = { ...ENV, LINKS: { idFromName: () => assert.fail('the Durable Object was woken'), get: () => assert.fail('woken') } };
  const r = await worker.fetch(get('/favicon.ico'), env);
  assert.equal(r.status, 404);
  assert.equal((await worker.fetch(get('/'), env)).status, 200);
});

test('a daily alarm clears old records even when no one registers', async () => {
  const data = new Map();
  let alarm = null;
  const storage = {
    get: async (k) => data.get(k),
    put: async (k, v) => void data.set(k, v),
    delete: async (k) => data.delete(k),
    list: async () => new Map([...data.entries()]),
    getAlarm: async () => alarm,
    setAlarm: async (t) => void (alarm = t),
  };
  const obj = new LinkStore({ storage }, ENV);
  await obj.fetch(get('/'));
  assert.ok(alarm > Date.now(), 'the first request sets the alarm');
  data.set('t:OLDT2222', { uuid: UUID, name: 'Steve', expiresAt: 1, used: false });
  data.set('d:OLDT2222', { uuid: UUID, discord: DISCORD_ID, expiresAt: 1 });
  data.set('p:' + UUID, 'OLDT2222');
  await obj.alarm();
  assert.equal(data.size, 0);
  assert.ok(alarm > Date.now(), 'and it sets the next one');
});
