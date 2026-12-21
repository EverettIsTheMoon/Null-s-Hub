/*
 * touch-controls.js - on-screen controls for Null's Hub games on phones and tablets.
 *
 * The hub adds this script to a game's page when it opens the game (see launchGameInBlankTab
 * in index.html). It looks up the game in PROFILES below and draws the right controls:
 * a d-pad, left/right buttons, steering and pedals, a joystick with a drag-to-look area,
 * a four-arrow rhythm pad, or just a few buttons. Each control presses a real key (or mouse
 * button) inside the game, so the game itself needs no changes.
 *
 * Games marked "native" already work with taps and swipes, so nothing is drawn for them.
 *
 * Setting (Settings > Appearance in the hub, stored as nullhub_touch):
 *   auto   = show on touch screens (default)    always = show everywhere    off = never
 *
 * To add a game: add an entry to PROFILES with a piece of its path and a layout.
 */
(function () {
  'use strict';
  if (window.__nullTouch) return;
  window.__nullTouch = true;

  // ------------------------------------------------------------------ which games get what
  // layout: native | dpad | lr | drive | fps | twin | fnf | buttons
  // buttons: { label, key } presses a key; { label, mouse: 0 } clicks; toggle: true latches.
  const PROFILES = [
    { name: 'Already works with touch', layout: 'native', match: [
      "/Don't Stop/", '/Isla Roja/', '/Blackwood Memorial/', '/Geometry Dash/', '/Sandbox Galore/', '/FNAF/', '/FNaF3/', '/FNaF4/',
      '/PolyTrack/', '/Stack/', '/Doge Miner/', '/Ragdoll Archers/', '/2048/', '/Bitlife/', '/Johnny Trigger/',
      '/Retro Bowl/', '/Stickman Hook/', '/Flappy Bird/', '/Space Invaders/', '/Drift Boss/', '/Ragdoll Hit/',
      '/Five-Nights-at-Epstein', '/worldguessr', '/Minecraft 1.8.8/', '/Simple-Soundboard', '/geometry-dash.html'] },

    { name: 'Tetris', match: ['/Tetris/'], layout: 'dpad', repeat: true,
      buttons: [{ label: 'Drop', key: 'Space', big: true }], hint: '\u25B2 rotates' },
    { name: 'Bad Time Simulator', match: ['/Bad Time Simulator/'], layout: 'dpad',
      buttons: [{ label: 'Z', key: 'KeyZ', big: true }, { label: 'X', key: 'KeyX' }, { label: 'Enter', key: 'Enter', small: true }] },
    { name: 'Basketball Stars', match: ['/Basketball Stars/'], layout: 'dpad', buttons: [] },

    { name: 'Slope', match: ['/Slope/'], layout: 'lr', buttons: [] },
    { name: 'Snow Rider 3D', match: ['/Snow Rider 3D/'], layout: 'lr', buttons: [{ label: 'Jump', key: 'Space' }] },
    { name: 'Cluster Rush', match: ['/Cluster Rush/'], layout: 'lr', buttons: [{ label: 'Jump', key: 'Space' }] },
    { name: 'Level Devil', match: ['/Level Devil/'], layout: 'lr', buttons: [{ label: 'Jump', key: 'ArrowUp', big: true }] },

    { name: 'Escape Road 3', match: ['/Escape Road 3/'], layout: 'drive',
      buttons: [{ label: 'Drift', key: 'Space' }] },
    { name: 'Rocket Soccer Derby', match: ['/Rocket Soccer Derby/'], layout: 'drive',
      buttons: [{ label: 'Jump', key: 'Space' }, { label: 'Boost', key: 'ShiftLeft' }] },

    { name: "Friday Night Funkin'", match: ['/FNF/'], layout: 'fnf',
      buttons: [{ label: 'Enter', key: 'Enter', small: true }, { label: 'Back', key: 'Escape', small: true }] },

    { name: "Baldi's Basics", match: ['/BaldisBasics/'], layout: 'fps',
      buttons: [{ label: 'Use', mouse: 0, big: true }, { label: 'Look back', key: 'Space' }, { label: 'Run', key: 'ShiftLeft', toggle: true }] },
    { name: 'Superhot', match: ['/Superhot/'], layout: 'fps',
      buttons: [{ label: 'Shoot', mouse: 0, big: true }, { label: 'Grab', key: 'KeyE' }] },
    { name: 'Time Shooter 3', match: ['/Time Shooter 3/'], layout: 'fps',
      buttons: [{ label: 'Shoot', mouse: 0, big: true }, { label: 'Jump', key: 'Space' }, { label: 'Reload', key: 'KeyR' }] },
    { name: 'Funny Shooter 2', match: ['/Funny Shooter 2/'], layout: 'fps',
      buttons: [{ label: 'Shoot', mouse: 0, big: true }, { label: 'Jump', key: 'Space' }, { label: 'Reload', key: 'KeyR' }] },
    { name: 'Bank Robbery 2', match: ['/BankRobbery2/'], layout: 'fps',
      buttons: [{ label: 'Shoot', mouse: 0, big: true }, { label: 'Jump', key: 'Space' }, { label: 'Reload', key: 'KeyR' }] },
    { name: 'Sandbox City', match: ['/Sandbox City/'], layout: 'fps',
      buttons: [{ label: 'Shoot', mouse: 0, big: true }, { label: 'Jump', key: 'Space' }, { label: 'Car', key: 'KeyF' }, { label: 'Run', key: 'ShiftLeft', toggle: true }] },
    { name: 'Granny', match: ['/Granny/'], layout: 'fps',
      buttons: [{ label: 'Use', key: 'KeyE', big: true }, { label: 'Click', mouse: 0 }, { label: 'Crouch', key: 'KeyC', toggle: true }] },
    { name: 'SCP-096', match: ['/SCP-096/'], layout: 'fps',
      buttons: [{ label: 'Look back', key: 'Space', big: true }, { label: 'Light', key: 'KeyF' }, { label: 'Run', key: 'ShiftLeft', toggle: true }, { label: 'Restart', key: 'KeyR', small: true }] },
    { name: 'Night Shift VR', match: ['/Night Shift VR/'], layout: 'fps',
      buttons: [{ label: 'Left door', key: 'Digit1' }, { label: 'Right door', key: 'Digit2' }, { label: 'Cams', key: 'KeyC', big: true }] },

    { name: 'Zombie Survival', match: ['/zombie-survival.html'], layout: 'lr', keys: { l: 'KeyA', r: 'KeyD' },
      buttons: [{ label: 'Jump', key: 'KeyW', big: true }, { label: 'Crouch', key: 'KeyS' }, { label: 'Reload', key: 'KeyR' }, { label: 'Light', key: 'KeyF' },
        { label: '1', key: 'Digit1', small: true }, { label: '2', key: 'Digit2', small: true }, { label: '3', key: 'Digit3', small: true }, { label: '4', key: 'Digit4', small: true }],
      hint: 'Tap to aim and shoot' },

    { name: 'FNaF 2', match: ['/FNaF2/'], layout: 'buttons', buttons: [{ label: 'Flashlight', key: 'ControlLeft', big: true }] },
  ];

  // ------------------------------------------------------------------ should we run?
  let mode = 'auto';
  try { mode = localStorage.getItem('nullhub_touch') || 'auto'; } catch (e) {}
  const touchy = (window.matchMedia && matchMedia('(pointer: coarse)').matches) || navigator.maxTouchPoints > 0 || 'ontouchstart' in window;
  if (mode === 'off' || (mode === 'auto' && !touchy)) return;

  let path = location.pathname;
  try { path = decodeURIComponent(path); } catch (e) {}
  const P = PROFILES.find(p => p.match.some(m => path.includes(m)));
  if (!P || P.layout === 'native') return;

  // ------------------------------------------------------------------ keys
  const K = {
    ArrowLeft: [37, 'ArrowLeft'], ArrowUp: [38, 'ArrowUp'], ArrowRight: [39, 'ArrowRight'], ArrowDown: [40, 'ArrowDown'],
    Space: [32, ' '], Enter: [13, 'Enter'], Escape: [27, 'Escape'], Tab: [9, 'Tab'], Backspace: [8, 'Backspace'],
    ShiftLeft: [16, 'Shift'], ControlLeft: [17, 'Control'], AltLeft: [18, 'Alt'],
  };
  for (let i = 0; i < 26; i++) { const c = String.fromCharCode(65 + i); K['Key' + c] = [65 + i, c.toLowerCase()]; }
  for (let i = 0; i < 10; i++) K['Digit' + i] = [48 + i, String(i)];

  // the documents the game lives in: this one plus any same-origin frames inside it
  function frames() {
    const out = [], seen = new Set(), queue = [window];
    while (queue.length) {
      const w = queue.shift();
      if (seen.has(w)) continue; seen.add(w);
      let d; try { d = w.document; if (!d) continue; } catch (e) { continue; }
      out.push(w);
      for (const f of d.querySelectorAll('iframe, frame')) { try { if (f.contentWindow && f.contentWindow.document) queue.push(f.contentWindow); } catch (e) {} }
    }
    return out;
  }
  function bigCanvas(d) {
    let best = null, area = 0;
    for (const c of d.querySelectorAll('canvas')) { const r = c.getBoundingClientRect(), a = r.width * r.height; if (a > area) { area = a; best = c; } }
    return best;
  }
  // the frame that holds the game: the one with the biggest canvas
  function gameWin() {
    let best = window, area = -1;
    for (const w of frames()) { const c = bigCanvas(w.document); if (c) { const r = c.getBoundingClientRect(), a = r.width * r.height; if (a > area) { area = a; best = w; } } }
    return best;
  }
  function keyTarget(w) {
    const d = w.document, ae = d.activeElement;
    if (ae && ae !== d.body && ae !== d.documentElement && ae.tagName !== 'IFRAME' && ae.tagName !== 'FRAME') return ae;
    return bigCanvas(d) || d.body || d.documentElement;
  }
  function sendKey(type, name, repeat) {
    const k = K[name]; if (!k) return;
    const w = gameWin();
    const ev = new w.KeyboardEvent(type, { key: k[1], code: name, bubbles: true, cancelable: true, composed: true, repeat: !!repeat,
      shiftKey: name === 'ShiftLeft' && type === 'keydown', ctrlKey: name === 'ControlLeft' && type === 'keydown' });
    // older games (and Unity) read keyCode / which, which the constructor can't set
    for (const p of ['keyCode', 'which']) try { Object.defineProperty(ev, p, { get: () => k[0] }); } catch (e) {}
    try { Object.defineProperty(ev, 'charCode', { get: () => (type === 'keypress' ? k[0] : 0) }); } catch (e) {}
    keyTarget(w).dispatchEvent(ev);
  }
  const held = new Map();   // key -> repeat timer
  function keyDown(name, repeat) {
    if (held.has(name)) return;
    sendKey('keydown', name);
    if (name === 'Enter' || name === 'Space') sendKey('keypress', name);
    let timer = null;
    if (repeat) timer = setTimeout(function again() { sendKey('keydown', name, true); held.set(name, setTimeout(again, 70)); }, 280);
    held.set(name, timer);
  }
  function keyUp(name) {
    if (!held.has(name)) return;
    clearTimeout(held.get(name)); held.delete(name);
    sendKey('keyup', name);
  }

  // ------------------------------------------------------------------ mouse
  function mouseAt(w) {
    const c = bigCanvas(w.document), r = c ? c.getBoundingClientRect() : { left: 0, top: 0, width: w.innerWidth, height: w.innerHeight };
    return { el: c || w.document.body, x: r.left + r.width / 2, y: r.top + r.height / 2 };
  }
  function fire(w, el, type, o) {
    const isPtr = type.startsWith('pointer');
    const Ctor = isPtr && w.PointerEvent ? w.PointerEvent : w.MouseEvent;
    const init = Object.assign({ bubbles: true, cancelable: true, composed: true, view: w, clientX: o.x, clientY: o.y, screenX: o.x, screenY: o.y,
      button: o.button || 0, buttons: o.buttons || 0, movementX: o.dx || 0, movementY: o.dy || 0 }, isPtr ? { pointerId: 1, pointerType: 'mouse', isPrimary: true } : {});
    const ev = new Ctor(type, init);
    if (o.dx || o.dy) { try { Object.defineProperty(ev, 'movementX', { get: () => o.dx }); Object.defineProperty(ev, 'movementY', { get: () => o.dy }); } catch (e) {} }
    el.dispatchEvent(ev);
  }
  let mouseHeld = 0;
  function mouseDown(button) {
    const w = gameWin(), m = mouseAt(w);
    mouseHeld |= (1 << button);
    fire(w, m.el, 'pointerdown', { x: m.x, y: m.y, button, buttons: mouseHeld });
    fire(w, m.el, 'mousedown', { x: m.x, y: m.y, button, buttons: mouseHeld });
  }
  function mouseUp(button) {
    const w = gameWin(), m = mouseAt(w);
    mouseHeld &= ~(1 << button);
    fire(w, m.el, 'pointerup', { x: m.x, y: m.y, button, buttons: mouseHeld });
    fire(w, m.el, 'mouseup', { x: m.x, y: m.y, button, buttons: mouseHeld });
    if (button === 0) fire(w, m.el, 'click', { x: m.x, y: m.y, button });
    if (button === 2) fire(w, m.el, 'contextmenu', { x: m.x, y: m.y, button });
  }
  function look(dx, dy) {
    const w = gameWin(), m = mouseAt(w);
    fire(w, m.el, 'pointermove', { x: m.x, y: m.y, dx, dy, buttons: mouseHeld });
    fire(w, m.el, 'mousemove', { x: m.x, y: m.y, dx, dy, buttons: mouseHeld });
  }
  // phones have no pointer lock, so first-person games would refuse to turn: pretend it worked
  function fakePointerLock() {
    for (const w of frames()) {
      const d = w.document;
      if (d.__ntLock) continue; d.__ntLock = true;
      let locked = null;
      const change = () => d.dispatchEvent(new w.Event('pointerlockchange'));
      w.Element.prototype.requestPointerLock = function () { locked = this; setTimeout(change, 0); return w.Promise.resolve(); };
      try { Object.defineProperty(d, 'pointerLockElement', { configurable: true, get: () => locked }); } catch (e) {}
      d.exitPointerLock = function () { if (!locked) return; locked = null; setTimeout(change, 0); };
    }
  }
  // a tap on the look area still reaches the game (menus, buttons), as a click where you tapped
  function tapThrough(x, y) {
    let w = window, d = document, el = d.elementFromPoint(x, y);
    for (let depth = 0; el && (el.tagName === 'IFRAME' || el.tagName === 'FRAME') && depth < 4; depth++) {
      const r = el.getBoundingClientRect();
      try { w = el.contentWindow; d = w.document; } catch (e) { break; }
      x -= r.left; y -= r.top; el = d.elementFromPoint(x, y);
    }
    if (!el) return;
    for (const t of ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click']) fire(w, el, t, { x, y, button: 0, buttons: t.endsWith('down') ? 1 : 0 });
  }

  // ------------------------------------------------------------------ drawing
  const CSS = `
  #ntc{position:fixed;inset:0;z-index:2147483646;pointer-events:none;font:600 13px/1 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;
    -webkit-user-select:none;user-select:none;-webkit-touch-callout:none;touch-action:none;color:#fff}
  #ntc *{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
  #ntc.off .nt-ctl{opacity:0;visibility:hidden}
  #ntc .nt-ctl{transition:opacity .2s,visibility .2s}
  .nt-btn{position:absolute;pointer-events:auto;display:grid;place-items:center;width:64px;height:64px;border-radius:50%;
    background:rgba(18,20,28,.42);border:1.5px solid rgba(255,255,255,.38);box-shadow:inset 0 1px 0 rgba(255,255,255,.25),0 4px 14px rgba(0,0,0,.3);
    -webkit-backdrop-filter:blur(8px);backdrop-filter:blur(8px);text-align:center;padding:4px;text-shadow:0 1px 2px rgba(0,0,0,.6);
    transition:transform .06s,background .06s}
  .nt-btn.big{width:80px;height:80px;font-size:14px}
  .nt-btn.small{width:46px;height:46px;font-size:11px}
  .nt-btn.wide{border-radius:22px}
  .nt-btn.on,.nt-btn.down{background:rgba(255,255,255,.42);transform:scale(.93)}
  .nt-btn svg{width:26px;height:26px}
  .nt-look{position:absolute;pointer-events:auto;top:56px;bottom:0;right:0;width:56%}
  .nt-look::after{content:"drag to look";position:absolute;left:50%;top:40%;transform:translate(-50%,-50%);font-size:12px;letter-spacing:.04em;
    color:rgba(255,255,255,.4);text-shadow:0 1px 2px rgba(0,0,0,.6);transition:opacity .6s}
  .nt-look.used::after{opacity:0}
  .nt-joy{position:absolute;pointer-events:auto;width:150px;height:150px;border-radius:50%;
    background:radial-gradient(circle,rgba(255,255,255,.06),rgba(18,20,28,.35));border:1.5px solid rgba(255,255,255,.32);
    -webkit-backdrop-filter:blur(6px);backdrop-filter:blur(6px)}
  .nt-knob{position:absolute;left:50%;top:50%;width:62px;height:62px;margin:-31px 0 0 -31px;border-radius:50%;
    background:rgba(255,255,255,.38);border:1.5px solid rgba(255,255,255,.7);box-shadow:0 4px 14px rgba(0,0,0,.35)}
  .nt-bar{position:absolute;top:max(8px,env(safe-area-inset-top));left:50%;transform:translateX(-50%);pointer-events:auto;display:flex;gap:6px}
  .nt-pill{display:flex;align-items:center;gap:6px;height:30px;padding:0 12px;border-radius:999px;border:1px solid rgba(255,255,255,.35);
    background:rgba(18,20,28,.5);-webkit-backdrop-filter:blur(8px);backdrop-filter:blur(8px);color:#fff;font:600 12px/1 inherit;opacity:.8}
  .nt-hint{position:absolute;left:50%;bottom:max(14px,env(safe-area-inset-bottom));transform:translateX(-50%);padding:6px 12px;border-radius:999px;
    background:rgba(0,0,0,.45);font-size:12px;opacity:.85;transition:opacity 1s;pointer-events:none;white-space:nowrap}
  `;
  const ARROW = d => `<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path transform="rotate(${d} 12 12)" d="M12 5 4.5 15h15z"/></svg>`;
  const LABEL = { ArrowLeft: ARROW(-90), ArrowRight: ARROW(90), ArrowUp: ARROW(0), ArrowDown: ARROW(180) };

  let root, ctl;
  const pads = 'max(16px, env(safe-area-inset-left))';
  function el(tag, cls, style, html) { const e = document.createElement(tag); if (cls) e.className = cls; if (style) e.style.cssText = style; if (html) e.innerHTML = html; ctl.appendChild(e); return e; }
  function pos(o) { return Object.entries(o).map(([k, v]) => k + ':' + (typeof v === 'number' ? v + 'px' : v)).join(';'); }

  function button(spec, where) {
    const b = el('div', 'nt-btn' + (spec.big ? ' big' : '') + (spec.small ? ' small' : '') + (spec.wide ? ' wide' : ''), pos(where), LABEL[spec.key] || spec.label);
    b.setAttribute('role', 'button'); b.setAttribute('aria-label', spec.label || spec.key);
    let on = false;
    const press = () => { if (spec.mouse !== undefined) mouseDown(spec.mouse); else keyDown(spec.key, spec.repeat || P.repeat && /^Arrow/.test(spec.key)); };
    const release = () => { if (spec.mouse !== undefined) mouseUp(spec.mouse); else keyUp(spec.key); };
    b.addEventListener('pointerdown', e => {
      e.preventDefault(); e.stopPropagation();
      try { b.setPointerCapture(e.pointerId); } catch (x) {}
      if (spec.toggle) { on = !on; b.classList.toggle('on', on); on ? press() : release(); return; }
      b.classList.add('down'); press();
      if (navigator.vibrate) try { navigator.vibrate(8); } catch (x) {}
    });
    const up = e => { if (spec.toggle) return; e.preventDefault(); b.classList.remove('down'); release(); };
    b.addEventListener('pointerup', up); b.addEventListener('pointercancel', up); b.addEventListener('lostpointercapture', up);
    b.addEventListener('contextmenu', e => e.preventDefault());
    return b;
  }

  function joystick(where, keys) {
    const j = el('div', 'nt-joy', pos(where)), knob = document.createElement('div'); knob.className = 'nt-knob'; j.appendChild(knob);
    let id = null, cx = 0, cy = 0; const R = 52, on = { u: false, d: false, l: false, r: false };
    const set = (dir, v) => { if (on[dir] === v) return; on[dir] = v; v ? keyDown(keys[dir]) : keyUp(keys[dir]); };
    const move = e => {
      let dx = e.clientX - cx, dy = e.clientY - cy; const len = Math.hypot(dx, dy);
      if (len > R) { dx *= R / len; dy *= R / len; }
      knob.style.transform = `translate(${dx}px,${dy}px)`;
      const t = R * 0.38;
      set('l', dx < -t); set('r', dx > t); set('u', dy < -t); set('d', dy > t);
    };
    j.addEventListener('pointerdown', e => { e.preventDefault(); id = e.pointerId; j.setPointerCapture(id); const r = j.getBoundingClientRect(); cx = r.left + r.width / 2; cy = r.top + r.height / 2; move(e); });
    j.addEventListener('pointermove', e => { if (e.pointerId === id) move(e); });
    const end = e => { if (e.pointerId !== id) return; id = null; knob.style.transform = ''; for (const d of ['u', 'd', 'l', 'r']) set(d, false); };
    j.addEventListener('pointerup', end); j.addEventListener('pointercancel', end);
  }

  function lookArea() {
    fakePointerLock();
    const a = el('div', 'nt-look');
    let id = null, lx = 0, ly = 0, sx = 0, sy = 0, t0 = 0, moved = 0;
    a.addEventListener('pointerdown', e => { e.preventDefault(); if (id !== null) return; id = e.pointerId; a.setPointerCapture(id); lx = sx = e.clientX; ly = sy = e.clientY; t0 = performance.now(); moved = 0; });
    a.addEventListener('pointermove', e => {
      if (e.pointerId !== id) return;
      const dx = e.clientX - lx, dy = e.clientY - ly; lx = e.clientX; ly = e.clientY;
      moved = Math.max(moved, Math.hypot(e.clientX - sx, e.clientY - sy));
      if (dx || dy) { look(Math.round(dx * 2.2), Math.round(dy * 2.2)); a.classList.add('used'); }
    });
    const end = e => {
      if (e.pointerId !== id) return; id = null;
      if (moved < 10 && performance.now() - t0 < 350) { a.style.pointerEvents = 'none'; root.style.pointerEvents = 'none'; tapThrough(e.clientX, e.clientY); a.style.pointerEvents = ''; root.style.pointerEvents = ''; }
    };
    a.addEventListener('pointerup', end); a.addEventListener('pointercancel', end);
  }

  // action buttons in an arc from the bottom-right corner
  function actionArc(list, startRight, startBottom) {
    const slots = [[0, 0], [92, 6], [8, 92], [96, 96], [184, 18], [18, 180]];
    let i = 0;
    for (const s of list.filter(b => !b.small)) { const [rx, by] = slots[i++] || [i * 70, 200]; button(s, { right: `calc(${startRight}px + ${rx}px + env(safe-area-inset-right))`, bottom: `calc(${startBottom}px + ${by}px + env(safe-area-inset-bottom))` }); }
    let k = 0;
    for (const s of list.filter(b => b.small).reverse()) button(s, { right: `calc(${16 + k++ * 54}px + env(safe-area-inset-right))`, top: 'calc(48px + env(safe-area-inset-top))' });
  }

  function build() {
    const st = document.createElement('style'); st.textContent = CSS; (document.head || document.documentElement).appendChild(st);
    root = document.createElement('div'); root.id = 'ntc';
    ctl = document.createElement('div'); ctl.className = 'nt-ctl'; root.appendChild(ctl);
    const B = 'calc(22px + env(safe-area-inset-bottom))', L = pads;
    const btns = P.buttons || [];

    if (P.layout === 'dpad') {
      const s = 62, cx = 16 + s, cy = 22 + s;
      button({ key: 'ArrowUp', label: 'Up' }, { left: `calc(${cx}px + env(safe-area-inset-left))`, bottom: `calc(${cy + s}px + env(safe-area-inset-bottom))` });
      button({ key: 'ArrowDown', label: 'Down' }, { left: `calc(${cx}px + env(safe-area-inset-left))`, bottom: `calc(${cy - s}px + env(safe-area-inset-bottom))` });
      button({ key: 'ArrowLeft', label: 'Left' }, { left: `calc(${cx - s}px + env(safe-area-inset-left))`, bottom: `calc(${cy}px + env(safe-area-inset-bottom))` });
      button({ key: 'ArrowRight', label: 'Right' }, { left: `calc(${cx + s}px + env(safe-area-inset-left))`, bottom: `calc(${cy}px + env(safe-area-inset-bottom))` });
      actionArc(btns, 20, 26);
    } else if (P.layout === 'lr') {
      const lk = (P.keys && P.keys.l) || 'ArrowLeft', rk = (P.keys && P.keys.r) || 'ArrowRight';
      const lb = button({ key: lk, label: 'Left', big: true }, { left: L, bottom: B }), rb = button({ key: rk, label: 'Right', big: true }, { left: `calc(110px + env(safe-area-inset-left))`, bottom: B });
      lb.innerHTML = LABEL.ArrowLeft; rb.innerHTML = LABEL.ArrowRight;
      actionArc(btns, 20, 26);
    } else if (P.layout === 'drive') {
      button({ key: 'ArrowLeft', label: 'Left', big: true }, { left: L, bottom: B });
      button({ key: 'ArrowRight', label: 'Right', big: true }, { left: `calc(110px + env(safe-area-inset-left))`, bottom: B });
      button({ key: 'ArrowUp', label: 'Gas', big: true, wide: true }, { right: `calc(18px + env(safe-area-inset-right))`, bottom: B, height: '120px', width: '78px' });
      button({ key: 'ArrowDown', label: 'Brake', wide: true }, { right: `calc(110px + env(safe-area-inset-right))`, bottom: B, height: '84px', width: '70px' });
      let i = 0; for (const s of btns) button(s, { right: `calc(${18 + i++ * 74}px + env(safe-area-inset-right))`, bottom: `calc(160px + env(safe-area-inset-bottom))` });
    } else if (P.layout === 'fps' || P.layout === 'twin') {
      if (P.layout === 'fps') lookArea();
      joystick({ left: `calc(20px + env(safe-area-inset-left))`, bottom: `calc(24px + env(safe-area-inset-bottom))` }, { u: 'KeyW', d: 'KeyS', l: 'KeyA', r: 'KeyD' });
      actionArc(btns, 20, 26);
    } else if (P.layout === 'fnf') {
      const big = { big: true };
      button(Object.assign({ key: 'ArrowLeft', label: 'Left' }, big), { left: L, bottom: B });
      button(Object.assign({ key: 'ArrowDown', label: 'Down' }, big), { left: `calc(110px + env(safe-area-inset-left))`, bottom: B });
      button(Object.assign({ key: 'ArrowUp', label: 'Up' }, big), { right: `calc(110px + env(safe-area-inset-right))`, bottom: B });
      button(Object.assign({ key: 'ArrowRight', label: 'Right' }, big), { right: `calc(16px + env(safe-area-inset-right))`, bottom: B });
      actionArc(btns, 20, 120);
    } else if (P.layout === 'buttons') {
      actionArc(btns, 20, 26);
    }

    // top pill: hide / show the controls (remembered per game)
    const bar = document.createElement('div'); bar.className = 'nt-bar';
    const tog = document.createElement('button'); tog.className = 'nt-pill'; tog.type = 'button';
    bar.appendChild(tog); root.appendChild(bar);
    const KEY = 'nullhub_touch_hidden:' + P.name;
    let hidden = false; try { hidden = localStorage.getItem(KEY) === '1'; } catch (e) {}
    const paint = () => { root.classList.toggle('off', hidden); tog.textContent = (hidden ? '\uD83C\uDFAE Show controls' : '\uD83C\uDFAE Hide'); };
    tog.addEventListener('click', e => { e.preventDefault(); e.stopPropagation(); hidden = !hidden; try { localStorage.setItem(KEY, hidden ? '1' : '0'); } catch (x) {} paint(); releaseAll(); });
    paint();

    if (P.hint) { const h = el('div', 'nt-hint'); h.textContent = P.hint; setTimeout(() => { h.style.opacity = '0'; }, 4000); }
    (document.body || document.documentElement).appendChild(root);

    // keep the controls on top if the game adds its own full-screen layers later
    new MutationObserver(() => { const host = document.body || document.documentElement; if (root.parentNode !== host || host.lastElementChild !== root) host.appendChild(root); })
      .observe(document.body || document.documentElement, { childList: true });
  }
  function releaseAll() { for (const k of Array.from(held.keys())) keyUp(k); if (mouseHeld & 1) mouseUp(0); if (mouseHeld & 4) mouseUp(2); }
  window.addEventListener('blur', releaseAll);
  document.addEventListener('visibilitychange', () => { if (document.hidden) releaseAll(); });

  window.NullTouch = { profile: P, keyDown, keyUp, look, mouseDown, mouseUp, releaseAll };
  if (document.body) build(); else document.addEventListener('DOMContentLoaded', build);
})();
