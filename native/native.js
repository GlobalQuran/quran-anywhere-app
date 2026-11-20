/* Global Quran app layer. Loaded first, before the reader; tells the reader where it runs and fills the gaps of each platform.
 *
 * The reader (../quran-anywhere) is never edited for the apps. What the apps need on top lives here:
 *   - switches the reader reads (usage statistics on, links stay in the app)
 *   - iPhone / iPad: the web view has no service worker, so the Offline library would have nothing to serve saved files from.
 *     This file gives the reader the same Cache Storage it already uses, kept as real files on the device (Library, not backed up),
 *     and points audio, fonts and data requests at those files. Android and desktop use the service worker as the website does.
 * The reader's own scripts are held back (type="text/gq-defer", set by scripts/sync-web.mjs) until this layer is ready.
 */
(function () {
  "use strict";
  var cap = window.Capacitor;
  var native = !!(cap && cap.isNativePlatform && cap.isNativePlatform());
  var electron = !!window.gqElectron;
  var platform = electron ? "desktop" : native ? cap.getPlatform() : "web";   // "ios" | "android" | "desktop" | "web"
  window.GQ_APP = { native: native, electron: electron, platform: platform };
  if (native || electron) {
    window.GQ_GA = true;       // usage statistics are on in the apps (the reader runs them by itself only on globalquran.com)
    window.GQ_URLS = "hash";   // links stay inside the app
  }

  /* ---------- hold the reader's scripts until the layer is ready ---------- */
  function loadReader() {
    var list = [].slice.call(document.querySelectorAll('script[type="text/gq-defer"]'));
    (function next() {
      var old = list.shift(); if (!old) return;
      var s = document.createElement("script");
      s.src = old.getAttribute("src"); s.async = false;
      s.onload = s.onerror = next;
      old.parentNode.replaceChild(s, old);
    })();
  }
  function boot() {
    var ready = platform === "ios" ? iosStore().catch(function (e) { console.log("[gq] offline store failed: " + e); }) : Promise.resolve();
    ready.then(loadReader);
  }
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", boot); else boot();

  /* ---------- iPhone / iPad: saved files on the device ---------- */
  function iosStore() {
    var P = cap.Plugins, FS = P.Filesystem, GS = P.GqStore;
    var DIR = "LIBRARY", ROOT = "gq-offline", BUCKET = "gq-offline";
    var index = {};            // url -> { f: file name, t: content type }
    var root = "";             // file:// address of the folder
    var dirty = 0, saveT = 0;
    var realCaches = window.caches, realFetch = window.fetch.bind(window);

    var hash = function (s) { var h1 = 0xdeadbeef, h2 = 0x41c6ce57; for (var i = 0; i < s.length; i++) { var c = s.charCodeAt(i); h1 = Math.imul(h1 ^ c, 2654435761); h2 = Math.imul(h2 ^ c, 1597334677); } h1 = Math.imul(h1 ^ (h1 >>> 16), 2246822507) ^ Math.imul(h2 ^ (h2 >>> 13), 3266489909); h2 = Math.imul(h2 ^ (h2 >>> 16), 2246822507) ^ Math.imul(h1 ^ (h1 >>> 13), 3266489909); return (4294967296 * (2097151 & h2) + (h1 >>> 0)).toString(36); };
    var extOf = function (u) { var m = /\.([a-z0-9]{2,5})(?:[?#]|$)/i.exec(u); return m ? "." + m[1].toLowerCase() : ""; };
    var urlOf = function (r) { return typeof r === "string" ? r : r && r.url ? r.url : String(r); };
    var fileUrl = function (name) { return cap.convertFileSrc(root + "/" + name); };
    var local = function (u) { var e = index[u]; return e ? fileUrl(e.f) : null; };

    function saveIndex(now) {
      dirty = 1; clearTimeout(saveT);
      var go = function () { dirty = 0; return FS.writeFile({ path: ROOT + "/index.json", directory: DIR, data: JSON.stringify(index), encoding: "utf8", recursive: true }).catch(function () {}); };
      if (now) return go(); saveT = setTimeout(go, 600);
    }
    addEventListener("pagehide", function () { if (dirty) saveIndex(true); });
    document.addEventListener("visibilitychange", function () { if (document.hidden && dirty) saveIndex(true); });

    var b64 = function (blob) { return new Promise(function (ok, no) { var r = new FileReader(); r.onload = function () { var s = String(r.result); ok(s.slice(s.indexOf(",") + 1)); }; r.onerror = no; r.readAsDataURL(blob); }); };

    /* the Cache Storage the reader's Offline library uses (match, put, delete, keys), backed by files */
    var NativeCache = {
      match: function (req) {
        var u = urlOf(req), e = index[u]; if (!e) return Promise.resolve(undefined);
        return realFetch(fileUrl(e.f)).then(function (r) { return r.blob(); }).then(function (b) { return new Response(b, { status: 200, headers: { "Content-Type": e.t || b.type || "application/octet-stream" } }); }, function () { return undefined; });
      },
      put: function (req, res) {
        var u = urlOf(req);
        return res.blob().then(function (blob) {
          var name = hash(u) + extOf(u);
          return b64(blob).then(function (data) { return FS.writeFile({ path: ROOT + "/" + name, directory: DIR, data: data, recursive: true }); }).then(function () {
            index[u] = { f: name, t: res.headers.get("Content-Type") || blob.type || "" }; saveIndex();
          });
        });
      },
      delete: function (req) {
        var u = urlOf(req), e = index[u]; if (!e) return Promise.resolve(false);
        delete index[u]; saveIndex();
        return FS.deleteFile({ path: ROOT + "/" + e.f, directory: DIR }).then(function () { return true; }, function () { return true; });
      },
      keys: function () { return Promise.resolve(Object.keys(index).map(function (u) { return new Request(u); })); },
    };
    var shim = {
      open: function (name) { return name === BUCKET ? Promise.resolve(NativeCache) : realCaches.open(name); },
      has: function (name) { return name === BUCKET ? Promise.resolve(Object.keys(index).length > 0) : realCaches.has(name); },
      keys: function () { return realCaches.keys(); },
      match: function (req, o) { return NativeCache.match(req).then(function (r) { return r || realCaches.match(req, o); }); },
      delete: function (name) {
        if (name !== BUCKET) return realCaches.delete(name);
        index = {}; saveIndex();
        return FS.rmdir({ path: ROOT, directory: DIR, recursive: true }).catch(function () {}).then(function () { return setup(); }).then(function () { return true; });
      },
    };
    try { Object.defineProperty(window, "caches", { value: shim, configurable: true, writable: true }); } catch (e) { window.caches = shim; }

    /* no service worker here: give the reader a stand-in so the Offline library switches on (the app's own files are already inside the app) */
    try { Object.defineProperty(navigator, "serviceWorker", { value: { register: function () { return Promise.resolve({ active: null }); }, ready: Promise.resolve({ active: null }), controller: null, addEventListener: function () {}, removeEventListener: function () {} }, configurable: true }); } catch (e) {}

    /* real free space, as the reader's "space left" line expects it */
    try {
      var est = function () { return GS.freeSpace().then(function (r) { return { quota: r.free, usage: 0 }; }); };
      if (navigator.storage) navigator.storage.estimate = est; else Object.defineProperty(navigator, "storage", { value: { estimate: est, persist: function () { return Promise.resolve(true); } }, configurable: true });
    } catch (e) {}

    /* serving: data files by fetch, recitations by <audio>, fonts by the style the reader adds */
    window.fetch = function (input, init) {
      try { var u = urlOf(input), m = (init && init.method) || (input && input.method) || "GET"; if (m === "GET") { var l = local(u); if (l) return realFetch(l); } } catch (e) {}
      return realFetch(input, init);
    };
    var d = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, "src");
    Object.defineProperty(HTMLMediaElement.prototype, "src", { configurable: true, enumerable: d.enumerable, get: d.get, set: function (v) { var l = local(String(v)); d.set.call(this, l || v); } });
    /* fonts: the web view does not finish a font whose address points at a saved file, so a saved page font is read from its file and handed over as bytes
       (FontFace) in place of the @font-face rule the reader writes. The rule is swapped at the moment the reader adds its style (before the reader asks
       for the font), and the reader's own document.fonts.load waits for the saved font. */
    var pendingFonts = {};
    var faceRule = /@font-face\{font-family:([^;]+);src:url\(\s*(["']?)(https?:[^)"']+?)\2\s*\)[^}]*\}/g;
    var appendChild = Node.prototype.appendChild;
    Node.prototype.appendChild = function (n) {
      try {
        if (n && n.nodeType === 3 && this.nodeName === "STYLE" && n.nodeValue.indexOf("fonts/qcf/") >= 0) {
          n.nodeValue = n.nodeValue.replace(faceRule, function (all, fam, q, u) {
            var l = local(u); if (!l) return all;
            fam = fam.trim();
            pendingFonts[fam] = realFetch(l).then(function (r) { return r.arrayBuffer(); }).then(function (buf) {
              var ff = new FontFace(fam, buf, { display: "block" });
              return ff.load().then(function () { document.fonts.add(ff); });
            }).catch(function (e) { console.log("[gq] saved font not used (" + fam + "): " + e); });
            return "";
          });
        }
      } catch (e) {}
      return appendChild.call(this, n);
    };
    var fontsLoad = document.fonts.load.bind(document.fonts);
    document.fonts.load = function (f, t) {
      var p = pendingFonts[String(f).trim().split(/\s+/).pop().replace(/["']/g, "")];
      return p ? p.then(function () { return fontsLoad(f, t); }) : fontsLoad(f, t);
    };

    function setup() {
      return FS.mkdir({ path: ROOT, directory: DIR, recursive: true }).catch(function () {}).then(function () { return FS.getUri({ path: ROOT, directory: DIR }); }).then(function (r) {
        root = r.uri.replace(/\/$/, "");
        return GS.excludeFromBackup({ path: root }).catch(function () {});
      });
    }
    return setup().then(function () {
      return FS.readFile({ path: ROOT + "/index.json", directory: DIR, encoding: "utf8" }).then(function (r) { try { index = JSON.parse(r.data) || {}; } catch (e) { index = {}; } }, function () { index = {}; });
    }).then(function () {
      window.GQ_STORE = { count: function () { return Object.keys(index).length; }, local: local };
    });
  }
})();
