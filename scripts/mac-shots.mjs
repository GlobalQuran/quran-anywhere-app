/* Mac App Store screenshots: runs the desktop app (electron .) and captures the reader at 1440x900 @2x = 2880x1800 through the debugging port.
 *   node scripts/mac-shots.mjs <out-dir> [steps...]      steps: any of  read listen picker options night  (default: all, in that order)
 * Light first, then dark (see rules/apps.md). Needs `npm run web` first; needs internet (the reader loads text and audio from globalquran.com). */
import { spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
const out = path.resolve(process.argv[2] || "release/screenshots/mac"); fs.mkdirSync(out, { recursive: true });
const want = process.argv.slice(3); const steps = want.length ? want : ["read", "listen", "picker", "options", "night"];
const PORT = 9333, W = 1440, H = 900;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const ud = fs.mkdtempSync(path.join(process.env.TMPDIR || "/tmp", "gq-shots-"));
const el = spawn("npx", ["electron", ".", "--remote-debugging-port=" + PORT, "--user-data-dir=" + ud], { cwd: path.join(import.meta.dirname, ".."), stdio: "ignore" });
const done = () => { try { el.kill(); } catch (e) {} fs.rmSync(ud, { recursive: true, force: true }); };
process.on("exit", done);

let list = null;
for (let i = 0; i < 60 && !list; i++) { try { const j = await (await fetch(`http://127.0.0.1:${PORT}/json`)).json(); list = j.find((t) => t.type === "page" && /^gq:/.test(t.url)); } catch (e) {} if (!list) await sleep(500); }
if (!list) { console.log("app did not start"); process.exit(1); }
const ws = new WebSocket(list.webSocketDebuggerUrl); await new Promise((r) => (ws.onopen = r));
let id = 0; const pend = new Map();
ws.onmessage = (m) => { const d = JSON.parse(m.data); if (d.id && pend.has(d.id)) { pend.get(d.id)(d); pend.delete(d.id); } };
const send = (method, params = {}) => new Promise((r) => { const i = ++id; pend.set(i, r); ws.send(JSON.stringify({ id: i, method, params })); });
const js = async (expr) => (await send("Runtime.evaluate", { expression: expr, awaitPromise: true, returnByValue: true })).result?.result?.value;
const key = async (k, code, text) => { for (const type of ["keyDown", "keyUp"]) await send("Input.dispatchKeyEvent", { type, key: k, code: code || k, text: type === "keyDown" ? text || "" : undefined, windowsVirtualKeyCode: (k.length === 1 ? k.toUpperCase().charCodeAt(0) : { Escape: 27, Enter: 13 }[k]) || 0 }); await sleep(250); };
const shot = async (name) => { const r = await send("Page.captureScreenshot", { format: "png" }); fs.writeFileSync(path.join(out, name + ".png"), Buffer.from(r.result.data, "base64")); console.log("saved " + name + ".png"); };

await send("Page.enable");
await send("Emulation.setDeviceMetricsOverride", { width: W, height: H, deviceScaleFactor: 2, mobile: false });
await sleep(2500);
// the reader's own switches: day theme, tajweed colours on, first surah
await js(`(()=>{try{localStorage.setItem("gq2.theme","day");localStorage.setItem("gq2.tajweed","1");localStorage.setItem("gq2.modes","1");localStorage.setItem("gq2.consent","denied");}catch(e){}})()`);
await js(`location.href="gq://app/?surah=1"`); await sleep(5000);
await send("Emulation.setDeviceMetricsOverride", { width: W, height: H, deviceScaleFactor: 2, mobile: false });
// a fresh profile shows the "How would you like to read" note and the statistics card: close both, as a person would
await js(`(()=>{const x=document.querySelector("#modesX");if(x&&x.offsetParent)x.click();for(const b of document.querySelectorAll("button"))if(/^No thanks$/i.test(b.textContent.trim()))b.click();})()`); await sleep(1500);
console.log("page:", await js("document.title + ' | ' + document.documentElement.className"));
let n = 0; const nm = (s) => String(++n).padStart(2, "0") + "-" + s;
for (const s of steps) {
  if (s === "read") { await shot(nm("read")); }
  if (s === "listen") { await key("3", "Digit3", "3"); await sleep(2000); await key(" ", "Space", " "); await sleep(5000); await shot(nm("listen")); await key("Escape"); await key("1", "Digit1", "1"); await sleep(1500); }
  if (s === "picker") { await key("g", "KeyG", "g"); await sleep(1500); await shot(nm("surah-picker")); await key("Escape"); }
  if (s === "options") { await key("?", "Slash", "?"); await sleep(1500); await shot(nm("help")); await key("Escape"); }
  if (s === "night") { await key("d", "KeyD", "d"); await sleep(1500); await shot(nm("night")); }
}
done(); process.exit(0);
