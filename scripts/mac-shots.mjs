/* Mac App Store screenshots: runs the desktop app (electron .) and captures the reader at 1440x900 @2x = 2880x1800 through the debugging port.
 *   node scripts/mac-shots.mjs <out-dir> [steps...]      steps: any of  read listen picker options night  (default: all, in that order)
 * Light first, then dark (see rules/apps.md). Needs `npm run web` first; needs internet (the reader loads text and audio from globalquran.com).
 * GQ_SHOT_LANG=ur takes them as someone whose computer is in that language sees the app (menus, translation, voice). Sound is muted, and the
 * login service is unreachable on purpose, so a run is never counted in the missing-language numbers. */
import { spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
const out = path.resolve(process.argv[2] || "release/screenshots/mac"); fs.mkdirSync(out, { recursive: true });
const want = process.argv.slice(3); const steps = want.length ? want : ["read", "listen", "picker", "options", "night"];
const PORT = 9333, W = 1440, H = 900;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const ud = fs.mkdtempSync(path.join(process.env.TMPDIR || "/tmp", "gq-shots-"));
const LANG = process.env.GQ_SHOT_LANG || "en";
const el = spawn("npx", ["electron", ".", "--remote-debugging-port=" + PORT, "--user-data-dir=" + ud, "--mute-audio", "--host-resolver-rules=MAP api-login.globalquran.com 127.0.0.1:9", "-AppleLanguages", "(" + LANG + ")"], { cwd: path.join(import.meta.dirname, ".."), stdio: "ignore", detached: true });
const done = () => { try { process.kill(-el.pid); } catch (e) {} try { fs.rmSync(ud, { recursive: true, force: true }); } catch (e) {} };   // the whole group: npx, then the app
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
await js(`location.href="gq://app/?surah=1"`); await sleep(2000);
// the page, its words, the verses and the fonts have to be there before the first picture
const ready = `(async()=>{const l=window.GQL;if(!l||document.readyState!=="complete"||(l.ui!=="en"&&!window.GQ_STRINGS))return false;if(!document.querySelector(".ayah,.v,[data-ayah],.verse"))return false;await document.fonts.ready;return true})()`;
let up = false; for (let i = 0; i < 90 && !up; i++) { up = await js(ready); if (!up) await sleep(1000); }
if (!up) { console.log("the page did not finish loading"); process.exit(1); }
await sleep(6000);
await send("Emulation.setDeviceMetricsOverride", { width: W, height: H, deviceScaleFactor: 2, mobile: false });
// a fresh profile shows the "How would you like to read" note and the statistics card: close both, as a person would
await js(`(()=>{const x=document.querySelector("#modesX");if(x&&x.offsetParent)x.click();const no=window.GQL?GQL.t("No thanks"):"No thanks";for(const b of document.querySelectorAll("button"))if(b.textContent.trim()===no)b.click();})()`); await sleep(1500);
console.log("page:", await js("[GQL.ui, document.documentElement.dir, document.title, document.querySelectorAll('.ayah,.v,[data-ayah],.verse').length].join(' | ')"));
let n = 0; const nm = (s) => String(++n).padStart(2, "0") + "-" + s;
for (const s of steps) {
  if (s === "read") { await shot(nm("read")); }
  if (s === "listen") { await key("3", "Digit3", "3"); await sleep(2000); await key(" ", "Space", " "); await sleep(5000); await shot(nm("listen")); await key("Escape"); await key("s", "KeyS", "s"); await key("1", "Digit1", "1"); await sleep(1500); }
  if (s === "picker") { await key("g", "KeyG", "g"); await sleep(1500); await shot(nm("surah-picker")); await key("Escape"); }
  if (s === "options") { await key("?", "Slash", "?"); await sleep(1500); await shot(nm("help")); await key("Escape"); }
  if (s === "night") { await key("d", "KeyD", "d"); await sleep(1500); await shot(nm("night")); }
}
done(); process.exit(0);
