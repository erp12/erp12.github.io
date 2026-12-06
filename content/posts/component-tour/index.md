{:title   "A tour of this blog's building blocks"
 :date    "2026-12-05"
 :summary "Shots and a scene, evaluated examples with captured output, Spark tables and plans, and Clark-vs-PySpark tabs, all from Markdown."
 :tags    ["clark" "meta"]
 ;; The :run blocks below were "captured" against this Clark. In this sample the
 ;; outputs in outputs.edn are hand-made stand-ins: see the README.
 :clark-version {:git/tag "v0.1.0" :git/sha "0000000"}
 ;; Shows the banner. Remove the key (or set it to nil) once examples are re-captured.
 :outdated "This is a demo of the :outdated banner. `bb examples --check --latest` reports posts whose examples now behave differently."}

This post shows every building block the blog has, so it doubles as a reference while writing. It's written in plain Markdown, and its scene is described in a `scene.edn` next to it. *The Clark calls are placeholders* (a stand-in `clark` namespace). Swap in the real API before treating any of it as documentation.

```shot
{:focus [:client] :text :left :step 0}
```

## Static code

A plain fence is highlighted at build time and never executed. Use it for illustrative snippets, pseudo-code and fragments that wouldn't compile on their own:

```clojure
;; Illustrative only: a fragment, so it isn't run.
(-> df
    (clark/where ...)
    (clark/select :city :population))
```

Shell commands and Python work too:

```shell
$ bb examples component-tour     # capture outputs for this post
$ bb examples --check --latest   # report drift against the newest Clark
```

```shot
{:focus [:client :server] :text :right :step 1}
```

## Evaluated code

A fence tagged `clojure :run` is executed by `bb examples` against the Clark version pinned in front matter. Its output is committed next to the post in `outputs.edn`, so building the site never needs a JVM. A `show()` result becomes a table, with the raw text one click away:

```clojure :run
(require '[clark.core :as clark])

(def spark  (clark/session {:remote "sc://localhost:15002"}))
(def cities (clark/read-parquet spark "data/cities.parquet"))

(clark/show cities 5)
```

Blocks run in order in one namespace, so later blocks can use earlier definitions. Schemas render as a tree:

```clojure :run
(clark/print-schema cities)
```

If a block has no captured output yet, the build prints a warning and the page says so. Nothing fails:

```clojure :run
(clark/count cities)
```

```shot
{:focus [:server :e1 :e2 :e3] :text :left :step 2}
```

## Plans and collected rows

Every form's printed output is shown, and the value of the last form. Query plans are laid out so the operators stand out, and a seq of maps, like the one `collect` returns, is shown as a table:

```clojure :run
(def big-cities
  (clark/where cities (clark/> :population 5000000)))

(clark/count big-cities)

(clark/explain big-cities)

(clark/collect (clark/limit big-cities 3))
```

```shot
{:focus [:e1 :e2 :e3 :store] :text :right :step 3}
```

## Hand-written output

Sometimes running the code isn't practical, for example an illustrative cluster setup. Put an `output` fence directly after the code. It's labelled *illustrative* so readers can tell it apart from captured output, and Spark text formats are still recognised:

```clojure
(clark/show (clark/sql spark "SELECT 'Lisbon' AS city, 545923 AS population"))
```

```output
+------+----------+
|  city|population|
+------+----------+
|Lisbon|    545923|
+------+----------+
```

```shot
{:focus [:client :server] :text :bottom :step 4}
```

## Clark next to PySpark

Consecutive fences tagged `:tab "…"` become one tabbed block:

```clojure :tab "Clark"
(-> (clark/read-parquet spark "data/cities.parquet")
    (clark/group-by :country)
    (clark/agg {:cities (clark/count-all)})
    (clark/order-by (clark/desc :cities))
    (clark/show))
```

```python :tab "PySpark"
from pyspark.sql import functions as F

(spark.read.parquet("data/cities.parquet")
      .groupBy("country")
      .agg(F.count("*").alias("cities"))
      .orderBy(F.desc("cities"))
      .show())
```

```shot
{:focus [:scene] :text :left :step 5}
```

## The scene

The scene is EDN in `scene.edn`: blocks with a position, size and colour, edges between them, and the step at which each appears. Click a block to read its `:details`. A code fence tagged `:panel` and an id, like the one shown in the scene here, is lifted out of the text and placed in the scene where `scene.edn` puts it:

```clojure :panel scene :title "scene.edn"
{:nodes  [{:id :client :label "Clojure client"
           :at [0 0] :size [2.2 1 2.2] :color :blue
           :details "Markdown for the block's dialog."}
          {:id :server :label "Spark Connect server"
           :at [6 0] :size [2.4 1.8 2.4] :color :orange :step 1}]
 :edges  [{:from :client :to :server :step 1 :color :blue}]
 :panels {:scene {:at [3 3.5 -7] :width 8 :step 5}}}
```

Each section starts with a `shot` fence naming what the camera frames, where the text sits (`:left`, `:right` or `:bottom`) and the scene's step. Press **Present** to show one section at a time, stepped with the arrow keys, for giving a post as a talk.
