// 註冊 Service Worker(需要 HTTPS,或是 localhost)。
(function () {
    if (!('serviceWorker' in navigator)) {
        return;
    }
    var script = document.currentScript;
    var swUrl = (script && script.dataset.sw) || '/sw.js';
    window.addEventListener('load', function () {
        navigator.serviceWorker.register(swUrl).catch(function () {
            // 註冊失敗不影響一般使用,只是沒有安裝與離線提示。
        });
    });
})();
