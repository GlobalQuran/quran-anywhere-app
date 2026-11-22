/* Tests the desktop update logic (electron/ota.js) with plain Node: a local server plays globalquran.com/app-updates.
 *   node scripts/test-ota-desktop.mjs
 * Covers: download + unpack + switch + keep, up to date, bad checksum, bundle that never comes up (rolled back, never retried), shell too old,
 * a zip that tries to write outside its folder, a bundle with the wrong version inside, an address on another host. */
import { createRequire } from "node:module";
import http from "node:http";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
const require = createRequire(import.meta.url);
const { createOta } = require("../electron/ota.js");
const AdmZip = require("adm-zip");

let fails = 0;
const eq = (name, got, want) => { const ok = JSON.stringify(got) === JSON.stringify(want); if (!ok) fails++; console.log((ok ? "ok   " : "FAIL ") + name + (ok ? "" : "  got " + JSON.stringify(got) + " want " + JSON.stringify(want))); };
const has = (name, got, part) => { const ok = String(got).includes(part); if (!ok) fails++; console.log((ok ? "ok   " : "FAIL ") + name + (ok ? "" : "  got " + JSON.stringify(got) + " want text " + part)); };

const mkBundle = (version, extra = (z) => {}, metaVersion = version) => {
  const z = new AdmZip();
  z.addFile("index.html", Buffer.from('<html><head>\n<meta name="gq-bundle" content="' + metaVersion + '"></head><body>reader ' + version + '</body></html>'));
  z.addFile("gq-bundle.json", Buffer.from(JSON.stringify({ version }) + "\n"));
  extra(z); return z.toBuffer();
};
const sha = (b) => crypto.createHash("sha256").update(b).digest("hex");

let latest = null, files = {};
const server = http.createServer((req, res) => {
  const p = req.url.split("?")[0];
  if (p === "/app-updates/latest.json" && latest) { res.end(JSON.stringify(latest)); return; }
  const f = files[p]; if (f) { res.end(f); return; }
  res.statusCode = 404; res.end("no");
}).listen(0, "127.0.0.1");
await new Promise((r) => server.on("listening", r));
const base = "http://127.0.0.1:" + server.address().port;
const fetchBuffer = async (url, max) => { const r = await fetch(url); if (!r.ok) throw new Error("HTTP " + r.status); const b = Buffer.from(await r.arrayBuffer()); if (b.length > max) throw new Error("too large"); return b; };

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), "gq-ota-"));
const bundled = path.join(tmp, "app-www"); fs.mkdirSync(bundled);
fs.writeFileSync(path.join(bundled, "index.html"), "<html>bundled</html>"); fs.writeFileSync(path.join(bundled, "gq-bundle.json"), '{"version":"baaaaaaaaaa"}');
const userData = path.join(tmp, "user");
const make = (shell = 1) => createOta({ userData, bundled, shell, base, fetchBuffer });
const publish = (version, zip, over = {}) => { files["/app-updates/bundle-" + version + ".zip"] = zip; latest = Object.assign({ version, url: base + "/app-updates/bundle-" + version + ".zip", sha256: sha(zip), minShell: 2, minDesktopShell: 1 }, over); };

// 1. nothing published, then a good bundle
let o = make();
has("no update published", await o.check(), "check failed");
eq("serves the copy in the app", o.root(), bundled); eq("running version", o.version(), "baaaaaaaaaa");
publish("b1111111111", mkBundle("b1111111111"));
has("downloads and unpacks", await o.check(), "ready, used from the next start");
eq("still serving the old one until the next start", o.root(), bundled);
o = make();                                                               // the app is started again
eq("promote switches", o.promote(), "b1111111111");
eq("now serving the new bundle", fs.readFileSync(path.join(o.root(), "index.html"), "utf8").includes("reader b1111111111"), true);
o.ready("b1111111111"); eq("kept after ready", o.state().trying, null);
has("same version is up to date", await o.check(), "up to date");
o = make(); eq("a later start keeps it", [o.promote(), o.version()], ["", "b1111111111"]);

// 2. bad checksum
publish("b2222222222", mkBundle("b2222222222"), { sha256: "0".repeat(64) });
has("bad checksum dropped", await o.check(), "checksum");
eq("nothing left behind", fs.existsSync(path.join(userData, "ota", "bundle-b2222222222")), false);

// 3. a bundle that never comes up is rolled back and never tried again
publish("b3333333333", mkBundle("b3333333333"));
has("good one downloaded", await o.check(), "ready");
o = make(); eq("switch", o.promote(), "b3333333333");
o = make();                                                               // closed or crashed without ready()
eq("rolled back on the next start", [o.promote(), o.root()], ["", bundled]);
eq("remembered as bad", o.state().bad, ["b3333333333"]);
has("not fetched again", await o.check(), "failed before");

// 4. shell too old
publish("b4444444444", mkBundle("b4444444444"), { minDesktopShell: 5 });
has("shell too old", await make(1).check(), "needs a newer desktop app");

// 5. zip that writes outside its folder
// adm-zip cleans names when adding, so the entry is added as "xxescape.txt" and renamed to "../escape.txt" inside the zip bytes (same length)
const evil = mkBundle("b5555555555", (z) => z.addFile("xxescape.txt", Buffer.from("x")));
for (let i = evil.indexOf("xxescape.txt"); i >= 0; i = evil.indexOf("xxescape.txt", i + 1)) evil.write("../escape.txt", i);
publish("b5555555555", evil);
has("unsafe zip refused", await make().check(), "unpack failed");
eq("nothing written outside", fs.existsSync(path.join(userData, "ota", "escape.txt")) || fs.existsSync(path.join(userData, "escape.txt")), false);

// 6. bundle whose own version differs from the one announced
publish("b6666666666", mkBundle("b6666666666", () => {}, "b7777777777"));
has("wrong version inside refused", await make().check(), "unpack failed");

// 7. address on another host
publish("b8888888888", mkBundle("b8888888888"), { url: "https://example.com/bundle.zip" });
has("other host ignored", await make().check(), "not from our site");

server.close(); fs.rmSync(tmp, { recursive: true, force: true });
console.log(fails ? fails + " FAILED" : "all passed"); process.exit(fails ? 1 : 0);
