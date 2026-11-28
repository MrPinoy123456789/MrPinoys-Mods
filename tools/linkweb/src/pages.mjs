// The pages a player sees. Dark like the guide signs, one orange button, a pixel font for headings.

export function escape(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
}

function serverName(env) {
  return env.SERVER_NAME || 'The Lost Realm';
}

const STYLE = `
:root { --bg: #191919; --panel: #232323; --line: #383838; --text: #f2f2f2; --dim: #a8a8a8; --orange: #f08a24; --orange-dark: #b9661a; }
* { box-sizing: border-box; }
html, body { margin: 0; background: var(--bg); color: var(--text); }
body { font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; min-height: 100vh; display: flex; align-items: center; justify-content: center; padding: 24px 16px; }
main { width: 100%; max-width: 420px; background: var(--panel); border: 2px solid var(--line); padding: 28px 24px; text-align: center; box-shadow: 0 6px 0 #0d0d0d; }
.server { font-family: "Silkscreen", monospace; font-size: 13px; letter-spacing: 1px; color: var(--orange); text-transform: uppercase; margin: 0 0 18px; }
h1 { font-family: "Silkscreen", monospace; font-weight: 400; font-size: 26px; line-height: 1.2; margin: 0 0 14px; }
p { color: var(--dim); font-size: 16px; line-height: 1.5; margin: 0 0 12px; }
.who { display: flex; flex-direction: column; align-items: center; gap: 10px; margin: 4px 0 20px; }
.who img { width: 72px; height: 72px; image-rendering: pixelated; border: 2px solid var(--line); background: #111; }
.name { font-family: "Silkscreen", monospace; font-size: 20px; color: var(--text); word-break: break-all; }
form { margin: 0; }
.button { display: block; width: 100%; padding: 16px; margin-top: 8px; background: var(--orange); color: #1a1a1a; font: inherit; font-weight: 700; font-size: 18px; text-decoration: none; border: 0; cursor: pointer; box-shadow: 0 4px 0 var(--orange-dark); }
.button:hover { filter: brightness(1.08); }
.button:active { transform: translateY(2px); box-shadow: 0 2px 0 var(--orange-dark); }
a { color: var(--orange); }
.small { font-size: 13px; margin-top: 16px; }
`;

function shell(env, title, inner) {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>${escape(title)} | ${escape(serverName(env))}</title>
<link rel="preconnect" href="https://fonts.googleapis.com">
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Silkscreen&display=swap">
<style>${STYLE}</style>
</head>
<body>
<main>
<p class="server">${escape(serverName(env))}</p>
${inner}
</main>
</body>
</html>`;
}

/** A plain page: a heading and one line. */
export function page(env, title, line) {
  return shell(env, title, `<h1>${escape(title)}</h1>\n<p>${escape(line)}</p>`);
}

/** Bedrock players (Floodgate) have UUIDs starting with zeros, which no head service knows. */
function head(uuid) {
  if (!uuid || uuid.startsWith('00000000-0000-0000')) return '';
  const id = uuid.replace(/-/g, '');
  return `<img src="https://mc-heads.net/avatar/${escape(id)}/72" alt="" onerror="this.remove()">`;
}

export function playerPage(env, name, uuid, goUrl) {
  return shell(env, 'Link your account', `<h1>Link your account</h1>
<div class="who">${head(uuid)}<span class="name">${escape(name)}</span></div>
<form method="post" action="${escape(goUrl)}"><button class="button" type="submit">Sign in with Discord</button></form>
<p class="small">Not you? Close this page.</p>`);
}

/** After a link. When Discord was too busy to add them to our server, the invite instead of "check your DMs". */
export function linkedPage(env, name, joined) {
  const invite = env.INVITE_URL ? String(env.INVITE_URL) : '';
  const next = joined || !invite ? 'Check your Discord DMs.'
    : `Join our Discord to get your DM: <a href="${escape(invite)}">${escape(invite)}</a>`;
  return shell(env, 'You are linked', `<h1>You are linked</h1>
<p>${escape(name)} is now linked to your Discord. ${next}</p>`);
}
