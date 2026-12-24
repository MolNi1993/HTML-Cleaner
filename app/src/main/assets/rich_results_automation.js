/*
 * HTML Cleaner – Google Rich Results automation helper.
 *
 * Injected only into https://search.google.com (origin-checked on the native
 * side). Works purely on the DOM – no screen coordinates, no private APIs.
 * Element detection is staged:
 *   1. ARIA / accessibility attributes   2. visible labels / button text
 *   3. semantic structure                4. known DOM patterns
 *   5. manual user interaction (native fallback)
 * Open shadow roots are searched recursively. A MutationObserver reports
 * phase changes; there is no millisecond polling on this side.
 */
(function () {
  'use strict';
  // The page may change between the check in the app and this moment, for example to a sign-in page.
  if (location.origin !== 'https://search.google.com') return;
  if (window.__hx && window.__hx.version === 5) { return; }

  var RX = {
    urlLabel: /(url|adresse|address|web ?seite|webpage)/i,
    testBtn: /^(url testen|test url|url prüfen|testen|test|code testen|test code|url erneut testen)$/i,
    retest: /(noch einmal testen|erneut testen|test again|retest|diese url noch einmal)/i,
    testedPage: /(getestete seite anzeigen|view tested page|gecrawlte seite anzeigen|view crawled page|getestete seite|tested page)/i,
    htmlTab: /^\s*html\s*$/i,
    running: /(test läuft|wird getestet|testing|test in progress|läuft gerade|wird analysiert|analysing|analyzing|crawling)/i,
    error: /(konnte nicht getestet|test fehlgeschlagen|nicht erreichbar|seite ist nicht verfügbar|test failed|couldn.t be tested|could not be tested|page is not available|something went wrong|etwas ist schiefgelaufen|ein fehler ist aufgetreten|an error occurred|nicht gecrawlt werden|failed to crawl|crawling fehlgeschlagen|abruf fehlgeschlagen|fetch failed|ungültige url|invalid url|zu viele anfragen|too many requests|kontingent|quota)/i,
    captcha: /(ungewöhnlichen datenverkehr|unusual traffic|kein roboter|not a robot|recaptcha|bestätigen sie, dass sie|verify you are human|sicherheitsprüfung)/i,
    login: /(log ?in|sign ?in|anmeld|melden? (dich|sie sich)|einlogg)/i,
    dismiss: /^(dismiss|close|ok|got it|schließen|verwerfen|ablehnen)$/i,
    consent: /(alle akzeptieren|accept all|alle ablehnen|reject all|bevor sie zu google weitergehen|before you continue)/i,
    copyBtn: /(editor-inhalt kopieren|copy editor content|kopieren|copy)/i,
    htmlLike: /<html[\s>]|<!doctype\s+html|<head[\s>]|<body[\s>]/i
  };

  function roots() {
    var out = [document];
    var stack = [document];
    var guard = 0;
    while (stack.length && guard < 5000) {
      guard++;
      var r = stack.pop();
      var all = r.querySelectorAll ? r.querySelectorAll('*') : [];
      for (var i = 0; i < all.length; i++) {
        if (all[i].shadowRoot) { out.push(all[i].shadowRoot); stack.push(all[i].shadowRoot); }
      }
    }
    return out;
  }

  function qa(selector) {
    var rs = roots(), out = [];
    for (var i = 0; i < rs.length; i++) {
      var list = rs[i].querySelectorAll(selector);
      for (var j = 0; j < list.length; j++) out.push(list[j]);
    }
    return out;
  }

  function visible(el) {
    if (!el || !el.getBoundingClientRect) return false;
    var r = el.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    var cs = window.getComputedStyle(el);
    return cs.visibility !== 'hidden' && cs.display !== 'none' && parseFloat(cs.opacity || '1') > 0.05;
  }

  function norm(s) { return (s || '').replace(/\s+/g, ' ').trim(); }
  function text(el) { return norm(el.innerText || el.textContent || ''); }
  function aria(el) { return norm(el.getAttribute('aria-label') || el.getAttribute('title') || el.getAttribute('data-tooltip') || ''); }
  function disabled(el) {
    return el.disabled === true || el.getAttribute('aria-disabled') === 'true' || el.getAttribute('disabled') !== null;
  }
  function describe(el) {
    if (!el) return null;
    return {
      tag: el.tagName, role: el.getAttribute('role'), aria: aria(el).slice(0, 80), text: text(el).slice(0, 80),
      disabled: disabled(el), selected: el.getAttribute('aria-selected'), visible: visible(el),
      cls: (typeof el.className === 'string' ? el.className : '').slice(0, 60)
    };
  }

  function clickables() {
    return qa('button, [role=button], [role=tab], [role=link], a, [role=menuitem], [jsaction*="click"]');
  }

  /** Staged search for a clickable matching rx. */
  function findClickable(rx, opts) {
    opts = opts || {};
    var els = clickables().filter(function (e) { return opts.includeHidden || visible(e); });
    if (opts.role) els = els.filter(function (e) { return (e.getAttribute('role') || e.tagName.toLowerCase()) === opts.role || e.tagName.toLowerCase() === opts.role; });
    // 1. ARIA
    for (var i = 0; i < els.length; i++) if (aria(els[i]) && rx.test(aria(els[i]))) return { el: els[i], strategy: 'aria' };
    // 2. visible text
    for (var j = 0; j < els.length; j++) if (rx.test(text(els[j]))) return { el: els[j], strategy: 'text' };
    // 3. semantic: any element with matching text whose closest clickable ancestor exists
    var spans = qa('span, div').filter(function (e) { return e.children.length === 0 && visible(e) && rx.test(text(e)); });
    for (var k = 0; k < spans.length; k++) {
      var c = spans[k].closest('button, [role=button], [role=tab], a, [jsaction]');
      if (c) return { el: c, strategy: 'structure' };
    }
    return null;
  }

  function fire(el) {
    try { el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) { }
    var r = el.getBoundingClientRect();
    var o = { bubbles: true, cancelable: true, view: window, clientX: r.left + r.width / 2, clientY: r.top + r.height / 2, button: 0, pointerType: 'touch', isPrimary: true };
    try { el.dispatchEvent(new PointerEvent('pointerdown', o)); } catch (e) { }
    el.dispatchEvent(new MouseEvent('mousedown', o));
    try { el.dispatchEvent(new PointerEvent('pointerup', o)); } catch (e) { }
    el.dispatchEvent(new MouseEvent('mouseup', o));
    el.dispatchEvent(new MouseEvent('click', o));
  }

  function findUrlInput() {
    var inputs = qa('input, textarea').filter(visible);
    // 1. ARIA
    for (var i = 0; i < inputs.length; i++) if (RX.urlLabel.test(aria(inputs[i]))) return { el: inputs[i], strategy: 'aria' };
    // 2. type=url / placeholder
    for (var j = 0; j < inputs.length; j++) if ((inputs[j].type || '') === 'url') return { el: inputs[j], strategy: 'type' };
    for (var k = 0; k < inputs.length; k++) if (RX.urlLabel.test(inputs[k].getAttribute('placeholder') || '')) return { el: inputs[k], strategy: 'placeholder' };
    // 3. associated <label>
    var labels = qa('label');
    for (var l = 0; l < labels.length; l++) {
      if (RX.urlLabel.test(text(labels[l]))) {
        var f = labels[l].control || (labels[l].htmlFor && document.getElementById(labels[l].htmlFor));
        if (f && visible(f)) return { el: f, strategy: 'label' };
      }
    }
    // 4. first visible text-like input of the page
    for (var m = 0; m < inputs.length; m++) if (/^(text|url|search|)$/.test(inputs[m].type || '')) return { el: inputs[m], strategy: 'pattern' };
    return null;
  }

  function setValue(input, value) {
    input.focus();
    var proto = input.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
    setter.call(input, '');
    input.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'deleteContentBackward' }));
    setter.call(input, value);
    input.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: value }));
    input.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true, key: 'End' }));
    input.dispatchEvent(new Event('change', { bubbles: true }));
  }

  function pageText() {
    var main = document.querySelector('main') || document.body;
    return main ? norm(main.innerText || '').slice(0, 20000) : '';
  }

  function captchaVisible() {
    var frames = qa('iframe').filter(function (f) {
      var s = (f.getAttribute('src') || '') + ' ' + (f.getAttribute('title') || '');
      if (!/recaptcha|captcha/i.test(s)) return false;
      var r = f.getBoundingClientRect();
      return r.width > 60 && r.height > 60 && visible(f);
    });
    if (frames.length) return true;
    return RX.captcha.test(pageText().slice(0, 3000)) && !/\/result/.test(location.pathname);
  }

  function testedPageButton() { return findClickable(RX.testedPage); }

  function htmlTab() {
    var tabs = qa('[role=tab]').filter(visible);
    for (var i = 0; i < tabs.length; i++) if (RX.htmlTab.test(text(tabs[i])) || RX.htmlTab.test(aria(tabs[i]))) return { el: tabs[i], strategy: 'aria-tab' };
    var r = findClickable(RX.htmlTab);
    return r;
  }

  // ---------------------------------------------------------------- code extraction

  function candidateSources() {
    var c = [];
    // CodeMirror 5
    qa('.CodeMirror').forEach(function (el) {
      if (el.CodeMirror && el.CodeMirror.getValue) c.push({ kind: 'codemirror5', el: el, get: function () { return el.CodeMirror.getValue(); } });
    });
    // CodeMirror 6
    qa('.cm-content, .cm-editor').forEach(function (el) {
      var content = el.classList.contains('cm-content') ? el : el.querySelector('.cm-content');
      if (!content) return;
      var v = content.cmView && (content.cmView.view || (content.cmView.rootView && content.cmView.rootView.view));
      if (v && v.state && v.state.doc) c.push({ kind: 'codemirror6', el: el, get: function () { return v.state.doc.toString(); } });
    });
    // Monaco
    try {
      if (window.monaco && window.monaco.editor) {
        (window.monaco.editor.getModels() || []).forEach(function (m) { c.push({ kind: 'monaco', el: null, get: function () { return m.getValue(); } }); });
      }
    } catch (e) { }
    // Ace
    qa('.ace_editor').forEach(function (el) {
      var ed = el.env && el.env.editor;
      if (ed && ed.getValue) c.push({ kind: 'ace', el: el, get: function () { return ed.getValue(); } });
    });
    // textarea
    qa('textarea').forEach(function (el) { if ((el.value || '').length > 20) c.push({ kind: 'textarea', el: el, get: function () { return el.value; } }); });
    // DOM text (may be virtualised – used only as last resort)
    qa('pre, code, [contenteditable=true], [contenteditable=""]').forEach(function (el) {
      if (el.closest('.CodeMirror, .cm-editor, .monaco-editor, .ace_editor')) return;
      c.push({ kind: 'dom-' + el.tagName.toLowerCase(), el: el, get: function () { return el.textContent || ''; } });
    });
    return c;
  }

  function rank(kind) {
    return { codemirror5: 1, codemirror6: 1, monaco: 1, ace: 1, 'copy-button': 2, textarea: 3 }[kind] || 4;
  }

  /** Captures what the page's own "copy editor content" button would copy – without touching the clipboard. */
  function captureViaCopyButton(done) {
    var btn = findClickable(RX.copyBtn);
    if (!btn) { done(null); return; }
    var captured = null;
    var origWrite = navigator.clipboard && navigator.clipboard.writeText;
    var origSetData = DataTransfer.prototype.setData;
    var origExec = document.execCommand;
    function restore() {
      try { if (origWrite) navigator.clipboard.writeText = origWrite; } catch (e) { }
      DataTransfer.prototype.setData = origSetData;
      document.execCommand = origExec;
    }
    try {
      if (navigator.clipboard) navigator.clipboard.writeText = function (t) { captured = String(t); return Promise.resolve(); };
    } catch (e) { }
    DataTransfer.prototype.setData = function (type, val) { if (/text/i.test(type)) captured = String(val); return origSetData.apply(this, arguments); };
    document.execCommand = function (cmd) {
      if (String(cmd).toLowerCase() === 'copy') {
        var sel = window.getSelection && window.getSelection();
        var active = document.activeElement;
        if (active && typeof active.value === 'string' && active.value.length) captured = active.value;
        else if (sel && String(sel).length) captured = String(sel);
        return true;
      }
      return origExec.apply(document, arguments);
    };
    fire(btn.el);
    setTimeout(function () { restore(); done(captured); }, 600);
  }

  var state = { html: null, bounds: null, source: null, hash: null, hashError: null, lastPhase: null, prepareError: null };

  // A viewport slice can contain <html> yet still omit megabytes below it.
  // Model APIs and textarea values are authoritative; DOM/copy fallback needs
  // a document ending before it may be treated as a complete page.
  function completeDocument(value) {
    return RX.htmlLike.test(value.slice(0, 200000)) && /<\/html\s*>/i.test(value.slice(-20000));
  }

  function locate() {
    var best = null, all = [];
    candidateSources().forEach(function (c) {
      var v = null;
      try { v = c.get(); } catch (e) { v = null; }
      if (typeof v !== 'string' || v.length < 20) return;
      var looks = RX.htmlLike.test(v.slice(0, 200000));
      var vis = c.el ? visible(c.el) : true;
      all.push({ kind: c.kind, len: v.length, htmlLike: looks, visible: vis });
      var score = (looks ? 0 : 100) + rank(c.kind) * 10 + (vis ? 0 : 5);
      if (!best || score < best.score || (score === best.score && v.length > best.value.length)) best = { score: score, kind: c.kind, value: v, looks: looks };
    });
    return { best: best, all: all };
  }

  function prepare(value, kind, chunkSize) {
    state.html = value;
    state.source = kind;
    state.hash = null; state.hashError = null;
    var b = [], i = 0, n = value.length;
    while (i < n) {
      var end = Math.min(n, i + chunkSize);
      if (end < n) {
        var code = value.charCodeAt(end - 1);
        if (code >= 0xD800 && code <= 0xDBFF && end - 1 > i) end--;   // never split a surrogate pair
      }
      b.push([i, end]); i = end;
    }
    if (!b.length) b.push([0, 0]);
    state.bounds = b;
    // SHA-256 over UTF-8 (TextEncoder replaces lone surrogates with U+FFFD like the native side)
    try {
      var bytes = new TextEncoder().encode(value);
      crypto.subtle.digest('SHA-256', bytes).then(function (buf) {
        var arr = new Uint8Array(buf), hex = '';
        for (var k = 0; k < arr.length; k++) hex += (arr[k] < 16 ? '0' : '') + arr[k].toString(16);
        state.hash = hex;
      }, function (e) { state.hashError = String(e); });
    } catch (e) { state.hashError = String(e); }
    return { ok: true, source: kind, length: n, chunks: b.length, chunkSize: chunkSize, htmlLike: RX.htmlLike.test(value.slice(0, 200000)), head: value.slice(0, 160) };
  }

  function consentDialogVisible() {
    var b = findClickable(RX.consent);
    if (!b) return false;
    if (/consent\./.test(location.hostname)) return true;
    return !!b.el.closest('[role=dialog], dialog, [aria-modal=true], form[action*="consent"]');
  }

  /** Google reports refusals in a dialog on top of the unchanged page. Text of such a dialog, or null. */
  function refusal() {
    var boxes = qa('[role=dialog], [role=alertdialog], dialog, [aria-modal=true]').filter(visible);
    qa('button, [role=button]').forEach(function (b) {
      if (!RX.dismiss.test(text(b)) || !visible(b)) return;
      for (var e = b.parentElement, i = 0; e && e !== document.body && i < 8; e = e.parentElement, i++) boxes.push(e);
    });
    for (var k = 0; k < boxes.length; k++) {
      var t = text(boxes[k]);
      if (t.length < 400 && RX.error.test(t)) return t.replace(/ (dismiss|close|ok|got it|schließen|verwerfen|ablehnen)$/i, '');
    }
    return null;
  }

  function phase() {
    var host = location.hostname;
    if (/consent\.google\./.test(host)) return 'consent';
    if (!/search\.google\.com$/.test(host)) return 'foreign';
    if (captchaVisible()) return 'captcha';
    if (consentDialogVisible()) return 'consent';
    var onResult = /\/result/.test(location.pathname);
    var refused = onResult ? null : refusal();
    if (refused) return RX.login.test(refused) ? 'login' : 'error';
    if (htmlTab()) return 'panel';
    if (onResult && testedPageButton()) return 'result';
    // a visible progress indicator means a test is running
    if (qa('[role=progressbar]').filter(visible).length > 0) return 'running';
    // while Google tests a URL, the address carries "url=" until the result page opens
    if (!onResult && /[?&]url=/.test(location.search)) return 'running';
    var pt = pageText();
    if (onResult) return RX.error.test(pt) ? 'error' : 'result-loading';
    var input = findUrlInput();
    if (!input && RX.running.test(pt.slice(0, 2000))) return 'running';
    if (input && RX.error.test(pt.slice(0, 1500))) return 'error';
    if (input) return 'start';
    return 'loading';
  }

  function report(kind, data) {
    try {
      if (window.HxBridge && window.HxBridge.postMessage) window.HxBridge.postMessage(JSON.stringify({ type: kind, data: data }));
    } catch (e) { }
  }

  var observerTimer = null;
  function onMutation() {
    if (observerTimer) return;
    observerTimer = setTimeout(function () {
      observerTimer = null;
      var p;
      try { p = phase(); } catch (e) { p = 'unknown'; }
      if (p !== state.lastPhase) { state.lastPhase = p; report('phase', { phase: p, url: location.href }); }
    }, 400);
  }

  try {
    new MutationObserver(onMutation).observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['aria-selected', 'aria-disabled', 'aria-hidden', 'class', 'style'] });
  } catch (e) { }
  window.addEventListener('popstate', onMutation);

  window.__hx = {
    version: 5,
    status: function () {
      var inp = findUrlInput();
      var btn = findClickable(RX.testBtn);
      var tp = testedPageButton();
      var tab = htmlTab();
      var err = refusal();
      var pt = pageText();
      var m = pt.match(RX.error);
      if (!err && m) err = pt.substr(Math.max(0, m.index - 60), 220);
      return {
        phase: phase(), url: location.href, title: document.title,
        input: inp ? { strategy: inp.strategy, value: inp.el.value } : null,
        testButton: btn ? { strategy: btn.strategy, disabled: disabled(btn.el), text: text(btn.el) } : null,
        testedPage: tp ? { strategy: tp.strategy, text: text(tp.el) || aria(tp.el) } : null,
        htmlTab: tab ? { strategy: tab.strategy, selected: tab.el.getAttribute('aria-selected') } : null,
        error: err
      };
    },
    fillUrl: function (u) {
      var r = findUrlInput();
      if (!r) return { ok: false, reason: 'no-input' };
      setValue(r.el, u);
      return { ok: r.el.value === u, strategy: r.strategy, value: r.el.value };
    },
    clickTest: function () {
      var r = findClickable(RX.testBtn);
      if (!r) return { ok: false, reason: 'no-button' };
      if (disabled(r.el)) return { ok: false, reason: 'disabled', strategy: r.strategy };
      fire(r.el);
      return { ok: true, strategy: r.strategy, text: text(r.el) };
    },
    submitWithEnter: function () {
      var r = findUrlInput();
      if (!r) return { ok: false };
      var o = { bubbles: true, cancelable: true, key: 'Enter', code: 'Enter', keyCode: 13, which: 13 };
      r.el.dispatchEvent(new KeyboardEvent('keydown', o));
      r.el.dispatchEvent(new KeyboardEvent('keypress', o));
      r.el.dispatchEvent(new KeyboardEvent('keyup', o));
      if (r.el.form && r.el.form.requestSubmit) { try { r.el.form.requestSubmit(); } catch (e) { } }
      return { ok: true };
    },
    openTestedPage: function () {
      var r = testedPageButton();
      if (!r) return { ok: false, reason: 'not-found' };
      fire(r.el);
      return { ok: true, strategy: r.strategy };
    },
    openHtmlTab: function () {
      var r = htmlTab();
      if (!r) return { ok: false, reason: 'not-found' };
      if (r.el.getAttribute('aria-selected') !== 'true') fire(r.el);
      return { ok: true, strategy: r.strategy, selected: r.el.getAttribute('aria-selected') };
    },
    /** Inspects all code containers; returns their sizes (no data). */
    probeCode: function () {
      var l = locate();
      return { best: l.best ? { kind: l.best.kind, length: l.best.value.length, htmlLike: l.best.looks } : null, candidates: l.all, copyAvailable: !!findClickable(RX.copyBtn) };
    },
    /** Selects the complete HTML source and splits it into chunk boundaries. */
    prepare: function (chunkSize) {
      var l = locate();
      state.html = null; state.bounds = null; state.prepareError = null;
      if (!l.best || !l.best.looks || /^dom-/.test(l.best.kind)) {
        // model-less or suspicious source: try the page's copy button (captured, clipboard untouched)
        state.pendingCopy = true;
        captureViaCopyButton(function (txt) {
          state.pendingCopy = false;
          if (txt && completeDocument(txt) && (!l.best || txt.length >= l.best.value.length)) prepare(txt, 'copy-button', chunkSize);
          else if (l.best && completeDocument(l.best.value) && !l.best.kind.match(/^dom-/)) prepare(l.best.value, l.best.kind, chunkSize);
          else if (l.best && /^dom-/.test(l.best.kind) && completeDocument(l.best.value) && !qa('.CodeMirror, .cm-editor, .monaco-editor, .ace_editor').length) prepare(l.best.value, l.best.kind, chunkSize);
          else state.prepareError = 'no-complete-source';
        });
        return { ok: true, pending: true, candidates: l.all };
      }
      var res = prepare(l.best.value, l.best.kind, chunkSize);
      res.candidates = l.all;
      return res;
    },
    prepared: function () {
      if (state.pendingCopy) return { ready: false };
      if (!state.bounds) return { ready: false, missing: true, reason: state.prepareError || 'no-code' };
      return { ready: true, source: state.source, length: state.html.length, chunks: state.bounds.length, head: state.html.slice(0, 160), htmlLike: RX.htmlLike.test(state.html.slice(0, 200000)) };
    },
    chunk: function (i) {
      var b = state.bounds && state.bounds[i];
      if (!b) return null;
      return state.html.substring(b[0], b[1]);
    },
    hash: function () { return { hash: state.hash, error: state.hashError }; },
    release: function () { state.html = null; state.bounds = null; state.hash = null; return true; },
    /** Snapshot of relevant elements for the debug protocol. */
    dump: function () {
      var out = [];
      clickables().concat(qa('input, textarea, [role=tablist], .CodeMirror, .cm-editor, .monaco-editor, pre')).forEach(function (e) {
        if (out.length >= 90) return;
        var d = describe(e);
        if (d.visible || d.role === 'tab') out.push(d);
      });
      return { url: location.href, title: document.title, phase: phase(), elements: out, shadowRoots: roots().length - 1 };
    }
  };

  onMutation();
})();
