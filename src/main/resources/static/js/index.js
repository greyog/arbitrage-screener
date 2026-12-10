const eventSource = new EventSource('/stream-rows');

// Порядок ключей должен строго соответствовать 16 колонкам таблицы
const columns = [
    'pair', 'shareTicker', 'shareLot', 'futureTicker', 'futureLot',
    'shareLotPerFuture', 'futureMargin', 'shareAsk', 'shareValuePerFuture', 'futureBid',
    'profitFactorToExpire', 'daysToExpiration', 'dividend', 'dividendCalcGross', 'dividendCalcNet', 'profitFactorWithDividend', 'futureAsk'
];

eventSource.addEventListener('row-update', function(event) {
    const data = JSON.parse(event.data);
    const rowId = 'row-' + data.pair;
    let tr = document.getElementById(rowId);

    // Если строки с таким name еще нет — создаем её (Upsert)
    if (!tr) {
        tr = document.createElement('tr');
        tr.id = rowId;
        columns.forEach(() => tr.appendChild(document.createElement('td')));
        document.getElementById('table-body').appendChild(tr);
    }

    // Обновляем все 16 ячеек
    const cells = tr.children;
    columns.forEach((key, index) => {
        if (cells[index].textContent !== String(data[key])) {
            cells[index].textContent = data[key];
        }
    });

    // Опционально: визуальная подсветка обновленной строки
    tr.classList.add('flash');
    setTimeout(() => tr.classList.remove('flash'), 200);
});

eventSource.onerror = function() {
    console.warn('SSE connection lost, browser will auto-reconnect...');
};