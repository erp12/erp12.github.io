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

// A pose is where a mesh is, how far it's turned, how big it is and which of its
// parts show: {at, turn, scale, shown}. `turn` is in degrees anticlockwise from
// above. `shown` is for collections (see makeCollection).
const UP = new THREE.Vector3(0, 1, 0);

// The number, or array of them, a fraction `k` of the way from `a` to `b`.
const mix = (a, b, k) => (Array.isArray(a) ? a.map((x, i) => mix(x, b[i], k)) : a + (b - a) * k);

// The pose a fraction `k` of the way from `a` to `b`, turning the shorter way.
function between(a, b, k) {
  const turn = 180 - (((a.turn - b.turn) % 360) + 540) % 360; // over -180, up to 180
  return { at: mix(a.at, b.at, k), turn: a.turn + turn * k, scale: mix(a.scale, b.scale, k), shown: mix(a.shown, b.shown, k) };
}

export const ease = (t) => (t < 0.5 ? 4 * t * t * t : 1 - (-2 * t + 2) ** 3 / 2);

// The pose of the mesh `id`, `t` seconds into a loop. It holds each pose for
// `pause` seconds and takes `transition` seconds to reach the next one, which
// after the last is the first.
function poseAt(loop, id, t) {
  const poses = loop.poses[id], each = loop.pause + loop.transition, i = Math.floor(t / each);
  const k = Math.max(0, (t - i * each - loop.pause) / loop.transition);
  return between(poses[i % poses.length], poses[(i + 1) % poses.length], loop.ease === 'linear' ? k : ease(k));
}

// The eight corners of a mesh of `size` in a pose, with room above it for a
// label. `x0` and `z0` are where its back left corner is from its centre.
function meshCorners({ at, turn, scale }, [w, h, d], [x0, z0]) {
  const out = [];
  for (const x of [x0, x0 + w]) for (const y of [0, h * scale + 0.6]) for (const z of [z0, z0 + d])
    out.push(new THREE.Vector3(x * scale, y, z * scale).applyAxisAngle(UP, THREE.MathUtils.degToRad(turn))
      .add(new THREE.Vector3(at[0], 0, at[1])));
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

// Things drawn flat on the ground look narrower than they are, because of the
// camera's angle. These make up for it: how much to widen a line that runs
// along z, and one that runs along x.
const WIDEN_X = Math.hypot(Math.sin(AZIMUTH), Math.cos(AZIMUTH) * Math.sin(ELEVATION)) / Math.sin(ELEVATION);
const WIDEN_Z = Math.hypot(Math.cos(AZIMUTH), Math.sin(AZIMUTH) * Math.sin(ELEVATION)) / Math.sin(ELEVATION);

// How wide the strokes around regions and the boxes of collections look.
const STROKE = 0.05;

const rect = (x0, x1, z0, z1) =>
  new THREE.Shape([[x0, z0], [x1, z0], [x1, z1], [x0, z1]].map(([x, z]) => new THREE.Vector2(x, -z)));

// The thickness of a stroke that runs along z, and of one that runs along x.
const STROKE_X = STROKE * WIDEN_X, STROKE_Z = STROKE * WIDEN_Z;

const EM = 0.3;        // size of text
const CHAR = 0.6 * EM; // width of a character in the monospace font
const LINE = 1.2 * EM; // height of a line
const textSize = (text) => [CHAR * [...text].length, 0, LINE * WIDEN_Z * Math.cos(AZIMUTH)];

// `text` in the page's monospace font, on an upright plane that faces +z. `zoom`
// is how many times larger it will be shown, which it's drawn sharply enough for.
function makeText(text, color, zoom = 1) {
  const [w] = textSize(text), scale = (96 * zoom) / EM; // canvas pixels per unit
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.ceil(w * scale)); // a texture can't be empty
  canvas.height = Math.ceil(LINE * scale);
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.anisotropy = 8;
  const ctx = canvas.getContext('2d');
  const font = `500 ${EM * scale}px ${cssVar(document.documentElement, '--font-mono')}`;
  const draw = () => {
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    Object.assign(ctx, { font, fillStyle: color, textBaseline: 'middle' });
    ctx.fillText(text, 0, canvas.height / 2, canvas.width);
    texture.needsUpdate = true;
  };
  draw();
  document.fonts.load(font, text).then(draw); // again once the web font arrives
  return new THREE.Mesh(new THREE.PlaneGeometry(w, LINE),
    new THREE.MeshBasicMaterial({ map: texture, transparent: true, depthWrite: false }));
}

// `text` flat on the ground. It reads along x, with letters that point away from
// the camera, so they look upright. `level` is how many collections it's inside.
function makeGroundText(text, color, level, zoom) {
  const mesh = makeText(text, color, zoom);
  const up = new THREE.Vector3(-Math.sin(AZIMUTH), 0, -Math.cos(AZIMUTH)).multiplyScalar(WIDEN_Z);
  mesh.geometry.applyMatrix4(new THREE.Matrix4()
    .makeBasis(new THREE.Vector3(1, 0, 0), up, new THREE.Vector3(0, 1, 0)).setPosition(0, 0.005, 0));
  mesh.renderOrder = level + 1; // over the platform it's on
  return mesh;
}

// `text` in white on the front or top of a box of size [w, h, d], as large as fits.
function makeSign(text, side, [w, h, d]) {
  const [tw, , td] = textSize(text), top = side === 'top';
  const zoom = Math.min((0.85 * w) / tw, top ? (0.9 * d) / td : (0.6 * h) / LINE);
  const mesh = top ? makeGroundText(text, 'white', 0, zoom) : makeText(text, 'white', zoom);
  mesh.scale.setScalar(zoom);
  if (top) mesh.position.y = h;
  else mesh.position.set(0, h / 2, d / 2 + 0.005);
  return mesh;
}

// A row of `n` studs, like those of a toy brick, on the front of a box of size [w, h, d].
function makeStuds(n, color, [w, h, d]) {
  const r = 0.3 * Math.min(w / n, h), length = 0.6 * r;
  const geo = new THREE.CylinderGeometry(r, r, length, 32).rotateX(Math.PI / 2);
  return Array.from({ length: n }, (_, i) => {
    const stud = solid(geo, color);
    stud.position.set(((i + 0.5) / n - 0.5) * w, h / 2, (d + length) / 2);
    return stud;
  });
}

// Collections hold rows of boxes, from back to front, on a thin, see-through
// platform. For each shape, these are the contents of its rows and the opacity
// of the box at a column and row. The names of fields stand out from values.
const collections = {
  seq:   { rows: (m) => [m.entries],            opacity: () => 0.4 },
  map:   { rows: (m) => m.entries,              opacity: (c) => (c === 0 ? 0.5 : 0.2) },
  table: { rows: (m) => [m.columns, ...m.rows], opacity: (c, r) => (r === 0 ? 0.5 : 0.2) },
};
const PLATFORM = 0.06; // height of the platform; just enough for its strokes to cover the track of an edge
const MARGIN = 0.18;   // between what's in a box and its edges

// Where boxes of these `lengths` start and end when laid end to end from `start`.
function ends(lengths, start) {
  const out = [start];
  for (const l of lengths) out.push(out.at(-1) + l);
  return out;
}
const sum = (xs) => xs.reduce((a, b) => a + b, 0);

// Adds a platform in `color` to `group`, with `cols` by `rows` boxes. Returns a
// function that stretches it to fit columns that meet at `xs` and rows that meet
// at `zs`. `level` is how many collections the platform is inside, so that inner
// platforms are drawn over outer ones.
function makePlatform(group, cols, rows, color, opacity, level) {
  const add = (geo, material) => {
    const mesh = new THREE.Mesh(geo, material);
    mesh.receiveShadow = true;
    mesh.userData.base = material.color.clone();
    group.add(mesh);
    return mesh;
  };
  const times = (n, f) => Array.from({ length: n }, (_, i) => f(i));
  const bar = new THREE.BoxGeometry(1, PLATFORM, 1).translate(0, PLATFORM / 2, 0);
  const ink = new THREE.MeshLambertMaterial({ color });
  const alongZ = times(cols + 1, () => add(bar, ink)), alongX = times(rows + 1, () => add(bar, ink));
  const tile = new THREE.PlaneGeometry(1, 1).rotateX(-Math.PI / 2).translate(0, PLATFORM - 0.005, 0); // under the strokes
  const tiles = times(cols, (c) => times(rows, (r) => {
    const mesh = add(tile, new THREE.MeshLambertMaterial({ color, transparent: true, opacity: opacity(c, r), depthWrite: false }));
    mesh.renderOrder = level + 1; // after regions and edges
    return mesh;
  }));
  const stretch = (mesh, x0, x1, z0, z1) => {
    mesh.position.set((x0 + x1) / 2, 0, (z0 + z1) / 2);
    mesh.scale.set(Math.max(x1 - x0, 0.001), 1, Math.max(z1 - z0, 0.001));
  };
  return (xs, zs) => {
    const dx = STROKE_X / 2, dz = STROKE_Z / 2;
    alongZ.forEach((b, c) => stretch(b, xs[c] - dx, xs[c] + dx, zs[0] - dz, zs.at(-1) + dz));
    alongX.forEach((b, r) => stretch(b, xs[0] - dx, xs.at(-1) + dx, zs[r] - dz, zs[r] + dz));
    tiles.forEach((col, c) => col.forEach((t, r) => stretch(t, xs[c], xs[c + 1], zs[r], zs[r + 1])));
  };
}

// Fills `group` with the collection `m`. Returns the meshes in its boxes, and a
// function that lays the boxes out and returns the size they come to.
//
// What it lays out is `shown`: [columns, rows, entries], with a number for each
// column and row, from 0 for one that takes no room to 1 for one in full, and
// the same again for each entry that's a collection. Anything left out is in
// full. The back left corner goes at `corner`, or where it centres the boxes.
function makeCollection(group, m, level) {
  const { rows: rowsOf, opacity } = collections[m.shape];
  const rows = rowsOf(m).map((row) => row.map((e) => makeMesh(e, level + 1)));
  const entries = rows.flat();
  const stretch = makePlatform(group, rows[0].length, rows.length, m.color, opacity, level);
  group.add(...entries);
  function layOut([cols = [], rs = [], inner = []], corner) {
    entries.forEach((e, i) => e.userData.layOut?.(inner[i] ?? []));
    const col = (c) => cols[c] ?? 1, row = (r) => rs[r] ?? 1;
    // The largest entry along an axis, where each counts for as much as it shows.
    const largest = (axis, shows) => Math.max(...rows.flatMap((es, r) => es.map((e, c) => shows(c, r) * e.userData.size[axis])));
    const widths = rows[0].map((_, c) => col(c) * (largest(0, (c2, r) => (c2 === c ? row(r) : 0)) + 2 * MARGIN));
    const depths = rows.map((_, r) => row(r) * (largest(2, (c, r2) => (r2 === r ? col(c) : 0)) + 2 * MARGIN));
    const w = sum(widths), d = sum(depths), [x0, z0] = corner ?? [-w / 2, -d / 2];
    const xs = ends(widths, x0), zs = ends(depths, z0);
    stretch(xs, zs);
    rows.forEach((es, r) => es.forEach((e, c) => {
      const s = col(c) * row(r);
      e.visible = s > 0.01;
      e.scale.setScalar(Math.max(s, 0.001));
      e.position.set(xs[c] + col(c) * MARGIN + s * e.userData.size[0] / 2, PLATFORM, (zs[r] + zs[r + 1]) / 2);
    }));
    return group.userData.size = [w, PLATFORM + largest(1, (c, r) => col(c) * row(r)), d];
  }
  return { entries, layOut };
}

// Fills `group` with a table of `m.cells`, rows of colours from back to front,
// on a base in `m.color`. A cell without a colour is a low, pale tile.
function makeGrid(group, m) {
  const [w, h, d] = m.size, baseH = 0.2 * h;
  const block = (x, y, z, size, color) => {
    const mesh = solid(new THREE.BoxGeometry(...size), color);
    mesh.position.set(x, y + size[1] / 2, z);
    mesh.receiveShadow = true;
    group.add(mesh);
  };
  block(0, 0, 0, [w, baseH, d], m.color);
  const cw = w / m.cells[0].length, cd = d / m.cells.length, inset = 0.12 * Math.min(cw, cd);
  const pale = new THREE.Color(m.color).lerp(new THREE.Color('white'), 0.75);
  m.cells.forEach((row, r) => row.forEach((color, c) => {
    block((c + 0.5) * cw - w / 2, baseH, (r + 0.5) * cd - d / 2,
      [cw - inset, color ? h - baseH : 0.1 * h, cd - inset], color ?? pale);
  }));
}

// Fills `group` with a tinted, outlined area of the ground. Regions don't write
// depth, so the colours of overlapping ones mix.
function makeRegion(group, { size: [w, , d], color }) {
  const xs = [-w / 2, w / 2], zs = [-d / 2, d / 2];
  const flat = (shape, opacity) => new THREE.Mesh(new THREE.ShapeGeometry(shape).rotateX(-Math.PI / 2).translate(0, 0.01, 0),
    new THREE.MeshBasicMaterial({ color, transparent: true, opacity, depthWrite: false }));
  const dx = STROKE_X / 2, dz = STROKE_Z / 2;
  const outline = rect(xs[0] - dx, xs[1] + dx, zs[0] - dz, zs[1] + dz);
  outline.holes.push(rect(xs[0] + dx, xs[1] - dx, zs[0] + dz, zs[1] - dz));
  group.add(flat(rect(...xs, ...zs), 0.22), flat(outline, 1));
}

// Pins the label `el` to a mesh of `size`. A solid shape's is over its middle.
// A grid's or collection's is over its back edge, where it doesn't cover the
// contents, and so is that of a box with a sign on top. A region's is outside its left corner, at the back or the front.
function placeLabel(el, m, [w, h, d]) {
  const label = new CSS2DObject(el);
  if (m.shape === 'region') {
    const front = m.labelSide === 'front';
    el.classList.add('c-scene__label--region');
    el.style.setProperty('--region', m.color);
    label.position.set(-w / 2, 0, front ? d / 2 : -d / 2);
    label.center.set(0, front ? 0 : 1);
  } else {
    label.position.set(0, h + 0.35, collections[m.shape] || m.cells || m.signSide === 'top' ? -d / 2 : 0);
    label.center.set(0.5, 1);
  }
  return label;
}

// A mesh defined by a post: a box, cylinder, extruded SVG, text, grid, region
// or collection standing on y = 0, with an HTML label if it has one. Its userData
// holds its `size`, its `labels`, which include those of its entries, and a
// collection's `layOut` (see makeCollection).
// `level` is how many collections it's inside.
function makeMesh(m, level = 0) {
  let mesh, size = m.size, entries = [];
  if (collections[m.shape]) {
    mesh = new THREE.Group();
    const collection = makeCollection(mesh, m, level);
    entries = collection.entries;
    mesh.userData.layOut = collection.layOut;
    size = collection.layOut(m.shown ?? []);
  } else if (m.shape === 'text') {
    mesh = makeGroundText(m.text, cssVar(document.documentElement, m.muted ? '--ink-3' : '--ink'), level);
    size = textSize(m.text);
  } else if (m.shape === 'svg') {
    mesh = new THREE.Group();
    loadSvg(mesh, m);
  } else if (m.shape === 'grid') {
    mesh = new THREE.Group();
    makeGrid(mesh, m);
  } else if (m.shape === 'region') {
    mesh = new THREE.Group();
    makeRegion(mesh, m);
  } else {
    const [w, h, d] = size;
    const geo = m.shape === 'cylinder'
      ? new THREE.CylinderGeometry(w / 2, w / 2, h, 40)
      : new THREE.BoxGeometry(w, h, d);
    geo.translate(0, h / 2, 0); // sit on the ground, so scaling y grows it upward
    mesh = solid(geo, m.color);
    if (m.sign) mesh.add(makeSign(m.sign, m.signSide, size));
    if (m.studs) mesh.add(...makeStuds(m.studs, m.color, size));
  }
  mesh.userData.size = size;
  mesh.userData.labels = entries.flatMap((e) => e.userData.labels);
  if (m.label) {
    const el = document.createElement('div');
    el.className = 'c-scene__label';
    el.textContent = m.label;
    mesh.add(placeLabel(el, m, size));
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

const TRACK_OPACITY = 0.55;

// An edge: a track on the ground from one mesh to another, straight or in an L
// shape, with copies of its payload, if it has one, travelling along it.
function makeFlow(e, fromMesh, toMesh) {
  const from = fromMesh.position, to = toMesh.position;
  // Tracks run to the middle of a mesh, which hides the end, but stop at the
  // side of a collection or region, where they would show.
  const side = ({ userData: { spec, size } }) => (collections[spec.shape] || spec.shape === 'region' ? size[0] / 2 : 0);
  const dir = Math.sign(to.x - from.x);
  let startX = from.x + dir * side(fromMesh), endX = to.x - dir * side(toMesh);
  if (dir * (endX - startX) <= 0) [startX, endX] = [from.x, to.x]; // no room between their sides
  const y = 0.04, midX = (startX + endX) / 2;
  const bends = e.route === 'straight' ? [] : [[midX, from.z], [midX, to.z]];
  const pts = [[startX, from.z], ...bends, [endX, to.z]]
    .map(([x, z]) => new THREE.Vector3(x, y, z + e.lane));
  const path = new THREE.CurvePath();
  for (let i = 0; i < pts.length - 1; i++)
    if (!pts[i].equals(pts[i + 1])) path.add(new THREE.LineCurve3(pts[i], pts[i + 1]));
  const group = new THREE.Group();
  const trackMat = new THREE.MeshLambertMaterial({ color: e.color, transparent: true, opacity: TRACK_OPACITY, depthWrite: false });
  for (const c of path.curves) {
    const track = new THREE.Mesh(new THREE.BoxGeometry(c.v1.distanceTo(c.v2) + 0.14, 0.03, 0.14), trackMat);
    track.position.copy(c.v1).add(c.v2).multiplyScalar(0.5);
    track.rotation.y = -Math.atan2(c.v2.z - c.v1.z, c.v2.x - c.v1.x);
    track.renderOrder = 0.5; // over regions and under the platforms of collections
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
  return { edge: e, ends: [fromMesh, toMesh], path, group, trackMat, payloads, speed: e.speed / length };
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

// Builds `spec` ({meshes, edges, loops}) and `panels` ([{id, el, at, width, tilt,
// scale, step}], where `el` is in the document at its in-scene size) into `scene`.
// `themeEl` supplies the colour tokens.
export function buildWorld(scene, spec, panels, themeEl) {
  const corners = {}; // id → points the camera frames for it
  const growers = []; // things that grow in at a step: {object, step, grow, apply}
  const meshes = []; // the ones that stop a click from reaching what's behind them
  const byId = {};
  const loops = spec.loops.map((l) => ({ ...l, t: 0 }));
  const looped = new Set(loops.flatMap((l) => Object.keys(l.poses)));

  for (const m of spec.meshes) {
    const mesh = makeMesh(m);
    mesh.position.set(m.at[0], 0, m.at[1]);
    mesh.userData.spec = m;
    scene.add(mesh);
    byId[m.id] = mesh;
    const region = m.shape === 'region';
    if (!region) meshes.push(mesh);
    const rest = { at: m.at, turn: 0, scale: m.scale, shown: m.shown };
    mesh.userData.rest = mesh.userData.pose = rest;
    // A collection's back left corner stays put, so it grows and shrinks at the
    // front and right.
    const { size, layOut } = mesh.userData, corner = [-size[0] / 2, -size[2] / 2];
    const show = (pose) => layOut?.(pose.shown, corner) ?? size;
    mesh.userData.cornersIn = (pose) => meshCorners(pose, show(pose), corner);
    corners[m.id] = mesh.userData.cornersIn(rest);
    growers.push({ object: mesh, step: m.step, grow: 0, apply(g) {
      const { at, turn, scale } = mesh.userData.pose;
      const s = Math.max(scale, 0.001), grown = s * Math.max(g, 0.001);
      mesh.position.set(at[0], 0, at[1]);
      mesh.rotation.y = THREE.MathUtils.degToRad(turn);
      if (region) mesh.scale.set(grown, s, grown); // flat, so it spreads out from its centre
      else mesh.scale.set(s, grown, s);
      if (looped.has(m.id)) show(mesh.userData.pose);
      for (const el of mesh.userData.labels) el.classList.toggle('is-on', g > 0.9 && scale > 0.5);
    } });
  }
  const slabColor = cssVar(themeEl, '--code-bg');
  for (const p of panels) {
    const { holder, corners: c } = makePanel(p, slabColor);
    scene.add(holder);
    byId[p.id] = holder;
    corners[p.id] = c;
    const rest = { at: p.at, turn: 0, scale: p.scale, shown: [] };
    Object.assign(holder.userData, { rest, pose: rest, cornersIn: () => c });
    growers.push({ object: holder, step: p.step, grow: 0,
                   apply: (g) => holder.scale.setScalar(Math.max(g * holder.userData.pose.scale, 0.001)) });
  }
  const flows = spec.edges.map((e) => makeFlow(e, byId[e.from], byId[e.to]));
  for (const f of flows) scene.add(f.group);
  const lastEdgeStep = flows.reduce((m, f) => Math.max(m, f.edge.step), 0);

  for (const l of loops)
    l.corners = Object.fromEntries(Object.entries(l.poses)
      .map(([id, poses]) => [id, poses.flatMap(byId[id].userData.cornersIn)]));
  // The points to frame for the mesh or panel `id` at `step`, which cover
  // everywhere that a loop takes it.
  const cornersAt = (id, step) => loops.find((l) => l.step === step && l.poses[id])?.corners[id] ?? corners[id] ?? [];

  const all = [corners, ...loops.map((l) => l.corners)].flatMap((c) => Object.values(c).flat());
  const bounds = new THREE.Box3().setFromPoints(all);
  const center = bounds.getCenter(new THREE.Vector3()).setY(0);
  const radius = Math.max(bounds.getSize(new THREE.Vector3()).length() / 2, 8);

  scene.add(new THREE.HemisphereLight(0xffffff, 0x8a8070, 2.2));
  const sun = new THREE.DirectionalLight(0xffffff, 2.2);
  sun.position.set(-6, 14, 9).setLength(100).add(center); // far enough back that no mesh is behind it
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
  // snaps to its final state, payloads stay hidden and loops don't run.
  function update(step, dt, still) {
    // The first frame's timestamp can predate the caller's timer, giving a
    // negative delta; a long pause gives a huge one.
    dt = Math.min(Math.max(dt, 0), 0.1);
    t += dt;
    // A loop runs while its step is the current one, from its start each time.
    // Meshes follow its poses closely instead of taking them, so that they don't
    // jump when it starts or stops.
    for (const l of loops) l.t = l.step === step ? l.t + dt : 0;
    for (const id of looped) {
      const data = byId[id].userData, l = loops.find((l) => l.step === step && l.poses[id]);
      data.pose = still ? data.rest : between(data.pose, l ? poseAt(l, id, l.t) : data.rest, Math.min(1, dt * 12));
    }
    for (const g of growers) {
      const want = g.step <= step ? 1 : 0;
      g.grow = still ? want : g.grow + (want - g.grow) * Math.min(1, dt * 8);
      g.object.visible = g.grow > 0.01 && g.object.userData.pose.scale > 0.01;
      g.apply(g.grow);
    }
    for (const f of flows) {
      // An edge fades out as a mesh at either end shrinks away.
      const shows = Math.min(1, ...f.ends.map((m) => m.userData.pose.scale));
      f.group.visible = f.edge.step <= step && shows > 0.01;
      f.trackMat.opacity = TRACK_OPACITY * shows;
      // Payloads run on the edges introduced at this step, and on every edge at the final step.
      const running = !still && (f.edge.step === step || step >= lastEdgeStep);
      for (const p of f.payloads) {
        p.visible = running;
        p.scale.setScalar(Math.max(shows, 0.001));
        const pos = f.path.getPointAt((p.userData.offset + t * f.speed) % 1);
        p.position.set(pos.x, 0.05, pos.z); // resting on the track
      }
    }
  }

  // The mesh with details under a pointer event, if any. Meshes without them
  // still hide the ones behind.
  const ray = new THREE.Raycaster();
  const ndc = new THREE.Vector2();
  function pick(ev, canvas, camera) {
    const r = canvas.getBoundingClientRect();
    ndc.set(((ev.clientX - r.left) / r.width) * 2 - 1, -((ev.clientY - r.top) / r.height) * 2 + 1);
    ray.setFromCamera(ndc, camera);
    const hit = ray.intersectObjects(meshes.filter((m) => m.visible), true).find((i) => i.object.isMesh);
    let mesh = hit?.object;
    while (mesh && !mesh.userData.spec) mesh = mesh.parent;
    return mesh?.userData.spec.details ? mesh : null;
  }

  return { cornersAt, all, center, update, pick };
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
  dialog.querySelector('.c-scene-dialog__title').textContent = spec.label ?? spec.sign;
  const template = container.querySelector(`template[data-mesh="${CSS.escape(spec.id)}"]`);
  dialog.querySelector('.c-scene-dialog__body').replaceChildren(template.content.cloneNode(true));
  dialog.showModal();
}

// A click (not a drag) on a mesh that has details opens them; hovering
// highlights it.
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
