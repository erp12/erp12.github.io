# Blog

A static site for posts about Clark, a Clojure client for Spark Connect, and later other topics. Every post is told over one isometric 3D scene: as the reader scrolls, the camera moves to the part of the scene each section is about. The same page doubles as a talk in Present mode. The site is plain Clojure run by [Babashka](https://babashka.org), deployed to GitHub Pages. [docs/scene-posts.md](docs/scene-posts.md) explains the design.

> **Placeholders to replace:** the site name (`:title` in `site.edn`), Clark's library name (`:examples :clark-lib`), and the Clark calls in the sample posts. The sample `outputs.edn` is a hand-written stand-in, not a real capture.

## Quick start

```shell
brew install borkdude/brew/babashka   # or see babashka.org; needs bb >= 1.12.209
bb serve                              # http://localhost:8080, drafts included, rebuilds on change
```

The first build downloads the pinned Tailwind CLI into `.bin/`. Nothing else is needed to build the site: no JVM, Node or Spark.

To see what's installed and what's missing (including the optional `bb examples` toolchain), run `.claude/skills/dev-setup/check.sh`. Or ask Claude Code to "set up the dev environment", which uses the `dev-setup` skill in `.claude/skills/`.

| Task | What it does |
|---|---|
| `bb build` | Build into `public/`. Add `--drafts` to include drafts. |
| `bb serve [--port N]` | Dev server with clean URLs. Rebuilds when `content/`, `src/`, `styles/`, `static/` or `site.edn` changes, and reloads open pages. |
| `bb new-post <slug>` | Create `content/posts/<slug>/` with a draft `index.md`. |
| `bb examples <slug>…` | Run a post's `clojure :run` blocks on the JVM and write `outputs.edn`. |
| `bb examples --check [--latest] [<slug>…]` | Re-run blocks and report which posts would now produce different output. Writes nothing. |
| `bb tailwind-install` | Download the pinned Tailwind binary (CI uses this). |

## Writing a post

Each post is a directory, `content/posts/<slug>/`, which becomes `/posts/<slug>/`. It contains:

- `index.md`: EDN front matter, then Markdown split into sections by `clojure :shot` fences, with the 3D scene defined in `clojure :scene` fences along the way.
- `outputs.edn`: captured example output, written by `bb examples`. Commit it.
- Any other files (images, downloads), copied next to the page as they are.

`content/posts/component-tour/` uses every feature below and is the quickest reference.

```clojure
{:title         "Reading Parquet with Clark"
 :date          "2026-12-05"
 :summary       "One sentence for the index, the Atom feed and social cards."
 :tags          ["clark" "parquet"]
 :clark-version {:git/tag "v0.3.0" :git/sha "1a2b3c4"}  ; what :run blocks run against
 :draft         true                                    ; left out of `bb build`
 :outdated      "Clark 0.4 renamed `where`. The examples still show 0.3."  ; optional banner, Markdown allowed
 :image         "/posts/reading-parquet/card.png"}      ; optional og:image
```

### Sections and steps

A `clojure :shot` fence starts a new section. Everything after it, up to the next shot, is that section's text. The text before the first shot, under the post's title, opens the post.

The scene builds up one section at a time. Each section is a step: meshes, edges and panels appear in the section that defines them and stay for the rest of the post. A section adds meshes and edges with a `clojure :scene` fence, anywhere in its text, and panels with code fences tagged `:panel`. Positions are grid units on the ground.

````markdown
```clojure :shot
{:focus [:client :store :query] :text :left}
```

## Reading the files

```clojure :scene
{:meshes [{:id :client :label "Clojure client" :at [0 0] :size [2.2 1 2.2] :color :blue
           :details "Markdown shown in a dialog when the mesh is clicked."}
          {:id :store :label "Object storage" :shape :cylinder :at [15 0] :size [2.2 1.4 2.2] :color :green}]
 :edges [{:from :client :to :store :color :blue :lane -0.45}
         {:from :store :to :client :color :green :lane 0.45 :speed 1.5
          :payload {:shape :cylinder :size [0.5 0.25 0.5]}}]}
```

```clojure :panel query :at [-3.5 2.4 2] :width 7
(clark/read-parquet spark "s3://data/cities")
```
````

### Shots

- `:focus`: the mesh and panel ids for the camera to frame. Empty frames the whole scene.
- `:text`: where the text sits: `:left`, `:right` or `:bottom`.
- `:zoom`: multiplies the framing zoom for this shot only.

Options a shot leaves out carry over from the shot before. The build warns about a shot that focuses on an id that isn't defined in its section or an earlier one.

### The scene

A `clojure :scene` fence holds a map of `:meshes` and `:edges`, and can animate meshes with `:frames`. Both kinds of fence hold EDN and are tagged `clojure` so that editors and GitHub highlight them. A section can have several, and ids are unique across the post.

- **Meshes** are the solid objects in the scene. `:label` is the text shown above the mesh; a mesh without one has no label. `:at [x z]` is the centre, `:size [width height depth]`, `:shape` is `:box` (default), `:cylinder`, `:svg`, or a grid, blocks, region, collection or table, described below. An `:svg` mesh extrudes the SVG file named by `:src` (next to `index.md`), each filled path in its own colour, fitted inside `:size`. A path drawn over earlier ones stands taller, so a background shape becomes a lower plate. Its `:tilt` lays it `:flat` (default, extruded upward) or stands it `:upright-left` or `:upright-right`, like a panel. `:color` is a palette keyword (`:blue :orange :violet :green :sand :red :slate`, see `src/blog/scene.clj`) or a CSS colour. `:details` is Markdown shown in a dialog when the mesh is clicked; a mesh without it can't be clicked.
- **Grids** are tables of coloured cells, for drawing rows and columns without their values. Their `:shape` is `:grid`. `:cells` is a vector of rows from back to front, each a vector of colours from left to right. Every row has the same length. A `nil` cell is a low, pale tile, for a value that's missing or filtered out. Cells divide `:size` evenly, and `:color` is the colour of the base under them.

  ```clojure
  {:id :kept :label "Keep rows" :shape :grid :at [0 0] :size [1.5 0.3 1.5]
   :cells [[:blue :blue :blue]
           [nil   nil   nil]
           [:blue :blue :blue]]}
  ```
- **Blocks** are upright shapes built from blocks, such as a wall with a hole in it. Their `:shape` is `:blocks`. `:cells` is a vector of rows from top to bottom, each a vector of blocks from left to right. Every row has the same length. A block is a colour, or `[colour value]` to write a value on its front. Strings are written without quotes, and other values the way Clojure prints them. A `nil` cell is a gap. Cells divide `:size` evenly, and all the text on a mesh is the same size, so short values are easiest to read.

  ```clojure
  {:id :wall :label "Wall" :shape :blocks :at [0 0] :size [3 2 0.4]
   :cells [[:green :green :green]
           [:green nil    :green]]}
  {:id :record :shape :blocks :at [0 3] :size [1 2 0.4]
   :cells [[[:blue :id]]
           [[:blue :name]]]}
  ```
- **Regions** are tinted areas of the ground that other meshes stand on, for showing what belongs together. Their `:shape` is `:region`. Unlike other meshes, `:at [x z]` is the top left corner, and `:size` is `[width height]`, so a region covers `x` to `x + width` and `z` to `z + height`. Regions can overlap, and their colours mix where they do. The label sits outside the top left corner, or the bottom left one with `:label-side :front`. Regions take no `:details`, and can't be entries or payloads.

  ```clojure
  {:id :cluster :label "Cluster" :shape :region :at [4 -4.5] :size [8 9] :color :orange}
  ```
- **Collections** are meshes that hold other meshes, for drawing data structures. Their `:shape` is `:seq` or `:map`. A `:seq` is a row of boxes from left to right, with an entry in each. A `:map` is a table with a row for each entry, from back to front. Keys are in the left column and values in the right one, which has a fainter tint. `:entries` is a vector of one or more entries, or of `[key value]` pairs of them for a `:map`. An entry that's a keyword, string, number or other single value is drawn as text, the way Clojure prints it. Any other entry is a mesh, written as usual but without `:id`, `:at` or `:details`, and can be a collection itself. `:size` defaults to `[0.5 0.3 0.5]` for a mesh that isn't a collection. A collection takes no `:size`, because it fits its entries, and its label sits above its back edge. `:color` is the colour of the boxes.

  ```clojure
  {:id :cities :label "Vector of maps" :shape :seq :at [0 0] :color :green
   :entries [{:shape :map :color :blue
              :entries [[:name "Lisbon"]
                        [:population 545923]
                        [:districts {:shape :seq :color :orange
                                     :entries [{:color :sand} {:shape :cylinder :color :sand}]}]]}]}
  ```
- **Tables** show rows of values under the names of their columns. Their `:shape` is `:table`. `:columns` is a vector of strings, and `:rows` is a vector of rows from back to front, each with a value for every column. Values are drawn the way Clojure prints them, except for `nil`, which is a grey `null`. A table takes no `:size`, because it fits its text, and its label sits above its back edge. `:color` is the colour of the boxes.

  ```clojure
  {:id :df :label "DataFrame" :shape :table :at [0 4] :color :orange
   :columns ["name" "population" "country"]
   :rows [["Lisbon" 545923 "PT"]
          ["Tokyo" 37194000 nil]]}
  ```
- **Edges** run along the ground in an L shape from `:from` to `:to`, which must be meshes in the same section or an earlier one. `:color` is the colour of the track, and `:lane` shifts an edge sideways to separate parallel ones.
- **Payloads** travel along an edge from `:from` to `:to`. An edge has none unless it sets `:payload` to the mesh that travels, written like any other mesh but without `:id`, `:at` or `:details`. `:size` defaults to `[0.3 0.3 0.3]` and `:color` to the edge's, so `:payload {}` is a small cube. The edge's `:speed` is how far payloads move each second, in grid units (default 0.72). Payloads move on the edges a section adds, and on every edge from the section that adds the last edges onward.
- **Panels** show a code block inside the scene. Tag the code fence with `:panel` and an id, and place it with options on the same fence: `:at [x y z]` is the panel's centre, `:width` its width (default 6; the height follows the content), and `:tilt` is `facing` (square to the camera, the default), `upright` (standing, turned toward the camera), `upright-left` or `upright-right` (standing along the grid lines, like the left or right side of a box) or `flat`. The camera sees the left sides of boxes most directly, so `upright-left` is the orientation for text, both on panels and on SVG meshes. Write the id and the tilt without a colon, as in `:panel plan :tilt upright-left`, because a keyword after an option reads as a flag of its own.

### Animation

`:frames` in a `clojure :scene` fence moves, turns, tips and resizes meshes, or changes the data they show, in a loop while the reader is in that section:

```clojure
{:meshes [{:id :task :at [0 0] :size [0.8 0.8 0.8] :color :orange}
          {:id :worker :label "Worker" :at [5 0] :size [1.6 1.2 1.6] :color :blue}]
 :frames [{:task {:at [3.4 0]}}
          {:task {:scale 0} :worker {:scale 1.2}}
          {:task {:at [0 0]} :worker {:scale 1}}]
 :transition 0.8
 :pause 0.5}
```

- `:frames` is a vector of maps from mesh ids to what changes. The meshes can be from this section or an earlier one.
  - `:at [x z]` moves the mesh. It's the mesh's centre, or a region's top left corner. A mesh with edges can't move, because its edges stay in place.
  - `:raise` is how far the mesh is above the ground. A negative number sinks it into the ground, which hides the part below, and the label once half the mesh is under. A mesh with edges can't be raised.
  - `:turn` is how many degrees the mesh is turned anticlockwise, seen from above, from how it's defined. Meshes turn the shorter way round, so a full spin is made of steps under 180 degrees, as in `[{:fan {:turn 120}} {:fan {:turn 240}}]`.
  - `:tip` is how many degrees the mesh has fallen forward, from `0` for standing to `90` for flat on its front.
  - `:scale` multiplies the mesh's size. `0` hides it.
  - `:hide` takes parts out of a collection or table, which closes up around them; see below.
- The loop starts from the scene as it's defined, takes each frame in turn, and then returns to the start. Anything a frame leaves out stays as it was in the frame before.
- `:transition` is how many seconds it takes to reach each frame, and to return to the start (default 1).
- `:pause` is how many seconds each frame stays before the next transition (default 0). The loop begins with a pause at the start.
- `:ease` is `:smooth` (default), which slows down at each frame, or `:linear`, which keeps a constant speed, for continuous movement such as spinning.

`:hide` is a vector of the fields and positions to leave out. A field is a key of a `:map`, a key of every map in a `:seq`, or the name of a `:table`'s column. A position is the number of an entry in a `:seq` or a row in a `:table`, counting from 0. Each `:hide` replaces the one before, so `[]` shows everything. To add something in a frame, define the mesh with it and hide it there:

```clojure
{:meshes [{:id :cities :shape :table :at [0 0] :color :orange
           :columns ["name" "population" "megacity"]
           :rows [["Tokyo" 37194000 true]
                  ["Lisbon" 545923 false]]
           :hide ["megacity"]}]
 :frames [{:cities {:hide []}}                ; add the column
          {:cities {:hide [1]}}               ; remove Lisbon
          {:cities {:hide [1 "megacity"]}}]}  ; remove the column
```

A mesh grows and shrinks at its right and front sides. Like `:at`, `:hide` can't change in a frame if the mesh has edges.

When the reader moves on, the meshes go back to how they're defined. Shots make room for everywhere the meshes they focus on move or grow to in that section. To run loops with different timings in one section, give each its own `clojure :scene` fence. Two fences in a section can't change the same mesh.

### Footnotes

```markdown
Spark runs the plan lazily.[^lazy] Clark never runs it locally.^[A short note can be written in place.]

[^lazy]: Nothing is read until an action such as `show` or `collect`.
```

A footnote is shown in small text at the end of the section that cites it, so it's also there in Present mode. Cite it with a label, as in `[^lazy]`, and define the label on a line of its own anywhere in the post, or write the note in place with `^[…]`. Numbers run through the whole post in the order the notes are first cited. A footnote cited in several sections keeps its number and is shown in each of them.

A footnote is one paragraph and can't cite another footnote. Footnotes work in the post's text, including headings, lists, quotes and tables, but not in a mesh's `:details` or in `:outdated`. The build warns about a label that isn't defined.

### Code fences

| Fence | Behaviour |
|---|---|
| ` ```clojure ` | Static: highlighted, never run. Use it for fragments and pseudo-code. |
| ` ```clojure :run ` | Run by `bb examples`. The build shows the captured output underneath. |
| ` ```clojure :run :throws ` | The exception is the point: record it instead of failing. |
| ` ```clojure :tab "Clark" ` | Consecutive `:tab` fences become one tabbed block (e.g. Clark vs. PySpark). |
| ` ```clojure :panel query :at [x y z] ` | Shown on panel `query` in the scene (and kept in the text for screen readers). |
| ` ```output ` | Hand-written output for the fence directly above it, labelled *illustrative*. |
| ` ```output :edn ` | The same, as an EDN value such as `{:kind :dataframe :columns […] :rows […]}`. |
| ` ```clojure :shot ` | Starts a section; see above. |
| ` ```clojure :scene ` | Adds meshes, edges and animation to the scene in this section; see above. |

Options after the language are read as EDN: a keyword followed by a value is an option, and a bare keyword is a flag. `:title "deps.edn"` replaces the language label in the block's header. Options that aren't valid EDN fail the build.

Highlighting covers Clojure/EDN, Python and shell; other languages show as plain text. Output text, captured or hand-written, is scanned for Spark's formats: `show()` tables become HTML tables with the raw text one click away, `printSchema()` trees become a nested field list, and `explain()` plans get their operators highlighted. A seq of maps returned by a form is also shown as a table. For a block with several forms, every form's printed output is shown, and the value of the last form.

### Presenting

The **Present** button, or `#present` in the URL, shows one section at a time over the scene for giving the post as a talk. → or PageDown or Space moves on, ← or PageUp goes back, Home and End jump to the ends, and Escape returns to the same place in the post. The URL follows the section (`#present/3`), so reloading or sharing a link returns to it.

### Capturing output

```shell
bb examples reading-parquet
```

1. bb parses the post and collects its `:run` blocks. Each block's key is a hash of its source, and each block is split into top-level forms.
2. It starts `clojure -X:examples` (see `deps.edn`) with Clark added through `-Sdeps`, using the post's `:clark-version`. That can be `{:git/tag … :git/sha …}`, a bare sha string, a path like `"../clark"`, or nothing, in which case `:default-clark` from `site.edn` is used. Git coordinates without a `:git/url` are fetched from `:clark-url`, which reaches the private Clark repo over SSH.
3. The runner (`examples/src/blog/examples/runner.clj`) evaluates every form in order in one namespace per post, so later blocks see earlier `def`s. For each form it records stdout, the value (converted to plain data by `present`) and any exception.
4. Results are written to `outputs.edn`, keyed by snippet hash. Results for blocks that no longer exist are dropped.

Running it needs a JDK 17+, the [Clojure CLI](https://clojure.org/guides/install_clojure) and a Spark Connect server your snippets can reach, such as `sc://localhost:15002` from a local `start-connect-server.sh`.

The JDK is pinned per project with [SDKMAN](https://sdkman.io): a committed `.sdkmanrc` holds `java=<identifier>`. `bb examples` runs the JVM from that JDK even if your shell hasn't run `sdk env`. The `dev-setup` skill explains how to create the pin.

Some non-obvious behaviour:

- Editing a `:run` block changes its hash. The page then shows "output not captured yet" instead of stale output, and the build prints a warning. It doesn't fail.
- A block that throws unexpectedly keeps its previous output, the command exits 1, and the error is printed with its root cause.
- `present` is a multimethod on class. To render Clark's DataFrame, schema or plan objects richly, add `defmethod`s in `examples/src/blog/examples/present.clj`. That file and your snippets are the only places that depend on Clark's API.
- The `:examples` alias opens `java.nio` to unnamed modules, which Apache Arrow (used for Spark Connect results) needs on JDK 17+.

### Drift checks

```shell
bb examples --check            # pinned versions: is the output still reproducible?
bb examples --check --latest   # against :latest-clark: which posts would change?
```

The check re-runs each post's blocks, compares the results with the committed ones (ignoring timings), lists the posts and blocks that are `changed`, `missing` or `error`, and exits 1 if anything drifted. It never overwrites anything. Then either re-capture with a newer `:clark-version`, or set `:outdated` to show a banner.

## How it's built

```
bb.edn              tasks
site.edn            site config: title, base URL, pinned versions, examples settings
deps.edn            JVM alias for bb examples only
src/blog/
  build.clj         the build: posts, listings, feed, sitemap
  content.clj       reading posts and their outputs.edn
  markdown.clj      Markdown → Hiccup, code-fence conventions, splitting into sections
  post.clj          the post page
  scene.clj         scene fences and panels → the data static/js/post.js reads
  code.clj          fence options, snippet hashing, form splitting (shared with bb examples)
  highlight.clj     build-time syntax highlighting
  output.clj        rendering outputs; spark_text.clj finds show/printSchema/explain text
  layouts.clj       page shell and listing pages; feeds.clj (Atom, sitemap)
  examples.clj      bb examples; dev.clj dev server; tailwind.clj; cli.clj
examples/src/       JVM runner and `present`
static/js/          post.js (the page), world.js (the 3D scene), tabs.js
styles/site.css     tokens, Tailwind setup, component styles
content/posts/      the posts
docs/               design notes
```

Dependencies: Babashka (which bundles nextjournal/markdown, Hiccup, rewrite-clj, cheshire and http-kit), the Tailwind standalone binary, and Google Fonts and Three.js from CDNs at runtime. The Clojure CLI is needed only for `bb examples`.

### Decisions worth knowing

- **Syntax highlighting** is a small regex tokenizer in `highlight.clj`. Pygments, Chroma or Shiki would each add another runtime or binary to CI. This blog's languages are easy to tokenize, and a hand-rolled tokenizer can't fail on fragments or pseudo-code. To add a language, add a rule vector to `languages`.
- **Tailwind:** the v4 standalone CLI bundles `@tailwindcss/typography`, so `@plugin` works without npm. Tailwind scans `src/**/*.clj` and `content/**/*.md`. In Hiccup, write utility classes as `:class "…"` strings rather than `:div.foo.bar` shorthand, so the scanner finds them. Component styles use `c-*` classes in `styles/site.css`.
- **Design tokens:** every colour, font and size is a CSS variable on `:root`, exposed to Tailwind with `@theme inline` (`bg-paper`, `text-ink`, `font-display`, …). The 3D scene reads the same variables. **Dark mode** is a block of token overrides under `:root[data-theme="dark"]`. To turn it on, set the attribute (for example from a toggle) or change that selector to `@media (prefers-color-scheme: dark)`.
- **JavaScript** is three small ES modules in `static/js/`, loaded directly with no bundler. Three.js comes from the CDN URL pinned in `site.edn` through an import map on each post page. Everything else works without JavaScript: the post reads as a single column and every tab shows.
- **Feeds** are written by a tiny XML emitter in `feeds.clj`, because clojure.data.xml writes a literal `xmlns` attribute in a way that breaks Atom readers. Entries carry the summary and a link, since feed readers can't show the scene.

## Deployment

`.github/workflows/deploy.yml` installs bb and the Tailwind binary, runs `bb build`, and deploys `public/` with GitHub Pages' Actions deployment on every push to `master`. **One-time setup:** in the repo settings, under Pages → Build and deployment, set the Source to "GitHub Actions". For a custom domain, set `:domain` in `site.edn` (a `CNAME` file is generated) and update `:base-url`.
