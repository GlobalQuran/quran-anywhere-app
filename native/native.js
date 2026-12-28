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
  /* API key per app, so the admin usage pages show which one is used most (web, ios, android, mac, windows, linux, quest, visionos).
   * The reader (gq-api.js) sends window.GQ_API_KEY with every request. Identification keys, not secrets (they sit in every copy of the app).
   * A build that has no key here (older apps) keeps working as before: the API lets the apps in without one for now (rules/api.md). */
  var KEYS = { ios: "gq_ios_2246b2d4b8642107ec6a8a347430939e", android: "gq_android_32e7af9243429bceface60400170fbca", mac: "gq_mac_934eca0eb0bf63ee87df6b84a6e305a3", windows: "gq_windows_55d874ed221d0fccd55004bf396e6f0d", linux: "gq_linux_4ccc09bb7dba01141a54cde0150640d3" };
  var kind = electron ? ({ darwin: "mac", win32: "windows", linux: "linux" })[window.gqElectron.platform] : native ? platform : "";
  if (kind && KEYS[kind] && !window.GQ_API_KEY) window.GQ_API_KEY = KEYS[kind];
  window.GQ_APP.key = kind;

  if (native || electron) {
    window.GQ_GA = true;       // usage statistics are on in the apps (the reader runs them by itself only on globalquran.com)
    window.GQ_URLS = "hash";   // links stay inside the app
    try { var da = localStorage.getItem("gq.dev.auth"), dl = localStorage.getItem("gq.dev.login"); if (da) window.GQ_AUTH_URL = da; if (dl) window.GQ_LOGIN_URL = dl; } catch (e) {}   // testing against a local login service (only localhost addresses are accepted, see okHost)
    window.GQ_SITE = false;    // no GlobalQuran.com top bar (Quran / Salat / For developers / Donate / V5) or site footer links in any app (the web view's host is "localhost", which the reader treats as a test site)
  }

  /* ---------- over-the-air updates (iPhone, iPad, Android) ----------
   * The apps carry a copy of the reader, but a newer copy can be handed to them without a store release: on launch (and when the app comes back to the
   * front, at most every 6 hours) the app reads <site>/app-updates/latest.json; if its version differs from the one running (<meta name="gq-bundle">)
   * the zip is downloaded, checked against its sha256 and used from the next time the app goes to the background (or is started). Only the web part
   * changes: a bundle that needs a newer native part says so with minShell (app build number) and older apps skip it. Safety: the updater plugin
   * rolls back to the previous bundle if a new one does not call notifyAppReady() within 15 s, and never tries a bundle that failed again.
   * Made by `npm run ota`, see README. */
  var meta = document.querySelector('meta[name="gq-bundle"]');
  window.GQ_BUNDLE = meta ? meta.content : "";
  function ota() {
    var P = cap.Plugins, U = P.CapacitorUpdater, A = P.App;
    if (!U) return;
    U.notifyAppReady().catch(function () {});   // first of all, on every start: without it the updater takes the new bundle back
    var base; try { base = new URL(localStorage.getItem("gq.dev.ota") || "https://globalquran.com").origin; } catch (e) { base = "https://globalquran.com"; }
    if (!/^https:\/\/([a-z0-9-]+\.)*globalquran\.com$|^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(base)) base = "https://globalquran.com";
    var pending = null, pendingV = "", lastCheck = 0, busy = false;
    // a bundle that was switched to and did not come up (the updater took it back and deleted it) is remembered here, so it is never fetched again
    var bad = []; try { bad = JSON.parse(localStorage.getItem("gq.ota.bad") || "[]"); var tried = localStorage.getItem("gq.ota.trying"); if (tried) { if (tried !== window.GQ_BUNDLE && bad.indexOf(tried) < 0) bad.push(tried); localStorage.removeItem("gq.ota.trying"); localStorage.setItem("gq.ota.bad", JSON.stringify(bad.slice(-20))); } } catch (e) {}
    var say = function (m) { console.log("[gq] update: " + m); };
    function check() {
      if (busy || pending || Date.now() - lastCheck < 6 * 3600e3 && !window.GQ_OTA_FORCE) return;
      busy = true; lastCheck = Date.now();
      fetch(base + "/app-updates/latest.json?t=" + Date.now(), { cache: "no-store" }).then(function (r) { return r.ok ? r.json() : null; }).then(function (m) {
        if (!m || !m.version || !m.url || !m.sha256 || m.version === window.GQ_BUNDLE || bad.indexOf(m.version) >= 0) return;
        if (new URL(m.url).origin !== base) return say("ignored, not from our site");
        return A.getInfo().then(function (info) {
          if ((parseInt(info.build, 10) || 0) < (m.minShell || 1)) return say(m.version + " needs a newer app (" + info.build + " < " + m.minShell + ")");
          return U.list().then(function (l) {
            var have = (l.bundles || []).filter(function (b) { return b.version === m.version; })[0];
            if (have && have.status === "error") return say(m.version + " failed before; skipped");
            return have || U.download({ url: m.url, version: m.version, checksum: m.sha256 });
          }).then(function (b) { return U.next({ id: b.id }).then(function () { pending = b.id; pendingV = m.version; say(m.version + " ready, used when the app next goes to the background"); }); });
        });
      }).catch(function (e) { say("check failed: " + (e && e.message || e)); }).then(function () { busy = false; });
    }
    function apply() {
      if (!pending) return; var id = pending, v = pendingV; pending = null;
      try { localStorage.setItem("gq.ota.trying", v); } catch (e) {}
      // Android keeps the reader's service worker, whose copy of the page would otherwise answer first; the saved surahs and recitations (gq-offline) stay
      (window.caches && caches.keys ? caches.keys().then(function (ks) { return Promise.all(ks.filter(function (k) { return k.indexOf("gq-shell-") === 0; }).map(function (k) { return caches.delete(k); })); }) : Promise.resolve())
        .catch(function () {}).then(function () { return U.set({ id: id }); }).catch(function (e) { say("could not switch: " + (e && e.message || e)); });
    }
    A.addListener("appStateChange", function (s) { if (s.isActive) check(); else apply(); });
    window.GQ_OTA = { check: function () { window.GQ_OTA_FORCE = true; lastCheck = 0; check(); }, apply: apply };
    setTimeout(check, 6000);
  }
  if (native && (platform === "ios" || platform === "android")) { try { ota(); } catch (e) { console.log("[gq] updater failed: " + e); } }

  /* ---------- desktop updates ---------- the main process (electron/ota.js) serves the newest bundle that came up; the reader says it did, below, once its scripts have loaded. */

  /* ---------- iPhone / iPad: the page stays below the status bar ----------
   * The web view insets the page below the status bar and above the home indicator (capacitor.config.json ios.contentInset "always") while the reader's
   * viewport is "cover". On some launches iOS leaves the scroll view at 0 instead of minus the top inset: the page starts under the clock, the web view
   * then counts the visible area one status bar taller than the page (innerHeight > clientHeight) and the reader's 100dvh grows to match, which makes the
   * wrong position a valid one for good. Both halves are needed: the reader is as tall as the page (100%, which does not follow the position), and a page
   * found like this is scrolled back (iOS stops a negative scroll at the inset). A rotation passes through the same odd sizes for a moment, so only a place
   * that stays wrong is moved; and the page can go on believing it is at that negative place when it is already right, so it is then told to go to 0 until
   * it agrees (otherwise taps and pop-ups are measured from the wrong place). */
  function iosInsetGuard() {
    var style = document.createElement("style"); style.textContent = "html .app{height:100%}"; document.head.appendChild(style);
    var root = document.documentElement, soon = 0, since = 0, moves = 0, tries = 0;
    function look() {
      var el = document.activeElement;
      if (el && (el.tagName === "TEXTAREA" || el.tagName === "INPUT" && /^(text|search|email|password|number|tel|url)$/.test(el.type))) return;   // the keyboard moves the page itself
      if (innerHeight - root.clientHeight > 1 || innerWidth - root.clientWidth > 1) {
        if (moves >= 5) return;   // five moves did not help: leave the page alone until it has been right again
        if (!since) since = Date.now();
        else if (Date.now() - since >= 700) { since = 0; moves++; scrollTo(-200, -200); }
        later();
      } else {
        since = 0; moves = 0;
        if (scrollX >= 0 && scrollY >= 0) tries = 0; else if (tries++ < 20) { scrollTo(0, 0); later(); }
      }
    }
    function later() { clearTimeout(soon); soon = setTimeout(look, 300); }
    ["resize", "orientationchange", "pageshow", "load", "scroll"].forEach(function (n) { addEventListener(n, later); });
    document.addEventListener("visibilitychange", later);
    if (window.visualViewport) visualViewport.addEventListener("resize", later);
    setInterval(look, 1000);   // all the time: the move can come without any event (seen in landscape)
  }
  if (native && platform === "ios") { try { iosInsetGuard(); } catch (e) { console.log("[gq] inset guard failed: " + e); } }

  /* ---------- hold the reader's scripts until the layer is ready ---------- */
  function loadReader() {
    var list = [].slice.call(document.querySelectorAll('script[type="text/gq-defer"]'));
    (function next() {
      var old = list.shift();
      if (!old) { if (electron && window.gqElectron.ota) setTimeout(function () { try { window.gqElectron.ota.ready(window.GQ_BUNDLE); } catch (e) {} }, 3000); return; }   // desktop: tell the main process this bundle came up (electron/ota.js)
      var s = document.createElement("script");
      s.src = old.getAttribute("src"); s.async = false;
      s.onload = s.onerror = next;
      old.parentNode.replaceChild(s, old);
    })();
  }
  function boot() {
    var ready = Promise.resolve();
    if (native || electron) ready = ready.then(account).catch(function (e) { console.log("[gq] sign-in layer failed: " + e); });
    if (native) try { nativeLink(); } catch (e) { console.log("[gq] widget link failed: " + e); }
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
    var save = function () { return SS.internalSetItem({ prefixedKey: KEY, data: JSON.stringify(state), access: 2 }).catch(function () {}); };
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
      if (path.indexOf("/api/gq/sync") === 0 || path.indexOf("/api/gq/progress") === 0) {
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

  /* ---------- iPhone and Android: home screen widgets and the car screen ----------
   * The reader tells the native side where the person is, what is playing and in which language; the native side tells the reader what happened
   * while it was away (the car or a widget moved on, a verse was saved from a widget), passes on widget buttons pressed while the reader is the one
   * reciting, and the verse a widget was tapped on. The two players never sound together. Signed in, login.js carries the place to the account. */
  var OPEN = "com.globalquran.app://open";
  var WORDS = ["Continue", "Read", "Play", "Pause", "Save", "Saved", "Ayah {n} of {total}", "Bismillah", "You're offline", "Start reading", "Open the app",
    "Saved surahs play in the app", "Continues in the app", "Previous verse", "Next verse", "Repeat", "Voices", "Verse {n}", "{p} · {n} left", "Finished"];
  function nativeLink() {
    var GS = cap.Plugins && cap.Plugins.GqStore; if (!GS || !(GS.widgetSync || GS.carSync)) return;
    var get = function (k) { try { return localStorage.getItem("gq2." + k) || ""; } catch (e) { return ""; } };
    var raw = function (k) { try { return localStorage.getItem("gq2." + k); } catch (e) { return null; } };   // null = never set
    var quiet = function (p) { if (p && p.catch) p.catch(function () {}); };
    var on = function (name, fn) { try { GS.addListener(name, fn); } catch (e) {} };
    var reader = function (fn) { var a = window.GQApp; if (a && a.ready) a.ready.then(function () { fn(a); }); };
    var ready = false, timer = 0;
    var send = function () {
      clearTimeout(timer);
      if (!GS.widgetSync) {   // an app version from before the widgets: only the car screen to tell
        var p = get("pos").split(":"); quiet(GS.carSync({ surah: +p[0] || 0, ayah: +p[1] || 0, reciter: get("reciter") })); return;
      }
      var app = window.GQApp, L = window.GQL; if (!ready || !app || !L) return;
      var st = app.state(), reciting = app.playing(), words = {}, voice = document.querySelector("#plReciter option:checked");
      WORDS.forEach(function (k) { words[k] = L.t(k); });
      if (window.GQProgress && GQProgress.VERSES && L.tn) GQProgress.VERSES.forEach(function (n) { words[n + " verses"] = L.tn(n, "{n} verse", "{n} verses"); });   // each surah length in its plural form
      quiet(GS.widgetSync({
        pos: get("pos"), at: +get("posAt") || 0, playing: reciting, recited: reciting && !st.saved ? st.playingSurah + ":" + st.playingAyah : "",
        speed: st.speed, repeat: st.repeat === 1, reciter: st.reciter, rtr: raw("rtr") === null ? "auto" : raw("rtr"), reciterName: st.reciter && voice ? voice.textContent.split(" · ")[0].split(" (")[0] : "",
        words: words, rtl: !!L.rtl, arabicNames: ["ar", "fa", "ur"].indexOf(L.ui) >= 0, zero: L.native ? L.zero : 0,
        translation: st.translation, translationRtl: st.translationRtl, saved: app.getBms(), auth: String(window.GQ_AUTH_URL || "")
      }));
    };
    var soon = function () { clearTimeout(timer); timer = setTimeout(send, 120); };
    var pull = function () {
      if (!GS.widgetState) { send(); return; }
      reader(function (app) {
        GS.widgetState().then(function (n) {
          var saves = n.saves || {}, keys = Object.keys(saves), took = Promise.resolve(true);
          if (keys.length) {   // verses saved or removed on a widget
            var bm = app.getBms().filter(function (k) { return saves[k] !== false; });
            keys.forEach(function (k) { if (saves[k] && bm.indexOf(k) < 0) bm.push(k); });
            app.setBms(bm);
            quiet(GS.widgetSaved({ saves: saves, saved: bm }));
          }
          var picked = n.chosen || {};   // speed or repeat picked on a widget or in the car: take it, or this page's own would replace it
          if (picked.speed) app.control("speed", Math.round(picked.speed * 100) / 100);
          if (picked.repeat !== undefined) app.control("verseRepeat", picked.repeat);
          if (picked.voices) app.control("voices", picked.voices);   // the Quran reciter and translation voice picked in the car
          if (n.pos && n.at > (+get("posAt") || 0)) took = app.goTo(n.pos, { at: n.at, quiet: !!n.playing });
          return took;
        }).catch(function () {}).then(function () { ready = true; send(); sendRings(); });
      });
    };
    /* The rings (progress through the surahs): the reader and the native player each keep a copy and join the other's. Needs an app with `progressSync`
     * and a reader with GQRing; without one of them nothing happens. */
    var ringTimer = 0;
    var rings = function () { var R = window.GQRing; return GS.progressSync && R && R.state && R.absorb ? R : null; };
    var takeRings = function (r) { var R = rings(), s = r && r.state; if (typeof s === "string") try { s = JSON.parse(s); } catch (e) { s = null; } if (R && s && s.s) R.absorb(s); };
    var sendRings = function () {
      clearTimeout(ringTimer); ringTimer = 0; var R = rings(); if (!R) return;
      quiet(GS.progressSync({ state: JSON.stringify(R.state.data()), stats: !!(window.GQA && GQA.consent && GQA.consent() === "granted") }).then(takeRings));
    };
    on("nativeProgress", takeRings);
    addEventListener("gq:store", function (e) { if (!(e && e.detail && e.detail.k === "progress")) return; clearTimeout(ringTimer); ringTimer = setTimeout(sendRings, 400); });
    addEventListener("gq:store", function (e) { var k = e && e.detail && e.detail.k; if (["pos", "reciter", "rtr", "bm", "speed", "trs", "lang", "digits", "rdtr"].indexOf(k) >= 0) soon(); });
    addEventListener("gq:audio", soon);
    document.addEventListener("play", function () { if (GS.carPause) quiet(GS.carPause()); }, true);   // the reader started: the native player yields
    document.addEventListener("pause", soon, true);
    on("carPlay", function () { var a = window.GQApp; if (a && a.control) a.control("pause"); else { var el = document.getElementById("audio"); if (el && !el.paused) el.pause(); } });   // the native player started: the reader yields
    on("widgetCommand", function (c) { reader(function (app) { app.control(c.command, c.value); soon(); }); });
    on("nativePlace", function (p) { reader(function (app) { app.goTo(p.pos, { at: p.at, quiet: true }); }); });
    document.addEventListener("visibilitychange", function () { if (!document.hidden) pull(); else { send(); if (ringTimer) sendRings(); } });
    var A = cap.Plugins.App;
    if (A && A.addListener) A.addListener("appUrlOpen", function (e) {   // a widget was tapped: com.globalquran.app://open?ref=2:255&view=read&play=1&voices=1
      if (String(e.url).indexOf(OPEN) !== 0) return;
      var q = new URL(e.url).searchParams;
      var go = function () { if (!window.GQApp) return setTimeout(go, 100); reader(function (app) { app.open(q.get("ref"), { read: q.get("view") === "read", play: q.get("play") === "1", voices: q.get("voices") === "1" }); }); };
      go();
    });
    (function wait() { if (window.GQApp && window.GQApp.ready) pull(); else setTimeout(wait, 150); })();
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
