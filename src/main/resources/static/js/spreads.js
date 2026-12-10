// Скринер спредов: автообновление, мигание ячеек, сортировка, сохранение дивиденда.
const POLL_MS = 5000;
// Порядок колонок данных должен совпадать с порядком <td> в строке.
const dataKeys = ['spreadLink', 'shareTicker', 'shareLot', 'futureTicker', 'futureLot',
    'shareLotPerFuture', 'futureMargin', 'shareAsk', 'shareValuePerFuture', 'futureBid',
    'profitFactorToExpire', 'daysToExpiration', 'dividendCalcGross', 'dividendCalcNet',
    'dividend', 'profitFactorWithDividend'];
const cellIndex = {};
dataKeys.forEach((k, i) => cellIndex[k] = i);

// --- Автообновление данных каждые 5 сек (не трогает поля дивидендов) ---
async function refresh() {
    try {
        const resp = await fetch('/api/spreads');
        if (!resp.ok) return;
        const data = await resp.json();
        const tbody = document.getElementById('spreadBody');
        const rowsByTicker = {};
        tbody.querySelectorAll('tr[data-ticker]').forEach(r =>
            rowsByTicker[r.getAttribute('data-ticker')] = r);
        data.forEach(item => {
            const row = rowsByTicker[item.shareTicker];
            if (!row) return;
            const cells = row.querySelectorAll('td');
            for (const key of dataKeys) {
                if (key === 'spreadLink' || key === 'shareTicker' || key === 'dividend') continue; // эти колонки не автообновляются
                const cell = cells[cellIndex[key]];
                const newVal = item[key] ?? '';
                if (cell.textContent !== String(newVal)) {
                    cell.textContent = newVal;
                    // перезапуск анимации мигания
                    cell.classList.remove('flash');
                    void cell.offsetWidth;
                    cell.classList.add('flash');
                }
            }
        });
        document.getElementById('lastUpdated').textContent =
            new Date().toLocaleTimeString('ru-RU');
    } catch (e) { /* временная недоступность — игнорируем */ }
}
setInterval(refresh, POLL_MS);

// --- Сохранение дивиденда при изменении поля ---
document.getElementById('spreadBody').addEventListener('change', function (e) {
    if (!e.target.classList.contains('div-in')) return;
    const ticker = e.target.getAttribute('data-ticker');
    const val = e.target.value;
    fetch('/api/spreads/dividend', {
        method: 'POST',
        headers: {'Content-Type': 'application/x-www-form-urlencoded'},
        body: 'shareTicker=' + encodeURIComponent(ticker) +
              '&dividend=' + encodeURIComponent(val)
    });
});

// --- Сортировка по столбцам ---
const headers = document.querySelectorAll('#spreadTable th[data-sort]');
const SORT_KEY = 'spreads.sort';
let sortCol = localStorage.getItem(SORT_KEY + '.col') || null;
let sortDir = parseInt(localStorage.getItem(SORT_KEY + '.dir') || '1', 10) || 1;

function setSortIndicator(key) {
    headers.forEach(x => x.classList.remove('sort-asc', 'sort-desc'));
    const th = [...headers].find(x => x.getAttribute('data-sort') === key);
    if (th) th.classList.add(sortDir === 1 ? 'sort-asc' : 'sort-desc');
}

function applySort(key, type, dir) {
    const tbody = document.getElementById('spreadBody');
    const rows = Array.from(tbody.querySelectorAll('tr[data-ticker]'));
    rows.sort((a, b) => {
        let av, bv;
        if (key === 'dividend') {
            av = parseFloat(a.querySelector('.div-in').value || '0');
            bv = parseFloat(b.querySelector('.div-in').value || '0');
        } else {
            av = a.querySelectorAll('td')[cellIndex[key]].textContent;
            bv = b.querySelectorAll('td')[cellIndex[key]].textContent;
        }
        if (type === 'number') {
            av = parseFloat(av); bv = parseFloat(bv);
            if (isNaN(av)) av = 0;
            if (isNaN(bv)) bv = 0;
            return (av - bv) * dir;
        }
        return String(av).localeCompare(String(bv)) * dir;
    });
    rows.forEach(r => tbody.appendChild(r));
}

headers.forEach(h => h.addEventListener('click', () => {
    const key = h.getAttribute('data-sort');
    const type = h.getAttribute('data-type');
    if (sortCol === key) sortDir = -sortDir; else { sortCol = key; sortDir = 1; }
    localStorage.setItem(SORT_KEY + '.col', sortCol);
    localStorage.setItem(SORT_KEY + '.dir', String(sortDir));
    setSortIndicator(key);
    applySort(key, type, sortDir);
}));

// Восстановление выбранной сортировки после перезагрузки страницы
if (sortCol) {
    const th = [...headers].find(x => x.getAttribute('data-sort') === sortCol);
    if (th) {
        setSortIndicator(sortCol);
        applySort(sortCol, th.getAttribute('data-type'), sortDir);
    }
}