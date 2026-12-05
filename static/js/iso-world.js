// The isometric world shared by embedded diagrams (iso.js) and scene posts
// (scene.js): lights, ground, blocks with labels, and edges with travelling
// packets, all revealed by a step number.
import * as THREE from 'three';
import { CSS2DObject } from 'three/addons/renderers/CSS2DRenderer.js';

// Unit vector from the scene toward an isometric camera.
export const ISO = new THREE.Vector3(1, 1, 1).normalize();

export function cssVar(el, name) {
  return getComputedStyle(el).getPropertyValue(name).trim();
}

export function makeRenderer() {
  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFShadowMap;
  return renderer;
}

// The eight corners of a block, for framing it with the camera.
export function blockCorners({ at, size: [w, h, d] }) {
  const out = [];
  for (const dx of [-w / 2, w / 2]) for (const y of [0, h + 0.6]) for (const dz of [-d / 2, d / 2])
    out.push(new THREE.Vector3(at[0] + dx, y, at[1] + dz));
  return out;
}

// Builds `spec` ({nodes, edges}) into `scene`. `themeEl` supplies the colour tokens.
export function buildWorld(scene, spec, themeEl, extraCorners = []) {
  const corners = spec.nodes.flatMap(blockCorners).concat(extraCorners);
  const bounds = new THREE.Box3().setFromPoints(corners);
  const center = bounds.getCenter(new THREE.Vector3()).setY(0);
  const radius = Math.max(bounds.getSize(new THREE.Vector3()).length() / 2, 8);

  scene.add(new THREE.HemisphereLight(0xffffff, 0x8a8070, 2.2));
  const sun = new THREE.DirectionalLight(0xffffff, 2.2);
  sun.position.set(-6, 14, 9).add(center);
  sun.target.position.copy(center);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  Object.assign(sun.shadow.camera, { left: -radius, right: radius, top: radius, bottom: -radius, far: 200 });
  sun.shadow.bias = -0.0005;
  scene.add(sun, sun.target);

  const ground = new THREE.Mesh(new THREE.PlaneGeometry(400, 400),
                                new THREE.MeshLambertMaterial({ color: cssVar(themeEl, '--paper-2') }));
  ground.rotation.x = -Math.PI / 2;
  ground.position.copy(center);
  ground.receiveShadow = true;
  scene.add(ground);
  const rule = cssVar(themeEl, '--rule');
  const grid = new THREE.GridHelper(400, 400, rule, rule);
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
    mesh.userData = { node: n, base, label: el, grow: 0 };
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
    group.visible = false;
    scene.add(group);
    flows.push({ edge: e, path, group, packets, speed: 0.72 / length });
  }
  const lastEdgeStep = flows.reduce((m, f) => Math.max(m, f.edge.step), 0);

  let t = 0;
  // Advances animations by `dt` seconds toward `step`. With `still`, everything
  // snaps to its final state and packets stay hidden.
  function update(step, dt, still) {
    // The first frame's timestamp can predate the caller's timer, giving a
    // negative delta; a long pause gives a huge one.
    dt = Math.min(Math.max(dt, 0), 0.1);
    t += dt;
    for (const mesh of blocks) {
      const u = mesh.userData;
      const want = u.node.step <= step ? 1 : 0;
      u.grow = still ? want : u.grow + (want - u.grow) * Math.min(1, dt * 8);
      mesh.scale.y = Math.max(u.grow, 0.001);
      mesh.visible = u.grow > 0.01;
      u.label.classList.toggle('is-on', u.grow > 0.9);
    }
    for (const f of flows) {
      f.group.visible = f.edge.step <= step;
      // Packets run on the edges introduced at this step, and on every edge at the final step.
      const running = !still && (f.edge.step === step || step >= lastEdgeStep);
      for (const p of f.packets) {
        p.visible = running;
        const pos = f.path.getPointAt((p.userData.offset + t * f.speed) % 1);
        p.position.set(pos.x, 0.2, pos.z);
      }
    }
  }

  // The visible block under a pointer event, if any.
  const ray = new THREE.Raycaster();
  const ndc = new THREE.Vector2();
  function pick(ev, canvas, camera) {
    const r = canvas.getBoundingClientRect();
    ndc.set(((ev.clientX - r.left) / r.width) * 2 - 1, -((ev.clientY - r.top) / r.height) * 2 + 1);
    ray.setFromCamera(ndc, camera);
    return ray.intersectObjects(blocks.filter((m) => m.userData.grow > 0.5), false)[0]?.object;
  }

  return { byId, blocks, flows, corners, center, update, pick };
}

// Opens the shared details dialog for a block. Its body is the <template
// data-node="id"> inside `container`, rendered from Markdown at build time.
let dialog;
export function openDetails(container, node) {
  if (!dialog) {
    dialog = document.createElement('dialog');
    dialog.className = 'c-iso-dialog';
    dialog.innerHTML = '<form method="dialog"><button class="c-iso-dialog__close" aria-label="Close">×</button></form>'
      + '<h2 class="c-iso-dialog__title"></h2><div class="c-iso-dialog__body prose"></div>';
    dialog.addEventListener('click', (ev) => { if (ev.target === dialog) dialog.close(); });
    document.body.append(dialog);
  }
  dialog.querySelector('.c-iso-dialog__title').textContent = node.label;
  const template = container.querySelector(`template[data-node="${CSS.escape(node.id)}"]`);
  dialog.querySelector('.c-iso-dialog__body').replaceChildren(template ? template.content.cloneNode(true) : '');
  dialog.showModal();
}

// Click-not-drag opens a block's details; hovering highlights it.
export function wirePicking(world, canvas, camera, container, onPointing) {
  let down = null, hovered = null;
  canvas.addEventListener('pointerdown', (ev) => { down = [ev.clientX, ev.clientY]; });
  canvas.addEventListener('pointerup', (ev) => {
    if (!down || Math.hypot(ev.clientX - down[0], ev.clientY - down[1]) > 5) return;
    const mesh = world.pick(ev, canvas, camera);
    if (mesh) openDetails(container, mesh.userData.node);
  });
  canvas.addEventListener('pointermove', (ev) => {
    const mesh = ev.buttons ? null : world.pick(ev, canvas, camera);
    if (mesh === hovered) return;
    if (hovered) hovered.material.color.copy(hovered.userData.base);
    hovered = mesh;
    if (hovered) hovered.material.color.copy(hovered.userData.base).offsetHSL(0, 0, 0.1);
    onPointing(!!hovered);
  });
}
