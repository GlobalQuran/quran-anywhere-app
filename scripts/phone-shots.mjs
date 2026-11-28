/* iPhone, iPad and Android store screenshots in many languages, without simulators: the app's own web files (www/) are drawn by
 * headless Chrome on this computer at each device's size, told it is the phone app (a stand-in for Capacitor) and given the language.
 * What it cannot show is the phone's status bar, and Android text uses this computer's system font. Use a simulator when those matter.
 *   node scripts/phone-shots.mjs <outdir> <iphone|ipad|android> [storeLocale:computerLanguage ...]     (no pairs = every store language)
 * Output <outdir>/<device>/<storeLocale>/NN-name.jpg: read, listen, menu, verse actions, then night (light first, see rules/apps.md).
 * ONLY=<name>[,<name>] (e.g. ONLY=listen,menu) retakes those pictures and keeps the rest.
 * Needs `npm run web` (or WWW=<dir>) and internet. Sound is muted; the login service is blocked so runs are not counted as visitors. */
import { spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";

const here = path.dirname(new URL(import.meta.url).pathname);
const WWW = path.resolve(process.env.WWW || path.join(here, "..", "www"));
const CHROME = process.env.CHROME || "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
const [outArg, device, ...pairs] = process.argv.slice(2);
const DEVICES = {
  iphone: { w: 440, h: 956, s: 3, platform: "ios", ua: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148" },              // 1320x2868 (6.9")
  ipad: { w: 1032, h: 1376, s: 2, platform: "ios", ua: "Mozilla/5.0 (iPad; CPU OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148" },                        // 2064x2752 (13")
  android: { w: 360, h: 720, s: 3, platform: "android", ua: "Mozilla/5.0 (Linux; Android 15; Pixel 8; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0 Mobile Safari/537.36" },  // 1080x2160 (Play: at most 2:1)
};
const APPLE = "en-US:en ar-SA:ar bn-BD:bn zh-Hans:zh-Hans cs:cs nl-NL:nl fr-FR:fr de-DE:de hi:hi id:id it:it ja:ja ko:ko ms:ms ml-IN:ml no:nb pl:pl pt-BR:pt-BR ro:ro ru:ru es-ES:es sv:sv ta-IN:ta th:th tr:tr ur-PK:ur";
const D = DEVICES[device];
if (!outArg || !D) { console.log("usage: node scripts/phone-shots.mjs <outdir> <iphone|ipad|android> [locale:lang ...]"); process.exit(1); }
const ONLY = (process.env.ONLY || "").split(",").filter(Boolean);   // ONLY=listen,menu retakes those pictures and leaves the rest of a set alone
const list = pairs.length ? pairs : (APPLE + (device === "android" ? " bg:bg fa:fa sw:sw" : "")).split(" ");
const sleep = ms => new Promise(r => setTimeout(r, ms));

const ud = fs.mkdtempSync(path.join(process.env.TMPDIR || "/tmp", "gq-pshots-"));
const chrome = spawn(CHROME, ["--headless=new", "--remote-debugging-port=0", "--user-data-dir=" + ud, "--mute-audio", "--autoplay-policy=no-user-gesture-required", "--no-first-run", "--hide-scrollbars",
  "--host-resolver-rules=MAP api-login.globalquran.com 127.0.0.1:9", "about:blank"], { stdio: "ignore" });
const done = () => { try { chrome.kill("SIGKILL"); } catch (e) {} try { fs.rmSync(ud, { recursive: true, force: true }); } catch (e) {} };
process.on("exit", done); process.on("SIGINT", () => process.exit(1)); process.on("SIGTERM", () => process.exit(1));

let port = "";
for (let i = 0; i < 240 && !port; i++) { try { port = fs.readFileSync(path.join(ud, "DevToolsActivePort"), "utf8").split("\n").slice(0, 2).join("|"); } catch (e) { await sleep(500); } }
if (!port) { console.log("Chrome did not start"); process.exit(1); }
const [p, wsPath] = port.split("|");
const ws = new WebSocket("ws://127.0.0.1:" + p + wsPath); await new Promise((r, j) => { ws.onopen = r; ws.onerror = j; });
let id = 0; const pend = new Map(), handlers = new Map(), errors = [];
ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id && pend.has(d.id)) { pend.get(d.id)(d); pend.delete(d.id); } else if (d.method && handlers.has(d.sessionId)) handlers.get(d.sessionId)(d); };
const send = (method, params = {}, sessionId) => new Promise((res, rej) => { const i = ++id; const t = setTimeout(() => { pend.delete(i); rej(new Error(method + " timed out")); }, 90000); pend.set(i, d => { clearTimeout(t); res(d); }); ws.send(JSON.stringify({ id: i, method, params, sessionId })); });

const TYPES = { html: "text/html; charset=utf-8", js: "text/javascript; charset=utf-8", css: "text/css; charset=utf-8", json: "application/json", svg: "image/svg+xml", png: "image/png", jpg: "image/jpeg", webp: "image/webp", woff2: "font/woff2", woff: "font/woff", ttf: "font/ttf", otf: "font/otf", ico: "image/x-icon", webmanifest: "application/manifest+json", mp3: "audio/mpeg", gz: "application/gzip" };

async function run(loc, lang) {
  const out = path.join(path.resolve(outArg), device, loc); if (!ONLY.length) fs.rmSync(out, { recursive: true, force: true }); fs.mkdirSync(out, { recursive: true });
  const ctx = (await send("Target.createBrowserContext", { disposeOnDetach: true })).result.browserContextId;
  try {
    const target = (await send("Target.createTarget", { url: "about:blank", browserContextId: ctx })).result.targetId;
    const s = (await send("Target.attachToTarget", { targetId: target, flatten: true })).result.sessionId;
    const cmd = (m, pr) => send(m, pr, s);
    errors.length = 0;
    // the app's files, served at the address the Android app uses
    handlers.set(s, d => {
      if (d.method === "Runtime.exceptionThrown") errors.push((d.params.exceptionDetails.exception || {}).description || d.params.exceptionDetails.text);
      if (d.method !== "Fetch.requestPaused") return;
      let f = path.join(WWW, decodeURIComponent(new URL(d.params.request.url).pathname)); if (f.endsWith("/")) f += "index.html";
      if (!f.startsWith(WWW + path.sep) || !fs.existsSync(f) || !fs.statSync(f).isFile()) { cmd("Fetch.fulfillRequest", { requestId: d.params.requestId, responseCode: 404, body: "" }).catch(() => {}); return; }
      cmd("Fetch.fulfillRequest", { requestId: d.params.requestId, responseCode: 200, responseHeaders: [{ name: "Content-Type", value: TYPES[path.extname(f).slice(1)] || "application/octet-stream" }], body: fs.readFileSync(f).toString("base64") }).catch(() => {});
    });
    await cmd("Page.enable"); await cmd("Runtime.enable"); await cmd("Network.enable");
    await cmd("Fetch.enable", { patterns: [{ urlPattern: "https://localhost/*" }] });
    await cmd("Network.setUserAgentOverride", { userAgent: D.ua, acceptLanguage: lang, platform: D.platform === "ios" ? "iPhone" : "Linux armv8l" });
    await cmd("Emulation.setDeviceMetricsOverride", { width: D.w, height: D.h, deviceScaleFactor: D.s, mobile: true, screenWidth: D.w, screenHeight: D.h });
    await cmd("Emulation.setTouchEmulationEnabled", { enabled: true, maxTouchPoints: 5 });
    await cmd("Page.addScriptToEvaluateOnNewDocument", { source: `window.Capacitor={isNativePlatform:()=>true,getPlatform:()=>${JSON.stringify(D.platform)},Plugins:{}};
      // the Android app saves surahs with a service worker, which cannot register for files served this way: say it did, so the Offline library draws as in the app
      if(${D.platform === "android"}&&navigator.serviceWorker){navigator.serviceWorker.register=()=>Promise.resolve({active:null});Object.defineProperty(navigator.serviceWorker,"ready",{get:()=>Promise.resolve({})});}
      try{if(!localStorage.getItem("gq.shot")){localStorage.setItem("gq.shot","1");localStorage.setItem("gq2.theme","day");localStorage.setItem("gq2.tajweed","1");localStorage.setItem("gq2.modes","1");localStorage.setItem("gq2.consent","denied");}}catch(e){}` });
    const js = async expr => (await cmd("Runtime.evaluate", { expression: expr, awaitPromise: true, returnByValue: true })).result?.result?.value;
    const key = async (k, code, text) => { for (const type of ["keyDown", "keyUp"]) await cmd("Input.dispatchKeyEvent", { type, key: k, code, text: type === "keyDown" ? text || "" : undefined, windowsVirtualKeyCode: (k.length === 1 ? k.toUpperCase().charCodeAt(0) : { Escape: 27 }[k]) || 0 }); await sleep(300); };
    const click = sel => js(`(()=>{const e=document.querySelector(${JSON.stringify(sel)});if(!e)return false;e.click();return true})()`);
    let n = 0, wrote = 0; const shot = async name => { ++n; if (ONLY.length && !ONLY.includes(name)) return; wrote++; const r = await cmd("Page.captureScreenshot", { format: "jpeg", quality: 90 }); fs.writeFileSync(path.join(out, String(n).padStart(2, "0") + "-" + name + ".jpg"), Buffer.from(r.result.data, "base64")); };

    await cmd("Page.navigate", { url: "https://localhost/index.html?surah=1" });
    const ready = `(async()=>{const l=window.GQL;if(!l||document.readyState!=="complete"||(l.ui!=="en"&&!window.GQ_STRINGS))return false;if(!document.querySelector(".ayah"))return false;await document.fonts.ready;return true})()`;
    let up = false; for (let i = 0; i < 90 && !up; i++) { up = await js(ready); if (!up) await sleep(1000); }
    if (!up) throw new Error("the page did not finish loading");
    await sleep(5000);
    await js(`(()=>{for(const s of ["#modesX","#ckNo"]){const x=document.querySelector(s);if(x&&x.offsetParent!==null)x.click();}})()`); await sleep(1500);
    const info = await js(`[GQL.ui, document.documentElement.dir, GQ_APP.platform, document.querySelectorAll(".ayah").length, (document.querySelector("#trChipName")||{}).textContent, document.fonts.status].join(" | ")`);
    await shot("read");
    await key("3", "Digit3", "3"); await sleep(2000); await key(" ", "Space", " "); await sleep(5500);
    // the verse fades in word by word as the recitation moves on: hold it fully drawn, or a busy computer catches an empty stage
    const verse = await js(`(async()=>{const st=document.createElement("style");st.id="gqShot";st.textContent=".lstage .ls-text{opacity:1!important;filter:none!important;transform:none!important;transition:none!important}.lstage .ls-text *{animation:none!important;transition:none!important}";document.head.appendChild(st);for(let i=0;i<40&&!document.querySelector(".ls-text .ls-ar");i++)await new Promise(r=>setTimeout(r,500));return [!!document.querySelector(".ls-text .ls-ar"),document.querySelector(".lstage").classList.contains("playing")]})()`); await sleep(700);
    // the reader keeps the "Quran · reciter" line clear of the stage buttons: say so if it ever does not
    const covered = await js(`(()=>{const v=document.querySelector("#lsVoice");if(!v)return false;const r=document.createRange();r.selectNodeContents(v);const a=r.getBoundingClientRect();return [...document.querySelectorAll(".ls-ctl button")].some(x=>{const b=x.getBoundingClientRect();return b.width&&a.left<b.right&&b.left<a.right&&a.top<b.bottom&&b.top<a.bottom})})()`);
    await shot("listen"); await js(`document.querySelector("#gqShot").remove()`);
    const listenNote = !verse || !verse[0] ? " | NO VERSE on the Listen picture" : !verse[1] ? " | NOT PLAYING on the Listen picture" : "";
    if (ONLY.join() === "listen") { console.log(`${device} ${loc} listen retaken${covered ? " | VOICE LINE COVERED" : ""}${listenNote}`); return !!verse && verse[0]; }
    await key("Escape", "Escape"); await key("s", "KeyS", "s"); await key("1", "Digit1", "1"); await sleep(2000);
    await js(`(()=>{const sc=document.querySelector("#scroll");if(sc)sc.scrollTop=0;})()`); await sleep(1200);
    await click("#btnMenu"); await sleep(1800);
    const cut = await js(`[...document.querySelectorAll(".side-tabs button")].some(b=>b.scrollWidth>b.clientWidth+1)`); await shot("menu"); await click("#scrim"); await sleep(1200);
    const acts = await js(`(()=>{const a=document.querySelectorAll(".ayah")[1];if(!a)return false;const m=a.querySelector(".num,.qe,.vnum")||a;m.click();return true})()`); await sleep(1500);
    // a short screen can put the verse's buttons below the fold: bring them into view
    await js(`(()=>{const sc=document.querySelector("#scroll"),x=document.querySelector(".ayah.sel .actions");if(!sc||!x)return;const bar=document.querySelector("#player"),top=bar&&bar.offsetParent!==null?bar.getBoundingClientRect().top:innerHeight;const over=x.getBoundingClientRect().bottom+24-Math.min(sc.getBoundingClientRect().bottom,top||innerHeight);if(over>0)sc.scrollTop+=over;})()`); await sleep(1500); await shot("verse-actions");
    await key("Escape", "Escape"); await js(`(()=>{const v=document.querySelector("#vpop");if(v)v.hidden=true;document.querySelectorAll(".ayah.sel").forEach(e=>e.classList.remove("sel"));const sc=document.querySelector("#scroll");if(sc)sc.scrollTop=0;})()`); await sleep(1500);
    await key("d", "KeyD", "d"); await sleep(2000); await shot("night");
    console.log(`${device} ${loc} shots=${n} | ${info}${covered ? " | VOICE LINE COVERED" : ""}${cut ? " | MENU TAB NAME CUT" : ""}${listenNote}${acts ? "" : " | no verse menu"}${errors.length ? " | errors: " + errors.slice(0, 3).join(" / ").replace(/\s+/g, " ").slice(0, 300) : ""}`);
    return n === 5;
  } finally { handlers.clear(); await send("Target.disposeBrowserContext", { browserContextId: ctx }).catch(() => {}); }
}

let failed = [];
for (const pair of list) {
  const [loc, lang] = pair.split(":"); let ok = false;
  for (let i = 0; i < 2 && !ok; i++) try { ok = await run(loc, lang); } catch (e) { console.log(`${device} ${loc} try ${i + 1}: ${e.message}`); }
  if (!ok) failed.push(pair);
}
console.log("ALL DONE " + device + (failed.length ? " | failed: " + failed.join(" ") : ""));
done(); process.exit(failed.length ? 1 : 0);
