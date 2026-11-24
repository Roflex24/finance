const analysisApi = document.currentScript.dataset.api;
const analysisId = document.currentScript.dataset.id;
const scope = document.getElementById('analysis-scope');
const templateField = document.getElementById('template-text');
const templateStatus = document.getElementById('template-status');
const saveButton = document.getElementById('save-template');
const retryTemplateButton = document.getElementById('retry-template');
const variableSelect = document.getElementById('prompt-variable');
const insertButton = document.getElementById('insert-variable');
const listingSelect = document.getElementById('analysis-listing');
const listingStatus = document.getElementById('listing-status');
const retryListingsButton = document.getElementById('retry-listings');
const historyField = document.getElementById('seller-history');
const promptField = document.getElementById('prompt-text');
const buildButton = document.getElementById('build-btn');
const copyButton = document.getElementById('send-btn');
const listingLink = document.createElement('a');
listingLink.className = 'btn btn-secondary';
listingLink.target = '_blank';
listingLink.rel = 'noopener noreferrer';
listingLink.textContent = analysisId === 'avitoId' ? 'Открыть на Авито ↗' : 'Открыть на Циан ↗';

const apartmentVariables = [
  ['apartment', 'Карточка объявления (JSON)'],
  ['apartment.id', 'ID объявления'],
  ['apartment.title', 'Заголовок'],
  ['apartment.url', 'Ссылка'],
  ['apartment.price', 'Цена'],
  ['apartment.pricePerMeter', 'Цена за м²'],
  ['apartment.currency', 'Валюта'],
  ['apartment.rooms', 'Количество комнат'],
  ['apartment.totalArea', 'Общая площадь, м²'],
  ['apartment.floor', 'Этаж'],
  ['apartment.totalFloors', 'Этажей в доме'],
  ['apartment.address', 'Адрес'],
  ['apartment.metroName', 'Станция метро'],
  ['apartment.metroMinutes', 'Минут до метро'],
  ['apartment.renovation', 'Ремонт'],
  ['apartment.buildingType', 'Тип дома'],
  ['apartment.yearBuilt', 'Год постройки'],
  ['apartment.detailVisited', 'Загружена подробная страница'],
  ['apartment.updatedAt', 'Последнее обновление в базе'],
  ['apartment.description', 'Описание продавца']
];
if (analysisId === 'avitoId') {
  apartmentVariables.push(['apartment.registryCheck', 'Проверка в Росреестре']);
}

const modeVariables = {
  all: [
    ['apartments', 'Список объявлений (JSON)'],
    ['apartmentsCount', 'Число объявлений в выборке']
  ],
  listing: [...apartmentVariables, ['comparables', 'Похожие объявления (JSON)']],
  conversation: [...apartmentVariables, ['history', 'Введённая переписка с продавцом']]
};

const templates = new Map(Array.from(scope.options, option => [
  option.value, { saved: '', draft: '', loaded: false, loading: false, error: '' }
]));
const conversationDrafts = new Map();
let savingTemplate = false;
let buildingPrompt = false;
let listingsLoaded = false;
let loadingListings = false;
let requestedListing = new URLSearchParams(location.search).get('listingId') || null;

function setStatus(type, text) {
  const element = document.getElementById('status');
  element.className = type ? `status show ${type}` : 'status';
  element.textContent = text;
}

function updatePreview() {
  document.getElementById('prompt-len').textContent = promptField.value.length + ' символов';
  copyButton.disabled = !promptField.value.trim();
}

function clearPrompt() {
  promptField.value = '';
  setStatus('', '');
  updatePreview();
}

function updateControls() {
  const state = templates.get(scope.value);
  const busy = savingTemplate || buildingPrompt;
  const hasListing = listingsLoaded && Boolean(listingSelect.value);
  const dirty = state.draft !== state.saved;
  scope.disabled = busy;
  templateField.disabled = busy || !state.loaded;
  variableSelect.disabled = templateField.disabled;
  insertButton.disabled = templateField.disabled;
  saveButton.disabled = templateField.disabled || !dirty || !state.draft.trim();
  listingSelect.disabled = busy || !listingsLoaded || listingSelect.options.length <= 1;
  historyField.disabled = busy || !hasListing;
  buildButton.disabled = busy || !state.loaded || dirty || !state.saved || (scope.value !== 'all' && !hasListing);
  promptField.readOnly = buildingPrompt;
  retryTemplateButton.hidden = state.loaded || !state.error;
  retryTemplateButton.disabled = busy;
  retryListingsButton.disabled = busy;

  templateStatus.classList.toggle('error', Boolean(state.error));
  if (savingTemplate) {
    templateStatus.textContent = 'Сохраняем шаблон…';
  } else if (state.error) {
    templateStatus.textContent = state.error;
  } else if (state.loading) {
    templateStatus.textContent = 'Загружаем шаблон…';
  } else if (dirty) {
    templateStatus.textContent = 'Изменения не сохранены';
  } else if (state.saved) {
    templateStatus.textContent = 'Шаблон сохранён';
  } else {
    templateStatus.textContent = 'Напишите и сохраните шаблон для этого режима';
  }
}

async function fetchJson(url, options) {
  const response = await fetch(url, { cache: 'no-store', ...options });
  if (!response.ok) {
    const error = await response.json().catch(() => ({}));
    throw new Error(error.message || `Ошибка сервера (${response.status})`);
  }
  return response.json();
}

async function loadTemplate(mode) {
  const state = templates.get(mode);
  if (state.loaded || state.loading) return;
  state.loading = true;
  state.error = '';
  updateControls();
  try {
    const { text } = await fetchJson(`${analysisApi}/analysis/templates/${mode}`);
    state.saved = text.replace(/\r\n?/g, '\n');
    state.draft = state.saved;
    state.loaded = true;
    if (scope.value === mode) templateField.value = state.draft;
  } catch (error) {
    state.error = 'Не удалось загрузить шаблон. ' + error.message;
  } finally {
    state.loading = false;
    updateControls();
  }
}

async function saveTemplate() {
  if (saveButton.disabled) return;
  const mode = scope.value;
  const state = templates.get(mode);
  savingTemplate = true;
  state.error = '';
  updateControls();
  try {
    const { text } = await fetchJson(`${analysisApi}/analysis/templates/${mode}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ text: state.draft })
    });
    state.saved = text.replace(/\r\n?/g, '\n');
    state.draft = state.saved;
    templateField.value = state.draft;
  } catch (error) {
    state.error = 'Не удалось сохранить шаблон. ' + error.message;
  } finally {
    savingTemplate = false;
    updateControls();
  }
}

function updateDraft() {
  const state = templates.get(scope.value);
  state.draft = templateField.value;
  state.error = '';
  clearPrompt();
  updateControls();
}

function showMode() {
  const mode = scope.value;
  document.getElementById('listing-controls').hidden = mode === 'all';
  document.getElementById('conversation-controls').hidden = mode !== 'conversation';
  templateField.value = templates.get(mode).draft;
  const variables = [['source', 'Источник объявлений'], ...modeVariables[mode]];
  variableSelect.replaceChildren(...variables.map(([name, label]) => {
    const token = `{{${name}}}`;
    return new Option(`${label} · ${token}`, token);
  }));
  clearPrompt();
  updateControls();
  loadTemplate(mode);
  if (mode !== 'all' && !listingsLoaded) loadListings();
}

function updateListingContext() {
  listingLink.remove();
  const url = listingSelect.selectedOptions[0]?.dataset.url;
  if (url?.startsWith('https://')) {
    listingLink.href = url;
    listingStatus.after(listingLink);
  }
  historyField.value = conversationDrafts.get(listingSelect.value) || '';
  if (scope.value !== 'all') clearPrompt();
  updateControls();
}

async function loadListings() {
  if (loadingListings) return;
  loadingListings = true;
  listingsLoaded = false;
  retryListingsButton.hidden = true;
  listingStatus.textContent = 'Загружаем объявления…';
  updateControls();
  try {
    const listings = await fetchJson(analysisApi);
    listingSelect.replaceChildren(new Option('Выберите объявление', ''));
    for (const apartment of listings) {
      const price = apartment.price == null
        ? 'цена не указана'
        : apartment.price.toLocaleString('ru-RU') + ' ' + (apartment.currency || '₽');
      const id = apartment[analysisId];
      const label = `${apartment.title || 'Квартира'} · ${price} · ${apartment.address || 'адрес не указан'} · ID ${id}`;
      const option = new Option(label, id);
      if (apartment.url) option.dataset.url = apartment.url;
      listingSelect.add(option);
    }
    listingsLoaded = true;
    listingStatus.textContent = listings.length
      ? `Объявлений: ${listings.length}`
      : 'В базе нет объявлений. Сначала загрузите квартиры на странице источника.';
    if (requestedListing !== null) {
      listingSelect.value = requestedListing;
      requestedListing = null;
      if (!listingSelect.value) listingStatus.textContent = 'Этого объявления уже нет в базе. Выберите другую квартиру.';
    } else if (listings.length === 1) {
      listingSelect.value = String(listings[0][analysisId]);
    }
    updateListingContext();
  } catch (error) {
    listingStatus.textContent = 'Не удалось загрузить объявления. ' + error.message;
    retryListingsButton.hidden = false;
  } finally {
    loadingListings = false;
    updateControls();
  }
}

async function buildPrompt() {
  if (buildButton.disabled) return;
  const mode = scope.value;
  buildingPrompt = true;
  clearPrompt();
  setStatus('loading', 'Подставляем данные в сохранённый шаблон…');
  updateControls();
  try {
    const { prompt } = await fetchJson(`${analysisApi}/analysis/prompt`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        mode,
        listingId: mode === 'all' ? null : listingSelect.value,
        history: mode === 'conversation' ? historyField.value : null
      })
    });
    promptField.value = prompt;
    updatePreview();
    if (copyButton.disabled) {
      setStatus('error', 'Промпт пуст. Проверьте данные для переменных шаблона.');
    } else {
      setStatus('success', 'Промпт собран. Скопируйте его в AI-чат.');
    }
  } catch (error) {
    setStatus('error', 'Не удалось собрать промпт. ' + error.message);
  } finally {
    buildingPrompt = false;
    updateControls();
  }
}

async function copyPrompt() {
  const text = promptField.value;
  try {
    await navigator.clipboard.writeText(text);
    if (promptField.value === text) setStatus('success', 'Промпт скопирован.');
  } catch (error) {
    if (promptField.value !== text) return;
    promptField.focus();
    promptField.select();
    setStatus('error', 'Доступ к буферу обмена недоступен. Нажмите Ctrl+C для копирования выделенного текста.');
  }
}

scope.addEventListener('change', showMode);
templateField.addEventListener('input', updateDraft);
saveButton.addEventListener('click', saveTemplate);
retryTemplateButton.addEventListener('click', () => loadTemplate(scope.value));
insertButton.addEventListener('click', () => {
  templateField.setRangeText(variableSelect.value, templateField.selectionStart, templateField.selectionEnd, 'end');
  templateField.focus();
  updateDraft();
});
listingSelect.addEventListener('change', updateListingContext);
historyField.addEventListener('input', () => {
  conversationDrafts.set(listingSelect.value, historyField.value);
  clearPrompt();
});
retryListingsButton.addEventListener('click', loadListings);
promptField.addEventListener('input', updatePreview);
buildButton.addEventListener('click', buildPrompt);
copyButton.addEventListener('click', copyPrompt);

if (requestedListing !== null) scope.value = 'conversation';
showMode();
