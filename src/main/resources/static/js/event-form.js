// 活動表單的日期時間限制(新增活動頁與日曆上的彈出視窗共用)。
// 1. 新增活動:不能選過去的日期;選今天時,開始時間不能早於現在(以伺服器給的 data-min-date / data-min-time 為準)。
// 2. 結束不能早於開始:結束日期不能早於開始日期;同一天時結束時間要晚於開始時間。
//    使用者改了開始,結束又變得不合理時,自動順延(開始後 1 小時,跨午夜就改到隔天)。
// 伺服器端仍會驗證(EventService),這裡只是讓畫面一開始就選不到不合理的值。
(function () {
    function toMinutes(value) {
        var parts = value.split(':');
        return parseInt(parts[0], 10) * 60 + parseInt(parts[1], 10);
    }

    function fromMinutes(total) {
        var h = Math.floor(total / 60);
        var m = total % 60;
        return (h < 10 ? '0' : '') + h + ':' + (m < 10 ? '0' : '') + m;
    }

    function nextDay(value) {
        var d = new Date(value + 'T00:00:00');
        d.setDate(d.getDate() + 1);
        var month = d.getMonth() + 1;
        var day = d.getDate();
        return d.getFullYear() + '-' + (month < 10 ? '0' : '') + month + '-' + (day < 10 ? '0' : '') + day;
    }

    window.initEventForm = function (root) {
        var holder = root.querySelector('.event-body') || root;
        var minDate = holder.getAttribute('data-min-date') || '';
        var minTime = holder.getAttribute('data-min-time') || '';
        var startDate = root.querySelector('input[name=startDate]');
        var startTime = root.querySelector('input[name=startTime]');
        var endDate = root.querySelector('input[name=endDate]');
        var endTime = root.querySelector('input[name=endTime]');
        var allDay = root.querySelector('#allDay');
        if (!startDate || !endDate || !startTime || !endTime || !allDay) {
            return;
        }

        function sync() {
            if (minDate) {
                startDate.min = minDate;
                if (startDate.value && startDate.value < minDate) {
                    startDate.value = minDate;
                }
            }
            // 結束日期不能早於開始日期。
            if (startDate.value && endDate.value && endDate.value < startDate.value) {
                endDate.value = startDate.value;
            }
            endDate.min = startDate.value || minDate || '';
            if (allDay.checked) {
                return;
            }

            // 選今天:開始時間不能早於現在。
            var today = minDate && startDate.value === minDate && minTime;
            startTime.min = today ? minTime : '';
            if (today && startTime.value && startTime.value < minTime) {
                startTime.value = minTime;
            }

            // 同一天:結束時間要晚於開始時間;不合理就順延。
            var sameDay = startDate.value && startDate.value === endDate.value;
            endTime.min = sameDay ? startTime.value : '';
            if (sameDay && startTime.value && endTime.value && endTime.value <= startTime.value) {
                var next = toMinutes(startTime.value) + 60;
                if (next < 24 * 60) {
                    endTime.value = fromMinutes(next);
                } else {
                    endDate.value = nextDay(startDate.value);
                    endTime.value = fromMinutes(next - 24 * 60);
                }
                endTime.min = endDate.value === startDate.value ? startTime.value : '';
            }
        }

        [startDate, startTime, endDate, endTime, allDay].forEach(function (el) {
            el.addEventListener('change', sync);
        });
        sync();
    };
}());
