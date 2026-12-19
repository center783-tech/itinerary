/*
 * Service Worker:讓網站可以安裝到手機主畫面、離線時顯示提示頁,並接收推播提醒。
 *
 * 刻意「不快取任何登入後的頁面」:行程是私人資料,快取在共用的裝置上可能被下一個使用者看到。
 * 只快取不含個人資料的靜態檔案(樣式、圖示、離線頁)。
 */
var VERSION = 'v1';
var STATIC_CACHE = 'itinerary-static-' + VERSION;
var PRECACHE = ['/offline.html', '/css/app.css', '/icons/icon-192.png'];

self.addEventListener('install', function (event) {
    event.waitUntil(
        caches.open(STATIC_CACHE).then(function (cache) { return cache.addAll(PRECACHE); })
            .then(function () { return self.skipWaiting(); })
    );
});

self.addEventListener('activate', function (event) {
    event.waitUntil(
        caches.keys().then(function (names) {
            // 版本升級時清掉舊版的快取。
            return Promise.all(names
                .filter(function (name) { return name.indexOf('itinerary-static-') === 0 && name !== STATIC_CACHE; })
                .map(function (name) { return caches.delete(name); }));
        }).then(function () { return self.clients.claim(); })
    );
});

self.addEventListener('fetch', function (event) {
    var request = event.request;
    if (request.method !== 'GET') {
        return; // 表單送出一律直接走網路
    }
    var url = new URL(request.url);
    if (url.origin !== self.location.origin) {
        return;
    }

    // 換頁:網路優先;連不上網路時顯示離線頁,而不是瀏覽器的錯誤畫面。
    if (request.mode === 'navigate') {
        event.respondWith(
            fetch(request).catch(function () { return caches.match('/offline.html'); })
        );
        return;
    }

    // 靜態檔案:先用快取、同時在背景更新(stale-while-revalidate)。
    if (url.pathname.indexOf('/css/') === 0 || url.pathname.indexOf('/icons/') === 0) {
        event.respondWith(
            caches.open(STATIC_CACHE).then(function (cache) {
                return cache.match(request).then(function (cached) {
                    var refreshed = fetch(request).then(function (response) {
                        if (response.ok) {
                            cache.put(request, response.clone());
                        }
                        return response;
                    }).catch(function () { return cached; });
                    return cached || refreshed;
                });
            })
        );
    }
});

// 收到推播:顯示通知。伺服器送來的內容是 JSON:{ title, body, url }。
self.addEventListener('push', function (event) {
    var data = {};
    try {
        data = event.data ? event.data.json() : {};
    } catch (e) {
        data = { title: 'Itinerary', body: event.data ? event.data.text() : '' };
    }
    event.waitUntil(self.registration.showNotification(data.title || 'Itinerary', {
        body: data.body || '',
        icon: '/icons/icon-192.png',
        badge: '/icons/badge-96.png',
        tag: data.tag || undefined,
        data: { url: data.url || '/' }
    }));
});

// 點通知:已經有開著的視窗就切過去並導向對應頁面,沒有就開新視窗。
self.addEventListener('notificationclick', function (event) {
    event.notification.close();
    var target = new URL((event.notification.data && event.notification.data.url) || '/', self.location.origin).href;
    event.waitUntil(
        self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(function (windows) {
            for (var i = 0; i < windows.length; i++) {
                if ('focus' in windows[i]) {
                    return windows[i].focus().then(function (client) { return client.navigate(target); });
                }
            }
            return self.clients.openWindow(target);
        })
    );
});
