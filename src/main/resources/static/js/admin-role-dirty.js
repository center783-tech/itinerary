// 帳號卡片的層級下拉有未提交的改動時,只標記自己的卡片。
(function () {
    function sync(card, select) {
        card.classList.toggle('role-dirty', select.value !== select.dataset.originalRole);
    }

    document.querySelectorAll('.admin-users li').forEach(function (card) {
        var select = card.querySelector('select[name="role"][data-original-role]');
        if (!select) {
            return;
        }
        sync(card, select);
        select.addEventListener('change', function () {
            sync(card, select);
        });
    });

    window.addEventListener('pageshow', function () {
        document.querySelectorAll('.admin-users li').forEach(function (card) {
            var select = card.querySelector('select[name="role"][data-original-role]');
            if (select) {
                sync(card, select);
            }
        });
    });
})();
