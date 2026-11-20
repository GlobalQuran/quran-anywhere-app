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
    try { var da = localStorage.getItem("gq.dev.auth"), dl = localStorage.getItem("gq.dev.login"); if (da) window.GQ_AUTH_URL = da; if (dl) window.GQ_LOGIN_URL = dl; } catch (e) {}   // testing against a local login service (only localhost addresses are accepted, see okHost)
    window.GQ_SITE = false;    // no GlobalQuran.com top bar (Quran / Salat / For developers / Donate / V5) or site footer links in any app (the web view's host is "localhost", which the reader treats as a test site)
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
    var ready = Promise.resolve();
    if (native || electron) ready = ready.then(account).catch(function (e) { console.log("[gq] sign-in layer failed: " + e); });
    if (platform === "ios") ready = ready.then(iosStore).catch(function (e) { console.log("[gq] offline store failed: " + e); });
    ready.then(loadReader);
  }
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", boot); else boot();

  /* ---------- sign-in (optional; the reader's own login.js does the screens and the sync) ----------
   * The reader signs in with a cookie on the website, which a phone's web view does not keep for another site. In the apps the login page opens in the
   * system browser (Google and Apple work there, and the app never sees a password) and hands back a one-time code; the code is swapped for a device
   * token kept in the device's secure storage (Keychain / Android Keystore / the desktop's own encryption). From the token the app gets short
   * access tokens, which are added to the reader's calls to the login service (session, sync, sign out). */
  var qs = new URLSearchParams(location.search);   // ?auth= and ?loginurl= point at a local login service for testing (same switches as login.js; only localhost or globalquran.com)
  var okHost = function (v, d) { try { var u = new URL(v); return u.hostname === "localhost" || u.hostname === "127.0.0.1" || /(^|\.)globalquran\.com$/.test(u.hostname) ? u.origin : d; } catch (e) { return d; } };
  var AUTH = okHost(qs.get("auth") || window.GQ_AUTH_URL, "https://api-login.globalquran.com"), LOGIN = okHost(qs.get("loginurl") || window.GQ_LOGIN_URL, "https://login.globalquran.com");
  var RETURN = "com.globalquran.app://auth";

  function phoneAuth() {
    var SS = cap.Plugins.SecureStorage, Browser = cap.Plugins.Browser, App = cap.Plugins.App;
    var KEY = "gq.device", state = null, cur = null, inflight = null;
    var realFetch = window.fetch.bind(window);
    var b64u = function (buf) { var s = ""; new Uint8Array(buf).forEach(function (b) { s += String.fromCharCode(b); }); return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, ""); };
    var rand = function () { return b64u(crypto.getRandomValues(new Uint8Array(32))); };
    var post = function (path, body) { return realFetch(AUTH + path, { method: "POST", headers: { "Content-Type": "application/json" }, credentials: "omit", body: JSON.stringify(body) }); };
    // the plugin's own calls (Keychain on iOS, Android Keystore); the page has no bundler, so its helper class is not available here
    var save = function () { return SS.internalSetItem({ prefixedKey: KEY, data: JSON.stringify(state), access: "afterFirstUnlock" }).catch(function () {}); };
    var clear = function () { state = null; cur = null; return SS.internalRemoveItem({ prefixedKey: KEY }).catch(function () {}); };

    var ready = SS.internalGetItem({ prefixedKey: KEY }).then(function (r) { try { state = r && r.data ? JSON.parse(r.data) : null; } catch (e) { state = null; } }, function () { state = null; });

    function access() {
      return ready.then(function () {
        if (!state) return null;
        if (cur && cur.exp - 60000 > Date.now()) return cur;
        return inflight || (inflight = post("/api/gq/app/refresh", { refresh_token: state.refresh }).then(function (r) {
          if (r.status === 401) return clear().then(function () { return null; });
          if (!r.ok) throw new Error("refresh " + r.status);
          return r.json().then(function (j) { cur = { t: j.token, exp: Date.now() + j.expires_in * 1000 }; state.user = j.user; save(); return cur; });
        }).then(function (v) { inflight = null; return v; }, function (e) { inflight = null; throw e; }));
      });
    }
    function signIn(provider) {
      var verifier = rand(), st = rand();
      return crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier)).then(function (h) {
        var url = new URL(LOGIN + "/");
        url.searchParams.set("mode", "app"); url.searchParams.set("challenge", b64u(h)); url.searchParams.set("redirect_uri", RETURN);
        url.searchParams.set("state", st); url.searchParams.set("reason", "save");
        if (provider) url.searchParams.set("provider", provider);
        if (LOGIN.indexOf("localhost") > 0 || LOGIN.indexOf("127.0.0.1") > 0) console.log("[gq] login url: " + url.toString());   // only when testing against a local login service
        // iPhone and iPad: the system's authentication session (shares Safari's logins, returns to the app without the "Open?" question)
        var getCode = platform === "ios" && cap.Plugins.GqStore && cap.Plugins.GqStore.webSignIn
          ? cap.Plugins.GqStore.webSignIn({ url: url.toString(), scheme: RETURN.split(":")[0] }).then(function (r) {
              var q = new URL(r.url).searchParams;
              if (q.get("state") !== st || !q.get("code")) throw new Error("sign-in was not completed");
              return q.get("code");
            })
          : new Promise(function (ok, no) {
              var handles = [];
              var done = function (fn, v) { handles.forEach(function (x) { try { x.remove(); } catch (e) {} }); try { Browser.close(); } catch (e) {} fn(v); };
              Promise.resolve(App.addListener("appUrlOpen", function (e) {
                if (String(e.url).indexOf(RETURN) !== 0) return;
                var q = new URL(e.url).searchParams;
                if (q.get("state") !== st || !q.get("code")) return done(no, new Error("sign-in was not completed"));
                done(ok, q.get("code"));
              })).then(function (x) { handles.push(x); });
              Promise.resolve(Browser.addListener("browserFinished", function () { setTimeout(function () { done(no, new Error("cancelled")); }, 1200); })).then(function (x) { handles.push(x); });
              Browser.open({ url: url.toString() });
            });
        return getCode.then(function (code) {
          return post("/api/gq/app/token", { code: code, verifier: verifier, device: platform }).then(function (r) {
            if (!r.ok) throw new Error("token " + r.status);
            return r.json();
          });
        }).then(function (j) { state = { refresh: j.refresh_token, user: j.user }; cur = { t: j.token, exp: Date.now() + j.expires_in * 1000 }; return save(); });
      });
    }
    function signOut() {
      var r = state && state.refresh; return clear().then(function () { if (r) post("/api/gq/app/logout", { refresh_token: r }).catch(function () {}); });
    }
    return { access: access, signIn: signIn, signOut: signOut, user: function () { return ready.then(function () { return state && state.user; }); } };
  }

  function account() {
    var auth = electron ? window.gqElectron.auth : phoneAuth();
    if (!auth) return;
    var realFetch = window.fetch.bind(window), realOpen = window.open.bind(window);
    var json = function (status, body) { return new Response(JSON.stringify(body), { status: status, headers: { "Content-Type": "application/json" } }); };
    var withToken = function (input, init, t) {
      var h = new Headers((init && init.headers) || (input && input.headers) || {}); h.set("Authorization", "Bearer " + t);
      return realFetch(typeof input === "string" ? input : input.url, Object.assign({}, init, { headers: h, credentials: "omit" }));
    };
    window.fetch = function (input, init) {
      var u = typeof input === "string" ? input : input && input.url ? input.url : "";
      if (u.indexOf(AUTH + "/") !== 0) return realFetch(input, init);
      var path = u.slice(AUTH.length);
      if (path === "/api/gq/providers") {   // the Google "Continue as" card cannot run inside an app's web view; sign-in goes through the browser
        // if the list cannot be fetched (offline, or the server does not yet allow this app) still offer both; the choice is made in the browser anyway
        return realFetch(input, init).then(function (r) { return r.json().then(function (j) { delete j.googleClientId; return json(200, j); }); })
          .catch(function () { return json(200, { providers: ["google", "apple"] }); });
      }
      if (path === "/api/gq/session") {
        return auth.access().then(function (a) { return auth.user().then(function (user) { return a || user ? json(200, { user: user }) : json(401, { detail: "Authentication required" }); }); },
          function () { return auth.user().then(function (user) { return user ? json(200, { user: user }) : json(401, { detail: "Authentication required" }); }); });   // offline: still signed in on this device
      }
      if (path.indexOf("/api/gq/sync") === 0) {
        return auth.access().then(function (a) { return a ? withToken(input, init, a.t) : json(401, { detail: "Authentication required" }); });
      }
      if (path === "/api/v1/auth/logout") return auth.signOut().then(function () { return json(200, { message: "Logged out successfully" }); });
      return realFetch(input, init);
    };
    // the reader opens its sign-in in a pop-up window; here that becomes the system browser, and the reader is told when it ends
    window.open = function (url, name, feat) {
      if (String(url).indexOf(LOGIN + "/") !== 0) return realOpen(url, name, feat);
      var handle = { closed: false, close: function () {}, focus: function () {} };
      var provider = null; try { provider = new URL(url).searchParams.get("provider"); } catch (e) {}
      auth.signIn(provider).catch(function (e) { console.log("[gq] sign-in: " + e); }).then(function () { handle.closed = true; });
      return handle;
    };
    window.GQ_ACCOUNT = auth;

    /* Deleting the account from inside the app (the stores require it): a link next to "Sign out" in Settings, added whenever the reader draws that row */
    function addDelete() {
      var row = document.querySelector("#tab-settings .sg-side.on");
      if (!row || row.querySelector(".gq-del")) return;
      var b = document.createElement("button"); b.type = "button"; b.className = "sg-link gq-del"; b.textContent = "Delete account"; b.style.marginLeft = "14px";
      b.onclick = function () {
        if (!confirm("Delete your Global Quran account?\n\nYour account and the saved verses, place and settings kept in it are removed from our servers. What is saved on this device stays. This cannot be undone.")) return;
        auth.access().then(function (a) {
          if (!a) throw new Error("signed out");
          return realFetch(AUTH + "/api/gq/account/delete", { method: "POST", headers: { "Content-Type": "application/json", Authorization: "Bearer " + a.t }, credentials: "omit", body: JSON.stringify({ confirm: true }) });
        }).then(function (r) {
          if (!r.ok) throw new Error("delete " + r.status);
          return auth.signOut();
        }).then(function () { alert("Your account has been deleted."); location.reload(); }, function () { alert("Could not delete the account. Check your connection and try again."); });
      };
      row.appendChild(b);
    }
    new MutationObserver(addDelete).observe(document.documentElement, { childList: true, subtree: true });
    addDelete();
  }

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
