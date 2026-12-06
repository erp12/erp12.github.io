// The 3D world behind a post: lights, ground, blocks with labels, edges with
// travelling packets, and code panels, each revealed at its step.
import * as THREE from 'three';
import { CSS2DObject } from 'three/addons/renderers/CSS2DRenderer.js';
import { CSS3DObject } from 'three/addons/renderers/CSS3DRenderer.js';
import { SVGLoader } from 'three/addons/loaders/SVGLoader.js';

// Unit vector from the scene toward the camera: AZIMUTH round from +z toward
// +x, and ELEVATION up from the ground. At 45° round it would be a true
// isometric view, where the +x and +z sides of a block look alike. Turning
// toward +z makes those sides the front, so text on them (upright-left panels
// and SVG nodes) reads left to right with a gentle slope.
const AZIMUTH = THREE.MathUtils.degToRad(20);
const ELEVATION = THREE.MathUtils.degToRad(35.26);
export const TO_CAMERA = new THREE.Vector3(
  Math.sin(AZIMUTH) * Math.cos(ELEVATION), Math.sin(ELEVATION), Math.cos(AZIMUTH) * Math.cos(ELEVATION));

const cssVar = (el, name) => getComputedStyle(el).getPropertyValue(name).trim();

// The eight corners of a block.
function blockCorners({ at, size: [w, h, d] }) {
  const out = [];
  for (const dx of [-w / 2, w / 2]) for (const y of [0, h + 0.6]) for (const dz of [-d / 2, d / 2])
    out.push(new THREE.Vector3(at[0] + dx, y, at[1] + dz));
  return out;
}

// A lit mesh in `color` with a darker outline. `base` is the colour hovering
// brightens.
function solid(geo, color) {
  const base = new THREE.Color(color);
  const mesh = new THREE.Mesh(geo, new THREE.MeshLambertMaterial({ color: base }));
  mesh.castShadow = true;
  mesh.add(new THREE.LineSegments(new THREE.EdgesGeometry(geo, 30),
    new THREE.LineBasicMaterial({ color: base.clone().multiplyScalar(0.45) })));
  mesh.userData.base = base;
  return mesh;
}

// Whether `pt` is inside the polygon `poly` (even-odd rule).
function inside(pt, poly) {
  let hit = false;
  for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
    const a = poly[i], b = poly[j];
    if ((a.y > pt.y) !== (b.y > pt.y) && pt.x < a.x + ((pt.y - a.y) * (b.x - a.x)) / (b.y - a.y)) hit = !hit;
  }
  return hit;
}

// Fills `group` with the SVG at `n.src`, each filled path extruded in its own
// colour and fitted inside the node's size. `n.tilt` lays it flat (facing up)
// or stands it facing +z (upright-left) or +x (upright-right). A path drawn
// over earlier ones stands taller than them, so a background shape becomes a
// lower plate.
function loadLogo(group, n) {
  const [w, h, d] = n.size;
  // [plane width, plane height, extrusion depth, rotation, offset] per tilt.
  // The extrusion grows along the inner group's +z.
  const fits = {
    flat:            [w, d, h, new THREE.Euler(-Math.PI / 2, 0, 0), [0, 0, 0]],
    'upright-left':  [w, h, d, new THREE.Euler(0, 0, 0), [0, h / 2, -d / 2]],
    'upright-right': [d, h, w, new THREE.Euler(0, Math.PI / 2, 0), [-w / 2, h / 2, 0]],
  };
  const [pw, ph, depth, rotation, offset] = fits[n.tilt] ?? fits.flat;
  new SVGLoader().load(n.src, ({ paths }) => {
    const filled = paths
      .filter((p) => p.userData.style.fill && p.userData.style.fill !== 'none')
      .map((p) => ({ color: p.color, shapes: p.toShapes() }))
      .filter((p) => p.shapes.length);
    for (const p of filled) p.outline = p.shapes.flatMap((s) => s.getPoints(8));
    filled.forEach((p, j) => {
      const under = filled.slice(0, j).filter((q) => p.outline.some((pt) => q.shapes.some((s) => inside(pt, s.getPoints(8)))));
      p.layer = under.reduce((m, q) => Math.max(m, q.layer + 1), 0);
    });
    const layers = filled.reduce((m, p) => Math.max(m, p.layer), 0) + 1;
    const box = new THREE.Box2().setFromPoints(filled.flatMap((p) => p.outline));
    const size = box.getSize(new THREE.Vector2()), mid = box.getCenter(new THREE.Vector2());
    const s = Math.min(pw / size.x, ph / size.y);
    const logo = new THREE.Group();
    logo.rotation.copy(rotation);
    logo.position.fromArray(offset);
    for (const p of filled) {
      const t = (depth * (p.layer + 1)) / layers;
      const geo = new THREE.ExtrudeGeometry(p.shapes, { depth: t, bevelEnabled: false, curveSegments: 24 });
      // Centre it, flip SVG's downward y, and mirror z to keep faces outward,
      // leaving the back at z = 0 and the front at z = t.
      geo.translate(-mid.x, -mid.y, 0).scale(s, -s, -1).translate(0, 0, t);
      logo.add(solid(geo, p.color));
    }
    group.add(logo);
  });
}

// A block: a box, cylinder or extruded SVG, with an HTML label if the node has one.
function makeBlock(n) {
  const [w, h, d] = n.size;
  let block;
  if (n.shape === 'svg') {
    block = new THREE.Group();
    loadLogo(block, n);
  } else {
    const geo = n.shape === 'cylinder'
      ? new THREE.CylinderGeometry(w / 2, w / 2, h, 40)
      : new THREE.BoxGeometry(w, h, d);
    geo.translate(0, h / 2, 0); // sit on the ground, so scaling y grows it upward
    block = solid(geo, n.color);
  }
  block.position.set(n.at[0], 0, n.at[1]);
  block.userData.node = n;
  if (n.label) {
    const el = document.createElement('div');
    el.className = 'c-scene__label';
    el.textContent = n.label;
    const label = new CSS2DObject(el);
    label.position.set(0, h + 0.35, 0);
    label.center.set(0.5, 1);
    block.add(label);
    block.userData.label = el;
  }
  return block;
}

// Brightens every mesh of a block, or restores its colours.
function tint(block, on) {
  block.traverse((o) => {
    if (o.isMesh && o.userData.base) {
      o.material.color.copy(o.userData.base);
      if (on) o.material.color.offsetHSL(0, 0, 0.1);
    }
  });
}

// An edge: an L-shaped track on the ground from one block to another, with
// packets travelling along it.
function makeFlow(e, from, to) {
  const y = 0.04, midX = (from.x + to.x) / 2;
  const pts = [[from.x, from.z], [midX, from.z], [midX, to.z], [to.x, to.z]]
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
  const pGeo = e.packet === 'batch' ? new THREE.BoxGeometry(0.5, 0.28, 0.36) : new THREE.BoxGeometry(0.3, 0.3, 0.3);
  const pMat = new THREE.MeshLambertMaterial({ color: e.color });
  const count = Math.max(2, Math.round(length / 2.2));
  const packets = [];
  for (let i = 0; i < count; i++) {
    const p = new THREE.Mesh(pGeo, pMat);
    p.castShadow = true;
    p.userData.offset = i / count;
    group.add(p);
    packets.push(p);
  }
  group.visible = false;
  return { edge: e, path, group, packets, speed: 0.72 / length };
}

// A code panel: the HTML element placed in 3D, over a dark slab that casts a
// shadow. The WebGL canvas sits above the HTML layer, so the panel's area is
// drawn as a transparent "hole" that blocks in front of it can still cover.
function makePanel({ el, at, width, tilt }, slabColor) {
  const scale = width / el.offsetWidth; // measure before CSS3DObject restyles the element
  const height = el.offsetHeight * scale;
  const holder = new THREE.Group();
  holder.position.fromArray(at);
  // A panel faces the direction it looks at. upright-left and upright-right
  // face +z and +x, the sides of a block seen on the left and right of the screen.
  const facing = {
    upright:         new THREE.Vector3(TO_CAMERA.x, 0, TO_CAMERA.z),
    'upright-left':  new THREE.Vector3(0, 0, 1),
    'upright-right': new THREE.Vector3(1, 0, 0),
  }[tilt];
  if (tilt === 'flat') holder.rotation.x = -Math.PI / 2;
  else holder.lookAt(holder.position.clone().add(facing ?? TO_CAMERA));
  const html = new CSS3DObject(el);
  html.scale.setScalar(scale);
  holder.add(html);
  holder.add(new THREE.Mesh(new THREE.PlaneGeometry(width, height),
    new THREE.MeshBasicMaterial({ color: 0x000000, opacity: 0, blending: THREE.NoBlending })));
  const slab = new THREE.Mesh(new THREE.BoxGeometry(width + 0.16, height + 0.16, 0.12),
    new THREE.MeshLambertMaterial({ color: slabColor }));
  slab.position.z = -0.07;
  slab.castShadow = true;
  holder.add(slab);
  holder.updateMatrixWorld(true);
  const corners = [[-1, -1], [1, -1], [1, 1], [-1, 1]]
    .map(([sx, sy]) => new THREE.Vector3(sx * width / 2, sy * height / 2, 0).applyMatrix4(holder.matrixWorld));
  return { holder, corners };
}

// Builds `spec` ({nodes, edges}) and `panels` ([{id, el, at, width, tilt,
// step}], where `el` is in the document at its in-scene size) into `scene`.
// `themeEl` supplies the colour tokens.
export function buildWorld(scene, spec, panels, themeEl) {
  const corners = {}; // id → points the camera frames for it
  const growers = []; // things that grow in at a step: {object, step, grow, apply}
  const blocks = [];
  const byId = {};

  for (const n of spec.nodes) {
    const mesh = makeBlock(n);
    scene.add(mesh);
    byId[n.id] = mesh;
    blocks.push(mesh);
    corners[n.id] = blockCorners(n);
    growers.push({ object: mesh, step: n.step, grow: 0, apply(g) {
      mesh.scale.y = Math.max(g, 0.001);
      mesh.userData.label?.classList.toggle('is-on', g > 0.9);
    } });
  }
  const slabColor = cssVar(themeEl, '--code-bg');
  for (const p of panels) {
    const { holder, corners: c } = makePanel(p, slabColor);
    scene.add(holder);
    corners[p.id] = c;
    growers.push({ object: holder, step: p.step, grow: 0, apply: (g) => holder.scale.setScalar(Math.max(g, 0.001)) });
  }
  const flows = spec.edges.map((e) => makeFlow(e, byId[e.from].position, byId[e.to].position));
  for (const f of flows) scene.add(f.group);
  const lastEdgeStep = flows.reduce((m, f) => Math.max(m, f.edge.step), 0);

  const all = Object.values(corners).flat();
  const bounds = new THREE.Box3().setFromPoints(all);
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

  let t = 0;
  // Advances animations by `dt` seconds toward `step`. With `still`, everything
  // snaps to its final state and packets stay hidden.
  function update(step, dt, still) {
    // The first frame's timestamp can predate the caller's timer, giving a
    // negative delta; a long pause gives a huge one.
    dt = Math.min(Math.max(dt, 0), 0.1);
    t += dt;
    for (const g of growers) {
      const want = g.step <= step ? 1 : 0;
      g.grow = still ? want : g.grow + (want - g.grow) * Math.min(1, dt * 8);
      g.object.visible = g.grow > 0.01;
      g.apply(g.grow);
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
    const hit = ray.intersectObjects(blocks.filter((b) => b.scale.y > 0.5), true).find((i) => i.object.isMesh);
    let block = hit?.object;
    while (block && !block.userData.node) block = block.parent;
    return block;
  }

  return { corners, all, center, update, pick };
}

// Opens the details dialog for a block. Its body is the <template
// data-node="id"> inside `container`, rendered from Markdown at build time.
let dialog;
function openDetails(container, node) {
  if (!dialog) {
    dialog = document.createElement('dialog');
    dialog.className = 'c-scene-dialog';
    dialog.innerHTML = '<form method="dialog"><button class="c-scene-dialog__close" aria-label="Close">×</button></form>'
      + '<h2 class="c-scene-dialog__title"></h2><div class="c-scene-dialog__body prose"></div>';
    dialog.addEventListener('click', (ev) => { if (ev.target === dialog) dialog.close(); });
    document.body.append(dialog);
  }
  dialog.querySelector('.c-scene-dialog__title').textContent = node.label;
  const template = container.querySelector(`template[data-node="${CSS.escape(node.id)}"]`);
  dialog.querySelector('.c-scene-dialog__body').replaceChildren(template ? template.content.cloneNode(true) : '');
  dialog.showModal();
}

// A click (not a drag) on a block opens its details; hovering highlights it.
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
    if (hovered) tint(hovered, false);
    hovered = mesh;
    if (hovered) tint(hovered, true);
    onPointing(!!hovered);
  });
}
