/* Copies the web reader (../quran-anywhere) into www/ for Capacitor and Electron, and adds the app layer (native/native.js).
   The reader is never edited here: everything the apps need on top is in native/. www/ is generated, never committed. */
import { cpSync, rmSync, mkdirSync, readFileSync, writeFileSync, existsSync, readdirSync, statSync } from "node:fs";
import { createHash } from "node:crypto";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, "..");
const src = process.env.READER_DIR ? resolve(process.env.READER_DIR) : resolve(root, "../quran-anywhere");
const out = join(root, "www");

if (!existsSync(join(src, "index.html"))) { console.error("Reader not found at " + src); process.exit(1); }
rmSync(out, { recursive: true, force: true });
mkdirSync(out, { recursive: true });

// only what the page needs (no rules, docs, graph, embed demo, site-only pages)
const files = ["index.html", "i18n.js", "app.css", "app.js", "offline.js", "progress.js", "ring.js", "sw.js", "gq-api.js", "analytics.js", "site.js", "site.css", "login.js", "login.css", "site.webmanifest", "favicon.ico", "privacy.html"];
const dirs = ["data", "fonts", "img", "lang"];
for (const f of files) if (existsSync(join(src, f))) cpSync(join(src, f), join(out, f));
for (const d of dirs) cpSync(join(src, d), join(out, d), { recursive: true });

// the app layer: loaded first, so it can set the reader's switches before the reader reads them
cpSync(join(root, "native"), join(out, "native"), { recursive: true });
let html = readFileSync(join(out, "index.html"), "utf8");
// versioned by content: Android keeps the reader's service worker between app updates, and it must never serve an older native.js
const nativeV = createHash("sha1").update(readFileSync(join(root, "native/native.js"))).digest("hex").slice(0, 8);
const tag = '<script src="native/native.js?v=' + nativeV + '"></script>\n';
if (!html.includes("native/native.js")) html = html.replace(/<script>\s*\/\* Links like/, tag + "<script>\n/* Links like");
if (!html.includes("native/native.js")) { console.error("Could not place native.js in index.html"); process.exit(1); }
// the reader's own scripts wait until native.js has set the platform up (it loads them in the same order)
const held = ["gq-api.js", "analytics.js", "progress.js", "ring.js", "offline.js", "app.js", "site.js", "login.js"];
for (const f of held) html = html.replace(new RegExp('<script src="(' + f.replace(".", "\\.") + '[^"]*)"[^>]*></script>'), '<script type="text/gq-defer" src="$1"></script>');
if ((html.match(/text\/gq-defer/g) || []).length !== held.length) { console.error("Not every reader script could be held back"); process.exit(1); }
// the bundle's version (shown to native.js as <meta name="gq-bundle">): a hash of every file, so a changed file always means a new version
// and the same files never look like an update. native.js compares it with latest.json from the update host (see scripts/make-ota.mjs).
const walk = d => readdirSync(d).sort().flatMap(n => { const p = join(d, n); return statSync(p).isDirectory() ? walk(p) : [p]; });
const all = createHash("sha1"); for (const f of walk(out)) { all.update(f.slice(out.length)); all.update(f === join(out, "index.html") ? html : readFileSync(f)); }
const bundle = "b" + all.digest("hex").slice(0, 10);
html = html.replace("<head>", '<head>\n<meta name="gq-bundle" content="' + bundle + '">');
if (!html.includes("gq-bundle")) { console.error("Could not place the bundle version in index.html"); process.exit(1); }
writeFileSync(join(out, "index.html"), html);
writeFileSync(join(out, "gq-bundle.json"), JSON.stringify({ version: bundle }) + "\n");
console.log("www/ ready from " + src + " (bundle " + bundle + ")");
