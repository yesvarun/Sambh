/* Sambh Android bridge shim — injected at document start into the app and Kosh.
   Gives the web app what Android WebView lacks: text-to-speech, share sheet,
   clipboard, keep-screen-on, file downloads, and fetch without CORS limits. */
(function () {
  if (window.__sambhShim) return;
  window.__sambhShim = true;
  var A = window.SambhAndroid;
  if (!A) return;

  function define(obj, name, value) {
    try { Object.defineProperty(obj, name, { value: value, configurable: true, writable: true }); }
    catch (e) { try { obj[name] = value; } catch (e2) {} }
  }

  // Frames (Kosh inside Sambh) reuse the top window's implementation, because
  // native callbacks are delivered to the top window only.
  var T = null;
  try { if (window.top !== window && window.top.__sambhApi) T = window.top.__sambhApi; } catch (e) {}

  if (!T) {
    var seq = 0, pending = {};
    window.__sambhCb = function (id, ok, payload) {
      var p = pending[id]; if (!p) return; delete pending[id];
      ok ? p.res(payload) : p.rej(new Error(payload || 'failed'));
    };
    var call = function (fn, args) {
      return new Promise(function (res, rej) {
        var id = 'c' + (++seq); pending[id] = { res: res, rej: rej };
        try { A[fn].apply(A, [id].concat(args)); } catch (e) { delete pending[id]; rej(e); }
      });
    };

    // ---- text to speech ----
    var utts = {};
    function Utt(text) {
      this.text = text || ''; this.lang = ''; this.voice = null; this.rate = 1; this.pitch = 1; this.volume = 1;
      this.onstart = null; this.onend = null; this.onerror = null; this.onboundary = null; this._l = {};
    }
    Utt.prototype.addEventListener = function (t, f) { (this._l[t] = this._l[t] || []).push(f); };
    Utt.prototype.removeEventListener = function (t, f) { var a = this._l[t] || []; var i = a.indexOf(f); if (i >= 0) a.splice(i, 1); };
    function fire(u, t, ev) {
      ev = ev || { type: t, utterance: u };
      try { if (u['on' + t]) u['on' + t](ev); } catch (e) {}
      (u._l[t] || []).slice().forEach(function (f) { try { f(ev); } catch (e) {} });
    }
    var voices = [];
    function loadVoices() {
      try {
        voices = JSON.parse(A.ttsVoices() || '[]').map(function (v) {
          return { name: v.name, lang: v.lang, voiceURI: v.name, localService: !v.network, default: false };
        });
      } catch (e) {}
      return voices;
    }
    var synth = {
      speaking: false, pending: false, paused: false, onvoiceschanged: null, _l: [],
      getVoices: function () { return voices.length ? voices : loadVoices(); },
      speak: function (u) {
        var id = 'u' + (++seq); utts[id] = u; synth.speaking = true;
        var lang = (u.voice && u.voice.lang) || u.lang || '';
        A.ttsSpeak(id, String(u.text || ''), lang, +u.rate || 1, +u.pitch || 1, u.voice ? u.voice.name : '');
      },
      cancel: function () { utts = {}; synth.speaking = false; try { A.ttsStop(); } catch (e) {} },
      pause: function () {}, resume: function () {},
      addEventListener: function (t, f) { if (t === 'voiceschanged') synth._l.push(f); },
      removeEventListener: function () {}
    };
    window.__sambhTts = function (id, ev, err) {
      var u = utts[id]; if (!u) return;
      if (ev === 'start') { fire(u, 'start'); return; }
      delete utts[id];
      if (!Object.keys(utts).length) synth.speaking = false;
      if (ev === 'end') fire(u, 'end');
      else fire(u, 'error', { type: 'error', error: err || 'synthesis-failed', utterance: u });
    };
    window.__sambhVoicesChanged = function () {
      loadVoices();
      try { if (synth.onvoiceschanged) synth.onvoiceschanged({ type: 'voiceschanged' }); } catch (e) {}
      synth._l.forEach(function (f) { try { f({ type: 'voiceschanged' }); } catch (e) {} });
    };

    var clip = {
      writeText: function (t) { try { A.clipWrite(String(t)); return Promise.resolve(); } catch (e) { return Promise.reject(e); } },
      readText: function () { try { return Promise.resolve(A.clipRead() || ''); } catch (e) { return Promise.reject(e); } }
    };
    var share = function (d) { d = d || {}; return call('share', [String(d.title || ''), String(d.text || ''), String(d.url || '')]); };
    var wakeLock = {
      request: function () {
        A.keepScreenOn(true);
        return Promise.resolve({ released: false, type: 'screen', addEventListener: function () {},
          release: function () { this.released = true; A.keepScreenOn(false); return Promise.resolve(); } });
      }
    };
    var nativeFetch = function (url, opts) {
      opts = opts || {};
      return call('fetch', [String(url), JSON.stringify(opts.headers || {})]).then(function (j) { return JSON.parse(j); });
    };
    var saveBlobUrl = function (href, name) {
      return fetch(href).then(function (r) { return r.blob(); }).then(function (b) {
        return new Promise(function (res) {
          var fr = new FileReader();
          fr.onload = function () { res([b.type, String(fr.result).split(',')[1] || '']); };
          fr.readAsDataURL(b);
        });
      }).then(function (x) { A.saveFile(name, x[0] || 'application/octet-stream', x[1]); });
    };
    var openUrl = function (u) {
      try {
        var abs = new URL(u, location.href);
        if (abs.host === location.host) { (window.top || window).location.href = abs.href; }
        else A.openExternal(abs.href);
      } catch (e) {}
      return null;
    };
    T = window.__sambhApi = { synth: synth, Utt: Utt, clip: clip, share: share, wakeLock: wakeLock,
      nativeFetch: nativeFetch, saveBlobUrl: saveBlobUrl, openUrl: openUrl };

    // Status bar colour follows the page's theme-color
    var syncBar = function () {
      var m = document.querySelector('meta[name="theme-color"]');
      if (m && m.content) { try { A.setBarColor(m.content); } catch (e) {} }
    };
    document.addEventListener('DOMContentLoaded', function () {
      syncBar();
      var m = document.querySelector('meta[name="theme-color"]');
      if (m && window.MutationObserver) new MutationObserver(syncBar).observe(m, { attributes: true });
    });
  }

  define(window, 'speechSynthesis', T.synth);
  define(window, 'SpeechSynthesisUtterance', T.Utt);
  define(navigator, 'clipboard', T.clip);
  define(navigator, 'share', T.share);
  define(navigator, 'wakeLock', T.wakeLock);
  window.__nativeFetch = T.nativeFetch;
  window.open = function (u) { return T.openUrl(u); };

  // <a download href="blob:..."> → save into Downloads
  var origClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    var h = this.href || '';
    if (this.hasAttribute('download') && /^(blob:|data:)/.test(h)) {
      T.saveBlobUrl(h, this.getAttribute('download') || 'download');
      return;
    }
    return origClick.apply(this, arguments);
  };
})();
