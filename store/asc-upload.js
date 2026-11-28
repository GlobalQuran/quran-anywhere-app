/* App Store Connect upload helper, run in the signed-in App Store Connect tab (browser console or the browser tool).
   It uses the same endpoints as the page itself (/iris/v1). Used for Mac 1.1 on 27 Nov 2026. It does not submit for review.
   1. Create the new version first (POST appStoreVersions, or "+" in the page) and set the three ids below.
   2. Add a file input with id "gqfile" (multiple) to the page.
   3. Text: put listing.json (made by store/mac-1.1/listing.py) in the input, then
        gqL = JSON.parse(await gqfile.files[0].text()); for (const loc of Object.keys(gqL)) console.log(await gqApply(loc));
   4. Screenshots, one language at a time (10 MB per upload with the browser tool): convert to JPG, name the files
      <locale>__01-read.jpg ... <locale>__05-night.jpg, put the five in the input, then gqQueue('<locale>'); results in gqShotRes. */
const APP = '6837541898';
const VERSION = 'SET-ME';      // appStoreVersions id of the version being prepared
const APPINFO = 'SET-ME';      // appInfos id that is not READY_FOR_DISTRIBUTION (GET apps/<APP>/appInfos)
const SITE = {'en-US':'','ar-SA':'ar','bn-BD':'bn','zh-Hans':'zh','cs':'cs','nl-NL':'nl','fr-FR':'fr','de-DE':'de','hi':'hi','id':'id','it':'it','ja':'ja','ko':'ko','ms':'ms','ml-IN':'ml','no':'no','pl':'pl','pt-BR':'pt','ro':'ro','ru':'ru','es-ES':'es','sv':'sv','ta-IN':'ta','th':'th','tr':'tr','ur-PK':'ur'};

window.gqGet = async u => { const r = await fetch('/iris/v1/' + u, {headers:{'Accept':'application/vnd.api+json'}, credentials:'include'}); return {s:r.status, j: await r.json()}; };
window.gqSend = async (method, u, body) => { const r = await fetch('/iris/v1/' + u, {method, credentials:'include', headers:{'Accept':'application/vnd.api+json','Content-Type':'application/vnd.api+json','X-Csrf-Itc':'[asc-ui]'}, body: body ? JSON.stringify(body) : undefined}); const t = await r.text(); let j = null; try { j = JSON.parse(t); } catch (e) {} return {s:r.status, j, err: j && j.errors ? j.errors.map(e => [e.code, e.detail]) : (r.ok ? null : t.slice(0, 300))}; };
const one = (type, id) => ({data:{type, id}});

window.gqApply = async loc => {
  const e = gqL[loc], attr = {description:e.description, keywords:e.keywords, promotionalText:e.promotionalText, whatsNew:e.whatsNew, supportUrl:'https://globalquran.com', marketingUrl:'https://globalquran.com' + (SITE[loc] ? '/' + SITE[loc] : '')};
  const vl = await gqGet(`appStoreVersions/${VERSION}/appStoreVersionLocalizations?limit=50`), cur = vl.j.data.find(d => d.attributes.locale === loc);
  const r = cur ? await gqSend('PATCH', 'appStoreVersionLocalizations/' + cur.id, {data:{type:'appStoreVersionLocalizations', id:cur.id, attributes:attr}})
    : await gqSend('POST', 'appStoreVersionLocalizations', {data:{type:'appStoreVersionLocalizations', attributes:{locale:loc, ...attr}, relationships:{appStoreVersion:one('appStoreVersions', VERSION)}}});
  const out = {loc, v:r.s, ve:r.err};
  const il = await gqGet(`appInfos/${APPINFO}/appInfoLocalizations?limit=50`), a = il.j.data.find(d => d.attributes.locale === loc);   // adding a version language also adds this one (in English)
  const info = {name:e.name, subtitle:e.subtitle, privacyPolicyUrl:'https://globalquran.com/privacy'};
  if (a && a.attributes.name === e.name && a.attributes.subtitle === e.subtitle) return {...out, i:'same'};
  const q = a ? await gqSend('PATCH', 'appInfoLocalizations/' + a.id, {data:{type:'appInfoLocalizations', id:a.id, attributes:info}})
    : await gqSend('POST', 'appInfoLocalizations', {data:{type:'appInfoLocalizations', attributes:{locale:loc, ...info}, relationships:{appInfo:one('appInfos', APPINFO)}}});
  return {...out, i:q.s, ie:q.err};
};

/* MD5 of the file, which App Store Connect wants when an upload is committed (check: the pangram gives 9e107d9d...) */
window.gqMd5 = function (bytes) { const s=[7,12,17,22,7,12,17,22,7,12,17,22,7,12,17,22,5,9,14,20,5,9,14,20,5,9,14,20,5,9,14,20,4,11,16,23,4,11,16,23,4,11,16,23,4,11,16,23,6,10,15,21,6,10,15,21,6,10,15,21,6,10,15,21]; const K=new Int32Array(64); for(let i=0;i<64;i++)K[i]=(Math.floor(Math.abs(Math.sin(i+1))*4294967296))|0; const n=bytes.length, len=(((n+8)>>>6)+1)<<6, m=new Uint8Array(len); m.set(bytes); m[n]=0x80; const dv=new DataView(m.buffer); dv.setUint32(len-8,(n*8)>>>0,true); dv.setUint32(len-4,Math.floor(n/536870912),true); let a0=0x67452301,b0=0xefcdab89|0,c0=0x98badcfe|0,d0=0x10325476; for(let o=0;o<len;o+=64){let A=a0,B=b0,C=c0,D=d0; for(let i=0;i<64;i++){let F,g; if(i<16){F=(B&C)|(~B&D);g=i}else if(i<32){F=(D&B)|(~D&C);g=(5*i+1)%16}else if(i<48){F=B^C^D;g=(3*i+5)%16}else{F=C^(B|~D);g=(7*i)%16} F=(F+A+K[i]+dv.getInt32(o+g*4,true))|0; A=D;D=C;C=B;B=(B+((F<<s[i])|(F>>>(32-s[i]))))|0;} a0=(a0+A)|0;b0=(b0+B)|0;c0=(c0+C)|0;d0=(d0+D)|0;} const out=new DataView(new ArrayBuffer(16)); [a0,b0,c0,d0].forEach((v,i)=>out.setInt32(i*4,v,true)); return [...new Uint8Array(out.buffer)].map(x=>x.toString(16).padStart(2,'0')).join(''); };

/* replaces the language's Mac screenshot set with these files, in name order */
window.gqShots = async (loc, files) => {
  const vl = await gqGet(`appStoreVersions/${VERSION}/appStoreVersionLocalizations?limit=50`), lid = vl.j.data.find(d => d.attributes.locale === loc).id, log = {loc};
  const sets = await gqGet(`appStoreVersionLocalizations/${lid}/appScreenshotSets?limit=50`); let set = sets.j.data.find(d => d.attributes.screenshotDisplayType === 'APP_DESKTOP');
  if (!set) { const c = await gqSend('POST', 'appScreenshotSets', {data:{type:'appScreenshotSets', attributes:{screenshotDisplayType:'APP_DESKTOP'}, relationships:{appStoreVersionLocalization:one('appStoreVersionLocalizations', lid)}}}); if (c.s >= 300) return {...log, step:'set', err:c.err}; set = c.j.data; }
  for (const o of (await gqGet(`appScreenshotSets/${set.id}/appScreenshots?limit=20`)).j.data) { const d = await gqSend('DELETE', 'appScreenshots/' + o.id); if (d.s >= 300) return {...log, step:'delete', err:d.err}; }
  const ids = [];
  for (const f of files) {
    const bytes = new Uint8Array(await f.arrayBuffer());
    const r = await gqSend('POST', 'appScreenshots', {data:{type:'appScreenshots', attributes:{fileName:f.name, fileSize:bytes.length}, relationships:{appScreenshotSet:one('appScreenshotSets', set.id)}}}); if (r.s >= 300) return {...log, step:'reserve', f:f.name, err:r.err};
    for (const op of r.j.data.attributes.uploadOperations) { const h = {}; for (const x of op.requestHeaders) h[x.name] = x.value; const u = await fetch(op.url, {method:op.method, headers:h, body:bytes.slice(op.offset, op.offset + op.length)}); if (!u.ok) return {...log, step:'put', f:f.name, s:u.status}; }
    const c = await gqSend('PATCH', 'appScreenshots/' + r.j.data.id, {data:{type:'appScreenshots', id:r.j.data.id, attributes:{uploaded:true, sourceFileChecksum:gqMd5(bytes)}}}); if (c.s >= 300) return {...log, step:'commit', f:f.name, err:c.err};
    ids.push(r.j.data.id);
  }
  const o = await gqSend('PATCH', `appScreenshotSets/${set.id}/relationships/appScreenshots`, {data:ids.map(id => ({type:'appScreenshots', id}))}); if (o.s >= 300) return {...log, step:'order', err:o.err};
  return {...log, n:ids.length};
};
window.gqQ = Promise.resolve(); window.gqShotRes = [];
window.gqQueue = loc => { const files = [...document.getElementById('gqfile').files].sort((a, b) => a.name.localeCompare(b.name)); if (files.length !== 5 || !files.every(f => f.name.startsWith(loc + '__'))) return loc + ' WRONG FILES'; const clean = files.map(f => new File([f], f.name.split('__')[1], {type:'image/jpeg'})); gqQ = gqQ.then(() => gqShots(loc, clean)).then(r => gqShotRes.push(r)).catch(e => gqShotRes.push({loc, x:String(e)})); return 'queued ' + loc; };
