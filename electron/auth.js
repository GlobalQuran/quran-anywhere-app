/* Sign-in for the desktop app. Same idea as the phone apps (see native/native.js): the login page opens in the person's own browser,
 * hands a one-time code back to a loopback address on this computer (127.0.0.1, random port, only while signing in), and the code is
 * swapped for a device token. The token is kept encrypted with the operating system's own store (Keychain, DPAPI, libsecret) in the
 * app's data folder; if the system offers no encryption the token is kept for this run only.
 */
const { app, ipcMain, shell, safeStorage, BrowserWindow } = require("electron");
const crypto = require("crypto");
const fs = require("fs");
const http = require("http");
const path = require("path");

// GQ_AUTH_URL / GQ_LOGIN_URL point a development run at a local login service; a packaged app ignores them
const dev = (v, d) => (!app.isPackaged && /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(v || "") ? v : d);
const AUTH = dev(process.env.GQ_AUTH_URL, "https://api-login.globalquran.com");
const LOGIN = dev(process.env.GQ_LOGIN_URL, "https://login.globalquran.com");
const b64u = (buf) => Buffer.from(buf).toString("base64url");

let state = null;       // { refresh, user }
let cur = null;         // { t, exp }
let inflight = null;
const file = () => path.join(app.getPath("userData"), "device.bin");

let loaded = Promise.resolve();
function load() {
  loaded = (async () => {
    try {
      if (!await safeStorage.isAsyncEncryptionAvailable()) return;
      state = JSON.parse((await safeStorage.decryptStringAsync(fs.readFileSync(file()))).result);
    } catch (e) { state = null; if (!app.isPackaged) console.log('[gq] device token not read: ' + e); }
  })();
}
async function save() {
  try {
    if (!state) { fs.rmSync(file(), { force: true }); return; }
    if (await safeStorage.isAsyncEncryptionAvailable()) fs.writeFileSync(file(), await safeStorage.encryptStringAsync(JSON.stringify(state)), { mode: 0o600 });
  } catch (e) { if (!app.isPackaged) console.log('[gq] device token not saved: ' + e); /* kept for this run only */ }
}
const clear = () => { state = null; cur = null; save(); };

const post = (p, body) => fetch(AUTH + p, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });

async function access() {
  await loaded;
  if (!state) return null;
  if (cur && cur.exp - 60000 > Date.now()) return cur;
  if (!inflight) {
    inflight = (async () => {
      const r = await post("/api/gq/app/refresh", { refresh_token: state.refresh });
      if (r.status === 401) { clear(); return null; }
      if (!r.ok) throw new Error("refresh " + r.status);
      const j = await r.json();
      cur = { t: j.token, exp: Date.now() + j.expires_in * 1000 };
      state.user = j.user; save();
      return cur;
    })().finally(() => { inflight = null; });
  }
  return inflight;
}

function waitForCode(server, st) {
  return new Promise((ok, no) => {
    const timer = setTimeout(() => no(new Error("sign-in timed out")), 10 * 60 * 1000);
    server.on("request", (req, res) => {
      const u = new URL(req.url, "http://127.0.0.1");
      if (u.pathname !== "/callback") { res.writeHead(404).end(); return; }
      const good = u.searchParams.get("state") === st && u.searchParams.get("code");
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end('<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Global Quran</title>' +
        '<body style="font:18px system-ui;background:#1a2224;color:#f3efe3;display:grid;place-items:center;height:100vh;margin:0;text-align:center">' +
        "<div><h1>" + (good ? "You are signed in" : "Sign-in was not completed") + "</h1><p>You can close this tab and return to Global Quran.</p></div>");
      clearTimeout(timer);
      good ? ok(u.searchParams.get("code")) : no(new Error("sign-in was not completed"));
    });
  });
}

async function signIn(provider) {
  const verifier = b64u(crypto.randomBytes(32)), st = b64u(crypto.randomBytes(16));
  const challenge = b64u(crypto.createHash("sha256").update(verifier).digest());
  const server = http.createServer();
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  try {
    const port = server.address().port;
    const url = new URL(LOGIN + "/");
    url.searchParams.set("mode", "app"); url.searchParams.set("challenge", challenge);
    url.searchParams.set("redirect_uri", "http://127.0.0.1:" + port + "/callback");
    url.searchParams.set("state", st); url.searchParams.set("reason", "save");
    if (provider) url.searchParams.set("provider", provider);
    const code = waitForCode(server, st);
    code.catch(() => {});
    if (!app.isPackaged && process.env.GQ_PRINT_LOGIN_URL) console.log("[gq] login url: " + url.toString());
    else await shell.openExternal(url.toString());
    const c = await code;
    const r = await post("/api/gq/app/token", { code: c, verifier, device: "desktop-" + process.platform });
    if (!r.ok) throw new Error("token " + r.status);
    const j = await r.json();
    state = { refresh: j.refresh_token, user: j.user };
    cur = { t: j.token, exp: Date.now() + j.expires_in * 1000 };
    save();
    const w = BrowserWindow.getAllWindows()[0]; if (w) { if (w.isMinimized()) w.restore(); w.show(); w.focus(); }
  } finally { server.close(); }
}

async function signOut() {
  const r = state && state.refresh;
  clear();
  if (r) post("/api/gq/app/logout", { refresh_token: r }).catch(() => {});
}

function register() {
  load();
  ipcMain.handle("gq:auth:access", () => access().catch((e) => { throw new Error(String(e && e.message || e)); }));
  ipcMain.handle("gq:auth:user", async () => { await loaded; return (state && state.user) || null; });
  ipcMain.handle("gq:auth:signIn", (_e, provider) => signIn(typeof provider === "string" ? provider : null));
  ipcMain.handle("gq:auth:signOut", () => signOut());
}

module.exports = { register };
