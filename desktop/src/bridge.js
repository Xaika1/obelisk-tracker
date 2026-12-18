(function () {
  const state = window.__ot = window.__ot || { status: null, pending: null, cards: null, version: '' };
  const send = (name, value) => console.info('OTBRIDGE ' + JSON.stringify(value === undefined ? { name } : { name, value }));
  const busy = (name) => {
    if (!state.status || !state.status.enabled) return 'disabled';
    if (state.status.running) return 'busy';
    send(name);
    return 'started';
  };
  window.OTBridge = {
    platform: () => 'desktop',
    version: () => state.version || 'desktop',
    freebieStatus: () => (state.status ? JSON.stringify(state.status) : null),
    exportStats: () => busy('exportStats'),
    scanCards: () => busy('scanCards'),
    takePending: () => { const t = state.pending; state.pending = null; return t; },
    takeCards: () => { const t = state.cards; state.cards = null; return t; },
    importDone: () => 'ok',
    setLang: (lang) => { send('lang', String(lang)); return 'ok'; },
  };
})();
