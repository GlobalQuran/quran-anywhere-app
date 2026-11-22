/* Over-the-air updates for the desktop apps (Windows, Mac, Linux). The same bundles as the phone apps: `npm run ota` makes ota/latest.json and
 * ota/bundle-<version>.zip, published at https://globalquran.com/app-updates/.
 *
 * How it works (no Electron code in here, so it can be tested with plain Node: scripts/test-ota-desktop.mjs):
 *  - check(): read latest.json; if its version differs from the running one, the shell is new enough (minDesktopShell) and it did not fail before,
 *    download the zip, check its sha256 and that index.html carries the same <meta name="gq-bundle">, unpack it into <userData>/ota/bundle-<version>.
 *  - promote(): at the next start (or when a closed window is opened again on a Mac) the unpacked bundle becomes the one that is served.
 *  - ready(): the reader tells the main process it came up; only then is the new bundle kept. If it does not (crash, blank page, 20 s timeout),
 *    rollback() goes back to the copy inside the app, remembers the version as bad and never fetches it again.
 * Only the web part is updated. A change to the shell (this folder, Electron itself) needs a new installer: raise minDesktopShell in ota.json then. */
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");

const MAX_ZIP = 80 * 1024 * 1024, MAX_UNPACKED = 250 * 1024 * 1024;

function createOta({ userData, bundled, shell, base, fetchBuffer, log = () => {} }) {
  const dir = path.join(userData, "ota"), stateFile = path.join(dir, "state.json");
  const vdir = (v) => path.join(dir, "bundle-" + v);
  const ok = (v) => /^b[0-9a-f]{6,40}$/.test(v);
  let st = { current: null, next: null, trying: null, bad: [] };
  try { st = Object.assign(st, JSON.parse(fs.readFileSync(stateFile, "utf8"))); } catch (e) {}
  const save = () => { fs.mkdirSync(dir, { recursive: true }); fs.writeFileSync(stateFile, JSON.stringify(st)); };
  const rm = (p) => { try { fs.rmSync(p, { recursive: true, force: true }); } catch (e) {} };
  const valid = (v) => v && ok(v) && fs.existsSync(path.join(vdir(v), "index.html"));
  const bundleVersion = (root) => { try { return JSON.parse(fs.readFileSync(path.join(root, "gq-bundle.json"), "utf8")).version || ""; } catch (e) { return ""; } };

  const api = {
    state: () => st,
    /** the folder the reader is served from right now */
    root: () => (valid(st.current) ? vdir(st.current) : bundled),
    version: () => bundleVersion(api.root()),
    /** at start: take back a bundle that never came up, then switch to a downloaded one. Returns the version switched to, or "". */
    promote() {
      if (st.trying) { log("bundle " + st.trying + " did not come up last time; back to the copy in the app"); api.rollback(); }
      if (valid(st.next)) { st.current = st.next; st.trying = st.next; st.next = null; save(); log("now using bundle " + st.current); return st.current; }
      if (st.next) { st.next = null; save(); }
      if (st.current && !valid(st.current)) { st.current = null; save(); }
      return "";
    },
    /** the reader came up: keep the bundle, drop the others */
    ready(version) {
      if (!st.trying || version !== st.trying) return;
      st.trying = null; save();
      try { for (const n of fs.readdirSync(dir)) if (n.startsWith("bundle-") && n !== "bundle-" + st.current && n !== "bundle-" + st.next) rm(path.join(dir, n)); } catch (e) {}
      log("bundle " + version + " is up");
    },
    /** go back to the copy inside the app and never try this bundle again */
    rollback() {
      const v = st.trying || st.current;
      if (v) { if (!st.bad.includes(v)) st.bad.push(v); st.bad = st.bad.slice(-20); rm(vdir(v)); }
      st.current = null; st.trying = null; save();
      return v || "";
    },
    /** look for a newer bundle and unpack it for the next start. Returns a short text saying what happened. */
    async check() {
      let m;
      try { m = JSON.parse((await fetchBuffer(base + "/app-updates/latest.json?t=" + Date.now(), 1e6)).toString("utf8")); } catch (e) { return "check failed: " + (e.message || e); }
      if (!m || !ok(m.version) || !m.url || !m.sha256) return "no update published";
      if (m.version === api.version() || m.version === st.next) return "up to date";
      if (st.bad.includes(m.version)) return m.version + " failed before; skipped";
      if (shell < (m.minDesktopShell || 1)) return m.version + " needs a newer desktop app (" + shell + " < " + m.minDesktopShell + ")";
      let u; try { u = new URL(m.url); } catch (e) { return "bad address"; }
      if (u.origin !== new URL(base).origin) return "ignored, not from our site";
      let zip;
      try { zip = await fetchBuffer(m.url, MAX_ZIP); } catch (e) { return "download failed: " + (e.message || e); }
      if (crypto.createHash("sha256").update(zip).digest("hex") !== String(m.sha256).toLowerCase()) return "download does not match its checksum; dropped";
      const tmp = vdir(m.version) + ".tmp"; rm(tmp);
      try {
        const AdmZip = require("adm-zip"); const z = new AdmZip(zip); let total = 0;
        fs.mkdirSync(tmp, { recursive: true });
        for (const e of z.getEntries()) {
          const out = path.normalize(path.join(tmp, e.entryName));
          if (out !== tmp && !out.startsWith(tmp + path.sep)) throw new Error("unsafe path in zip");
          if (e.isDirectory) { fs.mkdirSync(out, { recursive: true }); continue; }
          total += e.header.size; if (total > MAX_UNPACKED) throw new Error("zip too large");
          fs.mkdirSync(path.dirname(out), { recursive: true }); fs.writeFileSync(out, e.getData());
        }
        const html = fs.readFileSync(path.join(tmp, "index.html"), "utf8");
        if (!html.includes('name="gq-bundle" content="' + m.version + '"') || bundleVersion(tmp) !== m.version) throw new Error("bundle does not carry version " + m.version);
        rm(vdir(m.version)); fs.renameSync(tmp, vdir(m.version));
      } catch (e) { rm(tmp); return "unpack failed: " + (e.message || e); }
      st.next = m.version; save();
      return m.version + " ready, used from the next start";
    },
  };
  return api;
}

module.exports = { createOta };
