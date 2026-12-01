// Sambh service worker — offline shell, CDN lib cache, Android share target
const V = 'sambh-v3';
const SHELL = ['./', 'index.html', 'manifest.json', 'icon-192.png', 'icon-512.png'];

self.addEventListener('install', e => {
  e.waitUntil(caches.open(V).then(c => c.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', e => {
  e.waitUntil(
    caches.keys()
      .then(ks => Promise.all(ks.filter(k => k !== V && k !== 'sambh-share' && k !== 'sambh-lib').map(k => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

async function handleShare(req) {
  try {
    const fd = await req.formData();
    const c = await caches.open('sambh-share');
    const meta = { title: fd.get('title') || '', text: fd.get('text') || '', url: fd.get('url') || '', files: [] };
    let i = 0;
    for (const f of fd.getAll('files')) {
      if (f && typeof f === 'object' && f.size) {
        await c.put('__share/' + i, new Response(f, {
          headers: { 'content-type': f.type || 'application/octet-stream', 'x-name': encodeURIComponent(f.name || 'file') }
        }));
        meta.files.push(i++);
      }
    }
    await c.put('__share/meta', new Response(JSON.stringify(meta), { headers: { 'content-type': 'application/json' } }));
  } catch (e) { /* fall through to app */ }
  return Response.redirect(new URL('./?share=1', self.registration.scope).href, 303);
}

function networkFirst(req) {
  return new Promise(resolve => {
    let done = false;
    const fallback = () => caches.match('index.html', { ignoreSearch: true }).then(r => r || caches.match('./'));
    const t = setTimeout(() => { if (!done) { done = true; fallback().then(resolve); } }, 3500);
    fetch(req).then(r => {
      if (r.ok) { const cp = r.clone(); caches.open(V).then(c => c.put('index.html', cp)); }
      if (!done) { done = true; clearTimeout(t); resolve(r); }
    }).catch(() => { if (!done) { done = true; clearTimeout(t); fallback().then(resolve); } });
  });
}

self.addEventListener('fetch', e => {
  const req = e.request;
  const url = new URL(req.url);
  if (req.method === 'POST' && url.pathname.endsWith('/share-target')) { e.respondWith(handleShare(req)); return; }
  if (req.method !== 'GET') return;

  if (url.origin === self.location.origin) {
    if (req.mode === 'navigate') { e.respondWith(networkFirst(req)); return; }
    e.respondWith(caches.match(req, { ignoreSearch: true }).then(hit => {
      const net = fetch(req).then(r => {
        if (r.ok) { const cp = r.clone(); caches.open(V).then(c => c.put(req, cp)); }
        return r;
      }).catch(() => hit);
      return hit || net;
    }));
    return;
  }

  // pdf.js / JSZip / Readability from CDNs: cache once, then work offline
  if (url.hostname === 'cdnjs.cloudflare.com' || url.hostname === 'cdn.jsdelivr.net') {
    e.respondWith(caches.open('sambh-lib').then(async c => {
      const hit = await c.match(req);
      if (hit) return hit;
      const r = await fetch(req);
      if (r.ok || r.type === 'opaque') c.put(req, r.clone());
      return r;
    }));
  }
});
