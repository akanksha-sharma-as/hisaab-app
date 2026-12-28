// Lets phones install ContriBox as an app and open it even on a weak connection.
// App files: try the network first (so updates show up), fall back to the saved copy.
// /api calls are never cached: money data must always be fresh.
const CACHE = 'hisaab-v14';
const SHELL = ['/', '/index.html', '/styles.css', '/app.js', '/voice-entry.js', '/voice-split.js', '/manifest.webmanifest', '/icons/icon-192.png'];

self.addEventListener('install', event => {
  event.waitUntil(caches.open(CACHE).then(cache => cache.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', event => {
  event.waitUntil(caches.keys()
    .then(keys => Promise.all(keys.filter(k => k !== CACHE).map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});

self.addEventListener('fetch', event => {
  const url = new URL(event.request.url);
  if (event.request.method !== 'GET' || url.origin !== location.origin || url.pathname.startsWith('/api/')) {
    return;
  }
  event.respondWith(
    fetch(event.request)
      .then(response => {
        // No X-ContriBox mark means Render's "waking up" page, not the app. Show the saved app
        // instead (it waits for the server itself), and never save Render's page.
        if (!response.headers.get('X-ContriBox')) {
          return caches.match(event.request)
            .then(hit => hit || (event.request.mode === 'navigate' ? caches.match('/index.html') : null))
            .then(hit => hit || response);
        }
        const copy = response.clone();
        if (response.ok) caches.open(CACHE).then(cache => cache.put(event.request, copy));
        return response;
      })
      .catch(() => caches.match(event.request).then(hit => hit || caches.match('/index.html')))
  );
});
