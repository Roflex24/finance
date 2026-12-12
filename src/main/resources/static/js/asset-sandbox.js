(() => {
    const plansUrl = '/api/asset-sandbox/plans';
    const browserPlansKey = 'finance.asset-sandbox.v2';
    const importKey = 'finance.asset-sandbox.db-import';
    const draftKey = 'finance.asset-sandbox.v1';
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
    const planSelect = byId('sandboxPlanSelect');
    const planDialog = byId('sandboxPlanDialog');
    const planName = byId('sandboxPlanName');
    const createPlanButton = byId('sandboxCreatePlan');
    const renamePlanButton = byId('sandboxRenamePlan');
    const deletePlanButton = byId('sandboxDeletePlan');
    const retryPlansButton = byId('sandboxRetryPlans');
    const assetsContainer = byId('sandboxAssets');
    const catalogDialog = byId('catalogDialog');
    const openCatalogBtn = byId('openCatalogBtn');
    const catalogSearch = byId('catalogSearch');
    const catalogResults = byId('catalogResults');
    const catalogFeedback = byId('catalogFeedback');
    const addManualAsset = byId('addManualAsset');
    const catalogCache = new Map();
    const rows = new Map();

    let planState;
    let savedPlanState;
    let planRevision;
    let planStatus = 'loading';
    let saveTimer;
    let savingPlans = false;
    let planToRename = null;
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

    async function fetchJson(url, options = {}) {
        const response = await fetch(url, { cache: 'no-store', signal: AbortSignal.timeout(20000), ...options });
        if (!response.ok) {
            const error = new Error(`HTTP ${response.status}`);
            error.status = response.status;
            throw error;
        }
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
            const fallback = field === 'quantity' && saved[field] !== '' ? '1' : '';
            fields[field].value = finiteNumber(saved[field]) ?? fallback;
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

    function newPlanId() {
        return Array.from(crypto.getRandomValues(new Uint32Array(4)), word =>
            word.toString(16).padStart(8, '0')).join('');
    }

    function isAsset(asset) {
        return asset && typeof asset === 'object' && !Array.isArray(asset);
    }

    function browserDraftId(plan) {
        // The old default ID was identical in every browser. Use a stable content hash for repeat imports.
        const content = JSON.stringify(plan);
        let hash = 0xcbf29ce484222325n;
        for (let index = 0; index < content.length; index++) {
            hash = BigInt.asUintN(64, (hash ^ BigInt(content.charCodeAt(index))) * 0x100000001b3n);
        }
        return `browser-${hash.toString(16)}`;
    }

    function readBrowserPlans() {
        let draft;
        let stored;
        try {
            if (localStorage.getItem(importKey) === 'done') return null;
            draft = parseDraft(localStorage.getItem(draftKey)) ?? parseDraft(localStorage.getItem(legacyKey)) ?? [];
            stored = localStorage.getItem(browserPlansKey);
        } catch {
            return null;
        }
        let activePlanId = 'initial';
        let plans;
        try {
            const state = JSON.parse(stored);
            if (Array.isArray(state?.plans)) {
                plans = state.plans.filter(plan => plan && typeof plan.id === 'string' && plan.id.trim() &&
                    typeof plan.name === 'string' && plan.name.trim() && Array.isArray(plan.assets));
                activePlanId = state.activePlanId;
            }
        } catch {
            // An unreadable plan list can still have an older draft.
        }
        plans = plans?.length ? plans : [{ id: 'initial', name: 'План 1', assets: draft }];
        plans = plans.map(plan => ({ ...plan, assets: plan.assets.filter(isAsset) }));
        const first = plans[0];
        if (plans.length === 1 && first.id === 'initial' && first.name === 'План 1' && !first.assets.length) return null;

        const oldDefault = plans.find(plan => plan.id === 'initial');
        const importId = oldDefault && browserDraftId(oldDefault);
        return {
            activePlanId: activePlanId === 'initial' ? importId : activePlanId,
            plans: plans.map(plan => plan.id === 'initial' ? { ...plan, id: importId } : plan)
        };
    }

    function putPlans(state, revision) {
        return fetchJson(plansUrl, {
            method: 'PUT',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ ...state, revision })
        });
    }

    async function loadPlanState() {
        retryPlansButton.disabled = true;
        setPlanStatus('loading');
        const browser = readBrowserPlans();
        try {
            for (let attempt = 0; ; attempt++) {
                const { revision, activePlanId, plans } = await fetchJson(plansUrl);
                const ids = new Set(plans.map(plan => plan.id));
                const names = new Set(plans.map(plan => plan.name));
                const imported = (browser?.plans ?? []).filter(plan => !ids.has(plan.id)).map(plan =>
                    names.has(plan.name) ? { ...plan, name: `${plan.name} (из браузера)` } : plan);
                const available = [...plans, ...imported];
                if (!available.length) available.push({ id: 'initial', name: 'План 1', assets: [] });
                const preferred = activePlanId ?? browser?.activePlanId;
                const selected = available.find(plan => plan.id === preferred) ?? available[0];
                const state = { activePlanId: selected.id, plans: available };

                try {
                    planRevision = available.length === plans.length ? revision : (await putPlans(state, revision)).revision;
                } catch (error) {
                    if (error.status === 409 && attempt < 2) continue;
                    throw error;
                }
                planState = savedPlanState = state;
                break;
            }
            if (browser) {
                try {
                    localStorage.setItem(importKey, 'done');
                } catch {
                    // The imported IDs also prevent duplicate plans on retry.
                }
            }
            planSelect.disabled = createPlanButton.disabled = renamePlanButton.disabled = false;
            openCatalogBtn.disabled = addManualAsset.disabled = false;
            renderPlanPicker();
            renderPlanAssets();
            setPlanStatus('saved');
        } catch {
            setPlanStatus('load-error');
        } finally {
            retryPlansButton.disabled = false;
        }
    }

    function activePlan() {
        return planState.plans.find(plan => plan.id === planState.activePlanId);
    }

    function renderPlanPicker() {
        planSelect.replaceChildren(...planState.plans.map(plan => new Option(plan.name, plan.id)));
        planSelect.value = planState.activePlanId;
        deletePlanButton.disabled = planState.plans.length === 1;
    }

    function renderPlanAssets() {
        rows.clear();
        assetsContainer.replaceChildren();
        for (const asset of activePlan().assets) {
            appendAsset(asset);
        }
        renderTotals();
    }

    function sameAssets(left, right) {
        return left === right || JSON.stringify(left) === JSON.stringify(right);
    }

    function showPlans(plans, preferredId, keepAssetInputs = false) {
        const previousPlan = activePlan();
        const previousPlans = planState.plans;
        const selected = plans.find(plan => plan.id === preferredId) ?? plans[0];
        planState = { activePlanId: selected.id, plans };

        if (plans.length !== previousPlans.length || plans.some((plan, index) =>
            plan.id !== previousPlans[index].id || plan.name !== previousPlans[index].name
        )) renderPlanPicker();
        else planSelect.value = selected.id;

        if (previousPlan.id !== selected.id || (!keepAssetInputs && !sameAssets(previousPlan.assets, selected.assets))) {
            renderPlanAssets();
        }
    }

    function setPlanStatus(status) {
        planStatus = status;
        const messages = {
            loading: 'Загружаем планы из базы…',
            saving: 'Сохраняем изменения…',
            saved: 'Сохранено в базе данных.',
            'load-error': 'Не удалось открыть планы из базы.',
            'save-error': 'Изменения пока не сохранены.',
            conflict: 'В базе есть более свежие изменения этого плана.'
        };
        const problem = status === 'conflict' || status.endsWith('-error');
        const notice = byId('sandboxStorageNotice');
        notice.textContent = messages[status];
        notice.classList.toggle('is-error', problem);
        retryPlansButton.hidden = !problem;
        retryPlansButton.textContent = status === 'conflict' ? 'Сохранить мою версию' : 'Повторить';
    }

    function mergePlanChanges(basePlans, localPlans, remotePlans) {
        const local = new Map(localPlans.map(plan => [plan.id, plan]));
        const merged = new Map(remotePlans.map(plan => [plan.id, plan]));
        let conflict = false;
        for (const base of basePlans) {
            const ours = local.get(base.id);
            const theirs = merged.get(base.id);
            local.delete(base.id);
            if (!ours) {
                if (theirs && (theirs.name !== base.name || !sameAssets(theirs.assets, base.assets))) conflict = true;
                merged.delete(base.id);
                continue;
            }
            const nameChanged = ours.name !== base.name;
            const assetsChanged = !sameAssets(ours.assets, base.assets);
            if (!nameChanged && !assetsChanged) continue;
            if (!theirs ||
                (nameChanged && theirs.name !== base.name && theirs.name !== ours.name) ||
                (assetsChanged && !sameAssets(theirs.assets, base.assets) && !sameAssets(theirs.assets, ours.assets))) {
                conflict = true;
            }
            merged.set(base.id, {
                id: base.id,
                name: nameChanged || !theirs ? ours.name : theirs.name,
                assets: assetsChanged || !theirs ? ours.assets : theirs.assets
            });
        }
        for (const plan of local.values()) merged.set(plan.id, plan);
        if (!merged.size) {
            const id = newPlanId();
            merged.set(id, { id, name: 'План 1', assets: [] });
        }
        return { plans: [...merged.values()], conflict };
    }

    async function savePlans(overwrite = false) {
        if (savingPlans || planState === savedPlanState || (planStatus === 'conflict' && !overwrite)) return;
        clearTimeout(saveTimer);
        savingPlans = true;
        setPlanStatus('saving');
        let conflicts = 0;
        try {
            while (planState !== savedPlanState) {
                const snapshot = planState;
                try {
                    planRevision = (await putPlans(snapshot, planRevision)).revision;
                    savedPlanState = snapshot;
                    conflicts = 0;
                } catch (error) {
                    if (error.status !== 409 || ++conflicts > 3) throw error;
                    const latest = await fetchJson(plansUrl);
                    const merged = mergePlanChanges(savedPlanState.plans, planState.plans, latest.plans);
                    if (merged.conflict && !overwrite) {
                        setPlanStatus('conflict');
                        return;
                    }
                    planRevision = latest.revision;
                    savedPlanState = { activePlanId: latest.activePlanId, plans: latest.plans };
                    showPlans(merged.plans, planState.activePlanId);
                    if (JSON.stringify(planState) === JSON.stringify(savedPlanState)) savedPlanState = planState;
                }
            }
            setPlanStatus('saved');
        } catch {
            setPlanStatus('save-error');
        } finally {
            savingPlans = false;
        }
    }

    function updatePlans(edit, activePlanId = planState.activePlanId, keepAssetInputs = false) {
        showPlans(edit(planState.plans), activePlanId, keepAssetInputs);
        if (planStatus === 'conflict') return;
        if (keepAssetInputs) {
            clearTimeout(saveTimer);
            setPlanStatus('saving');
            saveTimer = setTimeout(savePlans, 250);
        } else {
            savePlans();
        }
    }

    function saveActiveAssets() {
        const id = planState.activePlanId;
        const assets = Array.from(rows.values(), ({ saved, fields }) => ({ ...saved, ...Object.fromEntries(
            Object.entries(fields).map(([name, input]) => [name, input.value])
        ) }));
        updatePlans(plans => plans.map(plan => plan.id === id ? { ...plan, assets } : plan), id, true);
    }

    function openPlanEditor(plan = null) {
        planToRename = plan?.id ?? null;
        byId('sandboxPlanDialogTitle').textContent = plan ? 'Переименовать план' : 'Новый план';
        byId('sandboxSubmitPlan').textContent = plan ? 'Сохранить' : 'Создать';
        planName.setCustomValidity('');
        planName.value = plan?.name ?? '';
        planDialog.showModal();
        planName.select();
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
        byId('sandboxEmpty').hidden = !planState || rows.size > 0;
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

    planSelect.addEventListener('change', () => updatePlans(plans => plans, planSelect.value));
    createPlanButton.addEventListener('click', () => openPlanEditor());
    renamePlanButton.addEventListener('click', () => openPlanEditor(activePlan()));
    deletePlanButton.addEventListener('click', () => {
        const { id, name } = activePlan();
        if (!window.confirm(`Удалить план «${name}»?`)) return;
        updatePlans(plans => plans.length > 1 ? plans.filter(plan => plan.id !== id) : plans);
        planSelect.focus();
    });
    byId('sandboxCancelPlan').addEventListener('click', () => planDialog.close());
    planName.addEventListener('input', () => planName.setCustomValidity(''));
    byId('sandboxPlanForm').addEventListener('submit', event => {
        event.preventDefault();
        const name = planName.value.trim();
        if (!name) {
            planName.setCustomValidity('Введите название плана.');
            planName.reportValidity();
            return;
        }

        if (planToRename) {
            updatePlans(plans => plans.map(plan => plan.id === planToRename ? { ...plan, name } : plan));
        } else {
            const id = newPlanId();
            updatePlans(plans => [...plans, { id, name, assets: [] }], id);
        }
        planDialog.close();
        planSelect.focus();
    });
    retryPlansButton.addEventListener('click', () => {
        if (planState) savePlans(planStatus === 'conflict');
        else loadPlanState();
    });
    window.addEventListener('beforeunload', event => {
        if (planState === savedPlanState) return;
        event.preventDefault();
        event.returnValue = true;
    });
    assetsContainer.addEventListener('focusout', event => {
        if (!assetsContainer.contains(event.relatedTarget) && planStatus === 'saving') savePlans();
    });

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
        saveActiveAssets();
        catalogFeedback.textContent = `Добавлено в план · ${asset.name}. Позиций в плане ${rows.size}.`;
    });
    addManualAsset.addEventListener('click', () => {
        const input = appendAsset();
        renderTotals();
        saveActiveAssets();
        input.focus();
    });
    assetsContainer.addEventListener('input', () => {
        renderTotals();
        saveActiveAssets();
    });
    assetsContainer.addEventListener('click', event => {
        const button = event.target.closest('[data-remove-asset]');
        if (!button) return;
        const row = button.closest('.asset-row');
        const nearby = row.nextElementSibling ?? row.previousElementSibling;
        rows.delete(row);
        row.remove();
        renderTotals();
        saveActiveAssets();
        (nearby?.querySelector('[data-remove-asset]') ?? addManualAsset).focus();
    });

    loadPlanState();
    loadSandboxData();
})();
