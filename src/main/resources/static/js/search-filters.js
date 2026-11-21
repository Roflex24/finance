(() => {
  const source = document.currentScript.dataset.source;
  const api = `/api/${source}/search-filters`;
  const sourceName = source === 'cian' ? 'Циан' : 'Авито';
  const el = id => document.getElementById(id);
  const form = el('search-filter-form');
  const status = el('search-filter-status');
  let filters = [];
  let editingId = null;
  let busy = false;

  async function request(path = '', options = {}) {
    const response = await fetch(api + path, options);
    if (!response.ok) {
      const error = await response.json().catch(() => ({}));
      throw new Error(error.message || `Ошибка сервера (${response.status})`);
    }
    return response.status === 204 ? null : response.json();
  }

  function edit(filter) {
    if (busy) return;
    editingId = filter?.id ?? null;
    el('search-filter-name').value = filter?.name ?? '';
    el('search-filter-url').value = filter?.url ?? '';
    form.hidden = false;
    status.textContent = '';
    el('search-filter-name').focus();
  }

  function render() {
    const list = el('saved-search-filters');
    list.replaceChildren();
    el('default-search-filter').hidden = filters.length > 0;
    for (const filter of filters) {
      const group = document.createElement('div');
      group.className = 'nav-actions';
      const link = document.createElement('a');
      link.className = 'btn btn-secondary';
      link.textContent = '🔗 ' + filter.name;
      link.href = filter.url;
      link.target = '_blank';
      link.rel = 'noopener noreferrer';
      const change = document.createElement('button');
      change.type = 'button';
      change.className = 'btn-ghost';
      change.textContent = 'Изменить';
      change.setAttribute('aria-label', `Изменить фильтр ${filter.name}`);
      change.onclick = () => edit(filter);
      const remove = document.createElement('button');
      remove.type = 'button';
      remove.className = 'btn btn-danger';
      remove.textContent = 'Удалить';
      remove.setAttribute('aria-label', `Удалить фильтр ${filter.name}`);
      remove.onclick = async () => {
        if (busy || !confirm(`Удалить кнопку «${filter.name}»?`)) return;
        setBusy(true);
        try {
          await request('/' + filter.id, {method: 'DELETE'});
          filters = filters.filter(item => item.id !== filter.id);
          if (editingId === filter.id) form.hidden = true;
          render();
          status.textContent = 'Кнопка удалена';
        } catch (error) { status.textContent = error.message; }
        finally { setBusy(false); }
      };
      group.append(link, change, remove);
      list.append(group);
    }
  }

  function setBusy(value) {
    busy = value;
    el('search-filter-fields').disabled = value;
    el('search-filters').querySelectorAll('button').forEach(button => button.disabled = value);
  }

  async function load() {
    setBusy(true);
    status.textContent = 'Загружаем фильтры…';
    el('retry-search-filters').hidden = true;
    try {
      filters = await request();
      render();
      status.textContent = '';
      setBusy(false);
    } catch (error) {
      status.textContent = 'Не удалось загрузить фильтры: ' + error.message;
      el('retry-search-filters').hidden = false;
      el('retry-search-filters').disabled = false;
    }
  }

  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (busy) return;
    setBusy(true);
    status.textContent = 'Сохраняем…';
    try {
      const saved = await request(editingId === null ? '' : '/' + editingId, {
        method: editingId === null ? 'POST' : 'PUT',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({name: el('search-filter-name').value, url: el('search-filter-url').value})
      });
      if (editingId === null) filters.push(saved);
      else filters = filters.map(item => item.id === saved.id ? saved : item);
      render();
      form.hidden = true;
      status.textContent = 'Фильтр сохранён в базе';
    } catch (error) { status.textContent = error.message; }
    finally { setBusy(false); }
  });
  el('add-search-filter').onclick = () => edit(null);
  el('edit-default-search').onclick = () => edit({
    name: `Открыть страницу поиска на ${sourceName}`, url: el(`${source}-search-link`).href
  });
  el('cancel-search-filter').onclick = () => { form.hidden = true; };
  el('retry-search-filters').onclick = load;
  load();
})();
