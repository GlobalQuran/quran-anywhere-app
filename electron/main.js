/* Global Quran desktop app (Windows, Mac, Linux). Shows the web reader from www/ inside a window.
 *
 * The reader is served from its own secure address (gq://app/) so it behaves like a website: service worker, Cache Storage for the Offline
 * library, localStorage and audio all work as they do in a browser, and saved data stays between runs.
 */
const { app, BrowserWindow, protocol, net, shell, Menu, nativeTheme, session, ipcMain } = require("electron");
const path = require("path");
const { pathToFileURL } = require("url");

const { createOta } = require("./ota");

const WWW = path.join(__dirname, "..", "www");
const BG = "#1a2224";
const SHELL = 1;   // the desktop shell's own number (this folder + Electron). Raise it, and minDesktopShell in ota.json, when a change needs a new installer.

protocol.registerSchemesAsPrivileged([
  { scheme: "gq", privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, allowServiceWorkers: true, corsEnabled: true } },
]);

if (!app.requestSingleInstanceLock()) { app.quit(); }

let win = null, ota = null;

// over-the-air updates (see ota.js): the reader is served from the newest bundle that came up, else from the copy inside the app
function setupOta() {
  const base = (!app.isPackaged && process.env.GQ_OTA_BASE) || "https://globalquran.com";
  const fetchBuffer = async (url, max) => {
    const r = await net.fetch(url, { cache: "no-store" });
    if (!r.ok) throw new Error("HTTP " + r.status);
    if ((+r.headers.get("content-length") || 0) > max) throw new Error("too large");
    const b = Buffer.from(await r.arrayBuffer());
    if (b.length > max) throw new Error("too large");
    return b;
  };
  ota = createOta({ userData: app.getPath("userData"), bundled: WWW, shell: SHELL, base, fetchBuffer, log: (m) => console.log("[gq] update: " + m) });
  if (process.mas) return;   // Mac App Store build: no downloaded updates (the store delivers new versions), so the reader is always the copy in the app
  ipcMain.on("gq:ota:ready", (e, v) => { try { if (String(e.senderFrame.url).startsWith("gq://app/")) ota.ready(String(v || "")); } catch (x) {} });   // (URL().origin is "null" for custom schemes, so compare the text)
  const check = () => ota.check().then((m) => console.log("[gq] update: " + m)).catch(() => {});
  setTimeout(check, 8000); setInterval(check, 6 * 3600e3);
}

function serve() {
  protocol.handle("gq", (req) => {
    const u = new URL(req.url);
    let rel = decodeURIComponent(u.pathname);
    if (rel === "/" || rel === "") rel = "/index.html";
    const root = ota.root();
    const file = path.normalize(path.join(root, rel));
    if (!file.startsWith(root + path.sep) && file !== root) return new Response("Not found", { status: 404 });
    return net.fetch(pathToFileURL(file).toString(), { headers: req.headers, method: req.method }).catch((e) => {
      if (!app.isPackaged) console.log("[gq] missing: " + rel);
      return new Response("Not found", { status: 404 });
    });
  });
}

async function create() {
  nativeTheme.themeSource = "dark";
  // a downloaded bundle takes over now; the reader's service worker is dropped so it cannot answer with the old page (saved surahs and audio stay)
  if (ota.promote()) await session.defaultSession.clearStorageData({ storages: ["serviceworkers"] }).catch(() => {});
  win = new BrowserWindow({
    width: 1280, height: 860, minWidth: 360, minHeight: 520,
    backgroundColor: BG,
    title: "Global Quran",
    icon: path.join(__dirname, "build", "icon.png"),
    autoHideMenuBar: true,
    webPreferences: { preload: path.join(__dirname, "preload.js"), contextIsolation: true, nodeIntegration: false, sandbox: true },
  });
  console.log("[gq] update: serving bundle " + (ota.version() || "(none)"));
  const home = "gq://app/" + (app.isPackaged ? "" : process.env.GQ_DEV_QUERY || "");
  win.loadURL(home);
  // a new bundle has 20 seconds to tell us it came up (preload: gqElectron.ota.ready); if not, back to the copy inside the app
  if (ota.state().trying) setTimeout(async () => {
    if (!ota.state().trying || !win) return;
    ota.rollback(); await session.defaultSession.clearStorageData({ storages: ["serviceworkers"] }).catch(() => {});
    if (win) win.loadURL(home);
  }, 20000);
  // links to other sites open in the person's browser, never inside the app
  const out = (url) => { try { return new URL(url).origin !== "gq://app"; } catch (e) { return true; } };
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https?:/i.test(url)) shell.openExternal(url); return { action: "deny" }; });
  win.webContents.on("will-navigate", (e, url) => { if (out(url)) { e.preventDefault(); if (/^https?:/i.test(url)) shell.openExternal(url); } });
  win.on("closed", () => { win = null; });
}

app.on("second-instance", () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
app.whenReady().then(() => {
  setupOta();
  serve();
  require("./auth").register();
  if (process.platform !== "darwin") Menu.setApplicationMenu(null);
  create();
  app.on("activate", () => { if (!BrowserWindow.getAllWindows().length) create(); });
});
app.on("window-all-closed", () => { if (process.platform !== "darwin") app.quit(); });
