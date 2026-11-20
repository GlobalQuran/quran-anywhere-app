/* Global Quran desktop app (Windows, Mac, Linux). Shows the web reader from www/ inside a window.
 *
 * The reader is served from its own secure address (gq://app/) so it behaves like a website: service worker, Cache Storage for the Offline
 * library, localStorage and audio all work as they do in a browser, and saved data stays between runs.
 */
const { app, BrowserWindow, protocol, net, shell, Menu, nativeTheme } = require("electron");
const path = require("path");
const { pathToFileURL } = require("url");

const WWW = path.join(__dirname, "..", "www");
const BG = "#1a2224";

protocol.registerSchemesAsPrivileged([
  { scheme: "gq", privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, allowServiceWorkers: true, corsEnabled: true } },
]);

if (!app.requestSingleInstanceLock()) { app.quit(); }

let win = null;

function serve() {
  protocol.handle("gq", (req) => {
    const u = new URL(req.url);
    let rel = decodeURIComponent(u.pathname);
    if (rel === "/" || rel === "") rel = "/index.html";
    const file = path.normalize(path.join(WWW, rel));
    if (!file.startsWith(WWW + path.sep) && file !== WWW) return new Response("Not found", { status: 404 });
    return net.fetch(pathToFileURL(file).toString(), { headers: req.headers, method: req.method }).catch((e) => {
      if (!app.isPackaged) console.log("[gq] missing: " + rel);
      return new Response("Not found", { status: 404 });
    });
  });
}

function create() {
  nativeTheme.themeSource = "dark";
  win = new BrowserWindow({
    width: 1280, height: 860, minWidth: 360, minHeight: 520,
    backgroundColor: BG,
    title: "Global Quran",
    icon: path.join(__dirname, "build", "icon.png"),
    autoHideMenuBar: true,
    webPreferences: { preload: path.join(__dirname, "preload.js"), contextIsolation: true, nodeIntegration: false, sandbox: true },
  });
  win.loadURL("gq://app/" + (app.isPackaged ? "" : process.env.GQ_DEV_QUERY || ""));
  // links to other sites open in the person's browser, never inside the app
  const out = (url) => { try { return new URL(url).origin !== "gq://app"; } catch (e) { return true; } };
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https?:/i.test(url)) shell.openExternal(url); return { action: "deny" }; });
  win.webContents.on("will-navigate", (e, url) => { if (out(url)) { e.preventDefault(); if (/^https?:/i.test(url)) shell.openExternal(url); } });
  win.on("closed", () => { win = null; });
}

app.on("second-instance", () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
app.whenReady().then(() => {
  serve();
  require("./auth").register();
  if (process.platform !== "darwin") Menu.setApplicationMenu(null);
  create();
  app.on("activate", () => { if (!BrowserWindow.getAllWindows().length) create(); });
});
app.on("window-all-closed", () => { if (process.platform !== "darwin") app.quit(); });
