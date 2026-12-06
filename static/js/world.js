// The 3D world behind a post: lights, ground, meshes with labels, edges with
// travelling payloads, and code panels, each revealed at its step.
import * as THREE from 'three';
import { CSS2DObject } from 'three/addons/renderers/CSS2DRenderer.js';
import { CSS3DObject } from 'three/addons/renderers/CSS3DRenderer.js';
import { SVGLoader } from 'three/addons/loaders/SVGLoader.js';

// Unit vector from the scene toward the camera: AZIMUTH round from +z toward
// +x, and ELEVATION up from the ground. At 45° round it would be a true
// isometric view, where the +x and +z sides of a box look alike. Turning
// toward +z makes those sides the front, so text on them (upright-left panels
// and SVG meshes) reads left to right with a gentle slope.
const AZIMUTH = THREE.MathUtils.degToRad(20);
const ELEVATION = THREE.MathUtils.degToRad(35.26);
export const TO_CAMERA = new THREE.Vector3(
  Math.sin(AZIMUTH) * Math.cos(ELEVATION), Math.sin(ELEVATION), Math.cos(AZIMUTH) * Math.cos(ELEVATION));

const cssVar = (el, name) => getComputedStyle(el).getPropertyValue(name).trim();

// The eight corners of a mesh of `size` at `at`, with room above it for a label.
function meshCorners(at, [w, h, d]) {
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

// Fills `group` with the SVG at `m.src`, each filled path extruded in its own
// colour and fitted inside the mesh's size. `m.tilt` lays it flat (facing up)
// or stands it facing +z (upright-left) or +x (upright-right). A path drawn
// over earlier ones stands taller than them, so a background shape becomes a
// lower plate.
function loadSvg(group, m) {
  const [w, h, d] = m.size;
  // [plane width, plane height, extrusion depth, rotation, offset] per tilt.
  // The extrusion grows along the inner group's +z.
  const fits = {
    flat:            [w, d, h, new THREE.Euler(-Math.PI / 2, 0, 0), [0, 0, 0]],
    'upright-left':  [w, h, d, new THREE.Euler(0, 0, 0), [0, h / 2, -d / 2]],
    'upright-right': [d, h, w, new THREE.Euler(0, Math.PI / 2, 0), [-w / 2, h / 2, 0]],
  };
  const [pw, ph, depth, rotation, offset] = fits[m.tilt] ?? fits.flat;
  new SVGLoader().load(m.src, ({ paths }) => {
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

// Collections are trays that hold their entries. Dimensions of a tray:
const FLOOR = 0.1; // thickness of the floor
const LIP = 0.14;  // height of the rim and of dividers above the floor
const RIM = 0.08;  // thickness of the rim and of dividers
const GAP = 0.18;  // space around entries

const sum = (ns) => ns.reduce((a, b) => a + b, 0);
const widest = (meshes) => Math.max(0, ...meshes.map((m) => m.userData.size[0]));
const deepest = (meshes) => Math.max(0, ...meshes.map((m) => m.userData.size[2]));

// The centres of consecutive spans of `lengths`, `gap` apart and centred on 0,
// and their total length.
function spread(lengths, gap) {
  const total = sum(lengths) + gap * Math.max(lengths.length - 1, 0);
  let edge = -total / 2;
  const centres = lengths.map((l) => { edge += l + gap; return edge - gap - l / 2; });
  return { centres, total };
}

// A bar lying along `axis` ('x' or 'z').
function bar(axis, length, height, thickness, color) {
  const [w, d] = axis === 'x' ? [length, thickness] : [thickness, length];
  return solid(new THREE.BoxGeometry(w, height, d).translate(0, height / 2, 0), color);
}

// Each layout places a collection's entries on the floor of its tray, and
// returns the space they take (w by d), the radius of the tray's corners, and
// any extra parts that stand on the floor.
const layouts = {
  // A row of compartments, in order.
  seq(entries, color) {
    const gap = 2 * GAP + RIM, d = deepest(entries);
    const { centres, total } = spread(entries.map((e) => e.userData.size[0]), gap);
    entries.forEach((e, i) => { e.position.x = centres[i]; });
    const extras = entries.slice(1).map((e) => {
      const divider = bar('z', d + 2 * GAP, LIP, RIM, color);
      divider.position.x = e.position.x - (e.userData.size[0] + gap) / 2;
      return divider;
    });
    return { w: total, d, radius: 0, extras };
  },
  // A row per entry: the key, joined to its value. Keys and values line up in columns.
  map(entries, color) {
    const keyW = widest(entries.map(([k]) => k)), w = keyW + 2 * GAP + widest(entries.map(([, v]) => v));
    const { centres, total } = spread(entries.map(deepest), GAP);
    const extras = entries.map(([k, v], i) => {
      k.position.set((keyW - w) / 2, 0, centres[i]);
      v.position.set(keyW + 2 * GAP + (v.userData.size[0] - w) / 2, 0, centres[i]);
      const link = bar('x', v.position.x - k.position.x, LIP / 2, RIM, color);
      link.position.set((k.position.x + v.position.x) / 2, 0, centres[i]);
      return link;
    });
    return { w, d: total, radius: 0.3, extras };
  },
  // A round cluster, in no order.
  set(entries) {
    const count = Math.round(Math.sqrt(entries.length));
    const rows = Array.from({ length: count }, (_, r) => entries.filter((_, i) => Math.floor((i * count) / entries.length) === r));
    const zs = spread(rows.map(deepest), GAP).centres;
    rows.forEach((row, r) => {
      const xs = spread(row.map((e) => e.userData.size[0]), GAP).centres;
      row.forEach((e, i) => e.position.set(xs[i], 0, zs[r]));
    });
    // The smallest circle round every entry's corners, found by stepping its
    // centre toward the farthest corner in ever smaller steps.
    const corners = entries.flatMap(({ position: { x, z }, userData: { size: [w, , d] } }) =>
      [[-w, -d], [w, -d], [w, d], [-w, d]].map(([dx, dz]) => new THREE.Vector2(x + dx / 2, z + dz / 2)));
    const centre = new THREE.Vector2();
    const farthest = () => corners.reduce((a, b) => (b.distanceTo(centre) > a.distanceTo(centre) ? b : a), centre);
    for (let i = 2; i < 200; i++) centre.lerp(farthest(), 1 / i);
    const reach = farthest().distanceTo(centre);
    for (const { position } of entries) position.set(position.x - centre.x, 0, position.z - centre.y);
    return { w: 2 * reach, d: 2 * reach, radius: Infinity, extras: [] };
  },
};

// A w by d rectangle centred on 0 with rounded corners, or a circle when
// `radius` is at least half of both.
function outline(w, d, radius) {
  const x = w / 2, y = d / 2, r = Math.min(radius, x, y);
  const shape = new THREE.Shape();
  if (!r) return shape.setFromPoints([[-x, -y], [x, -y], [x, y], [-x, y]].map(([a, b]) => new THREE.Vector2(a, b)));
  if (r === x && r === y) return shape.absarc(0, 0, r, 0, 2 * Math.PI);
  [[x - r, r - y], [x - r, y - r], [r - x, y - r], [r - x, r - y]]
    .forEach(([cx, cy], i) => shape.absarc(cx, cy, r, (i - 1) * Math.PI / 2, i * Math.PI / 2));
  shape.closePath();
  return shape;
}

// Fills `group` with a collection: its tray in `m.color`, with a paler floor,
// and its entries, which are meshes themselves. Returns its size and the
// entries' meshes, with a map's keys and values in one list.
function fillCollection(group, m) {
  const entries = m.entries.map((e) => (Array.isArray(e) ? e.map(makeMesh) : makeMesh(e)));
  const { w, d, radius, extras } = layouts[m.shape](entries, m.color);
  const inner = [w, d].map((n) => Math.max(n, 0.5) + 2 * GAP), outer = inner.map((n) => n + 2 * RIM);
  const raise = (shape, height) =>
    new THREE.ExtrudeGeometry(shape, { depth: height, bevelEnabled: false, curveSegments: 24 }).rotateX(-Math.PI / 2);
  const floor = solid(raise(outline(...inner, radius), FLOOR), new THREE.Color(m.color).lerp(new THREE.Color('white'), 0.6));
  floor.receiveShadow = true;
  const rim = outline(...outer, radius && radius + RIM);
  rim.holes.push(outline(...inner, radius));
  const all = entries.flat();
  const contents = new THREE.Group();
  contents.position.y = FLOOR;
  if (all.length) contents.add(...all, ...extras);
  group.add(floor, solid(raise(rim, FLOOR + LIP), m.color), contents);
  return { size: [outer[0], FLOOR + Math.max(LIP, ...all.map((e) => e.userData.size[1])), outer[1]], entries: all };
}

// A mesh defined by a post: a box, cylinder, extruded SVG or collection
// standing on y = 0, with an HTML label if it has one. Its userData holds its
// `size` and its `labels`, which include those of its entries.
function makeMesh(m) {
  let mesh, size = m.size, entries = [];
  if (m.entries) {
    mesh = new THREE.Group();
    ({ size, entries } = fillCollection(mesh, m));
  } else if (m.shape === 'svg') {
    mesh = new THREE.Group();
    loadSvg(mesh, m);
  } else {
    const [w, h, d] = size;
    const geo = m.shape === 'cylinder'
      ? new THREE.CylinderGeometry(w / 2, w / 2, h, 40)
      : new THREE.BoxGeometry(w, h, d);
    geo.translate(0, h / 2, 0); // sit on the ground, so scaling y grows it upward
    mesh = solid(geo, m.color);
  }
  mesh.userData.size = size;
  mesh.userData.labels = entries.flatMap((e) => e.userData.labels);
  if (m.label) {
    const el = document.createElement('div');
    el.className = 'c-scene__label';
    el.textContent = m.label;
    const label = new CSS2DObject(el);
    // Over the back edge of a collection, where it doesn't cover the entries.
    label.position.set(0, size[1] + 0.35, m.entries ? -size[2] / 2 : 0);
    label.center.set(0.5, 1);
    mesh.add(label);
    mesh.userData.labels.push(el);
  }
  return mesh;
}

// Brightens a mesh, or restores its colours.
function tint(mesh, on) {
  mesh.traverse((o) => {
    if (o.isMesh && o.userData.base) {
      o.material.color.copy(o.userData.base);
      if (on) o.material.color.offsetHSL(0, 0, 0.1);
    }
  });
}

// An edge: an L-shaped track on the ground from one mesh to another, with
// copies of its payload, if it has one, travelling along it.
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
  const count = e.payload ? Math.max(2, Math.round(length / 2.2)) : 0;
  const payloads = [];
  for (let i = 0; i < count; i++) {
    const p = makeMesh(e.payload);
    for (const el of p.userData.labels) el.classList.add('is-on');
    p.userData.offset = i / count;
    group.add(p);
    payloads.push(p);
  }
  group.visible = false;
  return { edge: e, path, group, payloads, speed: e.speed / length };
}

// A code panel: the HTML element placed in 3D, over a dark slab that casts a
// shadow. The WebGL canvas sits above the HTML layer, so the panel's area is
// drawn as a transparent "hole" that meshes in front of it can still cover.
function makePanel({ el, at, width, tilt }, slabColor) {
  const scale = width / el.offsetWidth; // measure before CSS3DObject restyles the element
  const height = el.offsetHeight * scale;
  const holder = new THREE.Group();
  holder.position.fromArray(at);
  // A panel faces the direction it looks at. upright-left and upright-right
  // face +z and +x, the sides of a box seen on the left and right of the screen.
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

// Builds `spec` ({meshes, edges}) and `panels` ([{id, el, at, width, tilt,
// step}], where `el` is in the document at its in-scene size) into `scene`.
// `themeEl` supplies the colour tokens.
export function buildWorld(scene, spec, panels, themeEl) {
  const corners = {}; // id → points the camera frames for it
  const growers = []; // things that grow in at a step: {object, step, grow, apply}
  const meshes = [];
  const byId = {};

  for (const m of spec.meshes) {
    const mesh = makeMesh(m);
    mesh.position.set(m.at[0], 0, m.at[1]);
    mesh.userData.spec = m;
    scene.add(mesh);
    byId[m.id] = mesh;
    meshes.push(mesh);
    corners[m.id] = meshCorners(m.at, mesh.userData.size);
    growers.push({ object: mesh, step: m.step, grow: 0, apply(g) {
      mesh.scale.y = Math.max(g, 0.001);
      for (const el of mesh.userData.labels) el.classList.toggle('is-on', g > 0.9);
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
  // snaps to its final state and payloads stay hidden.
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
      // Payloads run on the edges introduced at this step, and on every edge at the final step.
      const running = !still && (f.edge.step === step || step >= lastEdgeStep);
      for (const p of f.payloads) {
        p.visible = running;
        const pos = f.path.getPointAt((p.userData.offset + t * f.speed) % 1);
        p.position.set(pos.x, 0.05, pos.z); // resting on the track
      }
    }
  }

  // The visible mesh under a pointer event, if any.
  const ray = new THREE.Raycaster();
  const ndc = new THREE.Vector2();
  function pick(ev, canvas, camera) {
    const r = canvas.getBoundingClientRect();
    ndc.set(((ev.clientX - r.left) / r.width) * 2 - 1, -((ev.clientY - r.top) / r.height) * 2 + 1);
    ray.setFromCamera(ndc, camera);
    const hit = ray.intersectObjects(meshes.filter((m) => m.scale.y > 0.5), true).find((i) => i.object.isMesh);
    let mesh = hit?.object;
    while (mesh && !mesh.userData.spec) mesh = mesh.parent;
    return mesh;
  }

  return { corners, all, center, update, pick };
}

// Opens the details dialog for a mesh. Its body is the <template
// data-mesh="id"> inside `container`, rendered from Markdown at build time.
let dialog;
function openDetails(container, spec) {
  if (!dialog) {
    dialog = document.createElement('dialog');
    dialog.className = 'c-scene-dialog';
    dialog.innerHTML = '<form method="dialog"><button class="c-scene-dialog__close" aria-label="Close">×</button></form>'
      + '<h2 class="c-scene-dialog__title"></h2><div class="c-scene-dialog__body prose"></div>';
    dialog.addEventListener('click', (ev) => { if (ev.target === dialog) dialog.close(); });
    document.body.append(dialog);
  }
  dialog.querySelector('.c-scene-dialog__title').textContent = spec.label;
  const template = container.querySelector(`template[data-mesh="${CSS.escape(spec.id)}"]`);
  dialog.querySelector('.c-scene-dialog__body').replaceChildren(template ? template.content.cloneNode(true) : '');
  dialog.showModal();
}

// A click (not a drag) on a mesh opens its details; hovering highlights it.
export function wirePicking(world, canvas, camera, container, onPointing) {
  let down = null, hovered = null;
  canvas.addEventListener('pointerdown', (ev) => { down = [ev.clientX, ev.clientY]; });
  canvas.addEventListener('pointerup', (ev) => {
    if (!down || Math.hypot(ev.clientX - down[0], ev.clientY - down[1]) > 5) return;
    const mesh = world.pick(ev, canvas, camera);
    if (mesh) openDetails(container, mesh.userData.spec);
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
