# Isometric diagrams

An experimental kind of diagram for posts and talks: a technical architecture or data flow drawn as simple 3D shapes on a grid, seen from a fixed isometric angle. Readers can pan and zoom to look closer and click a component to open a dialog with more detail. Diagrams can step through a sequence, like the existing SVG diagrams. The look comes from Kaiyu Hsu's [showcase](https://www.kyh.io/showcase), with two differences: each diagram sits inside a post instead of filling the page, and the shapes are abstract components instead of city buildings that link to pages.

**Recommendation:** render with plain [Three.js](https://threejs.org) and its bundled addons, loaded as ES modules from a pinned CDN URL. A small site-owned module mounts each diagram, and the build writes the scene into the page from EDN in a `component` fence. This needs no new build tooling, and a working spike shows every required interaction.

![The spike at its last step](isometric-diagrams-spike.png)

## How the reference is built

The showcase draws the whole city on one full-page WebGL canvas with Three.js r187, which is also the current release. It uses an orthographic camera, raycasting for clicks, instanced meshes, Lambert and toon materials with edge outlines, and shadow maps, plus its own pan and zoom code. It doesn't use React Three Fiber or any other scene framework. The look comes from a few standard Three.js features with careful colors and lighting, not from a specialist engine.

## Constraints from this site

- The build is Babashka and Hiccup with no JavaScript bundler. Front-end libraries come from CDNs at versions pinned in `site.edn`, as Datastar does.
- Diagrams are embedded through the `component` fence, which names a registered component and passes it an EDN options map.
- Stepped diagrams keep their step number in a Datastar signal. In a post the step comes from Prev/Next buttons or plays when the diagram scrolls into view; in a talk the deck's build counter drives it. A new kind of diagram has to read its step the same way.
- Diagrams sit in the post column (wide grid track) and on talk slides, so they share the page with scrolling text, light and dark themes, and reduced-motion settings.

## Approaches

| Approach | Real 3D meshes | Pan, zoom, picking | New tooling | Script cost (gzip) | Maintenance |
|---|---|---|---|---|---|
| Three.js with addons (recommended) | Yes | Built-in addons | None | ~200 KB | Very active |
| React Three Fiber with drei | Yes | Built-in helpers | React and a bundler | ~200 KB + React | Very active |
| Build-time isometric SVG | Boxes and cylinders only | Pan/zoom library; clicks via Datastar | None | ~4 KB | Ours to maintain |
| Isoflow or FossFLOW | No (2.5D icon sprites) | Built-in | React and a bundler | Large (React + MUI) | Open-core / community fork |

### Three.js with its addons

Three.js handles the camera, lighting, shadows and picking. Its addons cover the rest: `MapControls` (pan and zoom with rotation locked, zoom toward the cursor), `CSS2DRenderer` (HTML labels pinned to 3D positions, so text uses the site's fonts and stays sharp), and `GLTFLoader` if a diagram ever needs a modeled shape. An import map lets the page load these straight from jsDelivr with no bundler. The cost is about 200 KB of gzipped script on pages that include a diagram, and one WebGL context per diagram, which matters for talks with many slides. It also needs JavaScript and WebGL, so feed readers and no-JS readers need a fallback.

### React Three Fiber with drei

React Three Fiber is a declarative React layer over Three.js, and drei adds ready-made pieces such as camera framing, outlines and HTML labels. It is the most common way to build scenes like this, but it brings React and a JavaScript build step into a site that has neither, for features that take a few dozen lines in plain Three.js.

### Isometric SVG generated at build time

Babashka could project boxes and cylinders on a grid to SVG polygons, with three fixed shades per shape standing in for lighting. Pan and zoom would come from a small library such as `@panzoom/panzoom`, and steps and clicks would reuse the existing CSS step classes and Datastar. This is the lightest option. It works without JavaScript and in feeds, and it fits the current diagram system exactly. The cost is a renderer we write and maintain: depth sorting becomes fiddly once shapes overlap or vary in height, and there are no shadows, real lighting or imported meshes. It is a reasonable fallback if WebGL proves too heavy, not the first choice.

### Isoflow and FossFLOW

These are open-source editors for isometric infrastructure diagrams with large icon libraries for AWS, GCP and Kubernetes. They draw flat icon sprites on an isometric grid rather than 3D meshes, are built on React and Material UI, and are designed around the editor. Isoflow is open-core, and its npm package hasn't been released since 2024. The original FossFLOW repository is gone and survives as community forks. Their icon sets are useful visual references, but they are a poor fit for embedding.

Babylon.js can do everything Three.js does, at a larger download, with nothing extra that these diagrams need. Zdog and Isomer draw charming flat pseudo-3D but haven't had a release since 2022 and 2016 respectively, and offer no picking or pan and zoom.

## Proposed design

**Authoring.** A diagram is EDN in a `component` fence, or a Clojure function registered like the existing Spark Connect diagram: a list of nodes (id, label, shape, grid position, size, color, the step it appears at, and details as Markdown) and a list of edges (from, to, the step it starts flowing at, an optional lane offset), plus one caption per step. Positions are hand-placed grid coordinates. Automatic layout can come later if hand placement gets tedious.

**Build output.** The component renders a `figure` holding the scene as JSON in a data attribute, each node's details as build-time HTML in a `template`, the caption bar, and a plain HTML list of the components. The list is what feeds, no-JS readers and screen readers get. The page head adds the import map and the site's diagram module only on pages that contain a diagram.

**Rendering.** An orthographic camera looks down the (1, 1, 1) diagonal, which gives a true isometric view, and the starting view fits all nodes. Shapes use flat Lambert materials with darker edge outlines, lit by a hemisphere light and a shadow-casting directional light over a ground grid. Colors come from CSS custom properties so the diagram follows the light and dark themes.

**Interaction.** Pan with a drag. Zoom with Ctrl/⌘ plus scroll, or by pinching on a trackpad; a plain scroll wheel keeps scrolling the article and shows a short hint. On touch screens one finger scrolls the page and two fingers pan and zoom. A click that isn't a drag raycasts into the scene and opens a native `<dialog>` with that node's details. Hovering highlights the node.

**Steps.** Nodes rise out of the ground when their step arrives, and packets travel along an edge's track from its step onward. The step number comes from the same Datastar expression as other diagrams, so a talk's build counter drives it unchanged. Datastar writes the step onto the figure as an attribute, and the module watches for it.

**Lifecycle.** The render loop runs only while the diagram is on screen. Talks should create a diagram's renderer when its slide is shown and dispose of it when the slide is left, to stay under the browser's limit on live WebGL contexts. With reduced motion, nodes appear without animating and packets stay still.

## Spike

`isometric-diagrams-spike.html` in this folder is a standalone page, outside the site build, that implements the rendering, interaction and steps above for a five-step Spark Connect deployment. It loads Three.js 0.187 from jsDelivr through an import map and needs no other dependencies. ES modules won't load from `file://`, so serve the folder:

```shell
python3 -m http.server -d docs 8765
# open http://localhost:8765/isometric-diagrams-spike.html (append #step=4 to start at the last step)
```

In Chrome it renders without console errors. Clicking a block opens its dialog and a drag doesn't. A plain scroll over the diagram is passed through to the page while Ctrl+scroll zooms toward the cursor, and Reset restores the starting view. Touch input hasn't been tried on a real device.

## Scene posts

A scene post is told over one isometric scene that fills the screen behind the whole post. The text scrolls normally. When a section reaches the reading line, the camera eases over about a second to frame what that section is about, the scene advances to the section's step, and the text sits on the side the author picked for it. Each shot chooses its own framing and text position, so a post can move the diagram from one side to the other as the story moves on. There is no free panning or zooming. Clicking a block still opens its details.

![A shot from the sample scene post](scene-posts-shot.png)

**Authoring.** The post's Markdown is unchanged apart from shot markers, and the world lives in a `scene.edn` next to it. A shot names the node and panel ids to frame, the side for the text (left, right or bottom), and the step. Anything a shot leaves out carries over from the previous one. The sample post `content/posts/scene-tour/` is a draft, so only `bb serve` and `bb build --drafts` include it.

**Code in the scene.** A code fence tagged with a panel id is lifted out of the text and placed on a panel floating in the scene, where `scene.edn` puts it. These are the options considered:

- **HTML panels (chosen).** The panel is the code block the build already renders, placed in 3D with Three's CSS3D renderer. Text stays sharp at any zoom and keeps the site's syntax colours. The WebGL scene draws a transparent "hole" where each panel sits, with a dark slab behind it that casts a shadow, so blocks and panels hide each other correctly. The cost is that panels can't be partly transparent, and text inside them can't be selected.
- **Canvas textures.** Draw the code onto a 2D canvas and use it as a texture on a plane. This is fully inside WebGL, so it takes lighting and fog, but the text blurs when zoomed in and the highlighter would have to be redone in canvas calls.
- **SDF text.** troika-three-text renders sharp text in WebGL with per-character colours. It is the right tool if panels ever need to bend, fade or sit at steep angles. It adds a font file and a worker, and loading it from a CDN without a bundler needs care to share one copy of Three.
- **Outputs as objects.** Results don't have to be text. A DataFrame could be a grid of cells raised like a small building, and a physical plan a stack of operator slabs. This suits Clark well but needs a renderer per output type. It's a good next experiment for `show` and `explain` output.

**Layout.** On wide screens the text column takes about 40% of the width and the camera frames the shot in the rest. With text at the bottom, the shot is framed in the top 60%. On narrow screens the scene is pinned to the top 45% of the screen and the text scrolls beneath it. Without JavaScript or WebGL the page reads as an ordinary post with its code inline, and the code stays in the text for screen readers.

**Talks.** The Present button, or `#present/N` in the URL, shows one section at a time over the scene. The arrow keys step through sections, the URL follows along, and Escape returns to the matching place in the post. This makes the same document both a post and a talk. It isn't wired into the separate talks pipeline yet.

## Open questions

- **Scene posts and talks.** Should a scene talk live in `content/talks/` and use the talk page's build counter, or should a scene post simply be presented? Sections may also need builds inside them (several steps per section) for talks.
- **Scene authoring.** Placing panels by hand in grid coordinates takes trial and error. A preview that prints the camera framing or lets the author drag panels and copy the coordinates would help.
- **Fallback image.** Babashka can't render WebGL, so feeds and social cards get the HTML list unless an optional task captures a PNG with headless Chrome.
- **Talks.** Should pan and zoom be disabled while presenting? Should each step also move the camera to the part it describes? If so, the `camera-controls` library adds smooth camera transitions on top of Three.js.
- **Shape vocabulary.** Boxes, cylinders and flat slabs may cover most architecture diagrams. A few modeled shapes, such as a database stack or a queue, would need GLTF assets.
