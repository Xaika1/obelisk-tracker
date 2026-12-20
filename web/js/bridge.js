function native() {
  return typeof window !== 'undefined' && window.OTBridge ? window.OTBridge : null;
}

function call(name, ...args) {
  const b = native();
  if (!b || typeof b[name] !== 'function') return null;
  return b[name](...args);
}

function json(text, fallback) {
  try {
    return text ? JSON.parse(text) : fallback;
  } catch {
    return fallback;
  }
}

export const bridge = {
  get platform() {
    const b = native();
    if (!b) return 'web';
    return typeof b.platform === 'function' ? b.platform() : 'android';
  },
  version() {
    return call('version') || 'web';
  },
  async clipboard() {
    const text = call('clipboard');
    if (text !== null && text !== undefined) return text;
    if (navigator.clipboard && navigator.clipboard.readText) return navigator.clipboard.readText();
    return '';
  },
  freebieStatus() {
    return json(call('freebieStatus'), null);
  },
  freebie(action) {
    return json(call('freebie', action), null);
  },
  saveFile(name, text) {
    if (call('saveFile', name, text) !== null) return;
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([text], { type: 'application/json' }));
    a.download = name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 1000);
  },
  takePending() {
    return call('takePending');
  },
  setLang(lang) {
    return call('setLang', lang);
  },
  importDone(ok) {
    return call('importDone', !!ok);
  },
  exportStats() {
    return call('exportStats');
  },
  scanCards() {
    return call('scanCards');
  },
  takeCards() {
    return json(call('takeCards'), null);
  },
  panel(text) {
    return call('panel', text);
  },
  takeUnpinned() {
    return json(call('takeUnpinned'), []);
  },
  checkUpdate() {
    return call('checkUpdate');
  },
  journal() {
    return json(call('journal'), null);
  },
  clearShots() {
    return Number(call('clearShots')) || 0;
  },
  accessibility() {
    return call('accessibility');
  },
};
