const eventSource = new EventSource('/stream-rows');

// Порядок ключей должен строго соответствовать 16 колонкам таблицы
const columns = [
    'pair', 'shareTicker', 'shareLot', 'futureTicker', 'futureLot',
    'shareLotPerFuture', 'futureMargin', 'shareAsk', 'shareValuePerFuture', 'futureBid',
    'marketProfitFactorToExpire', 'daysToExpiration',
    'dividend',
    'dividendCalcGross', 'dividendCalcNet',
    'marketProfitFactorWithDividend',
    'futureAsk',
    'limitProfitFactorToExpire',
    'limitProfitFactorToExpireWithDividend',
    'marketProfitValueToExpire',
    'enterFee',
    'marketProfitValueToExpireWithFee',
    'limitProfitValueToExpireWithFee',
    'marketAprToExpireWithFee',
    'limitAprToExpireWithFee'
];

function sendOrder(pair, side) {
    fetch('/trade', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ pair: pair, side: side })
    });
}

eventSource.addEventListener('row-update', function(event) {
    const data = JSON.parse(event.data);
    const rowId = 'row-' + data.pair;
    let tr = document.getElementById(rowId);
    const tbody = document.getElementById('table-body');

    // Если строки с таким name еще нет — создаем её (Upsert)
    if (!tr) {
        tr = document.createElement('tr');
        tr.id = rowId;

        // 1. Add sequential # cell (current row count + 1)
        const numTd = document.createElement('td');
        numTd.textContent = tbody.children.length + 1;
        tr.appendChild(numTd);

        columns.forEach(() => tr.appendChild(document.createElement('td')));

        const actionTd = document.createElement('td');
        actionTd.className = 'action-cell';
        actionTd.innerHTML = `
        <button class="btn btn-buy" onclick="sendOrder('${data.pair}', 'BUY')">Buy</button>
        <button class="btn btn-sell" onclick="sendOrder('${data.pair}', 'SELL')">Sell</button>
        `;
        tr.appendChild(actionTd);

        document.getElementById('table-body').appendChild(tr);
    }

    // Обновляем все 16 ячеек
    const cells = tr.children;
    columns.forEach((key, index) => {
        const cellIndex = index + 1
        if (cells[cellIndex].textContent !== String(data[key])) {
            cells[cellIndex].textContent = data[key];
            if (key === 'marketAprToExpireWithFee') {
                const cell = cells[cellIndex];
                const num = parseFloat(cell.textContent);
                cell.classList.toggle('text-blue', !isNaN(num) && num > 0);
            }
        }
    });

    // Опционально: визуальная подсветка обновленной строки
    tr.classList.add('flash');
    setTimeout(() => tr.classList.remove('flash'), 300);
});

eventSource.onerror = function() {
    console.warn('SSE connection lost, browser will auto-reconnect...');
};