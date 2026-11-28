/* Fills Google Play's default store listing in every language from store/phones/play.json and the pictures made by
 * scripts/phone-shots.mjs and scripts/play-headers.mjs. Paste into the signed-in Play Console tab on
 * Store listings > Default store listing > Edit listing (Claude in Chrome, with the owner's OK). It only edits the page:
 * press "Save as draft" yourself, and send for review only when the owner says so (saved changes wait until then).
 *
 * 1. "Manage languages": tick the languages in play.json (en-US goes into the en-GB default).
 * 2. Add two file inputs of our own (below), choose play.json in the first and the pictures in the second, in groups under
 *    10 MB, named <playLocale>-00-header.jpg, <playLocale>-01-read.jpg ... -05-night.jpg.
 * 3. await GQP.text()                      fills name, short and full description of the language on screen
 *    await GQP.pictures(["ar", "bg"])      header and the five phone screenshots; result in GQP.log
 *    The default language already has its own pictures: remove them first (a new one is added beside them, not instead).
 *    A translation shows the default's pictures faded; the first own picture replaces them. */
(() => {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const until = async (fn, ms = 20000) => { const t = Date.now(); while (Date.now() - t < ms) { if (fn()) return true; await sleep(250); } return false; };
  const own = (id, accept, multiple, onChange) => { if (document.getElementById(id)) return; const i = document.createElement("input"); i.type = "file"; i.id = id; i.accept = accept; i.multiple = multiple;
    i.setAttribute("aria-label", id); i.style.cssText = "position:fixed;left:0;" + (multiple ? "top" : "bottom") + ":0;width:200px;height:20px;z-index:99999"; i.addEventListener("change", () => onChange(i.files)); document.body.appendChild(i); };
  const files = {}; let listing = null;
  own("gq-text", ".json", false, async f => { listing = JSON.parse(await f[0].text()); });
  own("gq-pictures", ".jpg", true, f => { for (const x of f) files[x.name] = x; });

  const menu = () => [...document.querySelectorAll("button")].find(b => b.offsetParent && /–\s*[a-z]{2,3}(-[A-Za-z0-9]+)?/.test(b.textContent));
  const current = () => { const b = menu(); return b ? b.textContent.replace(/arrow_drop_down.*$/, "").trim().split("– ").pop().split(/\s/)[0] : null; };
  const language = async code => { if (current() === code) return true; menu().click(); await sleep(700);
    const it = [...document.querySelectorAll("[role=menuitem], [role=option], material-select-item, [role=menuitemradio]")].filter(e => e.offsetParent)
      .find(e => new RegExp("–\\s*" + code + "(\\s|$|Default|check)").test(e.textContent.replace(/\s+/g, " ").trim()));
    if (!it) return false; it.click(); const ok = await until(() => current() === code, 8000); await sleep(1500); return ok; };

  async function text() {
    const code = current(), v = listing[code === "en-GB" ? "en-US" : code]; if (!v) return code + ": no text";
    const f = () => [...document.querySelectorAll("input[type=text], textarea")].filter(e => e.offsetParent).slice(0, 3), want = [v.title, v.shortDescription, v.fullDescription];
    for (const [i, el] of f().entries()) { el.focus(); Object.getOwnPropertyDescriptor((el.tagName === "TEXTAREA" ? HTMLTextAreaElement : HTMLInputElement).prototype, "value").set.call(el, want[i]);
      for (const type of ["input", "change", "blur"]) el.dispatchEvent(new Event(type, { bubbles: true })); await sleep(80); }
    await sleep(250); return code + (f().every((el, i) => el.value === want[i]) ? ": text ok" : ": TEXT NOT SET");
  }

  /* the block of the page that holds one kind of picture, found by its heading */
  const section = name => { let n = [...document.querySelectorAll("h1,h2,h3,h4,label,[role=heading],div,span")].find(e => !e.children.length && e.textContent.trim().replace(/\s*\*$/, "") === name);
    while (n && ![...n.querySelectorAll("button")].some(b => /Add assets/.test(b.textContent))) n = n.parentElement; return n; };
  const shown = name => [...section(name).querySelectorAll("img")].map(i => i.alt);
  async function add(name, names) {
    if (shown(name).join() === names.join()) return true;
    const s = section(name); s.scrollIntoView({ block: "center" }); await sleep(300); [...s.querySelectorAll("button")].find(b => /Add assets/.test(b.textContent)).click(); await sleep(1500);
    for (const n of names) {   // one at a time, so they keep their order
      if (shown(name).includes(n)) continue; if (!files[n]) return false;
      const input = [...document.querySelectorAll("input[type=file]")].find(i => i.accept === ".jpeg,.jpg,.png"), dt = new DataTransfer(); dt.items.add(files[n]);
      input.files = dt.files; input.dispatchEvent(new Event("change", { bubbles: true }));
      if (!await until(() => shown(name).includes(n))) return false; await sleep(400);
    }
    return shown(name).join() === names.join();
  }
  const log = {};
  async function pictures(codes) {
    for (const l of codes) {
      if (!await language(l)) { log[l] = "could not switch"; break; }
      const header = await add("Feature graphic", [l + "-00-header.jpg"]);
      const shots = header && await add("Phone screenshots", ["01-read", "02-listen", "03-menu", "04-verse-actions", "05-night"].map(n => l + "-" + n + ".jpg"));
      log[l] = header && shots ? "ok" : "CHECK: " + shown("Feature graphic") + " | " + shown("Phone screenshots"); if (!shots) break;
    }
    return log;
  }
  window.GQP = { language, current, text, pictures, shown, log };
})();
