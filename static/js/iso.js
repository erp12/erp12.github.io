// Mounts the isometric diagrams written by blog.iso. Each `figure.c-iso` holds
// its scene as JSON, each block's details as a <template>, and its current step
// in a `data-step` attribute that Datastar keeps up to date.
import * as THREE from 'three';
import { MapControls } from 'three/addons/controls/MapControls.js';
import { CSS2DRenderer, CSS2DObject } from 'three/addons/renderers/CSS2DRenderer.js';

const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

let dialog;
function openDetails(figure, node) {
  if (!dialog) {
    dialog = document.createElement('dialog');
    dialog.className = 'c-iso-dialog';
    dialog.innerHTML = '<form method="dialog"><button class="c-iso-dialog__close" aria-label="Close">×</button></form>'
      + '<h2 class="c-iso-dialog__title"></h2><div class="c-iso-dialog__body prose"></div>';
    dialog.addEventListener('click', (ev) => { if (ev.target === dialog) dialog.close(); });
    document.body.append(dialog);
  }
  dialog.querySelector('.c-iso-dialog__title').textContent = node.label;
  const body = dialog.querySelector('.c-iso-dialog__body');
  const template = figure.querySelector(`template[data-node="${CSS.escape(node.id)}"]`);
  body.replaceChildren(template ? template.content.cloneNode(true) : '');
  dialog.showModal();
}

function mount(figure) {
  figure.dataset.mounted = '';
  const spec = JSON.parse(figure.querySelector('.c-iso__scene').textContent);
  const stage = figure.querySelector('.c-iso__stage');
  const hint = figure.querySelector('.c-iso__hint');
  const css = (name) => getComputedStyle(figure).getPropertyValue(name).trim();
  const stepNow = () => Number(figure.dataset.step) || 0;

  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFShadowMap;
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

  // Every block's corners (at every step), so the starting view frames the whole diagram.
  const corners = [];
  for (const n of spec.nodes) {
    const [w, h, d] = n.size;
    for (const dx of [-w / 2, w / 2]) for (const y of [0, h + 0.6]) for (const dz of [-d / 2, d / 2])
      corners.push(new THREE.Vector3(n.at[0] + dx, y, n.at[1] + dz));
  }
  const center = new THREE.Box3().setFromPoints(corners).getCenter(new THREE.Vector3()).setY(0);
  const iso = new THREE.Vector3(1, 1, 1).normalize();

  scene.add(new THREE.HemisphereLight(0xffffff, 0x8a8070, 2.2));
  const sun = new THREE.DirectionalLight(0xffffff, 2.2);
  sun.position.set(-6, 14, 9).add(center);
  sun.target.position.copy(center);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  Object.assign(sun.shadow.camera, { left: -16, right: 16, top: 16, bottom: -16 });
  sun.shadow.bias = -0.0005;
  scene.add(sun, sun.target);

  const ground = new THREE.Mesh(new THREE.PlaneGeometry(300, 300),
                                new THREE.MeshLambertMaterial({ color: css('--paper-2') }));
  ground.rotation.x = -Math.PI / 2;
  ground.position.copy(center);
  ground.receiveShadow = true;
  scene.add(ground);
  const grid = new THREE.GridHelper(300, 300, css('--rule'), css('--rule'));
  grid.position.set(Math.round(center.x), 0.002, Math.round(center.z));
  scene.add(grid);

  // Blocks: a lit mesh with a darker outline that rises out of the ground at its step.
  const byId = {};
  const blocks = [];
  for (const n of spec.nodes) {
    const [w, h, d] = n.size;
    const geo = n.shape === 'cylinder'
      ? new THREE.CylinderGeometry(w / 2, w / 2, h, 40)
      : new THREE.BoxGeometry(w, h, d);
    geo.translate(0, h / 2, 0); // sit on the ground, so scaling y grows it upward
    const base = new THREE.Color(n.color);
    const mesh = new THREE.Mesh(geo, new THREE.MeshLambertMaterial({ color: base }));
    mesh.castShadow = true;
    mesh.position.set(n.at[0], 0, n.at[1]);
    mesh.add(new THREE.LineSegments(new THREE.EdgesGeometry(geo, 30),
      new THREE.LineBasicMaterial({ color: base.clone().multiplyScalar(0.45) })));
    const el = document.createElement('div');
    el.className = 'c-iso__label';
    el.textContent = n.label;
    const label = new CSS2DObject(el);
    label.position.set(0, h + 0.35, 0);
    label.center.set(0.5, 1);
    mesh.add(label);
    mesh.userData = { node: n, base, label: el, grow: n.step <= stepNow() ? 1 : 0 };
    scene.add(mesh);
    byId[n.id] = mesh;
    blocks.push(mesh);
  }

  // Edges: an L-shaped track on the ground, with packets travelling along it.
  const flows = [];
  for (const e of spec.edges) {
    const a = byId[e.from].position, b = byId[e.to].position;
    const y = 0.04, midX = (a.x + b.x) / 2;
    const pts = [[a.x, a.z], [midX, a.z], [midX, b.z], [b.x, b.z]]
      .map(([x, z]) => new THREE.Vector3(x, y, z + e.lane));
    const path = new THREE.CurvePath();
    for (let i = 0; i < pts.length - 1; i++)
      if (!pts[i].equals(pts[i + 1])) path.add(new THREE.LineCurve3(pts[i], pts[i + 1]));
    const group = new THREE.Group();
    const trackMat = new THREE.MeshLambertMaterial({ color: e.color, transparent: true, opacity: 0.55 });
    for (const c of path.curves) {
      const track = new THREE.Mesh(new THREE.BoxGeometry(c.v1.distanceTo(c.v2) + 0.14, 0.03, 0.14), trackMat);
      track.position.copy(c.v1).add(c.v2).multiplyScalar(0.5);
      track.rotation.y = -Math.atan2(c.v2.z - c.v1.z, c.v2.x - c.v1.x);
      group.add(track);
    }
    const length = path.getLength();
    const count = Math.max(2, Math.round(length / 2.2));
    const pGeo = e.packet === 'batch' ? new THREE.BoxGeometry(0.5, 0.28, 0.36) : new THREE.BoxGeometry(0.3, 0.3, 0.3);
    const pMat = new THREE.MeshLambertMaterial({ color: e.color });
    const packets = [];
    for (let i = 0; i < count; i++) {
      const p = new THREE.Mesh(pGeo, pMat);
      p.castShadow = true;
      p.userData.offset = i / count;
      group.add(p);
      packets.push(p);
    }
    scene.add(group);
    flows.push({ edge: e, path, group, packets, speed: 0.72 / length });
  }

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
    camera.position.copy(center).addScaledVector(iso, 70);
    camera.lookAt(center);
    camera.updateMatrixWorld();
    // Project the corners into camera space, recentre on them, and zoom so they fill ~90%.
    const box = new THREE.Box3().setFromPoints(corners.map((c) => c.clone().applyMatrix4(camera.matrixWorldInverse)));
    const shift = new THREE.Vector3((box.min.x + box.max.x) / 2, (box.min.y + box.max.y) / 2, 0)
      .applyQuaternion(camera.quaternion);
    shift.addScaledVector(iso, -shift.y / iso.y); // slide along the view so the target stays on the ground
    camera.position.add(shift);
    camera.zoom = 0.9 * Math.min((camera.right - camera.left) / (box.max.x - box.min.x),
                                 (camera.top - camera.bottom) / (box.max.y - box.min.y));
    camera.updateProjectionMatrix();
    controls.target.copy(center).add(shift);
    controls.update();
  };
  figure.querySelector('.c-iso__reset').addEventListener('click', home);

  // A click that isn't the end of a drag opens the block's details; hovering highlights it.
  const ray = new THREE.Raycaster();
  const ndc = new THREE.Vector2();
  const pick = (ev) => {
    const r = renderer.domElement.getBoundingClientRect();
    ndc.set(((ev.clientX - r.left) / r.width) * 2 - 1, -((ev.clientY - r.top) / r.height) * 2 + 1);
    ray.setFromCamera(ndc, camera);
    return ray.intersectObjects(blocks.filter((m) => m.userData.grow > 0.5), false)[0]?.object;
  };
  let down = null, hovered = null;
  renderer.domElement.addEventListener('pointerdown', (ev) => { down = [ev.clientX, ev.clientY]; });
  renderer.domElement.addEventListener('pointerup', (ev) => {
    if (!down || Math.hypot(ev.clientX - down[0], ev.clientY - down[1]) > 5) return;
    const mesh = pick(ev);
    if (mesh) openDetails(figure, mesh.userData.node);
  });
  renderer.domElement.addEventListener('pointermove', (ev) => {
    const mesh = ev.buttons ? null : pick(ev);
    if (mesh === hovered) return;
    if (hovered) hovered.material.color.copy(hovered.userData.base);
    hovered = mesh;
    if (hovered) hovered.material.color.copy(hovered.userData.base).offsetHSL(0, 0, 0.1);
    stage.classList.toggle('is-pointing', !!hovered);
  });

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
  const clock = new THREE.Clock();
  let t = 0;
  const frame = () => {
    const dt = Math.min(clock.getDelta(), 0.1);
    const step = stepNow();
    const still = reducedMotion.matches;
    t += dt;
    for (const mesh of blocks) {
      const u = mesh.userData;
      const want = u.node.step <= step ? 1 : 0;
      u.grow = still ? want : u.grow + (want - u.grow) * Math.min(1, dt * 8);
      mesh.scale.y = Math.max(u.grow, 0.001);
      mesh.visible = u.grow > 0.01;
      u.label.classList.toggle('is-on', u.grow > 0.9);
    }
    const last = flows.reduce((m, f) => Math.max(m, f.edge.step), 0);
    for (const f of flows) {
      f.group.visible = f.edge.step <= step;
      // Packets run on the edges introduced at this step, and on every edge at the final step.
      const running = !still && (f.edge.step === step || step >= last);
      for (const p of f.packets) {
        p.visible = running;
        const pos = f.path.getPointAt((p.userData.offset + t * f.speed) % 1);
        p.position.set(pos.x, 0.2, pos.z);
      }
    }
    controls.update();
    renderer.render(scene, camera);
    labels.render(scene, camera);
  };
  new IntersectionObserver(([entry]) => {
    clock.getDelta();
    renderer.setAnimationLoop(entry.isIntersecting ? frame : null);
  }).observe(stage);
}

for (const figure of document.querySelectorAll('figure.c-iso:not([data-mounted])')) {
  try { mount(figure); } catch (err) { console.error('iso diagram failed to mount', err); }
}
