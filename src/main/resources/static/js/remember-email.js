// 登入頁的「記住帳號」:勾選後把 Email 存在這個瀏覽器(localStorage),下次登入頁自動帶出來;
// 不勾就清掉。只記帳號:密碼每次都要輸入,也不做保持登入(沒有 remember-me 權杖、不送到伺服器)。
(function () {
    var box = document.getElementById('remember-email');
    var email = document.querySelector('input[name=email]');
    if (!box || !email || !email.form) {
        return;
    }
    // 一般登入與管理員登入各記各的,不會互相帶出對方的帳號。
    var key = 'itinerary.rememberedEmail.' + (box.getAttribute('data-scope') || 'user');

    function read() {
        try { return window.localStorage.getItem(key); } catch (e) { return null; }
    }
    function write(value) {
        try {
            if (value) {
                window.localStorage.setItem(key, value);
            } else {
                window.localStorage.removeItem(key);
            }
        } catch (e) {
            // 瀏覽器不讓存(無痕模式等)就算了,登入照常進行。
        }
    }

    var saved = read();
    if (saved) {
        email.value = saved;
        box.checked = true;
        var password = email.form.querySelector('input[name=password]');
        if (password) {
            password.focus();
        }
    }
    email.form.addEventListener('submit', function () {
        write(box.checked ? email.value.trim() : null);
    });
    box.addEventListener('change', function () {
        if (!box.checked) {
            write(null);
        }
    });
})();
