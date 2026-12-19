// 設定頁的推播提醒:開啟、關閉、傳測試通知。
// 流程:要求通知權限 → 用伺服器的公鑰向瀏覽器訂閱 → 把訂閱資料(網址與金鑰)送給伺服器保存。
(function () {
    var section = document.getElementById('push-section');
    if (!section) {
        return;
    }
    var status = document.getElementById('push-status');
    var enableButton = document.getElementById('push-enable');
    var disableButton = document.getElementById('push-disable');
    var testButton = document.getElementById('push-test');
    var urls = section.dataset;

    function meta(name) {
        var element = document.querySelector('meta[name="' + name + '"]');
        return element ? element.content : '';
    }

    // 伺服器的 POST 都要 CSRF 憑證;從 layout 放在 <head> 的 meta 讀。
    function post(url, body) {
        var headers = { 'Content-Type': 'application/json' };
        headers[meta('_csrf_header') || 'X-CSRF-TOKEN'] = meta('_csrf');
        return fetch(url, { method: 'POST', headers: headers, body: JSON.stringify(body || {}), credentials: 'same-origin' })
            .then(function (response) {
                return response.json().then(function (data) {
                    if (!response.ok) {
                        throw new Error(data.error || '失敗了');
                    }
                    return data;
                });
            });
    }

    // 公鑰是 base64url 文字,瀏覽器要的是位元組陣列。
    function toBytes(base64url) {
        var padded = (base64url + '==='.slice((base64url.length + 3) % 4)).replace(/-/g, '+').replace(/_/g, '/');
        var raw = atob(padded);
        var bytes = new Uint8Array(raw.length);
        for (var i = 0; i < raw.length; i++) {
            bytes[i] = raw.charCodeAt(i);
        }
        return bytes;
    }

    function show(text, kind) {
        status.textContent = text;
        status.className = kind || 'muted';
    }

    function buttons(subscribed) {
        enableButton.hidden = subscribed;
        disableButton.hidden = !subscribed;
        testButton.hidden = !subscribed;
    }

    var supported = 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
    if (!supported) {
        buttons(false);
        enableButton.hidden = true;
        show('這個瀏覽器不支援推播。iPhone 需要 iOS 16.4 以上,並且先用 Safari 的「加入主畫面」安裝後,從主畫面開啟。', 'error');
        return;
    }
    if (!window.isSecureContext) {
        enableButton.hidden = true;
        show('推播需要 HTTPS 連線(只有 localhost 例外)。請用 https:// 開啟網站。', 'error');
        return;
    }

    navigator.serviceWorker.ready.then(function (registration) {
        function refresh() {
            return registration.pushManager.getSubscription().then(function (subscription) {
                if (Notification.permission === 'denied') {
                    buttons(false);
                    enableButton.hidden = true;
                    show('你已經在瀏覽器封鎖了這個網站的通知,請到瀏覽器的網站設定裡改成允許。', 'error');
                } else if (subscription) {
                    buttons(true);
                    show('這個裝置已開啟提醒。', 'notice');
                    // 同一個瀏覽器換帳號登入時,把這個裝置重新登記到現在的帳號(伺服器會當作更新,不會重複)。
                    post(urls.subscribeUrl, subscription.toJSON()).catch(function () { });
                } else {
                    buttons(false);
                    show('這個裝置還沒開啟提醒。');
                }
                return subscription;
            });
        }

        enableButton.addEventListener('click', function () {
            enableButton.disabled = true;
            Notification.requestPermission().then(function (permission) {
                if (permission !== 'granted') {
                    throw new Error('沒有取得通知權限');
                }
                return fetch(urls.keyUrl, { credentials: 'same-origin' }).then(function (r) { return r.text(); });
            }).then(function (key) {
                return registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: toBytes(key.trim()) });
            }).then(function (subscription) {
                return post(urls.subscribeUrl, subscription.toJSON());
            }).then(refresh).catch(function (error) {
                show('開啟失敗:' + error.message, 'error');
            }).finally(function () {
                enableButton.disabled = false;
            });
        });

        disableButton.addEventListener('click', function () {
            registration.pushManager.getSubscription().then(function (subscription) {
                if (!subscription) {
                    return null;
                }
                var endpoint = subscription.endpoint;
                return subscription.unsubscribe().then(function () {
                    return post(urls.unsubscribeUrl, { endpoint: endpoint });
                });
            }).then(refresh).catch(function (error) {
                show('關閉失敗:' + error.message, 'error');
            });
        });

        testButton.addEventListener('click', function () {
            post(urls.testUrl).then(function (data) {
                show(data.delivered > 0 ? '已送出測試通知,請看一下通知欄。' : '沒有送到任何裝置,請重新開啟提醒。',
                    data.delivered > 0 ? 'notice' : 'error');
            }).catch(function (error) {
                show('測試失敗:' + error.message, 'error');
            });
        });

        refresh();
    });
})();
