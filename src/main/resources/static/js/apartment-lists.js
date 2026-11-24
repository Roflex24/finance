function setStatus(element, message, error = false) {
  element.textContent = message;
  element.toggleAttribute('data-error', error);
}

async function request(url, method = 'GET', data) {
  const options = { method };
  if (data) {
    options.headers = { 'Content-Type': 'application/json' };
    options.body = JSON.stringify(data);
  }
  const response = await fetch(url, options);
  if (!response.ok) throw Object.assign(new Error(`HTTP ${response.status}`), { status: response.status });
  return response.status === 204 ? true : response.json();
}

function onSubmit(form, emptyMessage, submit) {
  const input = form.elements.namedItem('text');
  const description = form.elements.namedItem('description');
  input.addEventListener('input', () => input.setCustomValidity(''));
  form.addEventListener('submit', event => {
    event.preventDefault();
    const text = input.value.trim();
    if (!text) {
      input.setCustomValidity(emptyMessage);
      input.reportValidity();
      return;
    }
    submit({ text, description: description.value.trim() });
  });
}

function setupList(sectionId, api, messages) {
  const section = document.getElementById(sectionId);
  const list = section.querySelector('.list-items');
  const empty = section.querySelector('.list-empty');
  const template = section.querySelector('template');
  const listStatus = section.querySelector('.list-status');
  const loadingMessage = listStatus.textContent;
  const retry = section.querySelector('.list-retry');
  const orderHelp = section.querySelector('.list-order-help');
  const addForm = section.querySelector('form');
  const addInput = addForm.elements.namedItem('text');
  const addDescription = addForm.elements.namedItem('description');
  const addButton = addForm.querySelector('button');
  const entryUpdates = new WeakMap();
  let pendingChanges = 0;
  let loading = false;
  let savingOrder = false;
  let drag = null;
  let suppressDragClick = false;
  let openMoveActions = null;

  orderHelp.textContent = 'Перетащите карточку за точки или нажмите на них и выберите «Выше» или «Ниже».';

  function orderLocked() {
    return loading || savingOrder || drag !== null;
  }

  function canReorder() {
    return !orderLocked() && !pendingChanges && list.childElementCount > 1;
  }

  function updateOrderControls() {
    const available = canReorder();
    if (!available) closeMoveActions();
    for (const handle of list.querySelectorAll('.list-drag-handle')) {
      handle.setAttribute('aria-disabled', String(!available));
    }
  }

  function updateListVisibility() {
    const hasEntries = list.childElementCount > 0;
    list.hidden = !hasEntries;
    empty.hidden = hasEntries;
    orderHelp.hidden = list.childElementCount < 2;
    updateOrderControls();
  }

  function createItem(entry) {
    const item = template.content.firstElementChild.cloneNode(true);
    const row = item.querySelector('.list-row');
    const text = row.querySelector('.list-text');
    const description = row.querySelector('.list-description');
    const handle = row.querySelector('.list-drag-handle');
    const editButton = row.querySelector('.list-edit');
    const deleteButton = row.querySelector('.list-delete');
    const editForm = item.querySelector('form');
    const editInput = editForm.elements.namedItem('text');
    const editDescription = editForm.elements.namedItem('description');
    const status = item.querySelector('.list-status');
    const controls = item.querySelectorAll('button');
    const url = `${api}/${entry.id}`;
    let initialText;
    let initialDescription;

    item.dataset.entryId = String(entry.id);
    text.id = `${sectionId}-text-${entry.id}`;
    handle.setAttribute('aria-describedby', `${text.id} ${orderHelp.id}`);
    addMoveActions(item, row, handle);
    for (const button of [editButton, deleteButton]) {
      button.setAttribute('aria-describedby', text.id);
    }

    function showEntry(updated) {
      entry = updated;
      text.textContent = entry.text;
      description.textContent = entry.description ?? '';
      description.hidden = !entry.description;
    }

    async function changeEntry(method, data, errorMessage) {
      if (orderLocked()) return null;
      const focused = document.activeElement;
      pendingChanges++;
      updateOrderControls();
      setStatus(status, '');
      for (const control of controls) control.disabled = true;
      editInput.readOnly = true;
      editDescription.readOnly = true;
      try {
        return await request(url, method, data);
      } catch {
        setStatus(status, errorMessage, true);
        return null;
      } finally {
        pendingChanges--;
        updateOrderControls();
        for (const control of controls) control.disabled = false;
        editInput.readOnly = false;
        editDescription.readOnly = false;
        if (item.contains(focused) && document.activeElement === document.body) focused.focus();
      }
    }

    function closeEditor() {
      const focusEditButton = editForm.contains(document.activeElement);
      editForm.hidden = true;
      row.hidden = false;
      if (focusEditButton) editButton.focus();
    }

    showEntry(entry);
    entryUpdates.set(item, showEntry);

    editButton.addEventListener('click', () => {
      closeMoveActions();
      setStatus(status, '');
      editInput.value = entry.text;
      editDescription.value = entry.description ?? '';
      initialText = editInput.value.trim();
      initialDescription = editDescription.value.trim();
      editInput.setCustomValidity('');
      row.hidden = true;
      editForm.hidden = false;
      editInput.focus();
    });

    editForm.querySelector('.list-cancel').addEventListener('click', () => {
      setStatus(status, '');
      closeEditor();
    });

    onSubmit(editForm, messages.empty, async fields => {
      if (editInput.readOnly) return;
      const changes = {};
      if (fields.text !== initialText) changes.text = fields.text;
      if (fields.description !== initialDescription) changes.description = fields.description;
      if (!Object.keys(changes).length) {
        closeEditor();
        return;
      }
      const updated = await changeEntry('PUT', changes, messages.saveError);
      if (!updated) return;
      showEntry(updated);
      closeEditor();
    });

    deleteButton.addEventListener('click', async () => {
      if (orderLocked()) return;
      if (!window.confirm(messages.confirmDelete)) return;
      const deleted = await changeEntry('DELETE', undefined, messages.deleteError);
      if (!deleted) return;
      if (item.contains(document.activeElement)) addInput.focus();
      item.remove();
      updateListVisibility();
      setStatus(listStatus, messages.deleted);
    });

    return item;
  }

  async function load(successMessage = '') {
    const retryFocused = document.activeElement === retry;
    loading = true;
    updateOrderControls();
    retry.hidden = true;
    setStatus(listStatus, loadingMessage);
    try {
      const entries = await request(api);
      const focused = document.activeElement;
      const existing = new Map(Array.from(list.children, item => [item.dataset.entryId, item]));
      list.replaceChildren(...entries.map(entry => {
        const item = existing.get(String(entry.id));
        if (!item) return createItem(entry);
        entryUpdates.get(item)(entry);
        return item;
      }));
      updateListVisibility();
      addInput.disabled = false;
      addDescription.disabled = false;
      addButton.disabled = false;
      setStatus(listStatus, successMessage);
      if (list.contains(focused)) focused.focus({ preventScroll: true });
      else if (retryFocused && document.activeElement === document.body) addInput.focus();
    } catch {
      setStatus(listStatus, messages.loadError, true);
      retry.hidden = false;
      if (retryFocused && document.activeElement === document.body) retry.focus();
    } finally {
      loading = false;
      updateOrderControls();
    }
  }

  onSubmit(addForm, messages.empty, async fields => {
    if (addButton.disabled || orderLocked()) return;
    pendingChanges++;
    updateOrderControls();
    addInput.readOnly = true;
    addDescription.readOnly = true;
    addButton.disabled = true;
    setStatus(listStatus, '');
    try {
      const created = await request(api, 'POST', fields);
      list.append(createItem(created));
      updateListVisibility();
      addInput.value = '';
      addDescription.value = '';
      setStatus(listStatus, messages.added);
    } catch {
      setStatus(listStatus, messages.addError, true);
    } finally {
      pendingChanges--;
      updateOrderControls();
      addInput.readOnly = false;
      addDescription.readOnly = false;
      addButton.disabled = false;
      if (document.activeElement === document.body) addInput.focus();
    }
  });

  function closeMoveActions() {
    if (!openMoveActions) return;
    const { actions, handle } = openMoveActions;
    actions.hidden = true;
    handle.setAttribute('aria-expanded', 'false');
    openMoveActions = null;
  }

  function addMoveActions(item, row, handle) {
    const actions = document.createElement('div');
    actions.className = 'list-actions';
    actions.id = `${sectionId}-move-${item.dataset.entryId}`;
    actions.hidden = true;
    actions.style.marginTop = '8px';
    row.after(actions);
    handle.setAttribute('aria-controls', actions.id);
    handle.setAttribute('aria-expanded', 'false');

    for (const [label, direction] of [['Выше', -1], ['Ниже', 1]]) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'list-button';
      button.textContent = label;
      button.addEventListener('click', () => {
        if (!canReorder()) return;
        closeMoveActions();
        handle.focus({ preventScroll: true });
        moveBy(item, direction);
      });
      actions.append(button);
    }

    handle.addEventListener('click', () => {
      if (!canReorder()) return;
      const wasOpen = !actions.hidden;
      closeMoveActions();
      if (wasOpen) return;
      actions.firstElementChild.disabled = !item.previousElementSibling;
      actions.lastElementChild.disabled = !item.nextElementSibling;
      actions.hidden = false;
      handle.setAttribute('aria-expanded', 'true');
      openMoveActions = { actions, handle };
      actions.querySelector('button:enabled').focus();
    });
  }

  function moveBy(item, direction) {
    const neighbor = direction < 0 ? item.previousElementSibling : item.nextElementSibling;
    if (neighbor) moveItem(item, direction < 0 ? neighbor : neighbor.nextElementSibling);
  }

  function placeItem(item, before) {
    const focused = document.activeElement;
    list.insertBefore(item, before);
    if (item.contains(focused)) focused.focus({ preventScroll: true });
  }

  async function moveItem(item, before) {
    const previousNext = item.nextElementSibling;
    if (before === previousNext) return;

    closeMoveActions();
    savingOrder = true;
    placeItem(item, before);
    updateOrderControls();
    setStatus(listStatus, 'Сохраняем порядок…');
    try {
      const items = Array.from(list.children);
      await request(`${api}/order`, 'PUT', { ids: items.map(card => Number(card.dataset.entryId)) });
      setStatus(listStatus, `Порядок сохранён. Позиция ${items.indexOf(item) + 1} из ${items.length}.`);
    } catch (error) {
      placeItem(item, previousNext);
      if (error.status === 409) await load('Список обновился. Переместите карточку ещё раз.');
      else setStatus(listStatus, 'Не удалось сохранить порядок. Попробуйте ещё раз.', true);
    } finally {
      savingOrder = false;
      updateOrderControls();
    }
  }

  function updateDropTarget() {
    const listBounds = list.getBoundingClientRect();
    const sectionBounds = section.getBoundingClientRect();
    const { x, y, preview, item } = drag;
    const left = Math.max(8, Math.min(x + 16, window.innerWidth - preview.offsetWidth - 8));
    const top = Math.max(8, Math.min(y + 16, window.innerHeight - preview.offsetHeight - 8));
    preview.style.transform = `translate(${left}px, ${top}px)`;

    drag.marker?.removeAttribute('data-drop');
    drag.marker = null;
    drag.canDrop = x >= sectionBounds.left && x <= sectionBounds.right
      && y >= listBounds.top - 24 && y <= listBounds.bottom + 24;
    if (!drag.canDrop) return;

    const items = Array.from(list.children);
    const targetIndex = items.findIndex((card, index) => {
      const next = items[index + 1];
      if (!next) return true;
      return y <= (card.getBoundingClientRect().bottom + next.getBoundingClientRect().top) / 2;
    });
    const target = items[targetIndex];
    drag.before = targetIndex > items.indexOf(item) ? target.nextElementSibling : target;
    if (drag.before === item) drag.before = item.nextElementSibling;
    if (drag.before === item.nextElementSibling) return;

    drag.marker = drag.before ?? list.lastElementChild;
    drag.marker.setAttribute('data-drop', drag.before ? 'before' : 'after');
  }

  function updateDragFrame() {
    drag.frame = null;
    updateDropTarget();
    if (!drag.canDrop) return;

    const edge = Math.min(72, window.innerHeight / 4);
    const scrollUp = Math.max(0, edge - drag.y);
    const scrollDown = Math.max(0, drag.y - (window.innerHeight - edge));
    const previousScroll = window.scrollY;
    window.scrollBy(0, (scrollDown - scrollUp) / 4);
    if (window.scrollY !== previousScroll) drag.frame = requestAnimationFrame(updateDragFrame);
  }

  function endDrag(event, cancelled = false) {
    if (!drag || (event.pointerId !== undefined && drag.pointerId !== event.pointerId)) return;
    if (!cancelled && drag.preview) {
      drag.x = event.clientX;
      drag.y = event.clientY;
      updateDropTarget();
    }

    const { item, pointerId, preview, frame, marker, canDrop, before } = drag;
    drag = null;
    if (list.hasPointerCapture(pointerId)) list.releasePointerCapture(pointerId);
    if (frame !== null) cancelAnimationFrame(frame);
    item.classList.remove('is-dragging');
    preview?.remove();
    marker?.removeAttribute('data-drop');
    updateOrderControls();
    if (!cancelled && preview && canDrop) moveItem(item, before);
  }

  list.addEventListener('pointerdown', event => {
    suppressDragClick = false;
    const item = event.target.closest('.list-item');
    const handle = event.target.closest('.list-drag-handle');
    if (!item || !event.isPrimary || event.button !== 0 || !canReorder()) return;
    if (!handle && (event.pointerType === 'touch' || event.target.closest('button, input, form, .list-description'))) return;
    drag = {
      item, pointerId: event.pointerId,
      startX: event.clientX, startY: event.clientY, frame: null
    };
  });

  list.addEventListener('selectstart', event => {
    if (drag) event.preventDefault();
  });

  list.addEventListener('click', event => {
    if (!suppressDragClick || event.detail === 0) return;
    suppressDragClick = false;
    event.preventDefault();
    event.stopPropagation();
  }, true);

  window.addEventListener('pointermove', event => {
    if (!drag || drag.pointerId !== event.pointerId) return;
    if (event.pointerType === 'mouse' && event.buttons === 0) {
      endDrag(event, true);
      return;
    }
    drag.x = event.clientX;
    drag.y = event.clientY;
    if (!drag.preview) {
      if (Math.hypot(drag.x - drag.startX, drag.y - drag.startY) < 5) return;
      if (event.pointerType === 'touch') list.setPointerCapture(event.pointerId);
      suppressDragClick = true;
      closeMoveActions();
      drag.item.querySelector('.list-drag-handle').focus({ preventScroll: true });
      drag.preview = document.createElement('div');
      drag.preview.className = 'list-drag-preview';
      drag.preview.setAttribute('aria-hidden', 'true');
      drag.preview.textContent = drag.item.querySelector('.list-text').textContent;
      drag.item.classList.add('is-dragging');
      document.body.append(drag.preview);
    }
    if (drag.frame === null) drag.frame = requestAnimationFrame(updateDragFrame);
  });

  window.addEventListener('pointerup', endDrag);
  window.addEventListener('pointercancel', event => endDrag(event, true));
  window.addEventListener('blur', event => endDrag(event, true));
  list.addEventListener('lostpointercapture', event => {
    if (event.target === list) endDrag(event, true);
  });
  section.addEventListener('keydown', event => {
    if (event.key === 'Escape' && (drag || openMoveActions)) {
      event.preventDefault();
      if (drag) endDrag(event, true);
      else {
        openMoveActions.handle.focus();
        closeMoveActions();
      }
      return;
    }

    const handle = event.target.closest('.list-drag-handle');
    if (!handle || !canReorder() || (event.key !== 'ArrowUp' && event.key !== 'ArrowDown')) return;
    event.preventDefault();
    const item = handle.closest('.list-item');
    moveBy(item, event.key === 'ArrowUp' ? -1 : 1);
    handle.scrollIntoView({ block: 'nearest' });
  });

  retry.addEventListener('click', () => {
    if (!pendingChanges && !orderLocked()) load();
  });
  load();
}

setupList('apartment-questions', '/api/apartments/questions', {
  empty: 'Введите вопрос.',
  loadError: 'Не удалось загрузить вопросы.',
  addError: 'Не удалось добавить вопрос. Попробуйте ещё раз.',
  saveError: 'Не удалось сохранить вопрос. Попробуйте ещё раз.',
  confirmDelete: 'Удалить этот вопрос?',
  deleteError: 'Не удалось удалить вопрос. Попробуйте ещё раз.',
  added: 'Вопрос добавлен.',
  deleted: 'Вопрос удалён.'
});

setupList('apartment-criteria', '/api/apartments/criteria', {
  empty: 'Введите критерий.',
  loadError: 'Не удалось загрузить критерии.',
  addError: 'Не удалось добавить критерий. Попробуйте ещё раз.',
  saveError: 'Не удалось сохранить критерий. Попробуйте ещё раз.',
  confirmDelete: 'Удалить этот критерий?',
  deleteError: 'Не удалось удалить критерий. Попробуйте ещё раз.',
  added: 'Критерий добавлен.',
  deleted: 'Критерий удалён.'
});
