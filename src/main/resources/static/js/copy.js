// 帶 data-copy 的按鈕:按下去把 data-copy 的文字複製到剪貼簿,按鈕暫時顯示「已複製」。
(function () {
    function fallbackCopy(text) {
        var area = document.createElement('textarea');
        area.value = text;
        area.setAttribute('readonly', '');
        area.style.position = 'fixed';
        area.style.opacity = '0';
        document.body.appendChild(area);
        area.select();
        var ok = false;
        try { ok = document.execCommand('copy'); } catch (e) { ok = false; }
        document.body.removeChild(area);
        return ok;
    }

    function flash(button, message) {
        var original = button.dataset.label || button.textContent;
        button.dataset.label = original;
        button.textContent = message;
        clearTimeout(button._copyTimer);
        button._copyTimer = setTimeout(function () { button.textContent = original; }, 1500);
    }

    document.addEventListener('click', function (event) {
        var button = event.target.closest('[data-copy]');
        if (!button) {
            return;
        }
        event.preventDefault();
        var text = button.dataset.copy;
        // 非 HTTPS(例如區域網路的 http)沒有 navigator.clipboard,改用舊方法。
        if (navigator.clipboard && window.isSecureContext) {
            navigator.clipboard.writeText(text).then(
                function () { flash(button, '已複製'); },
                function () { flash(button, fallbackCopy(text) ? '已複製' : '複製失敗'); });
        } else {
            flash(button, fallbackCopy(text) ? '已複製' : '複製失敗');
        }
    });
})();
