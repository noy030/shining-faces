// Runs only inside the Android app, before the page's own script. Android's web view has no Bluetooth,
// speech recognition or wake lock of its own, so these stand-ins pass the page's calls to the app.
(() => {
  const calls = new Map(), on = {};
  let next = 1;
  window.ShiningApp = {
    done(id, ok, value) { const c = calls.get(id); calls.delete(id); if (c) ok ? c.yes(value) : c.no(value); },
    event(type, value) { on[type]?.(value); }
  };
  const call = (name, arg = {}) => new Promise((yes, no) => {
    const id = next++;
    calls.set(id, {yes, no: m => no(Object.assign(new Error(m), {name: m === 'none' ? 'NotFoundError' : 'Error'}))});
    NativeApp.call(id, name, JSON.stringify(arg));
  });
  const toText = data => btoa(String.fromCharCode(...new Uint8Array(data.buffer || data)));
  const toBytes = text => Uint8Array.from(atob(text), c => c.charCodeAt(0));

  const chars = {};
  const makeChar = (uuid, properties) => chars[uuid] = {
    properties,
    writeValueWithResponse: data => call('write', {uuid, data: toText(data), answer: true}),
    writeValueWithoutResponse: data => call('write', {uuid, data: toText(data), answer: false}),
    startNotifications: () => call('notify', {uuid})
  };
  on.changed = ({uuid, data}) => chars[uuid]?.oncharacteristicvaluechanged?.({target: {value: new DataView(toBytes(data).buffer)}});
  Object.defineProperty(navigator, 'bluetooth', {configurable: true, value: {
    async requestDevice(options) {
      const found = await call('scan', {all: !!options.acceptAllDevices});
      const device = {name: found.name, gatt: {
        connected: false,
        async connect() {
          const list = await call('connect', {address: found.address});
          this.connected = true;
          for (const [uuid, properties] of Object.entries(list)) makeChar(uuid, properties);
          return {getPrimaryService: async () => ({getCharacteristic: async uuid => {
            if (!list[uuid]) throw new Error('המכשיר הזה לא נראה כמו המשקפיים');
            return chars[uuid];
          }})};
        },
        disconnect() { this.connected = false; NativeApp.call(0, 'disconnect', '{}'); }
      }};
      on.gone = () => { device.gatt.connected = false; device.ongattserverdisconnected?.(); };
      return device;
    }
  }});

  Object.defineProperty(navigator, 'wakeLock', {configurable: true, value: {
    async request() { await call('stay'); return {release: async () => { await call('rest'); }}; }
  }});

  let speaking = null;
  window.SpeechRecognition = class {
    start() { speaking = this; NativeApp.call(0, 'listen', JSON.stringify({lang: this.lang})); }
    abort() { if (speaking === this) speaking = null; NativeApp.call(0, 'hush', '{}'); }
  };
  on.speech = ({type, texts, final, error, round}) => {
    const r = speaking;
    if (!r) return;
    if (type === 'start') r.onstart?.();
    if (type === 'error') r.onerror?.({error});
    if (type === 'info') r.oninfo?.(error);
    if (type === 'trouble') r.ontrouble?.(error);
    if (type === 'result' && texts.length) {
      const result = texts.map(transcript => ({transcript}));
      result.isFinal = final;
      r.onheard?.({resultIndex: round, results: [result]});   // the app restarts by itself; round tells the parts apart
    }
    if (type === 'end') { speaking = null; r.onend?.(); }
  };
  on.level = value => speaking?.onlevel?.(+value);
})();
