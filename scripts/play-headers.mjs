/* Google Play feature graphics (1024x500, one per store language): the app icon, the brand, and that language's headline and short
 * description from store/phones/play.json, inside the reader's page frame. Drawn by headless Chrome on this computer.
 *   node scripts/play-headers.mjs <outdir> [storeLocale ...]     (none = every language)
 * Output <outdir>/<storeLocale>.jpg. Needs `npm run web` (or WWW=<dir>) for the frame pictures and fonts. */
import { spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";

const here = path.dirname(new URL(import.meta.url).pathname);
const WWW = path.resolve(process.env.WWW || path.join(here, "..", "www"));
const CHROME = process.env.CHROME || "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
const [outArg, ...only] = process.argv.slice(2);
if (!outArg) { console.log("usage: node scripts/play-headers.mjs <outdir> [locale ...]"); process.exit(1); }
const play = JSON.parse(fs.readFileSync(path.join(here, "..", "store", "phones", "play.json"), "utf8"));
const out = path.resolve(outArg); fs.mkdirSync(out, { recursive: true });
const url = p => pathToFileURL(p).href;
const img = n => url(path.join(WWW, "img", n));
const icon = url(path.join(here, "..", "resources", "icon-rounded-1024.png"));
const sprite = fs.readFileSync(path.join(WWW, "img", "sprite.svg"), "utf8");
const mark = (sprite.match(/<symbol id="mark" viewBox="([^"]+)"[^>]*>([\s\S]*?)<\/symbol>/) || []);
const esc = s => s.replace(/&/g, "&amp;").replace(/</g, "&lt;");
const sleep = ms => new Promise(r => setTimeout(r, ms));

function page(loc, v) {
  const lang = loc.split("-")[0] === "no" ? "nb" : loc.split("-")[0], rtl = ["ar", "fa", "ur"].includes(lang);
  const cut = v.title.search(/[:：]/), after = cut < 0 ? v.title : v.title.slice(cut + 1).trim(), head = after.charAt(0).toLocaleUpperCase(lang) + after.slice(1);
  return `<!doctype html><html lang="${lang === "zh" ? "zh-Hans" : lang}" dir="${rtl ? "rtl" : "ltr"}"><meta charset="utf-8"><style>
@font-face{font-family:"Fontin";font-weight:700;src:url(${url(path.join(WWW, "fonts", "Fontin-Bold.ttf"))})}
*{margin:0;padding:0;box-sizing:border-box}
body{width:1024px;height:500px;overflow:hidden;position:relative;background:radial-gradient(ellipse at 50% 45%,#fdfcf9,#eeede6);font-family:-apple-system,"Helvetica Neue",sans-serif}
.frame{position:absolute;inset:8px;--fz:1.4;--f:calc(30px*var(--fz))}
.frame i{position:absolute;display:block}
.mf-t{left:var(--f);right:var(--f);top:0;height:var(--f);background:url(${img("frame_tm@4x.webp")}) 0 0/calc(45px*var(--fz)) calc(270px*var(--fz)) repeat-x}
.mf-b{left:var(--f);right:var(--f);bottom:0;height:var(--f);background:url(${img("frame_bm@4x.webp")}) 0 100%/calc(45px*var(--fz)) calc(487px*var(--fz)) repeat-x}
.mf-l{left:0;top:var(--f);bottom:var(--f);width:var(--f);background:url(${img("frame_ml@4x.webp")}) 0 0/calc(135px*var(--fz)) calc(45px*var(--fz)) repeat-y}
.mf-r{right:0;top:var(--f);bottom:var(--f);width:var(--f);background:url(${img("frame_mr@4x.webp")}) 100% 0/calc(316px*var(--fz)) calc(45px*var(--fz)) repeat-y}
.mf-tl,.mf-tr,.mf-bl,.mf-br{width:var(--f);height:var(--f)}
.mf-tl{left:0;top:0;background:url(${img("frame_tl@4x.webp")}) 0 0/calc(135px*var(--fz)) calc(270px*var(--fz)) no-repeat}
.mf-tr{right:0;top:0;background:url(${img("frame_tr@4x.webp")}) 100% 0/calc(316px*var(--fz)) calc(270px*var(--fz)) no-repeat}
.mf-bl{left:0;bottom:0;background:url(${img("frame_bl@4x.webp")}) 0 100%/calc(135px*var(--fz)) calc(487px*var(--fz)) no-repeat}
.mf-br{right:0;bottom:0;background:url(${img("frame_br@4x.webp")}) 100% 100%/calc(316px*var(--fz)) calc(487px*var(--fz)) no-repeat}
main{position:absolute;inset:66px 78px;display:flex;align-items:center;gap:54px}
.icon{width:290px;height:290px;flex:none;filter:drop-shadow(0 14px 22px rgba(60,45,10,.35))}
.text{flex:1;min-width:0;display:flex;flex-direction:column;gap:20px;text-align:start}
.brand{direction:ltr;display:flex;align-items:center;gap:12px;align-self:flex-start;font:700 24px/1 "Fontin",serif;letter-spacing:5px;color:#8d721f}
.brand svg{width:22px;height:46px}
h1{font-size:66px;line-height:1.2;font-weight:800;color:#2f403b;text-wrap:balance}
p{font-size:29px;line-height:1.45;font-weight:500;color:#6d5a1e;text-wrap:balance}
:lang(ur) h1,:lang(ur) p{font-family:"Noto Nastaliq Urdu",serif;line-height:1.9}
:lang(ur) h1{font-weight:700}
</style>
<div class="frame"><i class="mf-t"></i><i class="mf-b"></i><i class="mf-l"></i><i class="mf-r"></i><i class="mf-tl"></i><i class="mf-tr"></i><i class="mf-bl"></i><i class="mf-br"></i></div>
<main><img class="icon" src="${icon}" alt=""><div class="text">
<div class="brand">${mark[1] ? `<svg viewBox="${mark[1]}">${mark[2].replace(/url\(#gGold\)/g, "#8d721f")}</svg>` : ""}<span>GLOBAL QURAN</span></div>
<h1>${esc(head)}</h1><p>${esc(v.shortDescription)}</p></div></main></html>`;
}
/* long languages: make the words smaller until the headline takes at most two lines, the description at most three, and both fit */
const FIT = `(async()=>{await document.fonts.ready;await Promise.all([...document.images].map(i=>i.decode().catch(()=>{})));
const h=document.querySelector("h1"),p=document.querySelector("p"),t=document.querySelector(".text"),m=document.querySelector("main");
const lines=e=>Math.round(e.offsetHeight/parseFloat(getComputedStyle(e).lineHeight));let a=66,b=29;
const bad=()=>t.offsetHeight>m.clientHeight||h.scrollWidth>h.clientWidth||p.scrollWidth>p.clientWidth||lines(h)>2||lines(p)>3;
while(bad()&&(a>34||b>20)){if(a>34)a-=2;if(b>20&&(lines(p)>3||a<=50))b-=1;h.style.fontSize=a+"px";p.style.fontSize=b+"px";}
return [a,b,lines(h),lines(p),bad()?"DOES NOT FIT":"ok",document.images[0].naturalWidth].join(" ")})()`;

const tmp = fs.mkdtempSync(path.join(process.env.TMPDIR || "/tmp", "gq-headers-"));
const chrome = spawn(CHROME, ["--headless=new", "--remote-debugging-port=0", "--user-data-dir=" + path.join(tmp, "profile"), "--allow-file-access-from-files", "--no-first-run", "--hide-scrollbars", "about:blank"], { stdio: "ignore" });
process.on("exit", () => { try { chrome.kill("SIGKILL"); } catch (e) {} try { fs.rmSync(tmp, { recursive: true, force: true }); } catch (e) {} });
let port = "";
for (let i = 0; i < 240 && !port; i++) { try { port = fs.readFileSync(path.join(tmp, "profile", "DevToolsActivePort"), "utf8").split("\n").slice(0, 2).join("|"); } catch (e) { await sleep(500); } }
if (!port) { console.log("Chrome did not start"); process.exit(1); }
const [p, wsPath] = port.split("|");
const ws = new WebSocket("ws://127.0.0.1:" + p + wsPath); await new Promise((r, j) => { ws.onopen = r; ws.onerror = j; });
let id = 0; const pend = new Map();
ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id && pend.has(d.id)) { pend.get(d.id)(d); pend.delete(d.id); } };
const send = (method, params = {}, sessionId) => new Promise((res, rej) => { const i = ++id; const t = setTimeout(() => rej(new Error(method + " timed out")), 90000); pend.set(i, d => { clearTimeout(t); res(d); }); ws.send(JSON.stringify({ id: i, method, params, sessionId })); });
const target = (await send("Target.createTarget", { url: "about:blank" })).result.targetId;
const s = (await send("Target.attachToTarget", { targetId: target, flatten: true })).result.sessionId;
await send("Page.enable", {}, s);
await send("Emulation.setDeviceMetricsOverride", { width: 1024, height: 500, deviceScaleFactor: 1, mobile: false }, s);
let failed = [];
for (const loc of only.length ? only : Object.keys(play)) {
  try {
    const f = path.join(tmp, loc + ".html"); fs.writeFileSync(f, page(loc, play[loc]));
    await send("Page.navigate", { url: url(f) }, s);
    let res; for (let i = 0; i < 60 && !res; i++) { await sleep(500); res = (await send("Runtime.evaluate", { expression: `location.href.endsWith(${JSON.stringify("/" + loc + ".html")})&&document.readyState==="complete"` }, s)).result?.result?.value; }
    const fit = (await send("Runtime.evaluate", { expression: FIT, awaitPromise: true, returnByValue: true }, s)).result?.result?.value;
    await sleep(700);
    const r = await send("Page.captureScreenshot", { format: "jpeg", quality: 95 }, s);
    fs.writeFileSync(path.join(out, loc + ".jpg"), Buffer.from(r.result.data, "base64"));
    console.log(loc, "| headline px, text px, lines, lines, fit, icon:", fit);
    if (!res || !fit || /DOES NOT/.test(fit)) failed.push(loc);
  } catch (e) { console.log(loc, e.message); failed.push(loc); }
}
console.log("ALL DONE headers" + (failed.length ? " | check: " + failed.join(" ") : ""));
process.exit(failed.length ? 1 : 0);
