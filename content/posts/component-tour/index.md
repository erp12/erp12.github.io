{:title   "A tour of this blog's components"
 :date    "2026-12-05"
 :summary "Evaluated examples with captured output, Spark tables and plans, Clark-vs-PySpark tabs, a step-through REPL session and an animated Spark Connect diagram, all from Markdown."
 :tags    ["clark" "meta"]
 :layout  :post
 ;; The :run blocks below were "captured" against this Clark. In this sample the
 ;; outputs in outputs.edn are hand-made stand-ins: see the README.
 :clark-version {:git/tag "v0.1.0" :git/sha "0000000"}
 ;; Shows the banner. Remove the key (or set it to nil) once examples are re-captured.
 :outdated "This is a demo of the :outdated banner. `bb examples --check --latest` reports posts whose examples now behave differently."}

This post shows every building block the blog has, so it doubles as a reference while writing. Every block below is written in plain Markdown, and the build turns it into what you see. *The Clark calls are placeholders* (a stand-in `clark` namespace). Swap in the real API before treating any of it as documentation.

## Static code

A plain fence is highlighted at build time and never executed. Use it for illustrative snippets, pseudo-code and fragments that wouldn't compile on their own:

```clojure
;; Illustrative only: a fragment, so it isn't run.
(-> df
    (clark/where ...)
    (clark/select :city :population))
```

Shell commands and other languages work too:

```shell
$ bb examples component-tour     # capture outputs for this post
$ bb examples --check --latest   # report drift against the newest Clark
```

## Evaluated code

A fence tagged `clojure :run` is executed by `bb examples` against the Clark version pinned in front matter. Its output is committed next to the post in `outputs.edn`, so building the site never needs a JVM. A `show()` result becomes a table, with a switch to the raw text:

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

## Step through a session

Add `:steps` and the block is revealed one top-level form at a time, each with its own output. Values like the seq of maps that `collect` returns are shown as tables, and query plans are laid out so the operators stand out:

```clojure :run :steps
(def big-cities
  (clark/where cities (clark/> :population 5000000)))

(clark/count big-cities)

(clark/explain big-cities)

(clark/collect (clark/limit big-cities 3))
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

## How a query travels

Diagrams are hand-written SVG in Clojure (`src/blog/diagrams.clj`), animated with CSS, and placed with a `component` fence. This one advances with its buttons:

```component
[:diagram/spark-connect-flow {:trigger :step}]
```

With `{:trigger :scroll}` it plays through once when it scrolls into view:

```component
[:diagram/spark-connect-flow {:trigger :scroll :title "The same diagram, scroll-triggered"}]
```

In a talk the same diagram steps forward with the arrow keys. See [the sample talk](/talks/clark-spark-connect/).
