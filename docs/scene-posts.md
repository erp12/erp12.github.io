# Scene posts

Every post on this blog is told over one isometric 3D scene that fills the screen behind it. The text scrolls normally. When a section reaches the reading line, the camera eases over about a second to frame what that section is about, the scene advances to the section's step, and the text moves to the side the author chose for it. The same page is also the talk: Present mode shows one section at a time and steps through them with the keyboard. This document explains why it works this way. The README covers how to write a post.

![A shot from the sample post](scene-posts-shot.png)

## Why one scene per post

Diagrams between paragraphs make the reader switch between reading and looking. With the scene behind the text, the post and its picture move together, and the author decides for each section what the reader looks at and where the text sits. Short camera moves at section boundaries keep the reader in control of pace. Scrubbing the camera continuously with the scroll position was rejected because it ties the animation to scroll speed and makes text hard to read mid-move. Free panning and zooming were dropped for the same reason: the author frames each shot.

Because the scene is the post's only diagram, the blog has one way to draw a diagram, and talks are not a separate kind of document.

The scene is defined in the post's Markdown, in the section where each element first appears, and each section is one step. Elements sit next to the text that introduces them, and adding, removing or reordering sections needs no renumbering. A separate scene file gave a single view of the whole layout, but made authors keep two files in step and number every step by hand. Scenes only grow: an element can't be removed later in the post, and a shot can't return to an earlier step.

## Rendering

The scene uses plain [Three.js](https://threejs.org) and its bundled addons, loaded as ES modules from a pinned CDN through an import map, so the site needs no JavaScript build. React Three Fiber would bring React and a bundler for features that take a few dozen lines here. Build-time isometric SVG works without JavaScript but has no lighting, shadows or depth sorting worth having. Icon-based isometric editors such as Isoflow draw flat sprites and are built around their editor rather than embedding.

An orthographic camera looks down at the scene from 35° above the ground, turned 20° from the +z axis toward +x. A true isometric view, at 45°, shows the +x and +z sides of a box alike, so text on either side slopes 30° and neither reads as the front. Turning toward +z makes the +z sides the front: text on them reads left to right with a gentle slope, and the +x sides recede steeply. Meshes are Lambert-shaded boxes, cylinders, extruded SVGs, grids of cells, upright blocks and collections of other meshes, with darker outlines, lit by a hemisphere light and a shadow-casting sun over a ground grid. Colours come from the site's CSS custom properties. Labels are HTML pinned to 3D positions, so they use the site's fonts and stay sharp. A shot only slides the camera within its own plane and zooms, so the viewing angle never changes. Framing fits the shot's meshes and panels into the part of the screen the text leaves free.

Data structures are drawn as thin, see-through platforms that heavy strokes divide into boxes. Neighbouring boxes share a stroke, which shows that the entries belong together, and the strokes keep nested structures distinct where their tints mix. A sequence is a row of boxes from left to right, with an entry in each. A map is a table from back to front, with a key and its value in each row and a fainter tint under the values, so it reads as a column of keys and a column of values. Entries are meshes, so structures nest the way the data does. Plain values are written as they are in Clojure and drawn as text, so a scene can show real data. Text lies on the ground with its letters pointing away from the camera, which makes them look upright without covering what's behind them. Boxes are sized to fit their entries, so authors describe the data's structure and never position its parts. The cost is that a structure's size can only be changed through the sizes of its entries.

A table of values is drawn like a map turned on its side: the names of its columns have the stronger tint that a map's keys have, so the same fields can be matched by eye when data is shown both ways. When the values don't matter, a table is drawn as a grid of coloured cells instead. An empty cell stays visible as a low tile, so one grid can show both what an operation was given and what it kept. Blocks stand upright and leave real gaps, so one mesh can pass through a hole in another and a record's fields can be drawn as a shape that fits or doesn't. Regions mark an area of the ground instead of enclosing meshes in a container, so they never hide what stands on them, and two regions can overlap to show what they share.

## Animation

Meshes move in loops of keyframes, each a set of changes to the position, rotation, tip, scale and contents of some meshes. The frames belong to a section and not to each mesh, because an animation that explains something usually involves several meshes. One list of frames reads as a sequence of events and keeps the meshes in step, where a list for each mesh would have to be kept aligned by hand. It also lets a section animate meshes that an earlier one introduced. The cost is that only meshes with ids can be animated, so the entries of a collection can only change through the collection.

A loop starts and ends at the scene as the author defined it. That gives every animated mesh a place to appear, to return to when the reader moves on, and to stay with reduced motion. Frames are limited to changes that can be drawn at every moment in between without rebuilding a mesh.

A data structure is defined with everything it will hold during the loop, and each frame lists the fields and rows that are missing. Giving each frame the whole structure would repeat most of the data every time, and the page would have to work out which rows in one frame were the same as those in the next. Fields and rows are named the same way in sequences of maps and in tables, so one operation reads the same in both.

Three.js has its own keyframe system, but it has no easing between individual keyframes, and working out the poses directly takes about as much code as converting to its format.

## Code in the scene

A code block tagged as a panel is moved out of the text and placed in the scene. The panel is the HTML code block the build already renders, positioned in 3D with Three's CSS3D renderer, so text stays sharp at any zoom and keeps the syntax colours. The WebGL canvas sits above it and draws a transparent "hole" where the panel is, with a dark slab behind it that casts a shadow, so meshes and panels hide each other correctly. Panels can't be partly transparent, and their text can't be selected.

Alternatives considered:

- **Canvas textures.** Code drawn onto a canvas and used as a texture takes lighting and fog, but blurs when zoomed in and needs the highlighter redone in canvas calls.
- **SDF text.** troika-three-text renders sharp text inside WebGL and suits panels that bend, fade or sit at steep angles. It adds a font file and a worker, and needs care to share one copy of Three.js without a bundler.
- **Outputs as objects.** A captured DataFrame could become a grid mesh and a physical plan a stack of operator slabs. This suits Clark but needs a renderer per output type. It is the most promising next experiment.

## Footnotes

A section's footnotes are at the end of its card, in smaller text. The card is the unit the reader sees, and in Present mode it's the only text on the screen, so a note has to be in the card that cites it. Collecting the notes at the end of the post would put them out of reach in Present mode, and following a link to one would move the camera away from the shot the reader was looking at. Notes in the margin would cover the scene and have no room on narrow screens. Notes that pop up over the text need JavaScript or extra interaction to read. The cost is that in a long section the note is some distance from its number, so each links to the other.

## Layout and fallbacks

On wide screens the text takes about 40% of the width, up to a comfortable line length, and the shot is framed in whatever space it leaves; with the text at the bottom, the shot is framed in the top 60%. On narrow screens the scene is pinned to the top 45% of the screen and the text scrolls beneath it. Without JavaScript or WebGL the page is a single column of text with the code inline, and panels keep a copy in the text for screen readers. With reduced motion the camera cuts instead of moving and nothing animates.

## Open questions

- **Builds within a section.** A talk may want several steps inside one section before moving on.
- **Placing things.** Hand-placing panels in grid coordinates takes trial and error. A preview that lets the author drag panels and copy their coordinates would help.
- **Phones.** The pinned scene covers the site header on narrow screens.
- **Fallback image.** Feeds and social cards get no picture of the scene unless an optional task captures one with headless Chrome.
- **Shapes.** Boxes and cylinders may not cover every architecture. A few modelled shapes, such as a queue, would need glTF assets.
