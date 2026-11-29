(() => {
    const storageKey = 'finance.asset-sandbox.v1';
    const legacyKey = 'finance.runway.assets.v1';
    const categories = {
        bond: { page: '/page/ofz', link: 'Открыть облигации' },
        deposit: { page: '/page/deposits', link: 'Открыть вклады' },
        property: { page: '/page/apartments', link: 'Открыть недвижимость' }
    };
    const today = new Date();
    const horizons = [[12, 'Через год'], [36, 'Через 3 года'], [60, 'Через 5 лет'], [120, 'Через 10 лет']];
    const moneyFormat = new Intl.NumberFormat('ru-RU', {
        style: 'currency', currency: 'RUB', minimumFractionDigits: 0, maximumFractionDigits: 2
    });
    const axisMoneyFormat = new Intl.NumberFormat('ru-RU', {
        style: 'currency', currency: 'RUB', notation: 'compact', maximumFractionDigits: 1
    });
    const percentFormat = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 2 });
    const byId = id => document.getElementById(id);
    const assetsContainer = byId('sandboxAssets');
    const catalogDialog = byId('catalogDialog');
    const openCatalogBtn = byId('openCatalogBtn');
    const catalogSearch = byId('catalogSearch');
    const catalogResults = byId('catalogResults');
    const catalogFeedback = byId('catalogFeedback');
    const addManualAsset = byId('addManualAsset');
    const catalogCache = new Map();
    const rows = new Map();

    let catalogType = 'bond';
    let catalogItems = [];
    let catalogState = 'idle';
    let catalogRequest = 0;
    let capital = null;
    let inflation = null;
    let factors = null;
    let dataLoading = true;
    let purchasingPowerChart = null;

    function finiteNumber(value) {
        if ((typeof value !== 'number' && typeof value !== 'string') || String(value).trim() === '') return null;
        const number = Number(value);
        return Number.isFinite(number) ? number : null;
    }

    function kopecks(value) {
        const number = finiteNumber(value);
        const amount = number === null ? null : Math.round(number * 100);
        return Number.isSafeInteger(amount) ? amount : null;
    }

    function money(amount) {
        return amount === null ? '—' : moneyFormat.format(amount / 100);
    }

    function percent(value) {
        return percentFormat.format(value) + '\u00a0%';
    }

    function displayDate(value, monthly = false) {
        if (typeof value !== 'string') return '';
        const date = new Date(`${monthly ? value + '-01' : value}T00:00:00Z`);
        if (!Number.isFinite(date.getTime())) return '';
        return date.toLocaleDateString('ru-RU', monthly
            ? { month: 'long', year: 'numeric', timeZone: 'UTC' }
            : { timeZone: 'UTC' });
    }

    function safeLink(value) {
        if (typeof value !== 'string' || !value) return '';
        try {
            const url = new URL(value, window.location.href);
            return ['https:', 'http:'].includes(url.protocol) ? url.href : '';
        } catch {
            return '';
        }
    }

    async function fetchJson(url) {
        const response = await fetch(url, { cache: 'no-store', signal: AbortSignal.timeout(20000) });
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        return response.json();
    }

    function assetDescription(asset) {
        const date = displayDate(asset.asOf);
        const yieldLabel = asset.type === 'bond' && finiteNumber(asset.annualRatePct) !== null
            ? `Доходность к погашению ${percent(asset.annualRatePct)}` : '';
        return [asset.detail, yieldLabel, date && `Данные на ${date}`].filter(Boolean).join(' · ');
    }

    function catalogResult(item) {
        const entry = document.createElement('li');
        entry.className = 'catalog-result';
        const info = document.createElement('div');
        info.className = 'catalog-result-info';
        const title = document.createElement('h3');
        title.textContent = item.name;
        const description = document.createElement('p');
        description.className = 'muted';
        description.textContent = [item.source, assetDescription(item)].filter(Boolean).join(' · ');
        info.append(title, description);

        const action = document.createElement('div');
        action.className = 'catalog-result-action';
        const value = document.createElement('span');
        value.className = 'catalog-result-value';
        const price = kopecks(item.price);
        const rate = finiteNumber(item.annualRatePct);
        if (item.type === 'deposit') {
            value.textContent = rate === null ? 'Ставка вручную' : `${percent(rate)} годовых`;
        } else if (price !== null) {
            value.textContent = item.type === 'bond' ? `${money(price)} за шт. без НКД` : money(price);
        }
        value.hidden = !value.textContent;
        const addButton = document.createElement('button');
        addButton.className = 'button secondary';
        addButton.type = 'button';
        addButton.dataset.addAsset = String(item.id);
        addButton.textContent = 'Добавить';
        addButton.setAttribute('aria-label', `Добавить в план ${item.name}`);
        action.append(value, addButton);
        entry.append(info, action);
        return entry;
    }

    function renderCatalog() {
        const query = catalogSearch.value.trim().toLocaleLowerCase('ru-RU').split(/\s+/);
        const matches = catalogItems.filter(item => {
            const searchText = [item.id, item.name, item.detail, item.source].join(' ').toLocaleLowerCase('ru-RU');
            return query.every(word => searchText.includes(word));
        });
        const results = document.createDocumentFragment();
        for (const item of matches) results.append(catalogResult(item));
        catalogResults.replaceChildren(results);
        catalogResults.parentElement.scrollTop = 0;
        catalogResults.setAttribute('aria-busy', String(catalogState === 'loading'));

        const status = byId('catalogStatus');
        if (catalogState === 'loading') status.textContent = 'Загружаем каталог…';
        else if (catalogState === 'failed') status.textContent = 'Каталог временно недоступен.';
        else if (!catalogItems.length) status.textContent = 'Каталог этого типа пока пуст.';
        else if (!matches.length) status.textContent = 'По запросу ничего не найдено.';
        else status.textContent = `Найдено ${matches.length}`;

        const source = byId('catalogSource');
        source.hidden = catalogState !== 'ready' || catalogItems.length > 0;
        const category = categories[catalogType];
        source.href = category.page;
        source.textContent = category.link;
        const retryButton = byId('retryCatalogBtn');
        retryButton.hidden = catalogState !== 'failed';
        byId('catalogActions').hidden = source.hidden && retryButton.hidden;
    }

    async function loadCatalog() {
        const type = catalogType;
        const request = ++catalogRequest;
        if (catalogCache.has(type)) {
            catalogItems = catalogCache.get(type);
            catalogState = 'ready';
            renderCatalog();
            return;
        }

        catalogItems = [];
        catalogState = 'loading';
        renderCatalog();
        try {
            const items = await fetchJson(`/api/asset-sandbox/catalog?type=${encodeURIComponent(type)}`);
            if (!Array.isArray(items)) throw new Error('Unexpected catalog data');
            const records = items.filter(item => item && item.id != null && typeof item.name === 'string');
            if (request !== catalogRequest) return;
            catalogItems = records;
            catalogCache.set(type, records);
            catalogState = 'ready';
        } catch {
            if (request !== catalogRequest) return;
            catalogState = 'failed';
        }
        renderCatalog();
    }

    function appendAsset(asset = {}) {
        const type = Object.hasOwn(categories, asset.type) ? asset.type : 'manual';
        const row = byId('assetRowTemplate').content.firstElementChild.cloneNode(true);
        const fields = Object.fromEntries(Array.from(row.querySelectorAll('input[name]'), input => [input.name, input]));
        const saved = { ...asset, type };
        fields.name.value = typeof saved.name === 'string' ? saved.name : '';
        for (const field of ['value', 'quantity', 'rate', 'monthlyIncome']) {
            const value = finiteNumber(saved[field]);
            fields[field].value = value ?? (field === 'quantity' ? '1' : '');
        }
        for (const [name, hidden] of Object.entries({
            name: type !== 'manual', quantity: type !== 'bond', rate: type !== 'deposit', monthlyIncome: type === 'deposit'
        })) {
            fields[name].closest('[data-asset-field]').hidden = hidden;
            fields[name].disabled = hidden;
        }
        fields.quantity.required = type === 'bond';
        row.querySelector('[data-asset-title]').textContent = type === 'manual' ? 'Актив вручную' : fields.name.value;
        const valueLabel = row.querySelector('[data-asset-label="value"]');
        if (valueLabel && type === 'bond') valueLabel.textContent = 'Цена за облигацию, ₽';
        if (valueLabel && (type === 'property' || type === 'manual')) valueLabel.textContent = 'Цена покупки, ₽';
        const description = row.querySelector('[data-asset-detail]');
        description.textContent = assetDescription(saved);
        description.hidden = !description.textContent;
        const link = row.querySelector('[data-asset-source]');
        if (link) {
            const href = safeLink(saved.sourceUrl);
            link.hidden = !href;
            if (href) {
                link.href = href;
                link.textContent = saved.source || 'Источник';
            }
        }

        rows.set(row, { saved, fields });
        assetsContainer.append(row);
        return type === 'manual' ? fields.name : type === 'bond' ? fields.quantity : fields.value;
    }

    function readNumber(input, asMoney = false) {
        const value = input.value === '' ? 0 : input.valueAsNumber;
        const amount = asMoney ? kopecks(value) : value;
        const valid = input.validity.valid && Number.isFinite(amount);
        if (valid) input.removeAttribute('aria-invalid');
        else input.setAttribute('aria-invalid', 'true');
        return valid ? amount : 0;
    }

    function parseDraft(raw) {
        try {
            const draft = JSON.parse(raw);
            return Array.isArray(draft) ? draft : null;
        } catch {
            return null;
        }
    }

    function restoreDraft() {
        try {
            const draft = parseDraft(localStorage.getItem(storageKey)) ?? parseDraft(localStorage.getItem(legacyKey));
            for (const asset of draft ?? []) {
                if (asset && typeof asset === 'object' && !Array.isArray(asset)) appendAsset(asset);
            }
        } catch {
            byId('sandboxStorageNotice').hidden = false;
        }
    }

    function saveDraft() {
        const draft = Array.from(rows.values(), ({ saved, fields }) => ({ ...saved, ...Object.fromEntries(
            Object.entries(fields).map(([name, input]) => [name, input.value])
        ) }));
        try {
            localStorage.setItem(storageKey, JSON.stringify(draft));
            byId('sandboxStorageNotice').hidden = true;
        } catch {
            byId('sandboxStorageNotice').hidden = false;
        }
    }

    function renderPurchasingPower(freeCash) {
        const ready = factors !== null && capital !== null;
        const empty = byId('sandboxInflationEmpty');
        const body = byId('sandboxInflationRows');
        empty.hidden = ready;
        body.closest('table').hidden = !ready;
        if (!ready) empty.textContent = dataLoading ? 'Загружаем капитал и инфляцию…'
            : 'Для расчёта нужны капитал и данные об инфляции.';
        body.replaceChildren(...(ready ? horizons.map(([months, label]) => {
            const row = document.createElement('tr');
            const heading = document.createElement('th');
            const initial = document.createElement('td');
            const remainder = document.createElement('td');
            heading.scope = 'row';
            heading.textContent = label;
            initial.textContent = money(capital / factors[months]);
            remainder.textContent = freeCash >= 0 ? money(freeCash / factors[months]) : '—';
            row.append(heading, initial, remainder);
            return row;
        }) : []));
        renderPurchasingPowerChart(ready, freeCash);
    }

    function renderPurchasingPowerChart(ready, freeCash) {
        const available = ready && typeof Chart === 'function';
        byId('sandboxInflationChartFigure').hidden = !available;
        if (!available) {
            purchasingPowerChart?.destroy();
            purchasingPowerChart = null;
            return;
        }

        const years = Array.from({ length: Math.floor((factors.length - 1) / 12) + 1 }, (_, year) => year);
        const points = amount => years.map(year => amount / factors[year * 12] / 100);
        const datasets = [
            { label: 'Исходный капитал', data: points(capital), borderColor: '#b4b8ff', backgroundColor: '#b4b8ff', order: 1 }
        ];
        if (freeCash >= 0) {
            datasets.push({
                label: 'Свободный остаток', data: points(freeCash), borderColor: '#73e4b8', backgroundColor: '#73e4b8',
                borderDash: [5, 4], order: 0
            });
        }
        if (purchasingPowerChart) {
            purchasingPowerChart.data.datasets = datasets;
            purchasingPowerChart.update();
            return;
        }

        purchasingPowerChart = new Chart(byId('sandboxInflationChart'), {
            type: 'line',
            data: { labels: years.map(year => year === 0 ? 'Сейчас' : `${year} г.`), datasets },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                animation: false,
                interaction: { mode: 'index', intersect: false },
                elements: { line: { borderWidth: 2 }, point: { radius: 0, hoverRadius: 4 } },
                plugins: {
                    legend: { labels: { color: '#f0f4ff', boxWidth: 18 } },
                    tooltip: { callbacks: {
                        label: point => `${point.dataset.label}: ${moneyFormat.format(point.parsed.y)}`
                    } }
                },
                scales: {
                    x: { ticks: { color: '#b1bfd6', maxRotation: 0 }, grid: { display: false } },
                    y: {
                        beginAtZero: true,
                        ticks: { color: '#b1bfd6', maxTicksLimit: 6, callback: value => axisMoneyFormat.format(value) },
                        grid: { color: '#27354d' }
                    }
                }
            }
        });
    }

    function renderTotals() {
        let totalOutlay = 0;
        let annualIncome = 0;
        for (const [row, { saved, fields }] of rows) {
            const quantity = saved.type === 'bond' ? readNumber(fields.quantity) : 1;
            const outlay = readNumber(fields.value, true) * quantity;
            totalOutlay += outlay;
            annualIncome += saved.type === 'deposit'
                ? Math.round(outlay * readNumber(fields.rate) / 100)
                : readNumber(fields.monthlyIncome, true) * 12;
            row.querySelector('[data-asset-outlay]').textContent = money(outlay);
        }

        const freeCash = capital === null ? null : capital - totalOutlay;
        byId('sandboxCapital').textContent = money(capital);
        byId('sandboxTotalValue').textContent = money(totalOutlay);
        const freeCashOutput = byId('sandboxFreeCash');
        freeCashOutput.textContent = money(freeCash);
        freeCashOutput.classList.toggle('is-over-budget', freeCash < 0);
        byId('sandboxMonthlyIncome').textContent = money(annualIncome / 12);
        byId('sandboxAnnualIncome').textContent = money(annualIncome);
        byId('sandboxEmpty').hidden = rows.size > 0;
        byId('sandboxAmountNotice').hidden = !assetsContainer.querySelector('[aria-invalid="true"]');
        const budgetNotice = byId('sandboxBudgetNotice');
        budgetNotice.hidden = !(freeCash < 0);
        budgetNotice.textContent = freeCash < 0 ? `Превышение бюджета на ${money(-freeCash)}.` : '';
        renderPurchasingPower(freeCash);
    }

    function renderInflation() {
        const actual = inflation?.actual;
        const forecast = inflation?.forecast;
        const actualRate = finiteNumber(actual?.annualRatePct);
        const target = finiteNumber(inflation?.targetRatePct);
        byId('sandboxActual').textContent = actualRate === null ? '—'
            : [percent(actualRate), displayDate(actual.month, true)].filter(Boolean).join(' · ');
        const outlook = Object.entries(forecast?.rates ?? {})
            .filter(([year, rate]) => Number(year) >= today.getFullYear() && finiteNumber(rate) !== null)
            .map(([year, rate]) => `${year} · ${percent(rate)}`);
        if (target !== null) outlook.push(`Долгосрочная цель · ${percent(target)}`);
        byId('sandboxForecast').textContent = outlook.join(' / ') || '—';
        const forecastSource = byId('sandboxForecastSource');
        if (forecastSource) {
            const href = safeLink(forecast?.sourceUrl);
            if (href) forecastSource.href = href;
        }

        const notices = [];
        if (!dataLoading && capital === null) notices.push('Капитал из «Финансов» недоступен.');
        if (!dataLoading && actualRate === null) notices.push('Фактическая инфляция недоступна.');
        if (!dataLoading && !forecast) notices.push('Прогноз Банка России недоступен.');
        if (inflation?.actualStale || inflation?.forecastStale) notices.push('Показаны данные последней успешной загрузки.');
        const notice = byId('sandboxInflationNotice');
        notice.textContent = notices.join(' ');
        notice.hidden = notices.length === 0;
        byId('retrySandboxDataBtn').hidden = dataLoading || (capital !== null && actualRate !== null && Boolean(forecast));
    }

    async function loadSandboxData() {
        dataLoading = true;
        renderInflation();
        renderTotals();
        const [finance, prices] = await Promise.allSettled([
            fetchJson('/api/finance/summary'), fetchJson('/api/runway/inflation')
        ]);
        if (finance.status === 'fulfilled') capital = kopecks(finance.value?.totalAmount);
        if (prices.status === 'fulfilled') inflation = prices.value;
        const usable = inflation?.actual || inflation?.forecast;
        factors = usable ? runwayForecast.inflationFactors(inflation, today, horizons.at(-1)[0]) : null;
        dataLoading = false;
        renderInflation();
        renderTotals();
    }

    openCatalogBtn.addEventListener('click', () => {
        catalogFeedback.textContent = '';
        catalogDialog.showModal();
        if (catalogState === 'idle') loadCatalog();
    });
    byId('closeCatalogBtn').addEventListener('click', () => catalogDialog.close());
    byId('finishCatalogBtn').addEventListener('click', () => catalogDialog.close());
    catalogDialog.addEventListener('close', () => openCatalogBtn.focus({ preventScroll: true }));
    byId('catalogTypes').addEventListener('click', event => {
        const category = event.target.closest('[data-catalog-type]');
        if (!category || catalogType === category.dataset.catalogType) return;
        catalogType = category.dataset.catalogType;
        for (const button of event.currentTarget.querySelectorAll('[data-catalog-type]')) {
            button.setAttribute('aria-pressed', String(button === category));
        }
        catalogSearch.value = '';
        loadCatalog();
    });
    catalogSearch.addEventListener('input', renderCatalog);
    byId('retryCatalogBtn').addEventListener('click', loadCatalog);
    byId('retrySandboxDataBtn').addEventListener('click', loadSandboxData);
    byId('sandboxChartLibrary').addEventListener('load', renderTotals);
    catalogResults.addEventListener('click', event => {
        const button = event.target.closest('[data-add-asset]');
        if (!button) return;
        const asset = catalogItems.find(item => String(item.id) === button.dataset.addAsset);
        if (!asset) return;
        const amount = kopecks(asset.price);
        appendAsset({ ...asset, value: amount === null ? '' : amount / 100, rate: asset.annualRatePct });
        renderTotals();
        saveDraft();
        catalogFeedback.textContent = `Добавлено в план · ${asset.name}. Позиций в плане ${rows.size}.`;
    });
    addManualAsset.addEventListener('click', () => {
        const input = appendAsset();
        renderTotals();
        saveDraft();
        input.focus();
    });
    assetsContainer.addEventListener('input', () => {
        renderTotals();
        saveDraft();
    });
    assetsContainer.addEventListener('click', event => {
        const button = event.target.closest('[data-remove-asset]');
        if (!button) return;
        const row = button.closest('.asset-row');
        const nearby = row.nextElementSibling ?? row.previousElementSibling;
        rows.delete(row);
        row.remove();
        renderTotals();
        saveDraft();
        (nearby?.querySelector('[data-remove-asset]') ?? addManualAsset).focus();
    });

    restoreDraft();
    renderTotals();
    loadSandboxData();
})();
