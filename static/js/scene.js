// Scene posts (blog.scene): one isometric scene behind the whole post. Each
// <section> carries a shot; when a section reaches the reading line the camera
// eases to frame the shot's focus in the part of the screen the text leaves
// free, and the scene advances to the shot's step.
import * as THREE from 'three';
import { CSS2DRenderer } from 'three/addons/renderers/CSS2DRenderer.js';
import { CSS3DRenderer, CSS3DObject } from 'three/addons/renderers/CSS3DRenderer.js';
import { ISO, blockCorners, buildWorld, cssVar, makeRenderer, wirePicking } from './iso-world.js';

const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
const narrow = matchMedia('(max-width: 52rem)');
const MOVE_MS = 1100;
const VIEW = 12; // world units visible vertically at zoom 1

const root = document.querySelector('.c-scene');
const stage = root.querySelector('.c-scene__stage');
const spec = JSON.parse(root.querySelector('.c-scene__world').textContent);
const sections = [...root.querySelectorAll('.c-scene__section')];
const shots = sections.map((s) => JSON.parse(s.dataset.shot));

// Layers, back to front: code panels (HTML in 3D), the WebGL scene, block labels.
// The WebGL scene punches transparent holes where panels are visible, so blocks
// in front of a panel hide it and a panel in front of a block hides the block.
const panelLayer = new CSS3DRenderer();
panelLayer.domElement.className = 'c-scene__panels';
const renderer = makeRenderer();
renderer.domElement.className = 'c-scene__canvas';
const labels = new CSS2DRenderer();
labels.domElement.className = 'c-scene__labels';
stage.append(panelLayer.domElement, renderer.domElement, labels.domElement);

const scene = new THREE.Scene();
const camera = new THREE.OrthographicCamera();

// Styles that show the stage apply from here on, so panels can be measured.
document.documentElement.classList.add('is-scene-ready');

// Panels: move each `:panel` code block out of the text and into the scene.
const panels = {};
const panelHolders = [];
const slabColor = cssVar(root, '--code-bg');
for (const [id, p] of Object.entries(spec.panels)) {
  const el = root.querySelector(`.c-scene-panel[data-panel="${CSS.escape(id)}"]`);
  if (!el) { console.warn(`scene.edn has panel ${id}, but no code block is tagged :panel ${id}`); continue; }
  // The stage is hidden from assistive technology, so a copy stays in the text for screen readers.
  const copy = el.cloneNode(true);
  copy.classList.add('is-screen-reader-copy');
  el.before(copy);
  el.classList.add('is-in-scene');
  stage.append(el); // measure at its in-scene width before CSS3D takes it over
  const scale = p.width / el.offsetWidth;
  const height = el.offsetHeight * scale;

  const holder = new THREE.Group();
  holder.position.fromArray(p.at);
  if (p.tilt === 'flat') holder.rotation.x = -Math.PI / 2;
  else if (p.tilt === 'upright') holder.lookAt(holder.position.clone().add(new THREE.Vector3(1, 0, 1)));
  else holder.lookAt(holder.position.clone().add(ISO));
  scene.add(holder);

  const html = new CSS3DObject(el);
  html.scale.setScalar(scale);
  holder.add(html);
  const hole = new THREE.Mesh(new THREE.PlaneGeometry(p.width, height),
    new THREE.MeshBasicMaterial({ color: 0x000000, opacity: 0, blending: THREE.NoBlending }));
  holder.add(hole);
  const slab = new THREE.Mesh(new THREE.BoxGeometry(p.width + 0.16, height + 0.16, 0.12),
    new THREE.MeshLambertMaterial({ color: slabColor }));
  slab.position.z = -0.07;
  slab.castShadow = true;
  holder.add(slab);

  holder.updateMatrixWorld(true);
  panels[id] = [[-1, -1], [1, -1], [1, 1], [-1, 1]]
    .map(([sx, sy]) => new THREE.Vector3(sx * p.width / 2, sy * height / 2, 0).applyMatrix4(holder.matrixWorld));
  panelHolders.push({ holder, step: p.step, grow: 0 });
}

// Panels pop in at their step, the way blocks rise out of the ground.
function updatePanels(step, dt, still) {
  for (const p of panelHolders) {
    const want = p.step <= step ? 1 : 0;
    p.grow = still ? want : p.grow + (want - p.grow) * Math.min(1, Math.max(dt, 0) * 8);
    p.holder.visible = p.grow > 0.01;
    p.holder.scale.setScalar(Math.max(p.grow, 0.001));
  }
}

const world = buildWorld(scene, spec, root, Object.values(panels).flat());
const nodeSpecs = Object.fromEntries(spec.nodes.map((n) => [n.id, n]));
wirePicking(world, renderer.domElement, camera, root, (on) => stage.classList.toggle('is-pointing', on));

// The camera keeps the isometric orientation; a shot only slides it within its
// own plane (x, y) and zooms.
const base = world.center.clone().addScaledVector(ISO, 100);
camera.position.copy(base);
camera.lookAt(world.center);
camera.updateMatrixWorld();
const right = new THREE.Vector3().setFromMatrixColumn(camera.matrixWorld, 0);
const up = new THREE.Vector3().setFromMatrixColumn(camera.matrixWorld, 1);
const view = { x: 0, y: 0, zoom: 1 };
const applyView = () => {
  camera.position.copy(base).addScaledVector(right, view.x).addScaledVector(up, view.y);
  camera.zoom = view.zoom;
  camera.updateProjectionMatrix();
};

// The part of the stage, in pixels, that the shot's text leaves free.
function freeRegion(text, w, h) {
  if (narrow.matches) return { x: 0, y: 0, w, h };
  if (text === 'left') return { x: w * 0.42, y: 0, w: w * 0.58, h };
  if (text === 'right') return { x: 0, y: 0, w: w * 0.58, h };
  return { x: 0, y: 0, w, h: h * 0.6 }; // bottom
}

function framing(shot) {
  const pts = shot.focus.flatMap((id) => panels[id] ?? (nodeSpecs[id] ? blockCorners(nodeSpecs[id]) : []));
  const coords = (pts.length ? pts : world.corners).map((p) => {
    const d = p.clone().sub(base);
    return [d.dot(right), d.dot(up)];
  });
  const xs = coords.map((c) => c[0]), ys = coords.map((c) => c[1]);
  const [minX, maxX, minY, maxY] = [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)];
  const { width: w, height: h } = stage.getBoundingClientRect();
  const r = freeRegion(shot.text, w, h);
  const pxPerUnit = h / VIEW; // at zoom 1
  const zoom = Math.min(4, shot.zoom * 0.82 * Math.min(r.w / (maxX - minX), r.h / (maxY - minY)) / pxPerUnit);
  const k = pxPerUnit * zoom;
  return {
    x: (minX + maxX) / 2 - (r.x + r.w / 2 - w / 2) / k,
    y: (minY + maxY) / 2 + (r.y + r.h / 2 - h / 2) / k,
    zoom,
  };
}

// Camera moves: ease from where the camera is to the new framing.
let move = null;
const ease = (t) => (t < 0.5 ? 4 * t * t * t : 1 - (-2 * t + 2) ** 3 / 2);
function frame(shot, instant) {
  const to = framing(shot);
  if (instant || reducedMotion.matches) { Object.assign(view, to); move = null; return; }
  move = { from: { ...view }, to, start: performance.now() };
}
function stepMove(now) {
  if (!move) return;
  const t = Math.min(1, (now - move.start) / MOVE_MS), e = ease(t);
  const { from, to } = move;
  view.x = from.x + (to.x - from.x) * e;
  view.y = from.y + (to.y - from.y) * e;
  view.zoom = Math.exp(Math.log(from.zoom) + (Math.log(to.zoom) - Math.log(from.zoom)) * e);
  if (t === 1) move = null;
}

// Which section is current: in a post, the last one whose top has passed the
// reading line; when presenting, the one the arrow keys chose.
let current = -1;
let presenting = false;
function setCurrent(i, instant = false) {
  if (i === current) return;
  current = i;
  if (presenting) history.replaceState(null, '', `#present/${i + 1}`);
  sections.forEach((s, k) => s.classList.toggle('is-current', k === i));
  root.dataset.side = shots[i].text;
  frame(shots[i], instant);
}
function fromScroll() {
  if (presenting) return;
  const { bottom } = stage.getBoundingClientRect();
  const line = narrow.matches ? bottom + (innerHeight - bottom) * 0.3 : innerHeight * 0.55;
  let i = 0;
  sections.forEach((s, k) => { if (s.getBoundingClientRect().top < line) i = k; });
  setCurrent(i);
}
let scrollQueued = false;
addEventListener('scroll', () => {
  if (scrollQueued) return;
  scrollQueued = true;
  requestAnimationFrame(() => { scrollQueued = false; fromScroll(); });
}, { passive: true });

// Presenting: one section at a time, stepped with the keyboard, for talks.
const presentButton = root.querySelector('.c-scene__present');
// The URL follows the section while presenting (#present/3), so a reload or a
// shared link opens at the same place.
function present(on, start) {
  presenting = on;
  document.documentElement.classList.toggle('is-presenting', on);
  presentButton.textContent = on ? 'Exit' : 'Present';
  if (on) {
    const i = Math.max(start ?? current, 0);
    current = -1;
    setCurrent(i, true);
  } else {
    history.replaceState(null, '', location.pathname);
    sections[current].scrollIntoView({ block: 'start' });
    fromScroll();
  }
  resize();
}
presentButton.addEventListener('click', () => present(!presenting));
addEventListener('keydown', (ev) => {
  if (!presenting || ev.metaKey || ev.ctrlKey || ev.altKey) return;
  if (['ArrowRight', 'PageDown', ' '].includes(ev.key)) setCurrent(Math.min(sections.length - 1, current + 1));
  else if (['ArrowLeft', 'PageUp'].includes(ev.key)) setCurrent(Math.max(0, current - 1));
  else if (ev.key === 'Home') setCurrent(0);
  else if (ev.key === 'End') setCurrent(sections.length - 1);
  else if (ev.key === 'Escape') present(false);
  else return;
  ev.preventDefault();
});

function resize() {
  const { width, height } = stage.getBoundingClientRect();
  if (!width || !height) return;
  const aspect = width / height;
  Object.assign(camera, { left: -VIEW * aspect / 2, right: VIEW * aspect / 2, top: VIEW / 2, bottom: -VIEW / 2,
                          near: -300, far: 300 });
  renderer.setSize(width, height);
  labels.setSize(width, height);
  panelLayer.setSize(width, height);
  if (current >= 0) frame(shots[current], true);
  applyView();
}
new ResizeObserver(resize).observe(stage);

resize();
const presentHash = location.hash.match(/^#present(?:\/(\d+))?$/);
if (presentHash) present(true, Math.min(sections.length, Number(presentHash[1] || 1)) - 1);
else { fromScroll(); frame(shots[current], true); }

const timer = new THREE.Timer();
renderer.setAnimationLoop((now) => {
  timer.update(now);
  stepMove(now);
  applyView();
  const dt = timer.getDelta();
  world.update(shots[current].step, dt, reducedMotion.matches);
  updatePanels(shots[current].step, Math.min(dt, 0.1), reducedMotion.matches);
  panelLayer.render(scene, camera);
  renderer.render(scene, camera);
  labels.render(scene, camera);
});
