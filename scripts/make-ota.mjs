/* Packs www/ into an over-the-air bundle for the installed apps (iPhone, iPad, Android and the desktop apps).
 *   npm run ota           -> ota/bundle-<version>.zip and ota/latest.json
 * Publish: copy ota/ to the site as /app-updates/ (microservices/gq-link-previews/deploy.sh does it when OTA_DIR is set).
 * The apps read /app-updates/latest.json on launch (desktop: electron/ota.js); a newer version is downloaded, checked against sha256, and used from the next time the app is opened.
 * An update cannot change the native part of the app (plugins, permissions, icon): those need a store release. */
import { createHash } from "node:crypto";
import { readFileSync, writeFileSync, rmSync, mkdirSync, existsSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const www = join(root, "www"), out = join(root, "ota");
if (!existsSync(join(www, "gq-bundle.json"))) { console.error("Run npm run web first."); process.exit(1); }
const { version } = JSON.parse(readFileSync(join(www, "gq-bundle.json"), "utf8"));
const cfg = JSON.parse(readFileSync(join(root, "ota.json"), "utf8"));
const HOST = process.env.OTA_HOST || "https://globalquran.com/app-updates";

rmSync(out, { recursive: true, force: true }); mkdirSync(out, { recursive: true });
const name = "bundle-" + version + ".zip", zip = join(out, name);
execFileSync("zip", ["-qr", "-X", zip, "."], { cwd: www });                   // index.html must sit at the top of the zip
const sha256 = createHash("sha256").update(readFileSync(zip)).digest("hex");
const latest = { version, url: HOST + "/" + name, sha256, minShell: cfg.minShell, minDesktopShell: cfg.minDesktopShell || 1, built: new Date().toISOString() };
writeFileSync(join(out, "latest.json"), JSON.stringify(latest, null, 1) + "\n");
console.log("ota/" + name + "  " + Math.round(readFileSync(zip).length / 1024) + " KB\n" + JSON.stringify(latest));
