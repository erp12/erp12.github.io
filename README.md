# Blog and talks

A static site for posts and talks about Clark, a Clojure client for Spark Connect, and later other topics. It's plain Clojure, run by [Babashka](https://babashka.org), and deployed to GitHub Pages.

> **Placeholders to replace:** the site name (`:title` in `site.edn`), Clark's library name (`:examples :clark-lib`), and the Clark calls in the sample post and talk. The sample `outputs.edn` files are hand-written stand-ins, not real captures.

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
| `bb serve [--port N]` | Dev server with clean URLs, plus `watch`. Open pages reload after each successful rebuild. |
| `bb watch [--drafts]` | Rebuild whenever `content/`, `src/`, `styles/`, `static/` or `site.edn` changes. |
| `bb new-post <slug>` | Create `content/posts/<slug>/index.md` as a draft. |
| `bb new-talk <slug>` | Create `content/talks/<slug>/index.md`. |
| `bb examples <slug>…` | Run a post's `clojure :run` blocks on the JVM and write `outputs.edn`. |
| `bb examples --check [--latest] [<slug>…]` | Re-run blocks and report which posts would now produce different output. Writes nothing. |
| `bb tailwind-install` | Download the pinned Tailwind binary (CI uses this). |

## Writing a post

Each post is a directory, `content/posts/<slug>/`, which becomes `/posts/<slug>/`. It contains:

- `index.md`: EDN front matter, then Markdown.
- `outputs.edn`: captured example output, written by `bb examples`. Commit it.
- Any other files (images, downloads), copied next to the page as-is.

```clojure
{:title         "Reading Parquet with Clark"
 :date          "2026-12-05"
 :summary       "One sentence for the index, the Atom feed and social cards."
 :tags          ["clark" "parquet"]
 :layout        :post
 :clark-version {:git/tag "v0.3.0" :git/sha "1a2b3c4"}  ; what :run blocks run against
 :draft         true                                    ; hidden from `bb build`
 :outdated      "Clark 0.4 renamed `where`. The examples still show 0.3."  ; optional banner, Markdown allowed
 :image         "/posts/reading-parquet/card.png"}      ; optional og:image
```

### Code fences

| Fence | Behaviour |
|---|---|
| ` ```clojure ` | Static: highlighted, never run. Use it for fragments and pseudo-code. |
| ` ```clojure :run ` | Run by `bb examples`. The build shows the captured output underneath. |
| ` ```clojure :run :steps ` | Revealed one top-level form at a time, each with its own output. |
| ` ```clojure :run :throws ` | The exception is the point: record it instead of failing. |
| ` ```clojure :steps ` | A static block, stepped through line by line (by form for Clojure). |
| ` ```clojure :tab "Clark" ` | Consecutive `:tab` fences become one tabbed block (e.g. Clark vs. PySpark). |
| ` ```output ` | Hand-written output for the fence directly above it, labelled *illustrative*. |
| ` ```output :edn ` | The same, as an EDN value such as `{:kind :dataframe :columns […] :rows […]}`. |
| ` ```component ` | An EDN call to a registered component: `[:diagram/spark-connect-flow {:trigger :scroll}]`. |

Options after the language are read as EDN: a keyword followed by a value is an option, and a bare keyword is a flag. `:title "deps.edn"` replaces the language label in the block's header.

Output text (captured or hand-written) is scanned for Spark's text formats:

- `show()` tables become HTML tables, with a Table/Raw switch.
- `printSchema()` trees become a nested field list.
- `explain()` plans get their operators highlighted.

A seq of maps returned by a form is also rendered as a table.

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

## Talks

Each talk is a directory, `content/talks/<slug>/index.md`, which becomes `/talks/<slug>/`. It's a standalone page with the CSS inlined. A talk is Markdown like a post, with slides separated by `---`, and it uses the same fences, components and diagrams. `bb examples <talk-slug>` works too. The front matter adds `:event` and `:location`, which appear on the generated title slide.

- **Keys:** → or PageDown for next, ← or PageUp for previous, Home/End, F for fullscreen. Most presentation clickers send PageUp/PageDown.
- **Steps:** a slide with a diagram or a `:steps` block gets one key press per build before moving on.
- **URL:** the hash follows the step (`#7`), so reloading or sharing a link returns to the same place.
- **Layout:** slides are a 16:9 stage that scales to the window using container-query units.

## How it's built

```
bb.edn              tasks
site.edn            site config: title, base URL, pinned versions, examples settings
deps.edn            JVM alias for bb examples only
src/blog/
  content.clj       loading documents and front matter
  markdown.clj      nextjournal/markdown → Hiccup, code-fence conventions
  code.clj          fence options, snippet hashing, form splitting (shared with examples)
  highlight.clj     build-time syntax highlighting
  output.clj        rendering outputs; spark_text.clj parses show/printSchema/explain text
  ui.clj            Datastar components: tabs, stepper, raw/table toggle
  diagrams.clj      animated SVG helper + the Spark Connect diagram
  iso.clj           isometric 3D diagrams (experimental); rendered by static/js/iso.js
  scene.clj         scene posts, told over one 3D scene (experimental); static/js/scene.js
  components.clj    registry for ```component fences
  layouts.clj       pages as functions; talks.clj, feeds.clj (Atom, sitemap)
  build.clj         the build; dev.clj server + watcher; examples.clj; tailwind.clj
examples/src/       JVM runner and `present`
static/             copied into public/ as-is (js/iso.js, js/scene.js, js/iso-world.js)
styles/site.css     tokens, Tailwind setup, component styles
content/            posts/ and talks/
```

Dependencies: Babashka (which bundles nextjournal/markdown, Hiccup, rewrite-clj and http-kit), the Tailwind standalone binary, and CDN assets at runtime: Datastar, Google Fonts, and Three.js on pages with an isometric diagram. The Clojure CLI is needed only for `bb examples`.

### Decisions worth knowing

- **Syntax highlighting** is a small regex tokenizer in `highlight.clj` (Clojure/EDN, Python, shell and SQL). Pygments, Chroma or Shiki would each add another runtime or binary to CI. This blog's languages are easy to tokenize, and a hand-rolled tokenizer can't fail on fragments or pseudo-code: anything it doesn't recognise passes through as text. To add a language, add a rule vector to `languages`.
- **Tailwind:** the v4 standalone CLI bundles `@tailwindcss/typography`, so `@plugin` works without npm. Tailwind scans `src/**/*.clj` and `content/**/*.md`. In Hiccup, write utility classes as `:class "…"` strings rather than `:div.foo.bar` shorthand, so the scanner finds them. Component styles use `c-*` classes in `styles/site.css`.
- **Design tokens:** every colour, font and size is a CSS variable on `:root`, exposed to Tailwind with `@theme inline` (`bg-paper`, `text-ink`, `font-display`, …). **Dark mode** is a block of token overrides under `:root[data-theme="dark"]`. To turn it on, set the attribute (for example from a toggle) or change that selector to `@media (prefers-color-scheme: dark)`.
- **Datastar** (v1, from jsDelivr) handles every interaction through `data-*` attributes generated in `ui.clj`. One gotcha: Datastar splits an expression on top-level `;` and returns the last statement. Write multi-step handlers as `;`-separated expressions (`cond && (a, b)`), not `if { … }` blocks. See the talk key handler in `talks.clj`.
- **Diagrams** are hand-written SVG in Clojure. `animated` keeps a step number and toggles `.at-N` (step ≥ N) and `.is-N` (step = N) classes, and CSS does the motion: `d-show-N` elements fade in, `d-play-N` elements animate. The trigger is `:step` (buttons), `:scroll` (plays once in view, using `data-on-intersect`), or the talk's build counter. The animations respect `prefers-reduced-motion`.
- **IDs** for component signals come from a per-page counter, so rebuilding unchanged content gives identical HTML.

## Deployment

`.github/workflows/deploy.yml` installs bb and the Tailwind binary, runs `bb build`, and deploys `public/` with GitHub Pages' Actions deployment on every push to `master`. **One-time setup:** in the repo settings, under Pages → Build and deployment, set the Source to "GitHub Actions". For a custom domain, set `:domain` in `site.edn` (a `CNAME` file is generated) and update `:base-url`.
