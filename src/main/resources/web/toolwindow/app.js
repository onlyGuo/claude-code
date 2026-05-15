(() => {
  const state = {
    sessionTitle: '与 Claude 的对话',
    sessions: [],
    messages: [],
    changedFiles: [],
    changedFilesExpanded: false,
    changedFilesHeader: '',
    forcePlainText: false,
    busy: false,
  };

  const elements = {};
  let isHistoryOpen = false;

  const sendIcon = `
    <svg viewBox="0 0 16 16" fill="none" xmlns="http://www.w3.org/2000/svg">
      <path d="M13.5 8L2 13.5l2.5-5.5L2 2.5 13.5 8z" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>
    </svg>`;

  const stopIcon = `
    <svg viewBox="0 0 16 16" fill="none" xmlns="http://www.w3.org/2000/svg">
      <rect x="4" y="4" width="8" height="8" rx="1.5" stroke="currentColor" stroke-width="1.4"/>
    </svg>`;

  function postToHost(payload) {
    if (!payload) return;
    {{BRIDGE_CALL}};
  }

  function byId(id) {
    return document.getElementById(id);
  }

  function normalizeFileStatus(status) {
    return ['A', 'D', 'M'].includes(status) ? status : 'M';
  }

  function basename(path) {
    if (!path) return '';
    const normalized = path.replace(/^@/, '');
    const segments = normalized.split(/[\\/]/);
    return segments[segments.length - 1] || normalized;
  }

  function extractAttachmentTokens(text) {
    const matcher = /(^|\s)@([^\s]+)/g;
    const tokens = [];
    const seen = new Set();
    let match;

    while ((match = matcher.exec(text || '')) !== null) {
      const raw = `@${match[2]}`;
      if (seen.has(raw)) continue;
      seen.add(raw);
      tokens.push({ raw, value: match[2] });
    }

    return tokens;
  }

  function escapeRegExp(value) {
    return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  }

  function setHistoryOpen(open) {
    isHistoryOpen = !!open;
    elements.historyDropdown.classList.toggle('open', isHistoryOpen);
  }

  function autoResizeTextarea() {
    elements.inputTextarea.style.height = 'auto';
    elements.inputTextarea.style.height = `${Math.min(elements.inputTextarea.scrollHeight, 200)}px`;
  }

  function renderMessages() {
    elements.messageList.innerHTML = '';

    if (!state.messages || state.messages.length === 0) {
      const empty = document.createElement('div');
      empty.className = 'empty-state';
      empty.textContent = '开始与 Claude 对话';
      elements.messageList.appendChild(empty);
      return;
    }

    const fragment = document.createDocumentFragment();
    state.messages.forEach((message) => {
      const wrapper = document.createElement('div');
      wrapper.className = `message ${message.role || ''}`.trim();

      const role = document.createElement('div');
      role.className = 'message-role';
      role.textContent = message.roleLabel || message.role || '';

      const bubble = document.createElement('div');
      bubble.className = 'message-bubble';
      bubble.innerHTML = message.html || '';

      wrapper.appendChild(role);
      wrapper.appendChild(bubble);
      fragment.appendChild(wrapper);
    });

    elements.messageList.appendChild(fragment);
    requestAnimationFrame(() => {
      elements.messageList.scrollTop = elements.messageList.scrollHeight;
    });
  }

  function renderHistory() {
    elements.historyList.innerHTML = '';
    const sessions = Array.isArray(state.sessions) ? state.sessions : [];

    sessions.forEach((session) => {
      const item = document.createElement('button');
      item.type = 'button';
      item.className = `history-item${session.active ? ' active' : ''}`;
      item.disabled = state.busy;
      item.innerHTML = '<span class="dot"></span><span class="history-item-label"></span>';
      item.querySelector('.history-item-label').textContent = session.title || '';
      item.addEventListener('click', (event) => {
        event.stopPropagation();
        if (!session.id || session.active || state.busy) return;
        setHistoryOpen(false);
        postToHost({ action: 'switchSession', sessionId: session.id });
      });
      elements.historyList.appendChild(item);
    });
  }

  function renderChangedFiles() {
    const files = Array.isArray(state.changedFiles) ? state.changedFiles : [];
    elements.filesCountLabel.textContent = state.changedFilesHeader || `${files.length} 个被更改的文件`;
    elements.changedFiles.classList.toggle('expanded', !!state.changedFilesExpanded);
    elements.changedFilesHeader.setAttribute('aria-expanded', String(!!state.changedFilesExpanded));
    elements.applyAllButton.disabled = state.busy || files.length === 0;
    elements.discardAllButton.disabled = state.busy || files.length === 0;

    elements.changedFilesBody.innerHTML = '';
    if (files.length === 0) {
      const empty = document.createElement('div');
      empty.className = 'changed-files-empty';
      empty.textContent = '暂无更改文件';
      elements.changedFilesBody.appendChild(empty);
      return;
    }

    files.forEach((file) => {
      const item = document.createElement('button');
      item.type = 'button';
      item.className = 'file-item';
      item.disabled = state.busy;

      const badge = document.createElement('span');
      const status = normalizeFileStatus(file.status);
      badge.className = `file-badge ${status}`;
      badge.textContent = status;

      const name = document.createElement('span');
      name.className = 'file-item-name';
      name.textContent = file.path || '';

      item.appendChild(badge);
      item.appendChild(name);
      item.addEventListener('click', () => {
        if (!file.path || state.busy) return;
        postToHost({ action: 'openChangedFile', path: file.path });
      });

      elements.changedFilesBody.appendChild(item);
    });
  }

  function renderSelectedFiles() {
    const tags = extractAttachmentTokens(elements.inputTextarea.value);
    elements.selectedFiles.innerHTML = '';
    elements.editToolbar.classList.toggle('has-files', tags.length > 0);

    tags.forEach((token) => {
      const tag = document.createElement('span');
      tag.className = 'file-tag';

      const label = document.createElement('span');
      label.className = 'file-tag-label';
      label.textContent = basename(token.value);

      const remove = document.createElement('button');
      remove.type = 'button';
      remove.className = 'remove-tag';
      remove.textContent = '×';
      remove.disabled = state.busy;
      remove.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        removeAttachmentToken(token.raw);
      });

      tag.appendChild(label);
      tag.appendChild(remove);
      elements.selectedFiles.appendChild(tag);
    });
  }

  function removeAttachmentToken(token) {
    if (!token || state.busy) return;
    const pattern = new RegExp(`(^|\\s)${escapeRegExp(token)}(?=\\s|$)`, 'g');
    const updated = elements.inputTextarea.value
      .replace(pattern, '$1')
      .replace(/\s{2,}/g, ' ')
      .trim();

    elements.inputTextarea.value = updated ? `${updated} ` : '';
    autoResizeTextarea();
    renderSelectedFiles();
    syncBusyState();
    elements.inputTextarea.focus();
  }

  function syncBusyState() {
    const hasText = elements.inputTextarea.value.trim().length > 0;
    elements.historyBtn.disabled = state.busy;
    elements.newSessionBtn.disabled = state.busy;
    elements.attachBtn.disabled = state.busy;
    elements.inputTextarea.disabled = state.busy;
    elements.sendBtn.disabled = state.busy || !hasText;
    elements.sendBtn.innerHTML = state.busy ? stopIcon : sendIcon;
    elements.sendBtn.title = state.busy ? '停止推理' : '发送';
    elements.sendBtn.setAttribute('aria-label', state.busy ? '停止推理' : '发送');
    elements.sendBtn.classList.toggle('stop-mode', state.busy);
  }

  function render() {
    elements.sessionName.textContent = state.sessionTitle || '与 Claude 的对话';
    renderHistory();
    renderMessages();
    renderChangedFiles();
    renderSelectedFiles();
    syncBusyState();
  }

  function bindEvents() {
    elements.historyBtn.addEventListener('click', (event) => {
      event.stopPropagation();
      if (state.busy) return;
      setHistoryOpen(!isHistoryOpen);
    });

    document.addEventListener('click', () => {
      setHistoryOpen(false);
    });

    elements.historyDropdown.addEventListener('click', (event) => {
      event.stopPropagation();
    });

    elements.newSessionBtn.addEventListener('click', () => {
      if (state.busy) return;
      setHistoryOpen(false);
      postToHost({ action: 'newSession' });
    });

    elements.changedFilesHeader.addEventListener('click', () => {
      postToHost({ action: 'toggleChangedFiles', selected: !state.changedFilesExpanded });
    });

    elements.changedFilesHeader.addEventListener('keydown', (event) => {
      if (event.key === 'Enter' || event.key === ' ') {
        event.preventDefault();
        elements.changedFilesHeader.click();
      }
    });

    elements.applyAllButton.addEventListener('click', (event) => {
      event.stopPropagation();
      if (state.busy) return;
      postToHost({ action: 'applyAll' });
    });

    elements.discardAllButton.addEventListener('click', (event) => {
      event.stopPropagation();
      if (state.busy) return;
      postToHost({ action: 'discardAll' });
    });

    elements.attachBtn.addEventListener('click', () => {
      if (state.busy) return;
      postToHost({ action: 'attachFiles', currentText: elements.inputTextarea.value });
    });

    elements.inputTextarea.addEventListener('input', () => {
      autoResizeTextarea();
      renderSelectedFiles();
      syncBusyState();
    });

    elements.inputTextarea.addEventListener('keydown', (event) => {
      if (event.key === 'Enter' && !event.shiftKey && !event.altKey && !event.ctrlKey && !event.metaKey && !state.busy) {
        event.preventDefault();
        elements.sendBtn.click();
      }
    });

    elements.sendBtn.addEventListener('click', () => {
      const prompt = elements.inputTextarea.value.trim();
      if (!prompt || state.busy) return;
      postToHost({ action: 'sendMessage', prompt });
    });
  }

  window.app = {
    receiveState(nextState) {
      Object.assign(state, nextState || {});
      render();
    },
    setComposerText(text) {
      elements.inputTextarea.value = text || '';
      autoResizeTextarea();
      renderSelectedFiles();
      syncBusyState();
    },
    focusComposer() {
      elements.inputTextarea.focus();
    },
  };

  window.addEventListener('DOMContentLoaded', () => {
    document.documentElement.setAttribute('data-theme', document.documentElement.getAttribute('data-theme') || 'dark');

    elements.sessionName = byId('sessionName');
    elements.historyBtn = byId('historyBtn');
    elements.newSessionBtn = byId('newSessionBtn');
    elements.historyDropdown = byId('historyDropdown');
    elements.historyList = byId('historyList');
    elements.messageList = byId('messageList');
    elements.changedFiles = byId('changedFiles');
    elements.changedFilesHeader = byId('changedFilesHeader');
    elements.filesCountLabel = byId('filesCountLabel');
    elements.changedFilesBody = byId('changedFilesBody');
    elements.applyAllButton = byId('applyAllButton');
    elements.discardAllButton = byId('discardAllButton');
    elements.editToolbar = byId('editToolbar');
    elements.attachBtn = byId('attachBtn');
    elements.selectedFiles = byId('selectedFiles');
    elements.inputTextarea = byId('inputTextarea');
    elements.sendBtn = byId('sendBtn');

    bindEvents();
    autoResizeTextarea();
    render();
    postToHost({ action: 'ready' });
  });
})();
