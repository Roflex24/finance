const dialog = document.getElementById('list-prompt-dialog');
const title = document.getElementById('list-prompt-title');
const closeButton = document.getElementById('list-prompt-close');
const templateField = document.getElementById('list-prompt-template');
const templateStatus = document.getElementById('list-prompt-template-status');
const variable = document.getElementById('list-prompt-variable');
const insertButton = document.getElementById('list-prompt-insert');
const saveButton = document.getElementById('list-prompt-save');
const retryButton = document.getElementById('list-prompt-retry');
const buildButton = document.getElementById('list-prompt-build');
const copyButton = document.getElementById('list-prompt-copy');
const resultField = document.getElementById('list-prompt-result');
const resultStatus = document.getElementById('list-prompt-result-status');

let active;

function setStatus(element, text, error = false) {
  element.textContent = text;
  element.toggleAttribute('data-error', error);
}

function showState(state) {
  if (active !== state || !dialog.open) return;

  if (templateField.value !== state.draft) templateField.value = state.draft;
  if (resultField.value !== state.result) resultField.value = state.result;
  const loaded = state.saved !== null;
  const dirty = state.draft !== state.saved;
  templateField.disabled = !loaded || Boolean(state.pending);
  insertButton.disabled = templateField.disabled;
  saveButton.disabled = templateField.disabled || !dirty || !state.draft.trim();
  retryButton.hidden = loaded || !state.templateError;
  retryButton.disabled = Boolean(state.pending);
  buildButton.disabled = Boolean(state.pending) || !state.saved || dirty;
  resultField.readOnly = state.pending === 'building';
  copyButton.disabled = !state.result.trim();

  if (state.templateError) {
    setStatus(templateStatus, state.templateError, true);
  } else if (state.pending === 'loading') {
    setStatus(templateStatus, 'Загружаем шаблон…');
  } else if (state.pending === 'saving') {
    setStatus(templateStatus, 'Сохраняем шаблон…');
  } else if (dirty && loaded) {
    setStatus(templateStatus, 'Изменения не сохранены');
  } else if (state.saved) {
    setStatus(templateStatus, 'Шаблон сохранён');
  } else {
    setStatus(templateStatus, 'Напишите шаблон и вставьте переменную туда, где нужны данные из списка.');
  }
  setStatus(resultStatus, state.resultMessage, state.resultError);
}

async function request(url, options) {
  const response = await fetch(url, { cache: 'no-store', ...options });
  if (!response.ok) {
    const error = await response.json().catch(() => ({}));
    throw new Error(error.message || `Ошибка сервера (${response.status})`);
  }
  return response.json();
}

async function loadTemplate(state) {
  if (state.saved !== null || state.pending) return;
  state.pending = 'loading';
  state.templateError = '';
  showState(state);
  try {
    const { text } = await request(`${state.api}/prompt-template`);
    state.saved = text.replace(/\r\n?/g, '\n');
    state.draft = state.saved;
  } catch (error) {
    state.templateError = 'Не удалось загрузить шаблон. ' + error.message;
  } finally {
    state.pending = null;
    showState(state);
  }
}

async function saveTemplate() {
  if (saveButton.disabled) return;
  const state = active;
  state.pending = 'saving';
  state.templateError = '';
  showState(state);
  try {
    const { text } = await request(`${state.api}/prompt-template`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ text: state.draft })
    });
    state.saved = text.replace(/\r\n?/g, '\n');
    state.draft = state.saved;
  } catch (error) {
    state.templateError = 'Не удалось сохранить шаблон. ' + error.message;
  } finally {
    state.pending = null;
    showState(state);
  }
}

function updateDraft() {
  active.draft = templateField.value;
  active.templateError = '';
  active.result = '';
  active.resultMessage = '';
  active.resultError = false;
  showState(active);
}

async function buildPrompt() {
  if (buildButton.disabled) return;
  const state = active;
  state.pending = 'building';
  state.result = '';
  state.resultMessage = 'Подставляем данные из списка…';
  state.resultError = false;
  showState(state);
  try {
    const { prompt } = await request(`${state.api}/prompt`, { method: 'POST' });
    state.result = prompt.replace(/\r\n?/g, '\n');
    state.resultMessage = 'Промпт собран';
  } catch (error) {
    state.resultMessage = 'Не удалось собрать промпт. ' + error.message;
    state.resultError = true;
  } finally {
    state.pending = null;
    showState(state);
  }
}

async function copyPrompt() {
  if (copyButton.disabled) return;
  const state = active;
  const text = state.result;
  try {
    await navigator.clipboard.writeText(text);
    if (state.result !== text) return;
    state.resultMessage = 'Промпт скопирован';
    state.resultError = false;
  } catch {
    if (!dialog.open || active !== state || state.result !== text) return;
    resultField.focus();
    resultField.select();
    state.resultMessage = 'Нажмите Ctrl+C, чтобы скопировать выделенный текст.';
    state.resultError = true;
  }
  showState(state);
}

for (const trigger of document.querySelectorAll('[data-list-prompt]')) {
  const list = trigger.dataset.listPrompt;
  const state = {
    trigger,
    api: `/api/apartments/${list}`,
    saved: null,
    draft: '',
    pending: null,
    templateError: '',
    result: '',
    resultMessage: '',
    resultError: false
  };
  trigger.addEventListener('click', () => {
    active = state;
    title.textContent = trigger.getAttribute('aria-label');
    variable.textContent = `{{${list}}}`;
    dialog.showModal();
    showState(state);
    loadTemplate(state);
  });
}

closeButton.addEventListener('click', () => dialog.close());
dialog.addEventListener('close', () => {
  if (!dialog.open) active.trigger.focus();
});
templateField.addEventListener('input', updateDraft);
insertButton.addEventListener('click', () => {
  templateField.setRangeText(variable.textContent, templateField.selectionStart, templateField.selectionEnd, 'end');
  templateField.focus();
  updateDraft();
});
retryButton.addEventListener('click', () => loadTemplate(active));
saveButton.addEventListener('click', saveTemplate);
buildButton.addEventListener('click', buildPrompt);
resultField.addEventListener('input', () => {
  active.result = resultField.value;
  active.resultMessage = '';
  active.resultError = false;
  showState(active);
});
copyButton.addEventListener('click', copyPrompt);
