// Mounts the isometric diagrams written by blog.iso. Each `figure.c-iso` holds
// its scene as JSON, each block's details as a <template>, and its current step
// in a `data-step` attribute that Datastar keeps up to date.
import * as THREE from 'three';
import { MapControls } from 'three/addons/controls/MapControls.js';
import { CSS2DRenderer } from 'three/addons/renderers/CSS2DRenderer.js';
import { ISO, buildWorld, makeRenderer, wirePicking } from './iso-world.js';

const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

function mount(figure) {
  figure.dataset.mounted = '';
  const spec = JSON.parse(figure.querySelector('.c-iso__scene').textContent);
  const stage = figure.querySelector('.c-iso__stage');
  const hint = figure.querySelector('.c-iso__hint');
  const stepNow = () => Number(figure.dataset.step) || 0;

  const renderer = makeRenderer();
  renderer.domElement.className = 'c-iso__canvas';
  stage.prepend(renderer.domElement);
  // Labels are HTML laid over the canvas, so they use the site's fonts and stay sharp.
  const labels = new CSS2DRenderer();
  labels.domElement.className = 'c-iso__labels';
  stage.append(labels.domElement);
  figure.classList.add('is-mounted');

  const scene = new THREE.Scene();
  const camera = new THREE.OrthographicCamera();
  const VIEW = 10; // world units visible vertically at zoom 1
  const world = buildWorld(scene, spec, figure);
  const { corners, center } = world;

  // Pan and zoom, with rotation locked so the isometric angle never changes.
  const controls = new MapControls(camera, renderer.domElement);
  controls.enableRotate = false;
  controls.enableDamping = true;
  controls.zoomToCursor = true;
  controls.minZoom = 0.3;
  controls.maxZoom = 6;
  // A plain scroll wheel keeps scrolling the article; Ctrl/⌘ (or a trackpad pinch,
  // which arrives as a wheel event with ctrlKey set) zooms.
  let hintTimer;
  renderer.domElement.addEventListener('wheel', (ev) => {
    controls.enableZoom = ev.ctrlKey || ev.metaKey;
    if (!controls.enableZoom) {
      hint.classList.add('is-on');
      clearTimeout(hintTimer);
      hintTimer = setTimeout(() => hint.classList.remove('is-on'), 900);
    }
  }, { capture: true });
  // On touch screens one finger scrolls the page; two fingers pan and zoom.
  controls.touches.ONE = null;
  renderer.domElement.style.touchAction = 'pan-y';

  const home = () => {
    camera.zoom = 1;
    camera.position.copy(center).addScaledVector(ISO, 70);
    camera.lookAt(center);
    camera.updateMatrixWorld();
    // Project the corners into camera space, recentre on them, and zoom so they fill ~90%.
    const box = new THREE.Box3().setFromPoints(corners.map((c) => c.clone().applyMatrix4(camera.matrixWorldInverse)));
    const shift = new THREE.Vector3((box.min.x + box.max.x) / 2, (box.min.y + box.max.y) / 2, 0)
      .applyQuaternion(camera.quaternion);
    shift.addScaledVector(ISO, -shift.y / ISO.y); // slide along the view so the target stays on the ground
    camera.position.add(shift);
    camera.zoom = 0.9 * Math.min((camera.right - camera.left) / (box.max.x - box.min.x),
                                 (camera.top - camera.bottom) / (box.max.y - box.min.y));
    camera.updateProjectionMatrix();
    controls.target.copy(center).add(shift);
    controls.update();
  };
  figure.querySelector('.c-iso__reset').addEventListener('click', home);
  wirePicking(world, renderer.domElement, camera, figure, (on) => stage.classList.toggle('is-pointing', on));

  // Size to the stage. A diagram on a hidden talk slide has no size until it's shown.
  let framed = false;
  const resize = () => {
    const { width, height } = stage.getBoundingClientRect();
    if (!width || !height) return;
    const aspect = width / height;
    Object.assign(camera, { left: -VIEW * aspect / 2, right: VIEW * aspect / 2, top: VIEW / 2, bottom: -VIEW / 2,
                            near: -300, far: 300 });
    camera.updateProjectionMatrix();
    renderer.setSize(width, height);
    labels.setSize(width, height);
    if (!framed) { framed = true; home(); }
  };
  new ResizeObserver(resize).observe(stage);

  // Animate only while on screen.
  const timer = new THREE.Timer();
  const frame = (now) => {
    timer.update(now);
    world.update(stepNow(), timer.getDelta(), reducedMotion.matches);
    controls.update();
    renderer.render(scene, camera);
    labels.render(scene, camera);
  };
  new IntersectionObserver(([entry]) => {
    timer.reset();
    renderer.setAnimationLoop(entry.isIntersecting ? frame : null);
  }).observe(stage);
}

for (const figure of document.querySelectorAll('figure.c-iso:not([data-mounted])')) {
  try { mount(figure); } catch (err) { console.error('iso diagram failed to mount', err); }
}
