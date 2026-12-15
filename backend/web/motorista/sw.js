const VERSION = "__PWA_VERSION__";
const CACHE_PREFIX = "__PWA_CACHE_PREFIX__";
const CACHE = CACHE_PREFIX + VERSION;
const BASE = new URL("./", self.location.href).pathname;
const SHELL = [
  BASE,
  BASE + "app.css?v=" + VERSION,
  BASE + "app.js?v=" + VERSION,
  BASE + "manifest.webmanifest",
  BASE + "icon-192.png?v=" + VERSION,
  BASE + "icon-512.png?v=" + VERSION,
  BASE + "icon-maskable.png?v=" + VERSION,
  BASE + "apple-touch-icon.png?v=" + VERSION
];

self.addEventListener("install", event => {
  event.waitUntil(caches.open(CACHE).then(cache => cache.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener("activate", event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(keys.filter(key => key.startsWith(CACHE_PREFIX) && key !== CACHE).map(key => caches.delete(key))))
      .then(() => self.clients.claim())
      .then(() => self.clients.matchAll({ type: "window" }))
      .then(clients => Promise.all(clients.map(client => client.navigate(client.url).catch(() => {}))))
  );
});

self.addEventListener("fetch", event => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== location.origin || url.pathname.startsWith("/api/")) return;
  event.respondWith(
    fetch(request).then(response => {
      if (response.ok) {
        const copy = response.clone();
        caches.open(CACHE).then(cache => cache.put(request, copy)).catch(() => {});
      }
      return response;
    }).catch(() => caches.match(request).then(cached => cached || caches.match(BASE)))
  );
});
