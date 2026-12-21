// Isla Roja — Stage 1: Puesto Cuervo
// An original open-world shooter for Null's Hub. three.js r170, everything else is in this file.
import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { RGBELoader } from 'three/addons/loaders/RGBELoader.js';
import { Water } from 'three/addons/objects/Water.js';
import * as SkeletonUtils from 'three/addons/utils/SkeletonUtils.js';

const V3 = THREE.Vector3;
const $ = (id) => document.getElementById(id);
const clamp = (v, a, b) => v < a ? a : v > b ? b : v;
const lerp = (a, b, t) => a + (b - a) * t;
const rand = (a, b) => a + Math.random() * (b - a);
const pick = (arr) => arr[(Math.random() * arr.length) | 0];
const angDiff = (a, b) => { let d = b - a; while (d > Math.PI) d -= Math.PI * 2; while (d < -Math.PI) d += Math.PI * 2; return d; };

// ------------------------------------------------------------------ settings
const isTouch = matchMedia('(pointer: coarse)').matches || ('ontouchstart' in window && navigator.maxTouchPoints > 0);
const SKEY = 'islaroja.settings.v1';
const DEF = { quality: null, rs: 100, fov: 75, sens: 1, invert: false, vol: 0.8, voice: true, fps: false, diff: 'normal' };
const S = Object.assign({}, DEF, (() => { try { return JSON.parse(localStorage.getItem(SKEY) || '{}'); } catch (e) { return {}; } })());
const saveS = () => { try { localStorage.setItem(SKEY, JSON.stringify(S)); } catch (e) {} };
const QUAL = S.quality || (isTouch ? 'low' : 'medium');
const Q = {
  low:    { pr: 1,   shadow: 1024, ext: 45, dens: 0.4, grass: 0.35, far: [230, 120, 70, 40], fog: 0.0030, aa: false, water: false },
  medium: { pr: 1.25, shadow: 2048, ext: 65, dens: 0.75, grass: 0.7, far: [360, 190, 110, 60], fog: 0.0021, aa: true, water: false },
  high:   { pr: 2,   shadow: 4096, ext: 80, dens: 1.0, grass: 1.0, far: [520, 260, 150, 80], fog: 0.0017, aa: true, water: true },
}[QUAL];
const DIFF = { easy: { dmg: 0.55, acc: 0.7, det: 0.7 }, normal: { dmg: 1, acc: 1, det: 1 }, hard: { dmg: 1.5, acc: 1.25, det: 1.35 } };

// ------------------------------------------------------------------ renderer + scenes
const renderer = new THREE.WebGLRenderer({ antialias: Q.aa, powerPreference: 'high-performance' });
renderer.setSize(innerWidth, innerHeight);
const applyPR = () => renderer.setPixelRatio(Math.min(devicePixelRatio, Q.pr) * S.rs / 100);
applyPR();
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 0.95;
renderer.shadowMap.enabled = true;
renderer.shadowMap.type = THREE.PCFSoftShadowMap;
renderer.autoClear = false;
document.body.prepend(renderer.domElement);

const scene = new THREE.Scene();
const FOG = new THREE.Color(0xaebfca);
scene.fog = new THREE.FogExp2(FOG, Q.fog);
const camera = new THREE.PerspectiveCamera(S.fov, innerWidth / innerHeight, 0.1, 1600);
camera.rotation.order = 'YXZ';
scene.add(camera);
const vmScene = new THREE.Scene();
const vmCam = new THREE.PerspectiveCamera(60, innerWidth / innerHeight, 0.01, 30);

const SUN_DIR = new V3(-0.55, 0.62, -0.56).normalize();
const sun = new THREE.DirectionalLight(0xfff0d8, 3.3);
sun.castShadow = true;
sun.shadow.mapSize.set(Q.shadow, Q.shadow);
Object.assign(sun.shadow.camera, { left: -Q.ext, right: Q.ext, top: Q.ext, bottom: -Q.ext, near: 1, far: 420 });
sun.shadow.camera.updateProjectionMatrix();
sun.shadow.bias = -0.0004;
sun.shadow.normalBias = 0.04;
scene.add(sun, sun.target);
const hemi = new THREE.HemisphereLight(0xcfe3ff, 0x3a4a2a, 0.35);
scene.add(hemi);
const flashLight = new THREE.PointLight(0xffb060, 0, 14, 2);
scene.add(flashLight);
const vmSun = new THREE.DirectionalLight(0xfff0d8, 2.6);
const vmHemi = new THREE.HemisphereLight(0xcfe3ff, 0x40382c, 0.5);
const vmFlash = new THREE.PointLight(0xffb060, 0, 3, 2);
vmFlash.position.set(0.1, -0.05, -0.9);
vmScene.add(vmSun, vmHemi, vmFlash);

addEventListener('resize', () => {
  renderer.setSize(innerWidth, innerHeight);
  camera.aspect = vmCam.aspect = innerWidth / innerHeight;
  camera.updateProjectionMatrix(); vmCam.updateProjectionMatrix();
});

// ------------------------------------------------------------------ audio (all synthesized)
const AC = new (window.AudioContext || window.webkitAudioContext)();
const master = AC.createGain(); master.gain.value = S.vol;
const comp = AC.createDynamicsCompressor(); comp.threshold.value = -14; comp.ratio.value = 6;
master.connect(comp); comp.connect(AC.destination);
const sfxBus = AC.createGain(); sfxBus.connect(master);
const ambBus = AC.createGain(); ambBus.gain.value = 0.0; ambBus.connect(master);
const reverb = AC.createConvolver();
{
  const len = AC.sampleRate * 2.6, b = AC.createBuffer(2, len, AC.sampleRate);
  for (let c = 0; c < 2; c++) { const d = b.getChannelData(c); for (let i = 0; i < len; i++) d[i] = (Math.random() * 2 - 1) * Math.pow(1 - i / len, 3.2) * (i < 900 ? i / 900 : 1); }
  reverb.buffer = b;
}
const revOut = AC.createGain(); revOut.gain.value = 0.5; reverb.connect(revOut); revOut.connect(master);
const NB = (() => { const b = AC.createBuffer(1, AC.sampleRate * 2, AC.sampleRate), d = b.getChannelData(0); for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1; return b; })();
function noise() { const s = AC.createBufferSource(); s.buffer = NB; s.loop = true; s.loopStart = Math.random(); return s; }
function envG(t, a, peak, dec) { const g = AC.createGain(); g.gain.setValueAtTime(0.0001, t); g.gain.linearRampToValueAtTime(peak, t + a); g.gain.exponentialRampToValueAtTime(0.0001, t + a + dec); return g; }
function filt(type, f, q = 0.7) { const b = AC.createBiquadFilter(); b.type = type; b.frequency.value = f; b.Q.value = q; return b; }
function panner(pos) {
  const p = AC.createPanner(); p.panningModel = 'equalpower'; p.distanceModel = 'inverse'; p.refDistance = 5; p.rolloffFactor = 1.1; p.maxDistance = 1000;
  if (p.positionX) { p.positionX.value = pos.x; p.positionY.value = pos.y; p.positionZ.value = pos.z; } else p.setPosition(pos.x, pos.y, pos.z);
  p.connect(sfxBus); return p;
}
function updateListener() {
  const L = AC.listener, f = new V3(0, 0, -1).applyQuaternion(camera.quaternion), u = new V3(0, 1, 0).applyQuaternion(camera.quaternion), p = camera.position;
  if (L.positionX) { L.positionX.value = p.x; L.positionY.value = p.y; L.positionZ.value = p.z; L.forwardX.value = f.x; L.forwardY.value = f.y; L.forwardZ.value = f.z; L.upX.value = u.x; L.upY.value = u.y; L.upZ.value = u.z; }
  else { L.setPosition(p.x, p.y, p.z); L.setOrientation(f.x, f.y, f.z, u.x, u.y, u.z); }
}
function gunshotSound(kind, pos) {
  if (AC.state !== 'running') return;
  const dist = pos ? pos.distanceTo(camera.position) : 0;
  const t = AC.currentTime + (pos ? Math.min(dist / 343, 1.2) : 0) + 0.005;
  const out = pos ? panner(pos) : sfxBus;
  const far = pos ? filt('lowpass', clamp(9000 - dist * 45, 700, 9000)) : null;
  const dest = far || out; if (far) far.connect(out);
  const loud = kind === 'pistol' ? 0.8 : 1;
  const n1 = noise(), b1 = filt('bandpass', kind === 'pistol' ? 2800 : 2000, 0.6), g1 = envG(t, 0.001, 1.1 * loud, 0.07);
  n1.connect(b1); b1.connect(g1); g1.connect(dest);
  const n2 = noise(), l2 = filt('lowpass', 3500), g2 = envG(t, 0.002, 0.9 * loud, kind === 'pistol' ? 0.22 : 0.32);
  l2.frequency.setValueAtTime(4200, t); l2.frequency.exponentialRampToValueAtTime(380, t + 0.3);
  n2.connect(l2); l2.connect(g2); g2.connect(dest);
  const o = AC.createOscillator(); o.type = 'sine'; o.frequency.setValueAtTime(kind === 'pistol' ? 150 : 115, t); o.frequency.exponentialRampToValueAtTime(42, t + 0.14);
  const g3 = envG(t, 0.002, 1.3 * loud, 0.2); o.connect(g3); g3.connect(dest);
  const send = AC.createGain(); send.gain.value = pos ? 0.35 + Math.min(dist / 200, 0.6) : 0.28; g2.connect(send); g1.connect(send); send.connect(reverb);
  for (const s of [n1, n2, o]) { s.start(t); s.stop(t + 0.6); }
}
function blip(freq, dur, type = 'square', vol = 0.15, t0 = 0, dest = sfxBus) {
  if (AC.state !== 'running') return;
  const t = AC.currentTime + t0, o = AC.createOscillator(), g = envG(t, 0.002, vol, dur);
  o.type = type; o.frequency.setValueAtTime(freq, t); o.connect(g); g.connect(dest); o.start(t); o.stop(t + dur + 0.05);
}
function click(vol = 0.25, f = 3200, t0 = 0) {
  if (AC.state !== 'running') return;
  const t = AC.currentTime + t0, n = noise(), b = filt('bandpass', f, 2), g = envG(t, 0.001, vol, 0.03);
  n.connect(b); b.connect(g); g.connect(sfxBus); n.start(t); n.stop(t + 0.08);
}
function footstep(surface, vol = 0.22, pos = null) {
  if (AC.state !== 'running') return;
  const t = AC.currentTime, out = pos ? panner(pos) : sfxBus;
  const n = noise(), f = surface === 'sand' ? filt('lowpass', 700) : surface === 'grass' ? filt('bandpass', 2400, 0.5) : surface === 'wood' ? filt('bandpass', 500, 1.2) : filt('bandpass', 1300, 0.8);
  const g = envG(t, 0.006, vol * (surface === 'grass' ? 0.6 : 1), surface === 'grass' ? 0.14 : 0.07);
  n.connect(f); f.connect(g); g.connect(out); n.start(t); n.stop(t + 0.25);
  if (surface === 'wood' || surface === 'dirt') { const o = AC.createOscillator(); o.frequency.value = 85; const g2 = envG(t, 0.002, vol * 0.5, 0.06); o.connect(g2); g2.connect(out); o.start(t); o.stop(t + 0.12); }
}
function whiz() {
  if (AC.state !== 'running') return;
  const t = AC.currentTime, n = noise(), b = filt('bandpass', 1800, 4), g = envG(t, 0.04, 0.35, 0.12);
  b.frequency.setValueAtTime(3200, t); b.frequency.exponentialRampToValueAtTime(900, t + 0.16);
  const p = AC.createStereoPanner ? AC.createStereoPanner() : null;
  n.connect(b); b.connect(g); if (p) { p.pan.value = rand(-0.8, 0.8); g.connect(p); p.connect(sfxBus); } else g.connect(sfxBus);
  n.start(t); n.stop(t + 0.3);
}
function impactSound(kind, pos) {
  if (AC.state !== 'running') return;
  const t = AC.currentTime, out = panner(pos);
  if (kind === 'metal') { blip(rand(1800, 2600), 0.12, 'triangle', 0.08, 0, out); }
  const n = noise(), f = filt(kind === 'water' ? 'lowpass' : 'bandpass', kind === 'water' ? 900 : kind === 'wood' ? 700 : 1500, 1), g = envG(t, 0.002, 0.35, kind === 'water' ? 0.25 : 0.06);
  n.connect(f); f.connect(g); g.connect(out); n.start(t); n.stop(t + 0.4);
}
let siren = null;
function sirenOn(pos) {
  if (siren || AC.state !== 'running') return;
  const o = AC.createOscillator(), o2 = AC.createOscillator(), lfo = AC.createOscillator(), lg = AC.createGain(), f = filt('lowpass', 2200), g = AC.createGain();
  o.type = 'sawtooth'; o2.type = 'square'; o.frequency.value = 720; o2.frequency.value = 723; lfo.frequency.value = 0.45; lg.gain.value = 260;
  lfo.connect(lg); lg.connect(o.frequency); lg.connect(o2.frequency);
  const p = panner(pos); p.refDistance = 25; p.rolloffFactor = 0.6;
  g.gain.value = 0.18; o.connect(f); o2.connect(f); f.connect(g); g.connect(p);
  const send = AC.createGain(); send.gain.value = 0.25; g.connect(send); send.connect(reverb);
  o.start(); o2.start(); lfo.start(); siren = { stop: () => { g.gain.setTargetAtTime(0, AC.currentTime, 0.3); setTimeout(() => { o.stop(); o2.stop(); lfo.stop(); }, 1500); } };
}
function sirenOff() { if (siren) { siren.stop(); siren = null; } }
function fanfare() { [[392, 0], [494, 0.16], [587, 0.32], [784, 0.5], [587, 0.78], [784, 0.94]].forEach(([f, t]) => { blip(f, 0.35, 'sawtooth', 0.07, t); blip(f * 2, 0.3, 'triangle', 0.05, t); }); }

// ambience: surf, wind, insects, birds
let ambStarted = false;
function startAmbience() {
  if (ambStarted || AC.state !== 'running') return; ambStarted = true;
  const surf = noise(), sf = filt('lowpass', 420), sg = AC.createGain(); sg.gain.value = 0.25;
  const lfo = AC.createOscillator(), lg = AC.createGain(); lfo.frequency.value = 0.09; lg.gain.value = 0.18; lfo.connect(lg); lg.connect(sg.gain);
  surf.connect(sf); sf.connect(sg); sg.connect(ambBus); surf.start(); lfo.start();
  amb.surf = sg;
  const wind = noise(), wf = filt('bandpass', 380, 0.4), wg = AC.createGain(); wg.gain.value = 0.12;
  const l2 = AC.createOscillator(), l2g = AC.createGain(); l2.frequency.value = 0.05; l2g.gain.value = 0.08; l2.connect(l2g); l2g.connect(wg.gain);
  wind.connect(wf); wf.connect(wg); wg.connect(ambBus); wind.start(); l2.start();
  const ins = noise(), inf = filt('bandpass', 5200, 6), ig = AC.createGain(); ig.gain.value = 0.0;
  const l3 = AC.createOscillator(), l3g = AC.createGain(); l3.frequency.value = 23; l3g.gain.value = 0.025; l3.connect(l3g); l3g.connect(ig.gain);
  ins.connect(inf); inf.connect(ig); ig.connect(ambBus); ins.start(); l3.start();
  amb.insects = ig;
  const bird = () => {
    if (mode === 'play' || mode === 'menu' || mode === 'explore') {
      const t = AC.currentTime, base = rand(1800, 3600), n = (Math.random() * 4 | 0) + 2, p = AC.createStereoPanner ? AC.createStereoPanner() : null;
      if (p) { p.pan.value = rand(-1, 1); p.connect(ambBus); }
      for (let i = 0; i < n; i++) {
        const o = AC.createOscillator(), g = envG(t + i * 0.13, 0.01, 0.05, 0.09); o.type = 'sine';
        o.frequency.setValueAtTime(base * rand(0.9, 1.1), t + i * 0.13); o.frequency.exponentialRampToValueAtTime(base * rand(1.2, 1.6), t + i * 0.13 + 0.08);
        o.connect(g); g.connect(p || ambBus); o.start(t + i * 0.13); o.stop(t + i * 0.13 + 0.15);
      }
    }
    setTimeout(bird, rand(1500, 6000));
  };
  bird();
}
const amb = {};

// speech barks (optional)
const BARK = {
  spot: [['¡Contacto!', 'Contact!'], ['¡Allí está!', 'There he is!'], ['¡Intruso!', 'Intruder!'], ['¡Rebelde a la vista!', 'Rebel spotted!']],
  sus: [['¿Qué fue eso?', 'What was that?'], ['¿Hay alguien ahí?', 'Is someone there?'], ['Voy a revisar.', "I'll check it out."]],
  calm: [['Debe haber sido el viento.', 'Must have been the wind.'], ['Nada. Vuelvo a mi puesto.', 'Nothing. Back to my post.']],
  alarm: [['¡Activen la alarma!', 'Sound the alarm!'], ['¡Voy a la alarma!', 'Going for the alarm!']],
  down: [['¡Hombre caído!', 'Man down!'], ['¡Le dieron a Ramírez!', 'They got Ramírez!'], ['¡Perdimos a uno!', "We lost one!"]],
  search: [['Se esconde por aquí...', "He's hiding around here..."], ['Sal, rebelde.', 'Come out, rebel.'], ['Revisen los arbustos.', 'Check the bushes.']],
  hit: [['¡Ah! ¡Me dieron!', "Agh! I'm hit!"], ['¡Estoy herido!', "I'm wounded!"]],
  body: [['¿Qué...? ¡Un cuerpo!', 'What...? A body!']],
};
let lastBarkT = 0;
function bark(e, kind) {
  if (now - lastBarkT < 1.4 || now - e.barkT < 4) return;
  const d = e.pos.distanceTo(P.pos); if (d > 70) return;
  lastBarkT = now; e.barkT = now;
  const [es, en] = pick(BARK[kind]);
  const div = document.createElement('div');
  div.innerHTML = `<b>Soldado:</b> ${es} <i>(${en})</i>`;
  $('subs').appendChild(div);
  setTimeout(() => { div.style.opacity = 0; setTimeout(() => div.remove(), 600); }, 2600);
  while ($('subs').children.length > 3) $('subs').firstChild.remove();
  if (S.voice && 'speechSynthesis' in window && S.vol > 0) {
    try { const u = new SpeechSynthesisUtterance(es); u.lang = 'es-ES'; u.rate = 1.15; u.pitch = e.voicePitch; u.volume = clamp(S.vol * (1 - d / 80), 0.05, 1); speechSynthesis.speak(u); } catch (err) {}
  }
}

// ------------------------------------------------------------------ loading
const loadTips = [
  'Crouch in bushes to stay hidden. Soldiers spot you much more slowly there.',
  "Watch the meters above soldiers' heads. White is curious, yellow is searching, red means they've seen you.",
  'Cut the alarm wires first. If it goes off, more troops pour out of the barracks.',
  'Headshots kill instantly. Take your time and aim down the sights.',
  "Gunshots carry. Every soldier nearby hears your first shot, so make it count.",
  'Soldiers drop ammo when they die. Walk over it to pick it up.',
];
$('loadTip').textContent = pick(loadTips);
const manager = new THREE.LoadingManager();
let loadedN = 0;
const TOTAL_FILES = 23;
manager.onProgress = () => { loadedN++; const p = Math.min(100, Math.round(loadedN / TOTAL_FILES * 100)); $('loadBar').style.width = p + '%'; $('loadPct').textContent = 'LOADING ' + p + '%'; };
const gltfL = new GLTFLoader(manager);
const texL = new THREE.TextureLoader(manager);
const A = 'assets/';
const loadG = (f) => gltfL.loadAsync(A + 'models/' + f);
const loadT = (f, srgb = true) => new Promise((res, rej) => texL.load(A + 'tex/' + f, (t) => { t.wrapS = t.wrapT = THREE.RepeatWrapping; t.colorSpace = srgb ? THREE.SRGBColorSpace : THREE.NoColorSpace; t.anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy()); res(t); }, undefined, rej));
const loadBin = (f) => fetch(A + f).then((r) => { if (!r.ok) throw new Error(f); manager.onProgress(); return r.arrayBuffer(); });

let G;
try {
  const [meta, hbuf, sbuf, island, outpostG, vegG, natureG, propsG, soldierG, animsG, wRifleG, fpRifleG, fpPistolG, sky,
    tSand, tGrass, tRock, tDirt, nSand, nGrass, nRock, nDirt, tWater, tGrassCard] = await Promise.all([
    fetch(A + 'island.json').then((r) => r.json()), loadBin('island_h.bin'), loadBin('island_splat.bin'),
    loadG('island.glb'), loadG('outpost.glb'), loadG('veg.glb'), loadG('nature.glb'), loadG('props.glb'),
    loadG('soldier.glb'), loadG('anims.glb'), loadG('w_rifle.glb'), loadG('fp_rifle.glb'), loadG('fp_pistol.glb'),
    new RGBELoader(manager).loadAsync(A + 'tex/sky_1k.hdr'),
    loadT('coast_sand_01_diff.jpg'), loadT('forrest_ground_01_diff.jpg'), loadT('rock_face_03_diff.jpg'), loadT('brown_mud_leaves_01_diff.jpg'),
    loadT('coast_sand_01_nor.jpg', false), loadT('forrest_ground_01_nor.jpg', false), loadT('rock_face_03_nor.jpg', false), loadT('brown_mud_leaves_01_nor.jpg', false),
    loadT('waternormals.jpg', false), loadT('grasscard.png'),
  ]);
  G = { meta, H: new Float32Array(hbuf), SP: new Uint8Array(sbuf), island, outpostG, vegG, natureG, propsG, soldierG, animsG, wRifleG, fpRifleG, fpPistolG, sky,
    tex: { tSand, tGrass, tRock, tDirt, nSand, nGrass, nRock, nDirt, tWater, tGrassCard } };
} catch (err) {
  $('loadTip').textContent = 'Could not load the game files. Check your connection and reload the page.';
  $('loadPct').textContent = 'ERROR';
  throw err;
}

// ------------------------------------------------------------------ sky + environment
const pmrem = new THREE.PMREMGenerator(renderer);
G.sky.mapping = THREE.EquirectangularReflectionMapping;
const envTex = pmrem.fromEquirectangular(G.sky).texture;
scene.background = G.sky;
scene.backgroundIntensity = 1.0;
scene.environment = envTex;
scene.environmentIntensity = 0.55;
vmScene.environment = envTex;
vmScene.environmentIntensity = 0.6;

// ------------------------------------------------------------------ heightmap
const M = G.meta, N = M.N, SZ = M.size, HALF = SZ / 2, CELL = SZ / (N - 1);
function heightAt(x, z) {
  const u = (x + HALF) / CELL, v = (z + HALF) / CELL;
  if (u < 0 || v < 0 || u >= N - 1 || v >= N - 1) return -12;
  const i = u | 0, j = v | 0, fu = u - i, fv = v - j, H = G.H, k = j * N + i;
  return (H[k] * (1 - fu) + H[k + 1] * fu) * (1 - fv) + (H[k + N] * (1 - fu) + H[k + N + 1] * fu) * fv;
}
function splatAt(x, z) {
  const i = clamp(Math.round((x + HALF) / CELL), 0, N - 1), j = clamp(Math.round((z + HALF) / CELL), 0, N - 1), k = (j * N + i) * 4, s = G.SP;
  return [s[k] / 255, s[k + 1] / 255, s[k + 2] / 255, s[k + 3] / 255];
}
function surfaceAt(x, z) { const s = splatAt(x, z); const m = Math.max(...s); return m === s[0] ? 'sand' : m === s[1] ? 'grass' : m === s[2] ? 'rock' : 'dirt'; }
const ROAD = M.road;
function roadDist(x, z) {
  let best = 1e9;
  for (let i = 0; i < ROAD.length - 1; i++) {
    const [ax, az] = ROAD[i], [bx, bz] = ROAD[i + 1], dx = bx - ax, dz = bz - az;
    const t = clamp(((x - ax) * dx + (z - az) * dz) / (dx * dx + dz * dz), 0, 1);
    const ex = ax + dx * t - x, ez = az + dz * t - z; best = Math.min(best, ex * ex + ez * ez);
  }
  return Math.sqrt(best);
}

// ------------------------------------------------------------------ terrain
const windU = { value: 0 };
{
  let terrain = null;
  G.island.scene.traverse((o) => { if (o.isMesh) terrain = o; });
  const t = G.tex;
  const mat = new THREE.MeshStandardMaterial({ roughness: 0.92, metalness: 0 });
  mat.onBeforeCompile = (sh) => {
    Object.assign(sh.uniforms, { tS: { value: t.tSand }, tG: { value: t.tGrass }, tR: { value: t.tRock }, tD: { value: t.tDirt }, nS: { value: t.nSand }, nG: { value: t.nGrass }, nR: { value: t.nRock }, nD: { value: t.nDirt } });
    sh.vertexShader = sh.vertexShader
      .replace('#include <common>', '#include <common>\nattribute vec4 color;\nvarying vec4 vSplat;\nvarying vec3 vWPos;\nvarying vec3 vWNor;')
      .replace('#include <begin_vertex>', '#include <begin_vertex>\nvSplat = color;\nvWPos = (modelMatrix * vec4(position, 1.0)).xyz;\nvWNor = normalize(mat3(modelMatrix) * normal);');
    sh.fragmentShader = sh.fragmentShader
      .replace('#include <common>', `#include <common>
uniform sampler2D tS, tG, tR, tD, nS, nG, nR, nD;
varying vec4 vSplat; varying vec3 vWPos; varying vec3 vWNor;
vec4 sw(vec4 w, vec4 hgt){ w = max(w + hgt * 0.35 - 0.15, 0.0); w = pow(w, vec4(3.0)); return w / (w.x + w.y + w.z + w.w + 1e-5); }
vec3 sC(vec2 uv, vec4 w){ return texture2D(tS, uv).rgb * w.x * vec3(1.05, 0.98, 0.88) + texture2D(tG, uv).rgb * w.y * vec3(0.78, 1.0, 0.55) + texture2D(tR, uv * 0.6).rgb * w.z * vec3(0.9, 0.88, 0.85) + texture2D(tD, uv).rgb * w.w; }
vec3 sN(vec2 uv, vec4 w){ return texture2D(nS, uv).rgb * w.x + texture2D(nG, uv).rgb * w.y + texture2D(nR, uv * 0.6).rgb * w.z + texture2D(nD, uv).rgb * w.w; }`)
      .replace('#include <map_fragment>', `
vec2 tuv = vWPos.xz / 3.5;
vec2 tuv2 = vWPos.xz / 19.0 + 0.37;
vec3 hc = sC(tuv, vSplat);
vec4 W = sw(vSplat, vec4(dot(hc, vec3(.33)))) ;
vec3 c1 = sC(tuv, W);
vec3 c2 = sC(tuv2, W);
float camD = length(vWPos - cameraPosition);
vec3 tcol = mix(c1, c1 * 0.55 + c2 * 0.45, clamp(camD / 90.0, 0.25, 0.75));
float macro = texture2D(tR, vWPos.xz / 173.0).r;
tcol *= 0.78 + macro * 0.5;
diffuseColor.rgb *= tcol;`)
      .replace('#include <normal_fragment_maps>', `
vec3 tn = sN(tuv, W) * 2.0 - 1.0;
tn.xy *= 0.9;
vec3 Nw = normalize(vWNor);
vec3 Tw = normalize(vec3(1.0, 0.0, 0.0) - Nw * Nw.x);
vec3 Bw = cross(Tw, Nw);
vec3 pw = normalize(Tw * tn.x - Bw * tn.y + Nw * tn.z);
normal = normalize((viewMatrix * vec4(pw, 0.0)).xyz);`);
  };
  terrain.material = mat;
  terrain.receiveShadow = true;
  terrain.castShadow = true;
  scene.add(G.island.scene);
}

// ------------------------------------------------------------------ water
let water, waterStd;
if (Q.water) {
  water = new Water(new THREE.PlaneGeometry(5000, 5000), {
    textureWidth: 512, textureHeight: 512, waterNormals: G.tex.tWater, sunDirection: SUN_DIR.clone(), sunColor: 0xfff2dd,
    waterColor: 0x0b4a5a, distortionScale: 2.2, fog: true, alpha: 0.92,
  });
  water.material.transparent = true;
  water.material.uniforms.size.value = 3.5;
  water.rotation.x = -Math.PI / 2;
  scene.add(water);
} else {
  const wn = G.tex.tWater; wn.repeat.set(220, 220);
  waterStd = new THREE.Mesh(new THREE.PlaneGeometry(5000, 5000), new THREE.MeshStandardMaterial({
    color: 0x0f5566, roughness: 0.06, metalness: 0.2, normalMap: wn, normalScale: new THREE.Vector2(0.35, 0.35), transparent: true, opacity: 0.86, envMapIntensity: 1.2,
  }));
  waterStd.rotation.x = -Math.PI / 2;
  scene.add(waterStd);
}

// ------------------------------------------------------------------ colliders + spatial grid
const boxes = [];          // { min, max } world AABBs
const circles = [];        // { x, z, r, y0, y1 }
const bushes = [];         // { x, z, r }
const GRID = 10, grid = new Map(), bushGrid = new Map();
const gkey = (i, j) => i * 4096 + j;
function gridAdd(map, item, x, z, r) {
  for (let i = Math.floor((x - r) / GRID); i <= Math.floor((x + r) / GRID); i++)
    for (let j = Math.floor((z - r) / GRID); j <= Math.floor((z + r) / GRID); j++) {
      const k = gkey(i, j); let a = map.get(k); if (!a) map.set(k, a = []); a.push(item);
    }
}
function gridQuery(map, x, z, r, out = []) {
  out.length = 0;
  for (let i = Math.floor((x - r) / GRID); i <= Math.floor((x + r) / GRID); i++)
    for (let j = Math.floor((z - r) / GRID); j <= Math.floor((z + r) / GRID); j++) {
      const a = map.get(gkey(i, j)); if (a) for (const it of a) if (!out.includes(it)) out.push(it);
    }
  return out;
}
function addBox(b) { const it = { min: b.min.clone(), max: b.max.clone(), box: true }; boxes.push(it); const cx = (it.min.x + it.max.x) / 2, cz = (it.min.z + it.max.z) / 2; gridAdd(grid, it, cx, cz, Math.max(it.max.x - it.min.x, it.max.z - it.min.z) / 2 + 1); return it; }
function addCircle(x, z, r, y0, y1) { const it = { x, z, r, y0, y1 }; circles.push(it); gridAdd(grid, it, x, z, r + 1); return it; }

const STEP = 0.55;
function groundAt(x, z, feetY, r = 0.25) {
  let g = heightAt(x, z);
  const near = gridQuery(grid, x, z, r + 1, _q1);
  for (const b of near) if (b.box && x > b.min.x - r && x < b.max.x + r && z > b.min.z - r && z < b.max.z + r && b.max.y <= feetY + STEP && b.max.y > g) g = b.max.y;
  return g;
}
const _q1 = [], _q2 = [];
function resolveCollisions(pos, r, height) {
  const near = gridQuery(grid, pos.x, pos.z, r + 1, _q2);
  for (let pass = 0; pass < 2; pass++) for (const c of near) {
    if (c.box) {
      if (c.max.y <= pos.y + STEP || c.min.y >= pos.y + height) continue;
      const ex = pos.x < c.min.x - r || pos.x > c.max.x + r || pos.z < c.min.z - r || pos.z > c.max.z + r; if (ex) continue;
      const dl = pos.x - (c.min.x - r), dr = (c.max.x + r) - pos.x, db = pos.z - (c.min.z - r), df = (c.max.z + r) - pos.z;
      const m = Math.min(dl, dr, db, df);
      if (m === dl) pos.x = c.min.x - r; else if (m === dr) pos.x = c.max.x + r; else if (m === db) pos.z = c.min.z - r; else pos.z = c.max.z + r;
    } else {
      if (pos.y > c.y1 || pos.y + height < c.y0) continue;
      const dx = pos.x - c.x, dz = pos.z - c.z, d2 = dx * dx + dz * dz, rr = c.r + r;
      if (d2 < rr * rr && d2 > 1e-6) { const d = Math.sqrt(d2); pos.x = c.x + dx / d * rr; pos.z = c.z + dz / d * rr; }
    }
  }
}

// ------------------------------------------------------------------ raycasting
function rayTerrain(o, d, max) {
  if (o.y < heightAt(o.x, o.z)) return 0;
  let t = 0, step = 0.6;
  while (t < max) {
    const nt = Math.min(t + step, max), py = o.y + d.y * nt;
    if (py < heightAt(o.x + d.x * nt, o.z + d.z * nt)) {
      let a = t, b = nt;
      for (let i = 0; i < 8; i++) { const m = (a + b) / 2; if (o.y + d.y * m < heightAt(o.x + d.x * m, o.z + d.z * m)) b = m; else a = m; }
      return b;
    }
    t = nt; step = t < 30 ? 0.6 : t < 120 ? 1.5 : 3;
    if (py > 90 && d.y > 0) return Infinity;
  }
  return Infinity;
}
function rayBox(o, d, b, max) {
  let tmin = 0, tmax = max;
  for (const ax of ['x', 'y', 'z']) {
    if (Math.abs(d[ax]) < 1e-9) { if (o[ax] < b.min[ax] || o[ax] > b.max[ax]) return Infinity; }
    else {
      let t1 = (b.min[ax] - o[ax]) / d[ax], t2 = (b.max[ax] - o[ax]) / d[ax];
      if (t1 > t2) { const s = t1; t1 = t2; t2 = s; }
      if (t1 > tmin) tmin = t1; if (t2 < tmax) tmax = t2; if (tmin > tmax) return Infinity;
    }
  }
  return tmin;
}
function rayCircle(o, d, c, max) {
  const dxz = Math.hypot(d.x, d.z); if (dxz < 1e-6) return Infinity;
  const ox = o.x - c.x, oz = o.z - c.z, a = d.x * d.x + d.z * d.z, b = 2 * (ox * d.x + oz * d.z), cc = ox * ox + oz * oz - c.r * c.r;
  const disc = b * b - 4 * a * cc; if (disc < 0) return Infinity;
  const t = (-b - Math.sqrt(disc)) / (2 * a); if (t < 0 || t > max) return Infinity;
  const y = o.y + d.y * t; return (y >= c.y0 && y <= c.y1) ? t : Infinity;
}
// closest approach between the ray and segment a-b; returns t along ray or Infinity
const _w = new V3(), _u = new V3();
function rayCapsule(o, d, a, b, r, max) {
  _u.subVectors(b, a); _w.subVectors(o, a);
  const A_ = d.dot(d), B_ = d.dot(_u), C_ = _u.dot(_u), D_ = d.dot(_w), E_ = _u.dot(_w), den = A_ * C_ - B_ * B_;
  let sc, tc;
  if (den < 1e-8) { sc = 0; tc = E_ / C_; } else { sc = (B_ * E_ - C_ * D_) / den; tc = (A_ * E_ - B_ * D_) / den; }
  tc = clamp(tc, 0, 1); sc = (B_ * tc - D_) / A_;
  if (sc < 0 || sc > max) return Infinity;
  const px = o.x + d.x * sc - (a.x + _u.x * tc), py = o.y + d.y * sc - (a.y + _u.y * tc), pz = o.z + d.z * sc - (a.z + _u.z * tc);
  const dist2 = px * px + py * py + pz * pz; if (dist2 > r * r) return Infinity;
  return Math.max(0, sc - Math.sqrt(r * r - dist2));
}
// world raycast: terrain, water, boxes, trunks, and (optionally) soldiers
function raycast(o, d, max, withEnemies, ignore) {
  const hit = { t: max, type: null, enemy: null, part: null };
  const tt = rayTerrain(o, d, max); if (tt < hit.t) { hit.t = tt; hit.type = 'terrain'; }
  if (d.y < 0 && o.y > 0) { const tw = -o.y / d.y; if (tw < hit.t) { hit.t = tw; hit.type = 'water'; } }
  for (const b of boxes) { const t = rayBox(o, d, b, hit.t); if (t < hit.t) { hit.t = t; hit.type = 'box'; } }
  for (const c of circles) {
    const ex = c.x - o.x, ez = c.z - o.z, proj = ex * d.x + ez * d.z; if (proj < -c.r || proj > hit.t + c.r) continue;
    const t = rayCircle(o, d, c, hit.t); if (t < hit.t) { hit.t = t; hit.type = 'tree'; }
  }
  if (withEnemies) for (const e of enemies) {
    if (!e.alive || e === ignore) continue;
    const ex = e.pos.x - o.x, ez = e.pos.z - o.z, proj = ex * d.x + ez * d.z; if (proj < -2 || proj > hit.t + 2) continue;
    const hb = e.hb;
    const th = rayCapsule(o, d, hb.neck, hb.headTop, 0.13, hit.t); if (th < hit.t) { hit.t = th; hit.type = 'enemy'; hit.enemy = e; hit.part = 'head'; }
    const tb = rayCapsule(o, d, hb.pelvis, hb.neck, 0.23, hit.t); if (tb < hit.t) { hit.t = tb; hit.type = 'enemy'; hit.enemy = e; hit.part = 'body'; }
    const tl = rayCapsule(o, d, hb.thighL, hb.footL, 0.11, hit.t); if (tl < hit.t) { hit.t = tl; hit.type = 'enemy'; hit.enemy = e; hit.part = 'leg'; }
    const tr = rayCapsule(o, d, hb.thighR, hb.footR, 0.11, hit.t); if (tr < hit.t) { hit.t = tr; hit.type = 'enemy'; hit.enemy = e; hit.part = 'leg'; }
  }
  hit.point = o.clone().addScaledVector(d, hit.t);
  return hit;
}
const _ld = new V3();
function lineOfSight(a, b) {
  _ld.subVectors(b, a); const len = _ld.length(); _ld.divideScalar(len);
  if (rayTerrain(a, _ld, len) < len - 0.3) return false;
  for (const bx of boxes) if (rayBox(a, _ld, bx, len) < len - 0.3) return false;
  const near = []; for (const c of circles) { const ex = c.x - a.x, ez = c.z - a.z, proj = ex * _ld.x + ez * _ld.z; if (proj < -1 || proj > len + 1) continue; if (rayCircle(a, _ld, c, len) < len - 0.3) return false; }
  return true;
}

// ------------------------------------------------------------------ materials helpers
function foliage(mat, sway = 1) {
  mat.alphaTest = 0.45; mat.transparent = false; mat.side = THREE.DoubleSide; mat.depthWrite = true;
  if (mat.map) mat.map.anisotropy = 4;
  mat.onBeforeCompile = (sh) => {
    sh.uniforms.uWind = windU;
    sh.fragmentShader = sh.fragmentShader.replace('#include <normal_fragment_begin>', '#include <normal_fragment_begin>\n#ifdef DOUBLE_SIDED\nnormal *= faceDirection;\n#endif');
    sh.vertexShader = sh.vertexShader.replace('#include <common>', '#include <common>\nuniform float uWind;')
      .replace('#include <begin_vertex>', `#include <begin_vertex>
float hh = max(position.y - 1.0, 0.0);
#ifdef USE_INSTANCING
vec3 ip = vec3(instanceMatrix[3][0], instanceMatrix[3][1], instanceMatrix[3][2]);
#else
vec3 ip = vec3(0.0);
#endif
float ph = ip.x * 0.11 + ip.z * 0.07;
transformed.x += (sin(uWind * 1.3 + ph) * 0.6 + sin(uWind * 3.1 + ph * 2.0 + position.x) * 0.25) * hh * 0.018 * ${sway.toFixed(2)};
transformed.z += (cos(uWind * 1.1 + ph) * 0.5 + sin(uWind * 2.7 + position.z) * 0.2) * hh * 0.014 * ${sway.toFixed(2)};`);
  };
  mat.customProgramCacheKey = () => 'foliage' + sway;
}
function extractParts(root, name) {
  const node = root.getObjectByName(name); root.updateMatrixWorld(true);
  const parts = [];
  node.traverse((m) => { if (m.isMesh) parts.push({ geo: m.geometry.clone().applyMatrix4(m.matrixWorld), mat: m.material }); });
  return parts;
}
function recenter(parts, sink = 0) {
  const b = new THREE.Box3(); for (const p of parts) { p.geo.computeBoundingBox(); b.union(p.geo.boundingBox); }
  const c = b.getCenter(new V3()), sz = b.getSize(new V3());
  for (const p of parts) p.geo.translate(-c.x, -b.min.y - sz.y * sink, -c.z);
  return sz;
}
function radialNormals(geo, lift = 0.6) {
  geo.computeBoundingBox(); const c = geo.boundingBox.getCenter(new V3()); c.y -= lift;
  const p = geo.attributes.position, n = geo.attributes.normal, v = new V3();
  for (let i = 0; i < p.count; i++) { v.fromBufferAttribute(p, i).sub(c).normalize(); v.y = Math.abs(v.y) * 0.7 + 0.3; v.normalize(); n.setXYZ(i, v.x, v.y, v.z); }
  n.needsUpdate = true;
}

// ------------------------------------------------------------------ vegetation (instanced, chunked)
const KINDS = {};
function defKind(name, parts, opts) { KINDS[name] = Object.assign({ parts, list: [], shadow: true, far: Q.far[0] }, opts); }
{
  const vs = G.vegG.scene;
  for (const nm of ['palm_a', 'palm_b', 'palm_c']) {
    const parts = extractParts(vs, nm);
    for (const p of parts) if (p.mat.map && /frond/i.test(p.mat.name)) { foliage(p.mat, 1.4); p.mat.color.setRGB(0.85, 0.9, 0.75); radialNormals(p.geo, 1.2); }
    defKind(nm, parts, { far: Q.far[0] });
  }
  for (const nm of ['jtree_a', 'jtree_b']) {
    const parts = extractParts(vs, nm);
    for (const p of parts) if (p.mat.map && /lea/i.test(p.mat.name)) { foliage(p.mat, 0.8); p.mat.color.setRGB(0.75, 0.85, 0.65); radialNormals(p.geo, 1.5); }
    defKind(nm, parts, { far: Q.far[0] });
  }
  const bush = extractParts(vs, 'bush'); for (const p of bush) { if (p.mat.map) foliage(p.mat, 0.6); radialNormals(p.geo, 0.8); }
  defKind('bush', bush, { far: Q.far[1], shadow: QUAL !== 'low' });
  const ns = G.natureG.scene;
  const boulder = extractParts(ns, 'boulder'); const bsz = recenter(boulder, 0.18);
  defKind('boulder', boulder, { far: Q.far[0], size: Math.max(bsz.x, bsz.z) });
  const rock = extractParts(ns, 'rock_s'); const rsz = recenter(rock, 0.15);
  defKind('rock_s', rock, { far: Q.far[1], shadow: false, size: Math.max(rsz.x, rsz.z) });
  const fern = extractParts(ns, 'fern'); recenter(fern); for (const p of fern) { foliage(p.mat, 0.5); }
  defKind('fern', fern, { far: Q.far[2], shadow: false });
  const shrubs = extractParts(ns, 'shrubs'); recenter(shrubs); for (const p of shrubs) { foliage(p.mat, 0.4); }
  defKind('shrubs', shrubs, { far: Q.far[1], shadow: QUAL === 'high' });
  // grass tufts: three crossed cards
  const g = new THREE.BufferGeometry(), pos = [], uv = [], nor = [], idx = [];
  for (let k = 0; k < 3; k++) {
    const a = k * Math.PI / 3, cx = Math.cos(a) * 0.55, cz = Math.sin(a) * 0.55, b = pos.length / 3;
    pos.push(-cx, 0, -cz, cx, 0, cz, cx, 0.75, cz, -cx, 0.75, -cz); uv.push(0, 0, 1, 0, 1, 1, 0, 1);
    for (let i = 0; i < 4; i++) nor.push(0, 1, 0);
    idx.push(b, b + 1, b + 2, b, b + 2, b + 3);
  }
  g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3)); g.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2)); g.setAttribute('normal', new THREE.Float32BufferAttribute(nor, 3)); g.setIndex(idx);
  const gm = new THREE.MeshStandardMaterial({ map: G.tex.tGrassCard, roughness: 0.9, color: 0xb8c89a }); foliage(gm, 1.0);
  defKind('grass', [{ geo: g, mat: gm }], { far: Q.far[3], shadow: false });
}
const OX = M.outpost[0], OY = M.outpost[1], OZ = M.outpost[2];
function placeVegetation() {
  let seed = 1337; const rnd = () => { seed = (seed * 16807) % 2147483647; return (seed - 1) / 2147483646; };
  const tryN = (n, fn) => { for (let i = 0; i < n; i++) { const x = (rnd() - 0.5) * 860, z = (rnd() - 0.5) * 860; fn(x, z, heightAt(x, z), splatAt(x, z), Math.hypot(x - OX, z - OZ), rnd); } };
  const add = (k, x, z, y, s, rot) => KINDS[k].list.push([x, y, z, rot, s]);
  const slope = (x, z) => Math.hypot(heightAt(x + 1, z) - heightAt(x - 1, z), heightAt(x, z + 1) - heightAt(x, z - 1)) / 2;
  const D = Q.dens;
  tryN(5200 * D, (x, z, h, s, d, r) => {
    if (h < 0.7 || h > 16 || s[2] > 0.4 || d < 36 || slope(x, z) > 0.6) return;
    const p = s[0] > 0.25 ? 0.55 : h < 9 ? 0.18 : 0.06; if (r() > p) return;
    if (roadDist(x, z) < 5) return;
    const sc = rand(0.8, 1.25), y = heightAt(x, z) - 0.15; add(pick(['palm_a', 'palm_b', 'palm_c']), x, z, y, sc, r() * 6.28);
    addCircle(x, z, 0.3 * sc, y, y + 9);
  });
  tryN(3200 * D, (x, z, h, s, d, r) => {
    if (h < 5 || s[1] < 0.5 || s[2] > 0.3 || d < 42 || slope(x, z) > 0.55 || r() > 0.65 || roadDist(x, z) < 6) return;
    const sc = rand(0.9, 1.4), y = heightAt(x, z) - 0.2; add(r() < 0.5 ? 'jtree_a' : 'jtree_b', x, z, y, sc, r() * 6.28);
    addCircle(x, z, 0.38 * sc, y, y + 6);
  });
  tryN(4200 * D, (x, z, h, s, d, r) => {
    if (h < 1.6 || s[1] < 0.4 || d < 26 || roadDist(x, z) < 3) return;
    const sc = rand(0.8, 1.6); add('bush', x, z, heightAt(x, z) - 0.1, sc, r() * 6.28);
    const it = { x, z, r: 1.3 * sc }; bushes.push(it); gridAdd(bushGrid, it, x, z, it.r);
  });
  // a ring of bushes and ferns around the outpost: cover to sneak in with
  for (let i = 0; i < 70 * Math.max(D, 0.6); i++) {
    const a = rnd() * 6.28, rr = 32 + rnd() * 22, x = OX + Math.cos(a) * rr, z = OZ + Math.sin(a) * rr;
    if (roadDist(x, z) < 3.5) continue;
    const sc = rand(1, 1.7); add('bush', x, z, heightAt(x, z) - 0.1, sc, rnd() * 6.28);
    const it = { x, z, r: 1.3 * sc }; bushes.push(it); gridAdd(bushGrid, it, x, z, it.r);
  }
  tryN(1100 * D, (x, z, h, s, d, r) => { if (h < 3 || s[1] < 0.5 || d < 30 || roadDist(x, z) < 3) return; add('fern', x, z, heightAt(x, z) - 0.05, rand(0.7, 1.3), r() * 6.28); });
  tryN(160 * D, (x, z, h, s, d, r) => { if (h < 3 || s[1] < 0.5 || d < 45 || roadDist(x, z) < 6) return; add('shrubs', x, z, heightAt(x, z) - 0.1, rand(0.6, 1.0), r() * 6.28); });
  tryN(900, (x, z, h, s, d, r) => {
    if (h < 0.2 || d < 34 || roadDist(x, z) < 4) return;
    if (!(s[2] > 0.3 || r() < 0.12)) return;
    const k = KINDS.boulder, target = rand(1.2, 4.5) * (s[2] > 0.3 ? 1.3 : 1), sc = target / k.size, y = heightAt(x, z);
    add('boulder', x, z, y, sc, r() * 6.28); addCircle(x, z, target * 0.42, y - 1, y + target * 0.7);
  });
  tryN(1400 * D, (x, z, h, s, d, r) => { if (h < 0.4 || d < 26) return; add('rock_s', x, z, heightAt(x, z), rand(0.3, 1.1) / KINDS.rock_s.size, r() * 6.28); });
  tryN(42000 * Q.grass, (x, z, h, s, d, r) => { if (h < 1.5 || s[1] < 0.6 || d < 25 || roadDist(x, z) < 2.6) return; add('grass', x, z, heightAt(x, z) - 0.05, rand(0.7, 1.5), r() * 6.28); });
}
const vegMeshes = [];
function buildInstances() {
  const CH = 110, m = new THREE.Matrix4(), q = new THREE.Quaternion(), up = new V3(0, 1, 0);
  for (const [name, k] of Object.entries(KINDS)) {
    const chunks = new Map();
    for (const it of k.list) { const key = Math.floor((it[0] + 500) / CH) * 100 + Math.floor((it[2] + 500) / CH); let a = chunks.get(key); if (!a) chunks.set(key, a = []); a.push(it); }
    for (const list of chunks.values()) for (const part of k.parts) {
      const im = new THREE.InstancedMesh(part.geo, part.mat, list.length);
      list.forEach((it, i) => { q.setFromAxisAngle(up, it[3]); m.compose(new V3(it[0], it[1], it[2]), q, new V3(it[4], it[4], it[4])); im.setMatrixAt(i, m); });
      im.castShadow = k.shadow; im.receiveShadow = true; im.computeBoundingSphere();
      im.userData.far = k.far; vegMeshes.push(im); scene.add(im);
    }
  }
}

// ------------------------------------------------------------------ outpost
const outpost = G.outpostG.scene;
outpost.position.set(OX, OY, OZ);
scene.add(outpost);
outpost.updateMatrixWorld(true);
const opNodes = {}; outpost.traverse((o) => { opNodes[o.name] = o; });
const colliderMeshes = [];
outpost.traverse((o) => {
  if (!o.isMesh) return;
  if (o.name.startsWith('C_')) { o.visible = false; colliderMeshes.push(o); return; }
  o.castShadow = true; o.receiveShadow = true;
  if (o.material.name === 'sandbag') { o.material.map = null; o.material.color.setRGB(0.36, 0.27, 0.15); o.material.needsUpdate = true; }
});
for (const c of colliderMeshes) addBox(new THREE.Box3().setFromObject(c));
const wp = (n) => opNodes[n] ? opNodes[n].getWorldPosition(new V3()) : null;
const ALARM_POS = new THREE.Box3().setFromObject(opNodes.Alarm).getCenter(new V3()); // geometry is baked in place, so use its bounds
const ALARM_LAMP = opNodes.AlarmLamp;
const lampMat = ALARM_LAMP.material.clone(); ALARM_LAMP.material = lampMat;
// flag: give it clean UVs and a cloth wave
const flag = opNodes.Flag;
const flagMat = new THREE.MeshStandardMaterial({ side: THREE.DoubleSide, roughness: 0.85 });
flag.material = flagMat; flag.castShadow = true;
const flagBase = flag.geometry.attributes.position.array.slice();
{
  const g = flag.geometry; g.computeBoundingBox(); const b = g.boundingBox, p = g.attributes.position, uv = new Float32Array(p.count * 2);
  for (let i = 0; i < p.count; i++) { uv[i * 2] = (p.getX(i) - b.min.x) / (b.max.x - b.min.x); uv[i * 2 + 1] = (p.getY(i) - b.min.y) / (b.max.y - b.min.y); }
  g.setAttribute('uv', new THREE.BufferAttribute(uv, 2)); flag.userData.minX = b.min.x; flag.userData.w = b.max.x - b.min.x;
}
function flagTexture(rebel) {
  const c = document.createElement('canvas'); c.width = 256; c.height = 160; const x = c.getContext('2d');
  if (!rebel) {
    x.fillStyle = '#8c0f0c'; x.fillRect(0, 0, 256, 160); x.fillStyle = '#111'; x.fillRect(0, 0, 256, 22); x.fillRect(0, 138, 256, 22);
    x.beginPath(); x.arc(128, 80, 38, 0, 7); x.fillStyle = '#111'; x.fill(); x.fillStyle = '#d9a72a';
    x.beginPath(); x.moveTo(128, 52); x.lineTo(152, 96); x.lineTo(128, 86); x.lineTo(104, 96); x.closePath(); x.fill();
  } else {
    x.fillStyle = '#1f6b3a'; x.fillRect(0, 0, 256, 160); x.fillStyle = '#f1e6c8'; x.fillRect(0, 60, 256, 40);
    x.fillStyle = '#d8322a'; x.beginPath(); x.moveTo(0, 0); x.lineTo(96, 80); x.lineTo(0, 160); x.closePath(); x.fill();
    x.fillStyle = '#fff'; x.beginPath(); for (let i = 0; i < 10; i++) { const a = -Math.PI / 2 + i * Math.PI / 5, r = i % 2 ? 9 : 22; x.lineTo(34 + Math.cos(a) * r, 80 + Math.sin(a) * r); } x.fill();
  }
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t;
}
const FLAG_ENEMY = flagTexture(false), FLAG_REBEL = flagTexture(true);
flagMat.map = FLAG_ENEMY;
function waveFlag(t) {
  const p = flag.geometry.attributes.position, minX = flag.userData.minX, w = flag.userData.w;
  for (let i = 0; i < p.count; i++) {
    const x = flagBase[i * 3], u = (x - minX) / w;
    p.setZ(i, flagBase[i * 3 + 2] + Math.sin(u * 5 - t * 6) * 0.14 * u + Math.sin(u * 9 - t * 9.5) * 0.04 * u);
  }
  p.needsUpdate = true; flag.geometry.computeVertexNormals();
}
// props
const propParts = {};
for (const nm of ['crate', 'mcrate', 'barrel', 'jerrycan', 'ammo', 'generator', 'propane']) { propParts[nm] = extractParts(G.propsG.scene, nm); recenter(propParts[nm]); }
function makeProp(nm) { const g = new THREE.Group(); for (const p of propParts[nm]) { const m = new THREE.Mesh(p.geo, p.mat); m.castShadow = m.receiveShadow = true; g.add(m); } return g; }
outpost.traverse((o) => {
  const m = /^P_([a-z]+)_\d+/.exec(o.name); if (!m || !propParts[m[1]]) return;
  const p = makeProp(m[1]), w = o.getWorldPosition(new V3());
  p.position.set(w.x, Math.max(heightAt(w.x, w.z), w.y), w.z);
  p.rotation.y = m[1] === 'crate' || m[1] === 'mcrate' ? (Math.random() < 0.5 ? 0 : Math.PI / 2) + rand(-0.1, 0.1) : rand(0, 6.28);
  scene.add(p); p.updateMatrixWorld(true);
  if (!['jerrycan', 'ammo'].includes(m[1])) addBox(new THREE.Box3().setFromObject(p));
});
// outpost navigation helpers (buildings with one door each, fence with one gate)
const toL = (x, z) => [x - OX, z - OZ];
const BUILDINGS = [
  { x0: -17.6, x1: -8.4, z0: -15.1, z1: -8.9, door: new V3(OX - 13, OY, OZ - 7.2) },
  { x0: -17.6, x1: -10.4, z0: 2.9, z1: 9.1, door: new V3(OX - 14, OY, OZ + 10.8) },
  { x0: 6.8, x1: 15.2, z0: 5.8, z1: 12.2, door: new V3(OX + 11, OY, OZ + 13.8) },
];
const GATE_IN = new V3(OX, OY, OZ + 20.5), GATE_OUT = new V3(OX, OY, OZ + 28);
const insideFence = (p) => { const [x, z] = toL(p.x, p.z); return Math.abs(x) < 23.8 && Math.abs(z) < 23.8; };
const buildingOf = (p) => { const [x, z] = toL(p.x, p.z); return BUILDINGS.find((b) => x > b.x0 && x < b.x1 && z > b.z0 && z < b.z1) || null; };
function routeTo(from, to) {
  const bf = buildingOf(from), bt = buildingOf(to);
  if (bf && bf !== bt) return from.distanceTo(bf.door) > 1.2 ? bf.door : (insideFence(to) ? to : GATE_IN);
  const fi = insideFence(from), ti = insideFence(to);
  if (fi && !ti) return from.distanceTo(GATE_IN) > 1.5 && Math.abs(from.z - GATE_IN.z) > 1 ? GATE_IN : GATE_OUT;
  if (!fi && ti) return from.distanceTo(GATE_OUT) > 1.5 && from.z > GATE_OUT.z - 1 ? GATE_OUT : (from.z < GATE_OUT.z - 1 ? GATE_IN : GATE_OUT);
  if (bt && bt !== bf) return from.distanceTo(bt.door) > 1.2 ? bt.door : to;
  return to;
}

// ------------------------------------------------------------------ effects (pools)
function radialTex(stops) {
  const c = document.createElement('canvas'); c.width = c.height = 64; const x = c.getContext('2d'), g = x.createRadialGradient(32, 32, 0, 32, 32, 32);
  stops.forEach(([o, col]) => g.addColorStop(o, col)); x.fillStyle = g; x.fillRect(0, 0, 64, 64);
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t;
}
const puffTex = radialTex([[0, 'rgba(255,255,255,1)'], [0.4, 'rgba(255,255,255,.55)'], [1, 'rgba(255,255,255,0)']]);
const flashTex = (() => {
  const c = document.createElement('canvas'); c.width = c.height = 128; const x = c.getContext('2d');
  const g = x.createRadialGradient(64, 64, 0, 64, 64, 64); g.addColorStop(0, 'rgba(255,250,220,1)'); g.addColorStop(0.25, 'rgba(255,190,80,.9)'); g.addColorStop(1, 'rgba(255,120,20,0)');
  x.fillStyle = g; x.translate(64, 64);
  for (let i = 0; i < 7; i++) { x.rotate(Math.PI * 2 / 7); x.beginPath(); x.moveTo(-7, 0); x.lineTo(0, -64 * (0.6 + Math.random() * 0.4)); x.lineTo(7, 0); x.fill(); }
  x.beginPath(); x.arc(0, 0, 26, 0, 7); x.fill();
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t;
})();
const puffs = [];
for (let i = 0; i < 40; i++) {
  const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: puffTex, transparent: true, depthWrite: false, fog: true }));
  s.visible = false; s.userData = { life: 0, max: 1, grow: 1, vy: 0 }; scene.add(s); puffs.push(s);
}
let puffI = 0;
function puff(p, color, size, life, grow = 2.5, vy = 0.3, opacity = 0.7) {
  const s = puffs[puffI++ % puffs.length]; s.position.copy(p); s.material.color.set(color); s.material.opacity = opacity; s.material.rotation = rand(0, 6.28);
  s.scale.setScalar(size); Object.assign(s.userData, { life, max: life, grow, vy, size, op: opacity }); s.visible = true;
}
const tracers = [];
{
  const geo = new THREE.CylinderGeometry(0.012, 0.012, 1, 4, 1, true).rotateX(Math.PI / 2).translate(0, 0, 0.5);
  for (let i = 0; i < 24; i++) {
    const m = new THREE.Mesh(geo, new THREE.MeshBasicMaterial({ color: 0xffd58a, transparent: true, opacity: 0.85, blending: THREE.AdditiveBlending, depthWrite: false, fog: false }));
    m.visible = false; m.userData.life = 0; scene.add(m); tracers.push(m);
  }
}
let trI = 0;
function tracer(a, b, life = 0.05, width = 1) {
  const m = tracers[trI++ % tracers.length], len = a.distanceTo(b); if (len < 1) return;
  m.position.copy(a); m.lookAt(b); m.scale.set(width, width, len); m.userData.life = life; m.visible = true; m.material.opacity = 0.85;
}
const enemyFlashes = [];
for (let i = 0; i < 8; i++) { const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: flashTex, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending, fog: false })); s.visible = false; s.userData.life = 0; scene.add(s); enemyFlashes.push(s); }
let efI = 0;
function enemyFlash(p) { const s = enemyFlashes[efI++ % enemyFlashes.length]; s.position.copy(p); s.scale.setScalar(rand(0.5, 0.8)); s.material.rotation = rand(0, 6.28); s.userData.life = 0.05; s.visible = true; }
function impact(hit) {
  const p = hit.point;
  if (hit.type === 'water') { puff(p, 0xe8f4ff, 0.4, 0.5, 3, 1.2, 0.8); impactSound('water', p); return; }
  if (hit.type === 'enemy') { puff(p, 0x7a0a06, 0.3, 0.35, 2.2, 0.1, 0.85); return; }
  if (hit.type === 'box') { puff(p, 0xbbb5a8, 0.25, 0.45, 3, 0.4, 0.6); puff(p, 0xffd27a, 0.12, 0.06, 0.5, 0, 1); impactSound('metal', p); return; }
  if (hit.type === 'tree') { puff(p, 0x7b5a3a, 0.25, 0.5, 2.5, 0.3, 0.7); impactSound('wood', p); return; }
  if (hit.type === 'terrain') { const s = surfaceAt(p.x, p.z); puff(p, s === 'sand' ? 0xd8c49a : s === 'rock' ? 0x9a948a : s === 'grass' ? 0x7f8a5a : 0x7d6448, 0.3, 0.6, 3, 0.5, 0.75); impactSound('dirt', p); }
}
function updateEffects(dt) {
  for (const s of puffs) if (s.visible) {
    const u = s.userData; u.life -= dt; if (u.life <= 0) { s.visible = false; continue; }
    const k = 1 - u.life / u.max; s.scale.setScalar(u.size * (1 + k * u.grow)); s.material.opacity = u.op * (1 - k); s.position.y += u.vy * dt;
  }
  for (const m of tracers) if (m.visible) { m.userData.life -= dt; if (m.userData.life <= 0) m.visible = false; }
  for (const s of enemyFlashes) if (s.visible) { s.userData.life -= dt; if (s.userData.life <= 0) s.visible = false; }
}

// ------------------------------------------------------------------ viewmodel
const vmRoot = new THREE.Group(); vmScene.add(vmRoot);
const WEAPONS = {
  rifle: { name: 'AK-47', mag: 30, reserve: 120, rpm: 620, auto: true, dmg: 36, head: 3, spread: 2.2, ads: 0.3, recoil: 1.0, reload: 2.4,
    model: G.fpRifleG.scene, hip: new V3(0.1, 0.2, 0.62), rear: new V3(0.434, -0.119, -1.236), front: new V3(0.534, -0.1, -2.311), eye: new V3(0, 0.01, 0.95), adsFov: 0.72, muzzle: new V3(0.566, -0.2, -2.45), sound: 'rifle' },
  pistol: { name: 'P-9', mag: 12, reserve: 48, rpm: 380, auto: false, dmg: 40, head: 2.6, spread: 1.6, ads: 0.45, recoil: 1.5, reload: 1.6,
    model: G.fpPistolG.scene, hip: new V3(0.32, 0.17, -0.02), rear: new V3(0.531, -0.057, -1.152), front: new V3(0.58, -0.031, -1.466), eye: new V3(0, 0.008, 0.7), adsFov: 0.85, muzzle: new V3(0.584, -0.07, -1.52), sound: 'pistol' },
};
for (const w of Object.values(WEAPONS)) {
  w.anchor = new THREE.Group(); w.anchor.add(w.model); vmRoot.add(w.anchor); w.anchor.visible = false;
  // aiming: turn the model so its sight line runs straight down the view axis, eye just behind the rear sight
  w.adsQ = new THREE.Quaternion().setFromUnitVectors(w.front.clone().sub(w.rear).normalize(), new V3(0, 0, -1));
  w.aim = w.rear.clone().applyQuaternion(w.adsQ).add(w.eye);
  w.model.traverse((o) => { if (o.isMesh && o.material && o.material.name === 'fp_skin') { o.material.color.setRGB(0.3, 0.165, 0.1); o.material.roughness = 0.62; } });
  w.model.traverse((o) => { if (o.isMesh) { o.frustumCulled = false; if (o.material) o.material.envMapIntensity = 0.8; } });
  const fl = new THREE.Sprite(new THREE.SpriteMaterial({ map: flashTex, transparent: true, depthWrite: false, depthTest: false, blending: THREE.AdditiveBlending }));
  fl.position.copy(w.muzzle); fl.scale.setScalar(w.sound === 'rifle' ? 0.6 : 0.45); fl.visible = false; fl.renderOrder = 10; w.model.add(fl); w.flash = fl;
}

// ------------------------------------------------------------------ player
const SPAWN = new V3(M.spawn[0], 0, M.spawn[2]);
const P = {
  pos: new V3(), vel: new V3(), yaw: 0, pitch: 0, onGround: true, crouch: false, crouchHold: false, crouchT: 0, hp: 100, lastHurt: -99,
  sprint: false, ads: false, adsT: 0, inBush: false, swim: false, bob: 0, stepD: 0, weapon: 'rifle', ammo: {}, reloadT: 0, switchT: 0, fireT: 0,
  trigger: false, triggerEdge: false, heat: 0, kick: 0, kickYaw: 0, sway: new THREE.Vector2(), speed: 0, deadT: 0, killer: '', shade: 1,
};
function resetPlayer() {
  P.pos.copy(SPAWN); P.pos.y = heightAt(SPAWN.x, SPAWN.z);
  P.vel.set(0, 0, 0); P.yaw = Math.atan2(-(OX - SPAWN.x), -(OZ - SPAWN.z)); P.pitch = 0.02;
  P.hp = 100; P.crouch = false; P.crouchT = 0; P.ads = false; P.adsT = 0; P.reloadT = 0; P.switchT = 0; P.heat = 0; P.kick = 0;
  for (const [k, w] of Object.entries(WEAPONS)) P.ammo[k] = { mag: w.mag, res: w.reserve };
  setWeapon('rifle', true);
}
function setWeapon(k, instant) {
  if (P.weapon === k && !instant) return;
  P.weapon = k; P.reloadT = 0; P.switchT = instant ? 0 : 0.45;
  for (const [n, w] of Object.entries(WEAPONS)) w.anchor.visible = n === k;
  click(0.2, 1800); updateAmmoHud();
}

// ------------------------------------------------------------------ input
const keys = {};
let mouseDX = 0, mouseDY = 0, pointerLocked = false, wantLock = !isTouch;
const touch = { mx: 0, mz: 0, sprint: false };
addEventListener('keydown', (e) => {
  if (e.repeat) return;
  keys[e.code] = true;
  if (mode !== 'play' && mode !== 'explore') { if (e.code === 'Escape' && mode === 'pause') resume(); return; }
  if (e.code === 'KeyC') P.crouch = !P.crouch;
  if (e.code === 'KeyR') reload();
  if (e.code === 'Digit1') setWeapon('rifle');
  if (e.code === 'Digit2') setWeapon('pistol');
  if (e.code === 'KeyQ') setWeapon(P.weapon === 'rifle' ? 'pistol' : 'rifle');
  if (e.code === 'KeyE') interact();
  if (e.code === 'KeyP') pause();
  if (e.code === 'Space') jump();
  if (['Space', 'ArrowUp', 'ArrowDown'].includes(e.code)) e.preventDefault();
});
addEventListener('keyup', (e) => { keys[e.code] = false; });
const canvas = renderer.domElement;
canvas.addEventListener('mousedown', (e) => {
  if (isTouch || (mode !== 'play' && mode !== 'explore')) return;
  if (!pointerLocked && wantLock) { lockPointer(); return; }
  if (e.button === 0) { P.trigger = true; P.triggerEdge = true; }
  if (e.button === 2) P.ads = true;
});
addEventListener('mouseup', (e) => { if (e.button === 0) P.trigger = false; if (e.button === 2) P.ads = false; });
addEventListener('contextmenu', (e) => e.preventDefault());
addEventListener('mousemove', (e) => { if (pointerLocked || (!wantLock && !isTouch)) { mouseDX += e.movementX || 0; mouseDY += e.movementY || 0; } });
addEventListener('wheel', (e) => { if (mode === 'play' || mode === 'explore') setWeapon(P.weapon === 'rifle' ? 'pistol' : 'rifle'); }, { passive: true });
let everLocked = false, lockFails = 0, lockRetry = 0;
function lockFailed() {
  if (lockRetry) return;
  if (++lockFails >= 3 && !everLocked) { wantLock = false; return; } // no pointer lock here: plain mouse look instead
  // browsers refuse a new lock for about a second after Esc, so try again
  lockRetry = setTimeout(() => { lockRetry = 0; if ((mode === 'play' || mode === 'explore') && !pointerLocked) lockPointer(); }, 1300);
}
function lockPointer() { try { const r = canvas.requestPointerLock(); if (r && r.catch) r.catch(lockFailed); } catch (e) { lockFailed(); } }
document.addEventListener('pointerlockchange', () => {
  pointerLocked = document.pointerLockElement === canvas;
  if (pointerLocked) { everLocked = true; lockFails = 0; }
  if (!pointerLocked && (mode === 'play' || mode === 'explore') && !isTouch) pause();
});
document.addEventListener('pointerlockerror', lockFailed);
addEventListener('blur', () => { if ((mode === 'play' || mode === 'explore') && !isTouch) pause(); for (const k in keys) keys[k] = false; P.trigger = false; });
document.addEventListener('visibilitychange', () => { if (document.hidden && (mode === 'play' || mode === 'explore')) pause(); });

// touch controls
if (isTouch) {
  document.body.classList.add('touch');
  const stick = $('stick'), knob = stick.firstElementChild, zone = $('stickZone');
  let sId = null, sx = 0, sy = 0, lookId = null, lx = 0, ly = 0, fireId = null, fx = 0, fy = 0;
  const TS = 0.0055;
  zone.addEventListener('pointerdown', (e) => { sId = e.pointerId; sx = e.clientX; sy = e.clientY; const r = zone.getBoundingClientRect(); stick.style.left = (sx - r.left) + 'px'; stick.style.top = (sy - r.top) + 'px'; stick.style.bottom = 'auto'; stick.style.opacity = 1; zone.setPointerCapture(e.pointerId); });
  zone.addEventListener('pointermove', (e) => {
    if (e.pointerId !== sId) return;
    let dx = (e.clientX - sx) / 52, dy = (e.clientY - sy) / 52; const l = Math.hypot(dx, dy); if (l > 1) { dx /= l; dy /= l; }
    touch.mx = dx; touch.mz = -dy; touch.sprint = l > 1.25 && dy < -0.5; knob.style.transform = `translate(${dx * 34}px,${dy * 34}px)`;
  });
  const endStick = (e) => { if (e.pointerId !== sId) return; sId = null; touch.mx = touch.mz = 0; touch.sprint = false; knob.style.transform = ''; stick.style.opacity = 0.6; };
  zone.addEventListener('pointerup', endStick); zone.addEventListener('pointercancel', endStick);
  const look = $('lookZone');
  look.addEventListener('pointerdown', (e) => { lookId = e.pointerId; lx = e.clientX; ly = e.clientY; look.setPointerCapture(e.pointerId); });
  look.addEventListener('pointermove', (e) => { if (e.pointerId !== lookId) return; mouseDX += (e.clientX - lx) * TS / 0.0022; mouseDY += (e.clientY - ly) * TS / 0.0022; lx = e.clientX; ly = e.clientY; });
  const endLook = (e) => { if (e.pointerId === lookId) lookId = null; };
  look.addEventListener('pointerup', endLook); look.addEventListener('pointercancel', endLook);
  const fire = $('tFire');
  fire.addEventListener('pointerdown', (e) => { fireId = e.pointerId; fx = e.clientX; fy = e.clientY; fire.setPointerCapture(e.pointerId); P.trigger = true; P.triggerEdge = true; fire.classList.add('on'); unlockAudio(); });
  fire.addEventListener('pointermove', (e) => { if (e.pointerId !== fireId) return; mouseDX += (e.clientX - fx) * TS / 0.0022; mouseDY += (e.clientY - fy) * TS / 0.0022; fx = e.clientX; fy = e.clientY; });
  const endFire = (e) => { if (e.pointerId !== fireId) return; fireId = null; P.trigger = false; fire.classList.remove('on'); };
  fire.addEventListener('pointerup', endFire); fire.addEventListener('pointercancel', endFire);
  const tap = (id, fn) => $(id).addEventListener('pointerdown', (e) => { e.preventDefault(); fn(); });
  tap('tAim', () => { P.ads = !P.ads; $('tAim').classList.toggle('on', P.ads); });
  tap('tJump', () => jump());
  tap('tCrouch', () => { P.crouch = !P.crouch; $('tCrouch').classList.toggle('on', P.crouch); });
  tap('tReload', () => reload());
  tap('tSwap', () => setWeapon(P.weapon === 'rifle' ? 'pistol' : 'rifle'));
  tap('tUse', () => interact());
  tap('tPause', () => pause());
}

// ------------------------------------------------------------------ player actions
function jump() { if (P.onGround && !P.swim) { if (P.crouch) { P.crouch = false; return; } P.vel.y = 6.6; P.onGround = false; } }
function reload() {
  const a = P.ammo[P.weapon], w = WEAPONS[P.weapon];
  if (P.reloadT > 0 || P.switchT > 0 || a.mag >= w.mag || a.res <= 0) return;
  P.reloadT = w.reload; P.ads = false; if (isTouch) $('tAim').classList.remove('on');
  click(0.3, 1200, 0.15); click(0.25, 900, 0.5); click(0.35, 1600, w.reload * 0.65); click(0.4, 2400, w.reload * 0.88);
}
function interact() {
  if (alarm.state === 'idle' || alarm.state === 'raised') {
    if (ALARM_POS.distanceTo(P.pos.clone().setY(P.pos.y + 1)) < 2.6) {
      const was = alarm.state; alarm.state = 'cut'; sirenOff(); lampMat.emissiveIntensity = 0;
      blip(220, 0.25, 'sawtooth', 0.12); click(0.5, 3000); click(0.5, 2500, 0.08);
      toast(was === 'raised' ? 'Alarm silenced' : 'Alarm sabotaged', was === 'raised' ? 'No more reinforcements will come' : "They can't call for help now");
      feed('ALARM CUT');
    }
  }
}

// ------------------------------------------------------------------ enemies
const enemies = [];
const soldierClips = {};
for (const c of G.animsG.animations) {
  // keep root motion out of the clips: the AI moves the soldiers itself
  c.tracks = c.tracks.filter((t) => !(t.name.startsWith('root.') && t.name.endsWith('.position')));
  for (const t of c.tracks) if (t.name.startsWith('pelvis.') && t.name.endsWith('.position')) {
    const v = t.values, n = v.length / 3, x0 = v[0], z0 = v[2], dx = v[(n - 1) * 3] - x0, dz = v[(n - 1) * 3 + 2] - z0;
    for (let i = 0; i < n; i++) { const k = i / Math.max(1, n - 1); v[i * 3] -= dx * k; v[i * 3 + 2] -= dz * k; }
  }
  soldierClips[c.name] = c;
}
G.soldierG.scene.traverse((o) => { if (o.isMesh) { o.castShadow = true; o.receiveShadow = true; o.frustumCulled = false; } });
G.wRifleG.scene.traverse((o) => { if (o.isMesh) o.castShadow = true; });
const ammoBoxes = [];
const alarm = { state: 'idle', runner: null, t: 0, raisedAt: -1, reinforced: false };
let enemySeq = 0;
class Enemy {
  constructor(pos, kind, yaw, waypoints) {
    this.id = enemySeq++;
    this.root = SkeletonUtils.clone(G.soldierG.scene);
    this.root.position.copy(pos); scene.add(this.root);
    this.pos = this.root.position;
    this.mixer = new THREE.AnimationMixer(this.root);
    this.acts = {}; for (const [n, c] of Object.entries(soldierClips)) this.acts[n] = this.mixer.clipAction(c);
    for (const n of ['Hit_Chest', 'Death01']) { this.acts[n].setLoop(THREE.LoopOnce, 1); this.acts[n].clampWhenFinished = true; }
    this.cur = null; this.play('Idle_Loop', 0);
    this.mixer.update(Math.random() * 2);
    this.gun = G.wRifleG.scene.clone(); this.gun.scale.setScalar(0.155); scene.add(this.gun);
    this.bones = {}; this.root.traverse((o) => { if (o.isBone) this.bones[o.name] = o; });
    this.hb = { neck: new V3(), headTop: new V3(), pelvis: new V3(), thighL: new V3(), thighR: new V3(), footL: new V3(), footR: new V3(), head: new V3() };
    Object.assign(this, { kind, yaw, homeYaw: yaw, home: pos.clone(), wps: waypoints || [], wpi: 0, wait: rand(0, 3), hp: 100, alive: true, state: 'patrol', detect: 0,
      lastKnown: new V3(), lastSeenT: -99, seen: false, losT: 0, los: false, burst: 0, shotT: 1, strafeT: 0, strafe: 0, reactT: 0, alertT: -1, barkT: -99,
      searchT: 0, moveSpd: 0, stuckT: 0, detour: null, detourT: 0, hitT: 0, deadT: 0, voicePitch: rand(0.75, 1.15), lookT: rand(3, 7), stepD: 0, bodyChecked: new Set(), aimPitch: 0 });
    this.root.rotation.y = yaw;
  }
  play(name, fade = 0.25, ts = 1) {
    const a = this.acts[name]; if (!a) return;
    a.timeScale = ts;
    if (this.cur === name) return;
    const prev = this.cur ? this.acts[this.cur] : null;
    a.reset().setEffectiveWeight(1).play();
    if (prev && fade > 0) prev.crossFadeTo(a, fade, false); else if (prev) prev.stop();
    this.cur = name;
  }
  bone(n, out) { const b = this.bones[n]; return b ? out.setFromMatrixPosition(b.matrixWorld) : out.copy(this.pos); }
  updateHitboxes() {
    const h = this.hb;
    this.bone('neck_01', h.neck); this.bone('Head', h.head); h.headTop.copy(h.head).sub(h.neck).multiplyScalar(1.9).add(h.neck);
    this.bone('pelvis', h.pelvis); this.bone('thigh_l', h.thighL); this.bone('thigh_r', h.thighR); this.bone('foot_l', h.footL); this.bone('foot_r', h.footR);
  }
  eye(out) { return out.copy(this.hb.head).setY(this.hb.head.y + 0.05); }
  muzzle(out) { return this.gun.localToWorld(out.set(0, 0.25, -4.0)); }
  forward(out) { return out.set(Math.sin(this.yaw), 0, Math.cos(this.yaw)); }
}
const _e1 = new V3(), _e2 = new V3(), _e3 = new V3(), _gq = new THREE.Quaternion(), _gq2 = new THREE.Quaternion(), _ge = new THREE.Euler(0, 0, 0, 'YXZ');
function spawnEnemies() {
  for (const e of enemies) { scene.remove(e.root); scene.remove(e.gun); }
  enemies.length = 0;
  for (const a of ammoBoxes) scene.remove(a.mesh); ammoBoxes.length = 0;
  const W = []; for (let i = 0; i < 12; i++) { const p = wp('W_' + i); if (p) { p.y = heightAt(p.x, p.z); W.push(p); } }
  const kinds = ['tower', 'guard', 'guard', 'guard', 'guard', 'guard', 'patrol', 'patrol', 'patrol'];
  for (let i = 0; i < 9; i++) {
    const p = wp('E_' + i); if (!p) continue;
    const kind = kinds[i] || 'patrol';
    if (kind !== 'tower') p.y = groundAt(p.x, p.z, p.y + 0.5);
    const yaw = i === 0 ? Math.atan2(SPAWN.x - p.x, SPAWN.z - p.z) : i === 4 || i === 5 ? rand(-0.6, 0.6) : rand(0, 6.28);
    let wps = null;
    if (kind === 'patrol') { wps = []; const start = i * 2; for (let k = 0; k < 3; k++) wps.push(W[(start + k * 2) % W.length]); if (i === 8) wps = [GATE_OUT.clone(), new V3(OX + 30, 0, OZ + 34), new V3(OX - 28, 0, OZ + 30), GATE_OUT.clone()].map((v) => v.setY(heightAt(v.x, v.z))); }
    enemies.push(new Enemy(p, kind, yaw, wps));
  }
}
function spawnReinforcements() {
  if (alarm.reinforced) return; alarm.reinforced = true;
  const spots = [[-13, -12], [-12, -11], [-14, -13]], id = missionId;
  spots.forEach(([lx, lz], i) => setTimeout(() => {
    if (id !== missionId || (mode !== 'play' && mode !== 'pause')) return;
    const p = new V3(OX + lx, 0, OZ + lz); p.y = groundAt(p.x, p.z, OY + 1);
    const e = new Enemy(p, 'patrol', 0, []); e.state = 'combat'; e.detect = 1; e.lastKnown.copy(P.pos); e.lastSeenT = now - 3; e.reactT = 1;
    enemies.push(e); updateObjective();
  }, 4000 + i * 1800));
  feed('REINFORCEMENTS INCOMING');
}
function alliesAlert(src, pos, radius = 40) {
  for (const e of enemies) if (e.alive && e !== src && e.state !== 'combat' && e.state !== 'alarm' && e.pos.distanceTo(src.pos) < radius) {
    e.alertT = now + rand(0.6, 1.5); e.lastKnown.copy(pos);
  }
}
function enterCombat(e, pos) {
  if (!e.alive) return;
  const first = e.state !== 'combat' && e.state !== 'alarm';
  e.state = 'combat'; e.detect = 1; if (pos) e.lastKnown.copy(pos);
  if (first) { e.reactT = rand(0.45, 0.9) / DIFF[S.diff].det; bark(e, 'spot'); stats.detected = true; }
  alliesAlert(e, e.lastKnown);
  if (alarm.state === 'idle' && !alarm.runner) {
    let best = null, bd = 1e9;
    for (const o of enemies) if (o.alive && o.kind !== 'tower') { const d = o.pos.distanceTo(ALARM_POS); if (d < bd && d < 60) { bd = d; best = o; } }
    if (best) { alarm.runner = best; best.state = 'alarm'; best.alarmT = 0; setTimeout(() => bark(best, 'alarm'), 600); }
  }
}
function hearNoise(pos, radius) {
  for (const e of enemies) if (e.alive && e.pos.distanceTo(pos) < radius) {
    const fuzz = new V3(rand(-6, 6), 0, rand(-6, 6)).multiplyScalar(clamp(e.pos.distanceTo(pos) / 60, 0.2, 1.5));
    if (e.state === 'combat' || e.state === 'alarm') { if (now - e.lastSeenT > 2) e.lastKnown.copy(pos).add(fuzz); }
    else { e.alertT = now + rand(0.3, 1.0); e.lastKnown.copy(pos).add(fuzz); }
  }
}
function damageEnemy(e, dmg, part, dir) {
  if (!e.alive) return false;
  e.hp -= dmg;
  if (e.hp <= 0) { killEnemy(e, part === 'head', dir); return true; }
  e.hitT = 0.35; e.play('Hit_Chest', 0.08); bark(e, 'hit');
  enterCombat(e, P.pos);
  return false;
}
function killEnemy(e, head, dir) {
  e.alive = false; e.state = 'dead'; e.deadT = 0; e.detect = 0;
  e.play('Death01', 0.12);
  stats.kills++; if (head) stats.heads++;
  feed(head ? 'HEADSHOT +150' : 'SOLDIER KILLED +100');
  if (alarm.runner === e) alarm.runner = null;
  // drop the rifle and an ammo box
  const box = makeProp('ammo'); box.scale.setScalar(0.7); box.position.set(e.pos.x + rand(-0.6, 0.6), 0, e.pos.z + rand(-0.6, 0.6));
  box.position.y = groundAt(box.position.x, box.position.z, e.pos.y + 0.5) ; box.rotation.y = rand(0, 6.28); scene.add(box);
  ammoBoxes.push({ mesh: box, t: 0 });
  for (const o of enemies) if (o.alive && o.pos.distanceTo(e.pos) < 30 && (o.state === 'combat' || o.state === 'alarm')) { setTimeout(() => bark(o, 'down'), 500); break; }
  updateObjective();
  checkVictory();
}
function enemyFire(e, dt) {
  const target = _e1.copy(P.pos).setY(P.pos.y + (P.crouchT > 0.5 ? 0.85 : 1.3));
  const m = e.muzzle(_e2), dist = m.distanceTo(target);
  const df = DIFF[S.diff];
  const moving = Math.hypot(P.vel.x, P.vel.z);
  let chance = clamp(0.62 - dist * 0.0085 - moving * 0.035, 0.06, 0.62) * df.acc;
  if (P.crouchT > 0.5) chance *= 0.8; if (e.kind === 'tower') chance *= 1.1; if (e.hitT > 0) chance *= 0.3; if (P.inBush && P.crouchT > 0.5) chance *= 0.75;
  gunshotSound('erifle', m); enemyFlash(m);
  stats.incoming++;
  if (Math.random() < chance && lineOfSight(m, target)) {
    tracer(m, target, 0.07, 1.2);
    hurtPlayer(rand(7, 11) * df.dmg, e.pos, 'Shot by a Guardia Roja rifleman ' + Math.round(dist) + ' m away');
  } else {
    const miss = target.clone().add(new V3(rand(-1.6, 1.6), rand(-1, 1.6), rand(-1.6, 1.6)));
    const d = miss.sub(m).normalize(), hit = raycast(m, d, 260, false);
    tracer(m, hit.point, 0.07, 1.2);
    if (hit.t < 259) impact(hit);
    // close miss: a whiz past the ear
    const toP = _e3.copy(camera.position).sub(m), proj = toP.dot(d);
    if (proj > 0 && proj < hit.t && toP.addScaledVector(d, -proj).length() < 3.2) whiz();
  }
}
function moveEnemy(e, target, speed, dt) {
  let goal = routeTo(e.pos, target);
  if (e.detour && now < e.detourT) goal = e.detour;
  const dx = goal.x - e.pos.x, dz = goal.z - e.pos.z, d = Math.hypot(dx, dz);
  if (d < 0.35) return true;
  const want = Math.atan2(dx, dz);
  e.yaw += clamp(angDiff(e.yaw, want), -6 * dt, 6 * dt);
  const sp = speed * clamp(1 - Math.abs(angDiff(e.yaw, want)) / 2.5, 0.25, 1);
  const ox = e.pos.x, oz = e.pos.z;
  e.pos.x += Math.sin(e.yaw) * sp * dt; e.pos.z += Math.cos(e.yaw) * sp * dt;
  resolveCollisions(e.pos, 0.35, 1.7);
  const moved = Math.hypot(e.pos.x - ox, e.pos.z - oz);
  e.moveSpd = moved / dt;
  if (moved < sp * dt * 0.35) { e.stuckT += dt; if (e.stuckT > 0.8) { const side = Math.random() < 0.5 ? 1 : -1; e.detour = new V3(e.pos.x + Math.cos(e.yaw) * 4 * side - Math.sin(e.yaw) * 1.5, 0, e.pos.z - Math.sin(e.yaw) * 4 * side - Math.cos(e.yaw) * 1.5); e.detourT = now + 1.2; e.stuckT = 0; } }
  else e.stuckT = 0;
  const g = groundAt(e.pos.x, e.pos.z, e.pos.y + 0.3, 0.2); e.pos.y = lerp(e.pos.y, g, Math.min(1, dt * 12));
  e.stepD += moved; if (e.stepD > (speed > 3 ? 1.6 : 1.3)) { e.stepD = 0; if (e.pos.distanceTo(P.pos) < 30) footstep(surfaceAt(e.pos.x, e.pos.z), speed > 3 ? 0.35 : 0.22, e.pos.clone()); }
  return d < 0.8;
}
function turnTo(e, target, dt, rate = 5) { const want = Math.atan2(target.x - e.pos.x, target.z - e.pos.z); e.yaw += clamp(angDiff(e.yaw, want), -rate * dt, rate * dt); return Math.abs(angDiff(e.yaw, want)) < 0.2; }
function perceive(e, dt) {
  const eye = e.eye(_e1), pe = _e2.copy(camera.position);
  const dist = eye.distanceTo(pe);
  const combat = e.state === 'combat' || e.state === 'alarm';
  const range = combat ? 160 : e.kind === 'tower' ? 95 : 70;
  const fov = combat ? 1.9 : e.kind === 'tower' ? 1.25 : 1.1;
  const toward = Math.atan2(pe.x - eye.x, pe.z - eye.z), inFov = Math.abs(angDiff(e.yaw, toward)) < fov;
  const close = dist < 3.5 && (P.crouchT < 0.5 || P.speed > 3);
  let visible = false;
  if (dist < range && (inFov || close) && mode === 'play') {
    e.losT -= dt;
    if (e.losT <= 0) { e.losT = 0.18 + Math.random() * 0.1; e.los = lineOfSight(eye, pe); }
    visible = e.los;
  } else e.losT = 0;
  e.seen = visible;
  if (visible) {
    e.lastKnown.copy(P.pos); e.lastSeenT = now;
    if (!combat) {
      let rate = (1.9 * Math.pow(1 - dist / range, 1.4) + 0.18) * DIFF[S.diff].det;
      if (P.crouchT > 0.5) rate *= 0.5; if (P.inBush && P.crouchT > 0.5) rate *= 0.35; else if (P.inBush) rate *= 0.7;
      if (P.speed > 5.5) rate *= 1.5; else if (P.speed < 0.3) rate *= 0.65;
      if (e.state === 'suspicious' || e.state === 'search') rate *= 1.6;
      if (dist < 6) rate *= 3;
      e.detect = Math.min(1, e.detect + rate * dt);
    }
  } else if (!combat) e.detect = Math.max(0, e.detect - dt * (e.state === 'patrol' ? 0.12 : 0.06));
  // a body on the ground makes them suspicious
  if (!combat && e.state !== 'suspicious') for (const o of enemies) if (!o.alive && o.deadT > 1 && !e.bodyChecked.has(o) && o.pos.distanceTo(e.pos) < 22) {
    const toward2 = Math.atan2(o.pos.x - e.pos.x, o.pos.z - e.pos.z);
    if (Math.abs(angDiff(e.yaw, toward2)) < 1.2 && lineOfSight(eye, o.pos.clone().setY(o.pos.y + 0.4))) {
      e.bodyChecked.add(o); e.state = 'suspicious'; e.detect = Math.max(e.detect, 0.55); e.lastKnown.copy(o.pos); bark(e, 'body'); e.susT = 0; break;
    }
  }
  if (!combat) {
    if (e.detect >= 1) enterCombat(e, P.pos);
    else if (e.detect > 0.3 && e.state === 'patrol') { e.state = 'suspicious'; e.susT = 0; bark(e, 'sus'); }
  }
  if (e.alertT > 0 && now > e.alertT && !combat) { e.alertT = -1; enterCombat(e, null); }
}
function updateEnemy(e, dt) {
  e.mixer.update(dt);
  if (!e.alive) {
    e.deadT += dt;
    e.root.rotation.y = e.yaw;
    if (e.deadT < 1.2) { e.root.updateMatrixWorld(true); const hand = e.bone('hand_r', _e1); e.gun.position.copy(hand); }
    else if (!e.gunDropped) { e.gunDropped = true; e.gun.position.y = heightAt(e.gun.position.x, e.gun.position.z) + 0.05; e.gun.rotation.set(Math.PI / 2, 0, rand(0, 6.28), 'YXZ'); e.gun.rotation.set(0, rand(0, 6.28), Math.PI / 2); }
    return;
  }
  if (e.hitT > 0) e.hitT -= dt;
  if (mode === 'play') perceive(e, dt);
  let moving = 0, aiming = false;
  const dP = e.pos.distanceTo(P.pos);
  switch (e.state) {
    case 'patrol':
      if (e.kind === 'patrol' && e.wps.length) {
        if (e.wait > 0) { e.wait -= dt; }
        else if (moveEnemy(e, e.wps[e.wpi], 1.45, dt)) { e.wpi = (e.wpi + 1) % e.wps.length; e.wait = rand(2, 5); }
        else moving = 1;
      } else {
        e.lookT -= dt; if (e.lookT <= 0) { e.lookT = rand(3, 8); e.lookYaw = e.homeYaw + rand(-1.2, 1.2); }
        if (e.lookYaw !== undefined) e.yaw += clamp(angDiff(e.yaw, e.lookYaw), -1.2 * dt, 1.2 * dt);
        if (e.kind !== 'tower' && e.pos.distanceTo(e.home) > 1) { moveEnemy(e, e.home, 1.4, dt); moving = 1; }
      }
      break;
    case 'suspicious':
      e.susT = (e.susT || 0) + dt;
      if (e.susT < 1.2 || e.kind === 'tower') turnTo(e, e.lastKnown, dt, 3);
      else if (e.pos.distanceTo(e.lastKnown) > 2.5) { moveEnemy(e, e.lastKnown, 1.6, dt); moving = 1; }
      else { e.yaw += dt * 0.9; }
      if (e.detect < 0.05 && e.susT > 5) { e.state = 'patrol'; bark(e, 'calm'); }
      if (e.susT > 14) { e.state = 'patrol'; e.detect = 0.1; bark(e, 'calm'); }
      break;
    case 'alarm': {
      if (alarm.state !== 'idle') { e.state = 'combat'; break; }
      const ap = _e3.copy(ALARM_POS).setY(e.pos.y); ap.z += 0.6;
      if (e.pos.distanceTo(ap) > 1.0) { moveEnemy(e, ap, 3.9, dt); moving = 2; e.alarmT = 0; }
      else { turnTo(e, ALARM_POS, dt); e.alarmT += dt; if (e.alarmT > 2.2) raiseAlarm(); }
      break;
    }
    case 'combat': {
      if (e.reactT > 0) { e.reactT -= dt; turnTo(e, e.lastKnown, dt, 7); aiming = true; break; }
      const sinceSeen = now - e.lastSeenT;
      if (sinceSeen < 0.6) {
        turnTo(e, P.pos, dt, 7); aiming = true;
        const far = dP > (e.kind === 'tower' ? 999 : 45);
        if (far) { moveEnemy(e, P.pos, 3.6, dt); moving = 2; aiming = false; }
        else if (e.kind !== 'tower') {
          e.strafeT -= dt;
          if (e.strafeT <= 0) { e.strafeT = rand(1.2, 3); e.strafe = Math.random() < 0.45 ? (Math.random() < 0.5 ? -1 : 1) : 0; }
          if (e.strafe) {
            const sx = Math.cos(e.yaw) * e.strafe, sz = -Math.sin(e.yaw) * e.strafe, ox = e.pos.x, oz = e.pos.z;
            e.pos.x += sx * 2.2 * dt; e.pos.z += sz * 2.2 * dt; resolveCollisions(e.pos, 0.35, 1.7);
            if (!insideFence(e.pos) !== !insideFence({ x: ox, z: oz })) { e.pos.x = ox; e.pos.z = oz; e.strafe = 0; }
            e.pos.y = lerp(e.pos.y, groundAt(e.pos.x, e.pos.z, e.pos.y + 0.3, 0.2), Math.min(1, dt * 12)); moving = 1.5;
          }
        }
        if (!far) {
          e.shotT -= dt;
          if (e.shotT <= 0) {
            if (e.burst > 0) { e.burst--; e.shotT = 0.11; enemyFire(e, dt); }
            else { e.burst = 2 + (Math.random() * 4 | 0); e.shotT = rand(0.7, 1.6) / Math.sqrt(DIFF[S.diff].acc); }
          }
        }
      } else if (sinceSeen < 2.2) { turnTo(e, e.lastKnown, dt, 6); aiming = true; }
      else if (e.kind === 'tower') { turnTo(e, e.lastKnown, dt, 3); aiming = true; }
      else {
        if (moveEnemy(e, e.lastKnown, 3.4, dt)) { e.state = 'search'; e.searchT = 0; bark(e, 'search'); }
        else moving = 2;
      }
      break;
    }
    case 'search':
      e.searchT += dt; e.yaw += Math.sin(e.searchT * 0.8) * dt * 1.4;
      if (e.searchT > 3 && e.searchT < 8) { const t = e.lastKnown.clone().add(new V3(Math.sin(e.id * 7.1) * 8, 0, Math.cos(e.id * 5.3) * 8)); if (!moveEnemy(e, t, 1.6, dt)) moving = 1; }
      if (e.searchT > 14) { e.state = 'patrol'; e.detect = 0.4; bark(e, 'calm'); }
      break;
  }
  // animation
  const sp = e.moveSpd;
  if (e.hitT > 0) {}
  else if (moving >= 2 && sp > 0.5) e.play('Jog_Fwd_Loop', 0.2, clamp(sp / 3.6, 0.7, 1.2));
  else if (moving && sp > 0.2) e.play('Walk_Loop', 0.25, clamp(sp / 1.45, 0.7, 1.3));
  else if (aiming) e.play('Pistol_Aim_Neutral', 0.2);
  else if (e.state === 'suspicious' || e.state === 'search') e.play('Pistol_Idle_Loop', 0.3);
  else e.play('Idle_Loop', 0.35);
  if (!moving) e.moveSpd = 0;
  e.root.rotation.y = e.yaw;
  e.root.updateMatrixWorld(true);
  e.updateHitboxes();
  // rifle: held at the right hand, pointed where the soldier looks (or low ready)
  const hand = e.bone('hand_r', _e1);
  let pitch = -0.75;
  if (aiming || e.burst > 0) { const tp = P.pos.y + 1.2 - (e.hb.neck.y - 0.1); pitch = Math.atan2(tp, Math.max(1, dP)); }
  e.aimPitch = lerp(e.aimPitch, pitch, Math.min(1, dt * 8));
  _ge.set(e.aimPitch, e.yaw + Math.PI, 0); e.gun.quaternion.setFromEuler(_ge);
  const grip = _e2.set(0, -0.55, 0.15).multiplyScalar(0.155).applyQuaternion(e.gun.quaternion);
  e.gun.position.copy(hand).sub(grip);
  if (aiming && dP < 160) { const sh = _e3.copy(e.hb.neck); sh.y -= 0.12; sh.x += Math.cos(e.yaw) * -0.18; sh.z += -Math.sin(e.yaw) * -0.18; const fw = e.forward(new V3()).multiplyScalar(0.35); e.gun.position.lerp(sh.add(fw), 0.75); }
}
function raiseAlarm() {
  if (alarm.state !== 'idle') return;
  alarm.state = 'raised'; alarm.raisedAt = now; alarm.runner = null; stats.alarm = true;
  sirenOn(ALARM_POS); toast('Alarm raised', 'Reinforcements are coming. Cut the alarm with E to stop it.');
  for (const e of enemies) if (e.alive && e.state !== 'combat') { e.state = 'combat'; e.detect = 1; e.lastKnown.copy(P.pos); e.lastSeenT = now - 2.5; e.reactT = rand(0.3, 1); }
  spawnReinforcements();
}

// ------------------------------------------------------------------ mission state
let mode = 'loading', now = 0;
const stats = { start: 0, shots: 0, hits: 0, kills: 0, heads: 0, dmg: 0, detected: false, alarm: false, incoming: 0, end: 0 };
let won = false, flagAnim = -1, missionId = 0;
function resetMission() {
  missionId++;
  Object.assign(stats, { start: now, shots: 0, hits: 0, kills: 0, heads: 0, dmg: 0, detected: false, alarm: false, incoming: 0, end: 0 });
  won = false; flagAnim = -1; flag.position.y = flag.userData.y0 ?? (flag.userData.y0 = flag.position.y); flagMat.map = FLAG_ENEMY; flagMat.needsUpdate = true;
  Object.assign(alarm, { state: 'idle', runner: null, t: 0, raisedAt: -1, reinforced: false });
  sirenOff(); lampMat.emissiveIntensity = 0.3;
  spawnEnemies(); resetPlayer(); updateObjective(); updateAmmoHud();
  $('subs').innerHTML = ''; $('feed').innerHTML = '';
}
function aliveCount() { return enemies.filter((e) => e.alive).length; }
function updateObjective() {
  const n = aliveCount();
  $('objective').innerHTML = won ? 'Puesto Cuervo <em>liberated</em> · explore the island' : `Liberate Puesto Cuervo · <em>${n}</em> soldier${n === 1 ? '' : 's'} left`;
  $('pauseObj').textContent = won ? 'Outpost liberated. Explore freely.' : `Objective: liberate Puesto Cuervo (${n} soldier${n === 1 ? '' : 's'} left)`;
}
function checkVictory() {
  if (won || aliveCount() > 0 || (alarm.state === 'raised' && !alarm.reinforced)) return;
  if (alarm.state === 'raised' && alarm.reinforced && now - alarm.raisedAt < 9.6) { const id = missionId; setTimeout(() => { if (id === missionId) checkVictory(); }, 1000); return; }
  won = true; stats.end = now; sirenOff(); alarm.state = 'cut';
  flagAnim = 0; fanfare();
  toast('Outpost liberated', 'Puesto Cuervo is free');
  updateObjective();
  try { localStorage.setItem('islaroja.stage1', JSON.stringify({ done: true, best: Math.round(stats.end - stats.start) })); } catch (e) {}
  const id = missionId; setTimeout(() => showWin(id), 5500);
}
function showWin(id) {
  if (id !== missionId || !won) return;
  if (mode === 'pause') { setTimeout(() => showWin(id), 500); return; }
  if (mode !== 'play') return;
  const t = Math.round(stats.end - stats.start), acc = stats.shots ? Math.round(stats.hits / stats.shots * 100) : 0;
  $('winStats').innerHTML = [[`${Math.floor(t / 60)}:${String(t % 60).padStart(2, '0')}`, 'Time'], [stats.kills, 'Kills'], [stats.heads, 'Headshots'], [acc + '%', 'Accuracy'], [Math.round(stats.dmg), 'Damage taken'], [stats.alarm ? 'Raised' : 'Silent', 'Alarm']]
    .map(([v, l]) => `<div class="stat"><b>${v}</b><span>${l}</span></div>`).join('');
  const medals = [];
  if (!stats.detected) medals.push('GHOST · never spotted'); if (!stats.alarm) medals.push('NO ALARM'); if (stats.kills && stats.heads / stats.kills >= 0.5) medals.push('SHARPSHOOTER');
  if (stats.dmg === 0) medals.push('UNTOUCHABLE'); if (acc >= 60) medals.push('MARKSMAN');
  $('winMedals').innerHTML = medals.map((m) => `<span>★ ${m}</span>`).join('');
  setMode('win');
}
function hurtPlayer(d, from, why) {
  if (mode !== 'play' && mode !== 'explore') return;
  P.hp -= d; P.lastHurt = now; stats.dmg += d;
  blip(rand(90, 120), 0.12, 'sine', 0.35);
  const a = Math.atan2(from.x - P.pos.x, -(from.z - P.pos.z)) + P.yaw;
  const el = document.createElement('div'); el.className = 'ddir'; el.style.transform = `rotate(${a}rad)`; el.style.opacity = 1; $('dmgDirs').appendChild(el);
  setTimeout(() => { el.style.transition = 'opacity .8s'; el.style.opacity = 0; setTimeout(() => el.remove(), 900); }, 300);
  P.kick += 0.006; P.kickYaw += rand(-0.01, 0.01);
  if (P.hp <= 0) { P.hp = 0; P.killer = why; die(); }
}
function die() {
  toastT = 0; $('toast').style.opacity = 0;
  setMode('dead'); P.deadT = 0; sirenOff();
  $('deadMsg').textContent = P.killer || '';
  $('dead').classList.remove('show'); requestAnimationFrame(() => requestAnimationFrame(() => $('dead').classList.add('show')));
}

// ------------------------------------------------------------------ HUD helpers
let toastT = 0;
function toast(h, p) { $('toast').querySelector('h3').textContent = h; $('toast').querySelector('p').textContent = p || ''; $('toast').style.opacity = 1; toastT = 3.2; }
function feed(txt) { const d = document.createElement('div'); d.textContent = txt; $('feed').appendChild(d); setTimeout(() => { d.style.opacity = 0; setTimeout(() => d.remove(), 700); }, 2600); while ($('feed').children.length > 5) $('feed').firstChild.remove(); }
function updateAmmoHud() {
  const a = P.ammo[P.weapon], w = WEAPONS[P.weapon]; if (!a) return;
  $('wName').textContent = w.name; $('aMag').textContent = a.mag; $('aRes').textContent = a.res;
  $('aMag').className = a.mag <= Math.ceil(w.mag * 0.25) ? 'low' : '';
}
let hitT = 0;
function hitMarker(kill) { const h = $('hit'); h.className = kill ? 'kill' : ''; h.style.opacity = 1; hitT = 0.18; blip(kill ? 900 : 1800, 0.05, 'triangle', 0.12); }
const compassCtx = $('compass').getContext('2d');
function drawCompass() {
  const c = compassCtx, W = 1040, H = 68; c.clearRect(0, 0, W, H);
  const head = -P.yaw, span = Math.PI * 0.9, px = (b) => W / 2 + angDiff(head, b) / span * W;
  const g = c.createLinearGradient(0, 0, W, 0); g.addColorStop(0, 'rgba(0,0,0,0)'); g.addColorStop(0.2, 'rgba(0,0,0,.35)'); g.addColorStop(0.8, 'rgba(0,0,0,.35)'); g.addColorStop(1, 'rgba(0,0,0,0)');
  c.fillStyle = g; c.fillRect(0, 10, W, 40);
  c.textAlign = 'center'; c.font = 'bold 22px system-ui'; c.lineWidth = 2;
  for (let i = 0; i < 72; i++) {
    const b = i * Math.PI / 36, x = px(b); if (x < 0 || x > W) continue;
    const a = 1 - Math.abs(x - W / 2) / (W / 2);
    c.strokeStyle = `rgba(255,255,255,${a * 0.8})`; c.fillStyle = `rgba(255,255,255,${a})`;
    if (i % 18 === 0) c.fillText('NESW'[i / 18], x, 40); else if (i % 9 === 0) c.fillText(['NE', 'SE', 'SW', 'NW'][(i - 9) / 18], x, 40);
    else { c.beginPath(); c.moveTo(x, i % 3 ? 22 : 16); c.lineTo(x, 30); c.stroke(); }
  }
  const mark = (x0, z0, col, size) => { const b = Math.atan2(x0 - P.pos.x, -(z0 - P.pos.z)), x = clamp(px(b), 12, W - 12); c.fillStyle = col; c.beginPath(); c.moveTo(x, 52 - size); c.lineTo(x + size * 0.7, 52); c.lineTo(x, 52 + size * 0.4); c.lineTo(x - size * 0.7, 52); c.fill(); };
  if (!won) mark(OX, OZ, '#ffc93c', 12);
  for (const e of enemies) if (e.alive && (e.state === 'combat' || e.state === 'alarm')) mark(e.pos.x, e.pos.z, '#ff4a3a', 8);
  c.fillStyle = '#fff'; c.fillRect(W / 2 - 1, 6, 2, 10);
}
const mkPool = [];
const _sp = new V3();
function updateMarkers() {
  let used = 0;
  const place = (p, cls, html, style) => {
    let el = mkPool[used]; if (!el) { el = document.createElement('div'); $('markers').appendChild(el); mkPool.push(el); }
    used++; el.className = cls; if (el._h !== html) { el.innerHTML = html; el._h = html; }
    _sp.copy(p).project(camera);
    let x = (_sp.x * 0.5 + 0.5) * innerWidth, y = (-_sp.y * 0.5 + 0.5) * innerHeight;
    if (_sp.z > 1) { x = innerWidth - x; y = innerHeight - 40; }
    x = clamp(x, 30, innerWidth - 30); y = clamp(y, 70, innerHeight - 40);
    el.style.transform = `translate(${x}px,${y}px)`; el.style.left = '0'; el.style.top = '0';
    if (style) for (const k in style) el.style.setProperty(k, style[k]);
    el.style.display = '';
  };
  if (!won && P.pos.distanceTo(new V3(OX, OY, OZ)) > 35) place(new V3(OX, OY + 10, OZ), 'objMk', 'PUESTO CUERVO<br>' + Math.round(P.pos.distanceTo(new V3(OX, OY, OZ))) + ' m');
  for (const e of enemies) {
    if (!e.alive || (e.detect < 0.03 && e.state === 'patrol')) continue;
    const combat = e.state === 'combat' || e.state === 'alarm';
    const col = combat ? '#ff3b30' : e.state === 'suspicious' || e.state === 'search' ? '#ffc93c' : '#ffffff';
    place(_e1.copy(e.hb.headTop).setY(e.hb.headTop.y + 0.45), 'mk', combat ? '<span class="mkTxt" style="color:#ff3b30;margin:-11px 0 0 -4px">!</span>' : e.state === 'suspicious' || e.state === 'search' ? '<span class="mkTxt" style="color:#ffc93c;margin:-11px 0 0 -5px">?</span>' : '', { '--p': combat ? 1 : e.detect, '--c': col });
  }
  for (let i = used; i < mkPool.length; i++) mkPool[i].style.display = 'none';
}
let promptShown = '';
function updatePrompt() {
  let txt = '';
  if ((alarm.state === 'idle' || alarm.state === 'raised') && ALARM_POS.distanceTo(_e1.copy(P.pos).setY(P.pos.y + 1)) < 2.6) txt = (isTouch ? 'Tap USE' : 'Press E') + (alarm.state === 'raised' ? ' to silence the alarm' : ' to cut the alarm wires');
  if (txt !== promptShown) { promptShown = txt; $('prompt').textContent = txt; $('prompt').classList.toggle('hidden', !txt); if (isTouch) $('tUse').classList.toggle('hidden', !txt); }
}

// ------------------------------------------------------------------ player update
const _f = new V3(), _r = new V3(), _wish = new V3();
function updatePlayer(dt) {
  // look
  const sens = S.sens * (P.adsT > 0.5 ? 0.6 : 1);
  P.yaw -= mouseDX * 0.0022 * sens; P.pitch -= mouseDY * 0.0022 * sens * (S.invert ? -1 : 1);
  P.sway.x = lerp(P.sway.x, clamp(mouseDX * 0.0008, -0.06, 0.06), Math.min(1, dt * 10)); P.sway.y = lerp(P.sway.y, clamp(mouseDY * 0.0008, -0.06, 0.06), Math.min(1, dt * 10));
  mouseDX = mouseDY = 0;
  P.pitch = clamp(P.pitch, -1.45, 1.45);
  // movement intent
  let ix = 0, iz = 0;
  if (keys.KeyW || keys.ArrowUp) iz += 1; if (keys.KeyS || keys.ArrowDown) iz -= 1; if (keys.KeyA || keys.ArrowLeft) ix -= 1; if (keys.KeyD || keys.ArrowRight) ix += 1;
  ix += touch.mx; iz += touch.mz;
  const il = Math.hypot(ix, iz); if (il > 1) { ix /= il; iz /= il; }
  const crouching = (P.crouch || P.crouchHold) && !P.swim;
  P.sprint = (keys.ShiftLeft || keys.ShiftRight || touch.sprint) && iz > 0.3 && !crouching && P.adsT < 0.3 && P.reloadT <= 0 && !P.trigger;
  if (P.sprint && P.crouch) P.crouch = false;
  P.crouchT = clamp(P.crouchT + (crouching ? dt : -dt) * 6, 0, 1);
  let speed = P.swim ? 3 : crouching ? 2.4 : P.sprint ? 7.4 : 4.6;
  if (P.adsT > 0.5) speed *= 0.6;
  _f.set(-Math.sin(P.yaw), 0, -Math.cos(P.yaw)); _r.set(Math.cos(P.yaw), 0, -Math.sin(P.yaw));
  _wish.set(0, 0, 0).addScaledVector(_f, iz).addScaledVector(_r, ix).multiplyScalar(speed);
  const acc = P.onGround || P.swim ? 11 : 2.5;
  P.vel.x = lerp(P.vel.x, _wish.x, Math.min(1, acc * dt)); P.vel.z = lerp(P.vel.z, _wish.z, Math.min(1, acc * dt));
  // gravity, swimming
  const g = groundAt(P.pos.x, P.pos.z, P.pos.y);
  P.swim = g < -1.25 && P.pos.y < -1.15;
  if (P.swim) { P.vel.y = lerp(P.vel.y, (-1.35 - P.pos.y) * 3, Math.min(1, dt * 5)); }
  else P.vel.y -= 21 * dt;
  const ox = P.pos.x, oz = P.pos.z;
  P.pos.addScaledVector(P.vel, dt);
  resolveCollisions(P.pos, 0.35, 1.75);
  // stay on the island
  const R = Math.hypot(P.pos.x, P.pos.z);
  if (R > 430) { P.pos.x *= 430 / R; P.pos.z *= 430 / R; if (toastT <= 0) toast('Turn back', "Varga's patrol boats are out there"); }
  const g2 = groundAt(P.pos.x, P.pos.z, Math.max(P.pos.y, P.pos.y - P.vel.y * dt));
  if (P.pos.y <= g2 + 0.02 && !P.swim) {
    if (!P.onGround && P.vel.y < -8) { footstep(surfaceAt(P.pos.x, P.pos.z), 0.5); if (P.vel.y < -15) hurtPlayer((-P.vel.y - 15) * 4, P.pos, 'Fell too far'); }
    P.pos.y = g2; P.vel.y = 0; P.onGround = true;
  } else if (P.pos.y - g2 > 0.3 || P.vel.y > 0) P.onGround = false;
  else if (P.vel.y <= 0 && !P.swim) { P.pos.y = g2; P.onGround = true; }
  // steep slopes push you down
  const sl = Math.hypot(heightAt(P.pos.x + 0.5, P.pos.z) - heightAt(P.pos.x - 0.5, P.pos.z), heightAt(P.pos.x, P.pos.z + 0.5) - heightAt(P.pos.x, P.pos.z - 0.5));
  if (sl > 1.4 && P.onGround && P.pos.y - heightAt(P.pos.x, P.pos.z) < 0.1) { P.pos.x = lerp(P.pos.x, ox, 0.6); P.pos.z = lerp(P.pos.z, oz, 0.6); }
  P.speed = Math.hypot(P.pos.x - ox, P.pos.z - oz) / Math.max(dt, 1e-4);
  // footsteps + head bob
  if (P.onGround && P.speed > 0.5) {
    P.bob += dt * P.speed * 1.75; P.stepD += P.speed * dt;
    const stride = P.sprint ? 2.1 : crouching ? 1.1 : 1.65;
    if (P.stepD > stride) { P.stepD = 0; const onBox = P.pos.y - heightAt(P.pos.x, P.pos.z) > 0.08; footstep(onBox ? 'wood' : surfaceAt(P.pos.x, P.pos.z), crouching ? 0.1 : P.sprint ? 0.3 : 0.2); if (!crouching) hearNoiseSoft(); }
  } else P.bob = lerp(P.bob, Math.round(P.bob / Math.PI) * Math.PI, Math.min(1, dt * 4));
  // in a bush?
  P.inBush = gridQuery(bushGrid, P.pos.x, P.pos.z, 1.5, _q1).some((b) => Math.hypot(b.x - P.pos.x, b.z - P.pos.z) < b.r);
  // health regen
  if (now - P.lastHurt > 5 && P.hp < 100) P.hp = Math.min(100, P.hp + 14 * dt);
  // ammo pickups
  for (let i = ammoBoxes.length - 1; i >= 0; i--) {
    const a = ammoBoxes[i]; a.t += dt;
    if (a.t > 0.8 && a.mesh.position.distanceTo(P.pos) < 1.7) {
      P.ammo.rifle.res += 30; P.ammo.pistol.res += 12; scene.remove(a.mesh); ammoBoxes.splice(i, 1);
      feed('+30 AK AMMO  +12 PISTOL'); click(0.4, 1500); click(0.4, 2200, 0.08); updateAmmoHud();
    }
  }
  // camera
  const eyeH = lerp(1.66, 1.08, P.crouchT) + (P.swim ? -0.25 : 0);
  const bobA = P.onGround ? Math.min(P.speed / 7, 1) : 0;
  camera.position.set(P.pos.x, P.pos.y + eyeH + Math.abs(Math.sin(P.bob)) * 0.045 * bobA * (1 - P.adsT * 0.8), P.pos.z);
  camera.position.x += Math.cos(P.yaw) * Math.sin(P.bob) * 0.02 * bobA;
  P.kick = lerp(P.kick, 0, Math.min(1, dt * 9)); P.kickYaw = lerp(P.kickYaw, 0, Math.min(1, dt * 9));
  camera.rotation.set(P.pitch + P.kick, P.yaw + P.kickYaw, Math.sin(P.bob * 0.5) * 0.004 * bobA);
  P.adsT = clamp(P.adsT + (P.ads && P.reloadT <= 0 && P.switchT <= 0 && !P.sprint ? dt : -dt) * 7, 0, 1);
  const w = WEAPONS[P.weapon];
  const fov = S.fov * lerp(1, w.adsFov, P.adsT);
  if (Math.abs(camera.fov - fov) > 0.01) { camera.fov = fov; camera.updateProjectionMatrix(); }
}
let quietStepT = 0;
function hearNoiseSoft() { // running footsteps can be heard close by
  if (P.sprint && now - quietStepT > 0.5) { quietStepT = now; for (const e of enemies) if (e.alive && e.state === 'patrol' && e.pos.distanceTo(P.pos) < 11) { e.detect = Math.min(1, e.detect + 0.25); e.lastKnown.copy(P.pos); } }
}

// ------------------------------------------------------------------ weapons update
const _co = new V3(), _cd = new V3(), _sq = new THREE.Quaternion();
function updateWeapon(dt) {
  const w = WEAPONS[P.weapon], a = P.ammo[P.weapon];
  if (P.switchT > 0) P.switchT -= dt;
  if (P.reloadT > 0) {
    P.reloadT -= dt;
    if (P.reloadT <= 0) { const n = Math.min(w.mag - a.mag, a.res); a.mag += n; a.res -= n; updateAmmoHud(); }
  }
  P.fireT -= dt; P.heat = Math.max(0, P.heat - dt * 1.8);
  const canFire = P.reloadT <= 0 && P.switchT <= 0 && !P.sprint && (mode === 'play' || mode === 'explore');
  if (P.trigger && canFire && P.fireT <= 0 && (w.auto || P.triggerEdge)) {
    if (a.mag <= 0) { if (P.triggerEdge) { click(0.35, 2600); if (a.res > 0) reload(); } }
    else { shoot(w, a); P.fireT = 60 / w.rpm; }
  }
  if (P.sprint && P.trigger) P.sprint = false;
  P.triggerEdge = false;
  // flash fade
  if (w.flash.visible && (w.flash.userData.t -= dt) <= 0) w.flash.visible = false;
  if (flashLight.intensity > 0) flashLight.intensity = Math.max(0, flashLight.intensity - dt * 900);
  vmFlash.intensity = flashLight.intensity * 0.04;
  // viewmodel pose
  const ads = P.adsT, k = ads * ads * (3 - 2 * ads);
  w.anchor.quaternion.identity().slerp(w.adsQ, k);
  w.anchor.position.copy(w.hip).lerp(w.aim, k).negate();
  const bobA = P.onGround ? Math.min(P.speed / 7, 1) * (1 - k * 0.85) : 0;
  let rx = 0, ry = 0, rz = 0, px = 0, py = 0, pz = 0;
  px += Math.sin(P.bob) * 0.022 * bobA; py += -Math.abs(Math.cos(P.bob)) * 0.02 * bobA;
  px += -P.sway.x * (1 - k * 0.7); py += P.sway.y * (1 - k * 0.7); rz += P.sway.x * 1.2 * (1 - k);
  if (P.sprint) { const s = Math.min(1, P.speed / 6); rx += -0.12 * s; ry += 0.4 * s; px += 0.04 * s; py -= 0.03 * s; }
  if (P.crouchT > 0 && k < 0.5) { rz += 0.06 * P.crouchT; }
  // recoil
  pz += P.vmKick || 0; rx += (P.vmKick || 0) * 1.4; P.vmKick = lerp(P.vmKick || 0, 0, Math.min(1, dt * 14));
  // reload: tilt the gun down and twist, then bring it back
  if (P.reloadT > 0) { const t = 1 - P.reloadT / w.reload, s = Math.sin(Math.min(1, t) * Math.PI); rx += -0.55 * s; rz += 0.5 * s; py -= 0.12 * s; px += 0.05 * s; }
  if (P.switchT > 0) { const s = P.switchT / 0.45; rx += -0.9 * s; py -= 0.5 * s; }
  if (mode === 'dead') { py -= 0.5; }
  vmRoot.position.set(px, py, pz); vmRoot.rotation.set(rx, ry, rz);
  vmCam.fov = lerp(60, 44, k); vmCam.updateProjectionMatrix();
  // light the gun like the world: dim it in the shade
  vmSun.position.copy(SUN_DIR).applyQuaternion(_sq.copy(camera.quaternion).invert());
  vmSun.intensity = lerp(vmSun.intensity, 2.6 * P.shade, Math.min(1, dt * 4));
  vmScene.environmentRotation.copy(camera.rotation);
  // crosshair spread
  const spr = (P.adsT > 0.6 ? 0 : (w.spread * (1 + P.heat) * (P.speed > 0.5 ? 1.5 : 1) * (P.crouchT > 0.5 ? 0.75 : 1)) * 5 + 4);
  const xh = $('xhair'); xh.style.opacity = P.adsT > 0.6 || P.sprint ? 0 : 1;
  xh.children[0].style.top = (-spr - 8) + 'px'; xh.children[1].style.top = spr + 'px'; xh.children[2].style.left = (-spr - 8) + 'px'; xh.children[3].style.left = spr + 'px';
}
function shoot(w, a) {
  a.mag--; updateAmmoHud(); stats.shots++;
  const moving = P.speed > 0.5;
  const sp = THREE.MathUtils.degToRad(lerp(w.spread, w.ads, P.adsT) * (1 + P.heat) * (moving ? 1.5 : 1) * (P.crouchT > 0.5 ? 0.75 : 1) * (P.onGround ? 1 : 2));
  camera.updateMatrixWorld();
  _co.copy(camera.position);
  const r = Math.sqrt(Math.random()) * sp, th = Math.random() * Math.PI * 2;
  _cd.set(Math.cos(th) * Math.tan(r), Math.sin(th) * Math.tan(r), -1).normalize().applyQuaternion(camera.quaternion);
  const hit = raycast(_co, _cd, 600, true);
  // tracer from the gun barrel
  const from = new V3(0.16, -0.12, -0.6).applyQuaternion(camera.quaternion).add(camera.position);
  if (Math.random() < 0.6) tracer(from, hit.point, 0.045);
  if (hit.type) impact(hit);
  if (hit.type === 'enemy') {
    const e = hit.enemy, d = hit.t;
    let dmg = w.dmg * (hit.part === 'head' ? w.head : hit.part === 'leg' ? 0.7 : 1) * (d > 70 ? 0.8 : 1);
    stats.hits++;
    const killed = damageEnemy(e, dmg, hit.part, _cd);
    hitMarker(killed);
    if (hit.part === 'head') blip(2400, 0.08, 'sine', 0.1, 0.02);
  }
  // effects
  w.flash.visible = true; w.flash.userData.t = 0.045; w.flash.material.rotation = rand(0, 6.28); w.flash.scale.setScalar((w.sound === 'rifle' ? 0.6 : 0.45) * rand(0.8, 1.2));
  flashLight.position.copy(from); flashLight.intensity = 60;
  gunshotSound(w.sound, null);
  click(0.08, 5200, 0.04);
  const rk = w.recoil * (P.adsT > 0.5 ? 0.55 : 1) * (P.crouchT > 0.5 ? 0.8 : 1);
  P.pitch += 0.0105 * rk; P.yaw += rand(-0.004, 0.004) * rk; P.kick += 0.012 * rk; P.vmKick = (P.vmKick || 0) + 0.07 * rk;
  P.heat = Math.min(2.5, P.heat + (w.auto ? 0.22 : 0.4));
  if (mode === 'play') hearNoise(P.pos, 130);
  // the bullet cracks past soldiers it nearly hit
  for (const e of enemies) if (e.alive && e.state !== 'combat' && e.state !== 'alarm') {
    const toE = _e1.copy(e.pos).setY(e.pos.y + 1.2).sub(_co), proj = toE.dot(_cd);
    if (proj > 0 && proj < hit.t + 2 && toE.addScaledVector(_cd, -proj).length() < 4) enterCombat(e, P.pos);
  }
}

// ------------------------------------------------------------------ menus + modes
const screens = ['menu', 'brief', 'settings', 'controls', 'credits', 'pause', 'dead', 'win'];
let backTo = 'menu';
function show(id) { for (const s of screens) $(s).classList.toggle('hidden', s !== id); }
function setMode(m) {
  mode = m;
  const playing = m === 'play' || m === 'explore';
  $('hud').classList.toggle('hidden', !(playing || m === 'pause' || m === 'dead'));
  $('touch').classList.toggle('hidden', !(playing && isTouch));
  if (playing) show(null);
  else if (m === 'menu') show('menu');
  else if (m === 'pause') show('pause');
  else if (m === 'dead') show('dead');
  else if (m === 'win') show('win');
  if (!playing && document.pointerLockElement) document.exitPointerLock();
  if (!playing) { P.trigger = false; P.ads = false; }
  ambBus.gain.setTargetAtTime(playing ? 0.9 : m === 'menu' ? 0.6 : 0.3, AC.currentTime, 0.4);
}
function unlockAudio() { if (AC.state !== 'running') AC.resume().then(startAmbience).catch(() => {}); else startAmbience(); }
function deploy() {
  unlockAudio(); resetMission(); setMode('play'); stats.start = now;
  toast('Puesto Cuervo', 'Follow the road north. Stay quiet.');
  if (!isTouch && wantLock) lockPointer();
}
function pause() { if (mode !== 'play' && mode !== 'explore') return; P.prevMode = mode; setMode('pause'); }
function resume() { setMode(P.prevMode || 'play'); if (!isTouch && wantLock) lockPointer(); }
document.addEventListener('click', (e) => {
  const b = e.target.closest('[data-act]'); if (!b) return;
  unlockAudio(); click(0.15, 2600);
  const act = b.dataset.act;
  if (act === 'brief') { show('brief'); drawBriefMap(); syncSeg('diffSeg', S.diff); }
  else if (act === 'settings' || act === 'controls' || act === 'credits') { backTo = mode === 'pause' ? 'pause' : 'menu'; show(act); if (act === 'settings') syncSettings(); }
  else if (act === 'back') show(backTo === 'pause' && mode === 'pause' ? 'pause' : 'menu');
  else if (act === 'deploy') deploy();
  else if (act === 'resume') resume();
  else if (act === 'restart') { deploy(); }
  else if (act === 'quit') { resetMission(); setMode('menu'); updateMenuFoot(); }
  else if (act === 'explore') { setMode('explore'); if (!isTouch && wantLock) lockPointer(); }
});
addEventListener('keydown', (e) => { if (e.code === 'Escape' && ['settings', 'controls', 'credits', 'brief'].some((s) => !$(s).classList.contains('hidden'))) show(backTo === 'pause' && mode === 'pause' ? 'pause' : 'menu'); });
function syncSeg(id, v) { for (const b of $(id).children) b.classList.toggle('on', b.dataset.v === v); }
$('diffSeg').addEventListener('click', (e) => { const v = e.target.dataset.v; if (v) { S.diff = v; saveS(); syncSeg('diffSeg', v); } });
$('qSeg').addEventListener('click', (e) => { const v = e.target.dataset.v; if (v && v !== QUAL) { S.quality = v; saveS(); location.reload(); } });
function syncSettings() {
  syncSeg('qSeg', QUAL);
  $('sRs').value = S.rs; $('rsVal').textContent = S.rs + '%';
  $('sFov').value = S.fov; $('fovVal').textContent = S.fov + '°';
  $('sSens').value = S.sens; $('sensVal').textContent = (+S.sens).toFixed(2) + '×';
  $('sVol').value = S.vol; $('volVal').textContent = Math.round(S.vol * 100) + '%';
  $('sInv').checked = S.invert; $('sVoice').checked = S.voice; $('sFps').checked = S.fps;
}
const bindR = (id, key, fn) => $(id).addEventListener('input', (e) => { S[key] = +e.target.value; saveS(); syncSettings(); fn && fn(); });
bindR('sRs', 'rs', applyPR); bindR('sFov', 'fov'); bindR('sSens', 'sens'); bindR('sVol', 'vol', () => { master.gain.value = S.vol; });
const bindC = (id, key, fn) => $(id).addEventListener('change', (e) => { S[key] = e.target.checked; saveS(); fn && fn(); });
bindC('sInv', 'invert'); bindC('sVoice', 'voice'); bindC('sFps', 'fps', () => $('fps').classList.toggle('hidden', !S.fps));
$('fps').classList.toggle('hidden', !S.fps);
function updateMenuFoot() {
  try { const s = JSON.parse(localStorage.getItem('islaroja.stage1') || 'null'); if (s && s.done) $('menuFoot').innerHTML = `General Varga's Guardia Roja has held the island for eleven years. <span class="badge">CUERVO LIBERATED</span>`; } catch (e) {}
}
function drawBriefMap() {
  const c = $('briefMap'), x = c.getContext('2d'), img = x.createImageData(N, N);
  for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) {
    const k = j * N + i, h = G.H[k], s = G.SP;
    let r, g, b;
    if (h < 0) { const d = clamp(-h / 12, 0, 1); r = 20 - d * 10; g = 90 - d * 40; b = 110 - d * 30; }
    else { const w = [s[k * 4] / 255, s[k * 4 + 1] / 255, s[k * 4 + 2] / 255, s[k * 4 + 3] / 255]; r = w[0] * 214 + w[1] * 72 + w[2] * 128 + w[3] * 120; g = w[0] * 194 + w[1] * 118 + w[2] * 122 + w[3] * 92; b = w[0] * 144 + w[1] * 54 + w[2] * 112 + w[3] * 62; const sh = 0.75 + h / 120; r *= sh; g *= sh; b *= sh; }
    img.data.set([r, g, b, 255], k * 4);
  }
  const tmp = document.createElement('canvas'); tmp.width = tmp.height = N; tmp.getContext('2d').putImageData(img, 0, 0);
  x.imageSmoothingEnabled = true; x.drawImage(tmp, 0, 0, 400, 400);
  const map = (wx, wz) => [(wx + HALF) / SZ * 400, (wz + HALF) / SZ * 400];
  x.strokeStyle = 'rgba(120,80,50,.9)'; x.lineWidth = 2.5; x.setLineDash([5, 4]); x.beginPath(); ROAD.forEach(([a, b], i) => { const [u, v] = map(a, b); i ? x.lineTo(u, v) : x.moveTo(u, v); }); x.stroke(); x.setLineDash([]);
  const [ox, oz] = map(OX, OZ); x.strokeStyle = '#d8322a'; x.lineWidth = 3; x.strokeRect(ox - 10, oz - 10, 20, 20); x.fillStyle = '#fff'; x.font = 'bold 13px system-ui'; x.fillText('PUESTO CUERVO', ox + 16, oz + 4);
  const [sx, sz] = map(SPAWN.x, SPAWN.z); x.fillStyle = '#ffc93c'; x.beginPath(); x.arc(sx, sz, 6, 0, 7); x.fill(); x.fillStyle = '#fff'; x.fillText('LANDING', sx + 10, sz + 4);
  x.fillStyle = 'rgba(255,255,255,.7)'; x.font = 'bold 12px system-ui'; x.fillText('N ↑', 368, 22);
}

// ------------------------------------------------------------------ main loop
placeVegetation(); buildInstances();
spawnEnemies(); resetPlayer(); updateObjective(); updateMenuFoot();
flag.userData.y0 = flag.position.y;
let last = performance.now(), fpsAcc = 0, fpsN = 0, cullT = 0, shadeT = 0;
const menuCam = { a: 2.2 };
function frame(t) {
  requestAnimationFrame(frame);
  const dt = Math.min(0.05, (t - last) / 1000); last = t;
  if (mode !== 'pause' && mode !== 'win') now += dt;
  windU.value += dt;
  const playing = mode === 'play' || mode === 'explore';
  if (playing) { updatePlayer(dt); updateWeapon(dt); }
  else if (mode === 'menu' || mode === 'loading') {
    menuCam.a += dt * 0.035;
    const r = 78; camera.position.set(OX + Math.cos(menuCam.a) * r, OY + 46, OZ + Math.sin(menuCam.a) * r);
    camera.lookAt(OX, OY + 4, OZ);
    if (camera.fov !== 60) { camera.fov = 60; camera.updateProjectionMatrix(); }
  } else if (mode === 'dead') {
    P.deadT += dt; const k = Math.min(1, P.deadT / 1.1);
    camera.position.y = lerp(camera.position.y, P.pos.y + 0.35, Math.min(1, dt * 4)); camera.rotation.z = lerp(camera.rotation.z, 0.9, Math.min(1, dt * 3)); camera.rotation.x = lerp(camera.rotation.x, -0.2, dt * 2);
    $('vignette').style.opacity = 0.9 * k;
  }
  if (mode !== 'pause' && mode !== 'win') {
    for (const e of enemies) updateEnemy(e, playing || mode === 'dead' ? dt : dt);
    updateEffects(dt);
    if (alarm.state === 'raised') lampMat.emissiveIntensity = (now * 3 % 1) < 0.5 ? 6 : 0.2;
    waveFlag(now);
    if (flagAnim >= 0) {
      flagAnim += dt; const y0 = flag.userData.y0;
      if (flagAnim < 2.5) flag.position.y = y0 - 6.8 * (flagAnim / 2.5);
      else if (flagAnim < 3) { flagMat.map = FLAG_REBEL; flagMat.needsUpdate = true; }
      else if (flagAnim < 5.5) flag.position.y = y0 - 6.8 * (1 - (flagAnim - 3) / 2.5);
      else { flag.position.y = y0; flagAnim = -1; }
    }
  }
  // sun + shadows follow the camera, snapped to shadow texels to stop shimmering
  const tex = Q.ext * 2 / Q.shadow, cx = Math.round(camera.position.x / tex) * tex, cz = Math.round(camera.position.z / tex) * tex;
  sun.target.position.set(cx, OY, cz); sun.position.set(cx, OY, cz).addScaledVector(SUN_DIR, 200);
  if (water) { water.material.uniforms.time.value += dt * 0.5; }
  else if (waterStd) { waterStd.material.normalMap.offset.x += dt * 0.004; waterStd.material.normalMap.offset.y += dt * 0.0025; }
  // vegetation culling by distance
  cullT -= dt;
  if (cullT <= 0) { cullT = 0.3; for (const im of vegMeshes) { const s = im.boundingSphere; im.visible = s.center.distanceTo(camera.position) - s.radius < im.userData.far; } }
  // is the player standing in shade? (dims the gun lighting)
  shadeT -= dt;
  if (playing && shadeT <= 0) { shadeT = 0.25; const o = camera.position.clone(); let blocked = false; for (const b of boxes) if (rayBox(o, SUN_DIR, b, 60) < 60) { blocked = true; break; } if (!blocked) for (const c of gridQuery(grid, o.x, o.z, 8, _q1)) if (!c.box && Math.hypot(c.x - o.x, c.z - o.z) < 6) { blocked = Math.random() < 0.6; break; } P.shade = blocked ? 0.35 : 1; }
  // HUD
  if (playing || mode === 'dead') {
    $('hpNum').textContent = Math.ceil(P.hp); $('hpBar').style.width = P.hp + '%';
    $('stance').textContent = P.swim ? 'SWIMMING' : (P.crouchT > 0.5 ? 'CROUCHED' : P.sprint ? 'SPRINTING' : 'STANDING') + (P.inBush && P.crouchT > 0.5 ? ' · HIDDEN' : '');
    if (mode !== 'dead') $('vignette').style.opacity = clamp((60 - P.hp) / 60, 0, 1) * 0.9;
    $('underwater').style.opacity = camera.position.y < 0 ? 1 : 0;
    $('scope').style.opacity = P.adsT * 0.9;
    drawCompass(); updateMarkers(); updatePrompt();
    if (hitT > 0) { hitT -= dt; if (hitT <= 0) $('hit').style.opacity = 0; }
    if (toastT > 0) { toastT -= dt; if (toastT <= 0) $('toast').style.opacity = 0; }
    if (amb.surf) amb.surf.gain.value = clamp(0.4 - P.pos.y * 0.02, 0.05, 0.4);
    if (amb.insects) amb.insects.gain.value = clamp(0.02 + (P.pos.y - 3) * 0.002, 0, 0.05);
  }
  // render
  updateListener();
  renderer.clear();
  renderer.render(scene, camera);
  if (playing || mode === 'dead') { renderer.clearDepth(); renderer.render(vmScene, vmCam); }
  if (S.fps) { fpsAcc += dt; fpsN++; if (fpsAcc > 0.5) { $('fps').textContent = Math.round(fpsN / fpsAcc) + ' fps · ' + renderer.info.render.calls + ' calls'; fpsAcc = 0; fpsN = 0; } }
}
// first frame: compile shaders while the loading screen is still up
renderer.compile(scene, camera);
requestAnimationFrame(frame);
$('loadBar').style.width = '100%'; $('loadPct').textContent = 'READY';
setTimeout(() => { $('loading').style.transition = 'opacity .8s'; $('loading').style.opacity = 0; setTimeout(() => $('loading').remove(), 900); setMode('menu'); }, 250);

// debug / test hooks
window.__isla = { scene, renderer, P, enemies, alarm, stats, setMode, deploy, raycast, heightAt, KINDS, get mode() { return mode; }, WEAPONS, camera, killAll: () => enemies.forEach((e) => e.alive && killEnemy(e, false)), hurtPlayer, resume, pause };
