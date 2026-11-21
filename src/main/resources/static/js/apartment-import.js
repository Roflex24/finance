function importStatus(type, message) {
  const status = document.getElementById('clipboard-status');
  status.className = `status show ${type}`;
  status.textContent = message;
}

function refreshImportTargets() {
  const select = document.getElementById('import-target');
  const previous = select.value;
  select.replaceChildren(new Option('Список квартир / новое объявление', ''));
  for (const apartment of allApartments) {
    select.add(new Option(`${apartment[IMPORT_ID]} — ${apartment.title || 'Без названия'}`, apartment[IMPORT_ID]));
  }
  if (allApartments.some(a => a[IMPORT_ID] === previous)) select.value = previous;
}

function selectImportTarget(id) {
  refreshImportTargets();
  document.getElementById('import-target').value = id;
  document.getElementById('clipboard-html').value = '';
  document.getElementById('clipboard-section').scrollIntoView({ behavior: 'smooth' });
  document.getElementById('clipboard-html').focus({ preventScroll: true });
  importStatus('success', `Вставьте HTML объявления ${id}, затем нажмите «Загрузить данные».`);
}

async function pasteHtml() {
  const field = document.getElementById('clipboard-html');
  try {
    field.value = await navigator.clipboard.readText();
    importStatus('success', 'HTML вставлен. Проверьте выбранную квартиру и нажмите «Загрузить данные».');
  } catch (error) {
    field.focus();
    importStatus('error', 'Браузер не разрешил чтение буфера. Вставьте HTML в поле через Ctrl+V.');
  }
}

async function importHtml() {
  const field = document.getElementById('clipboard-html');
  const html = field.value.trim();
  const target = document.getElementById('import-target');
  if (!html) { importStatus('error', 'Сначала вставьте HTML страницы.'); return; }
  const button = document.getElementById('clipboard-save');
  button.disabled = true;
  target.disabled = true;
  importStatus('loading', 'Сохраняем данные…');
  try {
    const path = target.value ? `/${encodeURIComponent(target.value)}/parse-html` : '/parse-html';
    const response = await fetch(IMPORT_API + path, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ html })
    });
    const result = await response.json();
    if (!response.ok) throw new Error(result.message || result.error || result.detail || 'Не удалось загрузить HTML');
    await loadAllApartments();
    field.value = '';
    importStatus('success', Array.isArray(result) ? `Сохранено квартир: ${result.length}` : 'Данные квартиры обновлены.');
  } catch (error) {
    importStatus('error', error.message);
  } finally {
    button.disabled = false;
    target.disabled = false;
  }
}

loadAllApartments();
