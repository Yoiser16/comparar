const cacheName = 'imperium-public-v6';
const assets = ['/offline.html', '/appearance.css?v=4', '/appearance.js?v=2', '/img/imperium-192.png?v=2', '/img/imperium-512.png?v=2',
    '/img/imperium-maskable.png?v=2', '/img/imperium-180.png?v=2'];

self.addEventListener('install', event => {
    event.waitUntil(caches.open(cacheName).then(cache => cache.addAll(assets)));
});

self.addEventListener('activate', event => {
    event.waitUntil((async () => {
        for (const key of await caches.keys()) {
            if (key.startsWith('imperium-public-') && key !== cacheName) await caches.delete(key);
        }
        await self.clients.claim();
    })());
});

self.addEventListener('fetch', event => {
    const request = event.request;
    const url = new URL(request.url);
    if (url.origin !== self.location.origin || request.method !== 'GET') return;
    if (request.mode === 'navigate') {
        event.respondWith(fetch(request, {cache:'no-store'}).catch(async () =>
            (await caches.open(cacheName)).match('/offline.html')));
    } else if (assets.includes(url.pathname + url.search)) {
        event.respondWith(caches.open(cacheName).then(async cache =>
            (await cache.match(request)) || fetch(request)));
    }
});
