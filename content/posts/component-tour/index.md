{:title   "A tour of this blog's building blocks"
 :date    "2026-12-05"
 :summary "Shots and a scene, evaluated examples with captured output, Spark tables and plans, and Clark-vs-PySpark tabs, all from Markdown."
 :tags    ["clark" "meta"]
 ;; The :run blocks below were "captured" against this Clark. In this sample the
 ;; outputs in outputs.edn are hand-made stand-ins: see the README.
 :clark-version {:git/tag "v0.1.0" :git/sha "0000000"}
 ;; Shows the banner. Remove the key (or set it to nil) once examples are re-captured.
 :outdated "This is a demo of the :outdated banner. `bb examples --check --latest` reports posts whose examples now behave differently."}

```clojure :scene
{:meshes [{:id :client :label "Clojure client" :at [0 0] :size [2.2 1 2.2] :color :blue
           :details "Clark in your REPL. It builds an **unresolved logical plan** as Clojure data and sends it to the server. Nothing runs locally."}]}
```

This post shows every building block the blog has, so it doubles as a reference while writing.[^reference] It's written in plain Markdown, and its scene is described in `clojure :scene` fences along the way. *The Clark calls are placeholders* (a stand-in `clark` namespace). Swap in the real API before treating any of it as documentation.

[^reference]: Footnotes like this one are shown at the end of the section that cites them. The README describes every building block in more detail.

```clojure :shot
{:focus [:client] :text :left}
```

## Static code

A plain fence is highlighted at build time and never executed.^[A short footnote can be written in place, as `^[…]`. A longer one can be cited as `[^label]` and defined on a line of its own.] Use it for illustrative snippets, pseudo-code and fragments that wouldn't compile on their own:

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

```clojure :shot
{:focus [:client :server] :text :right}
```

```clojure :scene
{:meshes [{:id :server :label "Spark Connect server" :at [6 0] :size [2.4 1.8 2.4] :color :orange
           :details "Runs inside the Spark driver. It resolves the plan against the catalog, optimizes it with Catalyst and schedules tasks on the executors."}]
 :edges [{:from :client :to :server :color :blue :lane -0.45 :payload {}}]}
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

```clojure :shot
{:focus [:server :e1 :e2 :e3] :text :left}
```

```clojure :scene
{:meshes [{:id :e1 :label "Executor" :at [10.5 -3] :size [1.4 0.8 1.4] :color :violet
           :details "A JVM on a worker node. It runs the tasks for one stage at a time."}
          {:id :e2 :label "Executor" :at [10.5 0] :size [1.4 0.8 1.4] :color :violet
           :details "A JVM on a worker node. It runs the tasks for one stage at a time."}
          {:id :e3 :label "Executor" :at [10.5 3] :size [1.4 0.8 1.4] :color :violet
           :details "A JVM on a worker node. It runs the tasks for one stage at a time."}]
 :edges [{:from :server :to :e1 :color :orange :payload {}}
         {:from :server :to :e2 :color :orange :payload {}}
         {:from :server :to :e3 :color :orange :payload {}}]}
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

```clojure :shot
{:focus [:e1 :e2 :e3 :store] :text :right}
```

```clojure :scene
{:meshes [{:id :store :label "Object storage" :shape :cylinder :at [15 0] :size [2.2 1.4 2.2] :color :green
           :details "Parquet files in S3, GCS or HDFS. Each executor reads only the partitions assigned to it."}]
 :edges [{:from :store :to :e1 :color :green :speed 1.5 :payload {:shape :cylinder :size [0.4 0.2 0.4]}}
         {:from :store :to :e2 :color :green :speed 1.5 :payload {:shape :cylinder :size [0.4 0.2 0.4]}}
         {:from :store :to :e3 :color :green :speed 1.5 :payload {:shape :cylinder :size [0.4 0.2 0.4]}}]}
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

```clojure :shot
{:focus [:client :server] :text :bottom}
```

```clojure :scene
{:edges [{:from :server :to :client :color :violet :lane 0.45 :payload {:size [0.5 0.28 0.36]}}]}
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

```clojure :shot
{:focus [:scene] :text :left}
```

## The scene

Each section is a step of the scene. A `clojure :scene` fence anywhere in a section adds meshes, with a position, size and colour, and the edges between them. They appear when the reader reaches that section and stay for the rest of the post. Click a mesh to read its `:details`. An edge with a `:payload` has shapes travelling along it: `:payload` describes them like any other mesh, with `{}` for a small cube, and `:speed` sets how fast they move. A code fence tagged `:panel` and an id, like the one shown in the scene here, is lifted out of the text and placed in the scene at the `:at` on its fence:

````markdown :panel scene :title "index.md" :at [3 3.5 -7] :width 8
```clojure :shot
{:focus [:client :server] :text :right}
```

```clojure :scene
{:meshes [{:id :server :label "Spark Connect server"
           :at [6 0] :size [2.4 1.8 2.4] :color :orange}]
 :edges [{:from :client :to :server :color :blue :payload {}}]}
```

```clojure :panel query :at [-3.5 2.4 2] :width 7
(clark/show cities 5)
```
````

Each section starts with a `clojure :shot` fence naming what the camera frames and where the text sits (`:left`, `:right` or `:bottom`). Press **Present** to show one section at a time, stepped with the arrow keys, for giving a post as a talk.

```clojure :shot
{:focus [:rows :row :cities] :text :right}
```

```clojure :scene
{:meshes [{:id :rows :label "Seq" :shape :seq :at [2 9] :color :green
           :entries [{:color :violet} {:color :violet} {:shape :cylinder :color :sand} {:color :violet}]}
          {:id :row :label "Map" :shape :map :at [0.5 12.5] :color :blue
           :entries [[:name "Lisbon"]
                     [:population 545923]
                     [:tags {:shape :seq :color :green :entries [{:color :sand} {:color :sand}]}]]}
          {:id :cities :label "Table" :shape :table :at [0.5 16.8] :color :orange
           :columns ["name" "population"]
           :rows [["Lisbon" 545923]
                  ["Atlantis" nil]]}]}
```

## Data structures

A mesh can hold other meshes. `:shape :seq` draws its `:entries` in a row of boxes, and `:shape :map` draws a table with a row for each key and its value. An entry is a value to draw as text, or a mesh without a position, which can be another collection. A map's entries are `[key value]` pairs. `:shape :table` draws named `:columns` and `:rows` of values, with `nil` for a null. They're all arranged for you:

```clojure
{:id :row :label "Map" :shape :map
 :at [0.5 12.5] :color :blue
 :entries [[:name "Lisbon"]
           [:population 545923]
           [:tags {:shape :seq :color :green
                   :entries [{:color :sand}
                             {:color :sand}]}]]}

{:id :cities :label "Table" :shape :table
 :at [0.5 16.8] :color :orange
 :columns ["name" "population"]
 :rows [["Lisbon" 545923]
        ["Atlantis" nil]]}
```

```clojure :shot
{:focus [:batch :stream] :text :left}
```

```clojure :scene
{:meshes [{:id :batch :label "Batch" :shape :region :at [7.5 8] :size [5 4] :color :green}
          {:id :stream :label "Streaming" :shape :region :label-side :front :at [10 9.5] :size [5 4] :color :orange}
          {:id :grid :label "Grid" :shape :grid :at [11.25 10.9] :size [1.5 0.3 1.5]
           :cells [[:blue :blue :violet]
                   [nil nil nil]
                   [:blue :blue :violet]]
           :details "A table used by both, with its middle row filtered out."}]}
```

## Grids and regions

`:shape :grid` draws a table as rows of colours instead of text, with `nil` for an empty cell. `:shape :region` tints an area of the ground, to group the meshes that stand on it. Its `:at` is its top left corner and its `:size` is `[width height]`. Regions can overlap, so a mesh can belong to two of them:

```clojure
{:meshes [{:id :batch :label "Batch"
           :shape :region :at [7.5 8]
           :size [5 4] :color :green}
          {:id :stream :label "Streaming"
           :shape :region :at [10 9.5]
           :size [5 4] :color :orange
           :label-side :front}
          {:id :grid :label "Grid" :shape :grid
           :at [11.25 10.9] :size [1.5 0.3 1.5]
           :cells [[:blue :blue :violet]
                   [nil nil nil]
                   [:blue :blue :violet]]}]}
```

```clojure :shot
{:focus [:queue :worker] :text :right}
```

```clojure :scene
{:meshes [{:id :queue :label "Queue" :shape :region :label-side :front :at [-0.2 20.8] :size [2.4 2.4] :color :green}
          {:id :task :at [1 22] :size [0.8 0.8 0.8] :color :orange}
          {:id :worker :label "Worker" :at [6 22] :size [1.6 1.2 1.6] :color :blue
           :details "Takes a task from the queue, runs it and waits for the next one."}]
 :frames [{:task {:at [4.4 22]}}
          {:task {:scale 0} :worker {:scale 1.2}}
          {:task {:at [1 22]} :worker {:turn 90}}
          {:worker {:scale 1}}]
 :transition 0.8}
```

## Animation

`:frames` animates the scene while the reader is in its section. Each frame maps the ids of meshes to what changes: `:at` moves a mesh, `:raise` lifts it or sinks it into the ground, `:turn` rotates it by degrees, `:tip` knocks it over and `:scale` resizes it. Anything a frame leaves out stays as it was in the frame before. After the last frame, everything returns to where it started and the loop repeats. `:transition` is how many seconds it takes to reach each frame, and `:pause` is how many seconds each frame stays before the next:

```clojure
{:meshes [{:id :task :at [1 22]
           :size [0.8 0.8 0.8] :color :orange}
          {:id :worker :label "Worker" :at [6 22]
           :size [1.6 1.2 1.6] :color :blue}]
 :frames [{:task {:at [4.4 22]}}
          {:task {:scale 0} :worker {:scale 1.2}}
          {:task {:at [1 22]} :worker {:turn 90}}
          {:worker {:scale 1}}]
 :transition 0.8}
```

Frames can also change meshes from earlier sections, which go back to their places when the reader moves on.

```clojure :shot
{:focus [:orders] :text :left}
```

```clojure :scene
{:meshes [{:id :orders :label "Orders" :shape :table :at [3 28] :color :violet
           :columns ["id" "quantity" "bulk"]
           :rows [[1 400 true]
                  [2 3 false]
                  [3 250 true]]
           :hide ["bulk"]}]
 :frames [{:orders {:hide []}}
          {:orders {:hide [1]}}]
 :pause 1}
```

## Changing data

Frames can also change what a collection or table holds. `:hide` lists the parts to leave out: fields by name, and entries or rows by position. Each `:hide` replaces the one before, and the mesh's own `:hide` is what's missing at the start:

```clojure
{:meshes [{:id :orders :label "Orders" :shape :table
           :at [3 28] :color :violet
           :columns ["id" "quantity" "bulk"]
           :rows [[1 400 true]
                  [2 3 false]
                  [3 250 true]]
           :hide ["bulk"]}]
 :frames [{:orders {:hide []}}
          {:orders {:hide [1]}}]
 :pause 1}
```

```clojure :shot
{:focus [:wall :key :brick] :text :right}
```

```clojure :scene
{:meshes [{:id :wall :label "Wall" :shape :blocks :at [3 33] :size [5 3 0.5]
           :cells [[:green :green :green :green :green]
                   [:green nil    :green :green :green]
                   [:green nil    :green :green :green]]}
          {:id :key :shape :blocks :at [2 36] :size [0.96 1.96 0.5]
           :cells [[[:blue :id]]
                   [[:blue :name]]]}
          {:id :brick :shape :blocks :at [4 36] :size [0.96 1.96 0.5]
           :cells [[[:red :zip]]
                   [[:red :code]]]}]
 :frames [{:key {:at [2 33]} :brick {:at [4 33.5]}}
          {:key {:at [2 30]} :brick {:at [4 34] :tip 90}}
          {:key {:scale 0} :brick {:scale 0}
           :wall {:raise -3.1}}
          {:key {:at [2 36]} :brick {:at [4 36] :tip 0}
           :wall {:raise 0}}]
 :ease :linear}
```

## Blocks

`:shape :blocks` stands blocks on top of each other. `:cells` is drawn as it looks from the front, from the top row down: a colour is a block, `[colour value]` is a block with a value written on it, and `nil` is a gap that other meshes can pass through. In the frames, `:tip` knocks one mesh forward and `:raise` sinks the wall into the ground:

```clojure
{:meshes [{:id :wall :label "Wall" :shape :blocks
           :at [3 33] :size [5 3 0.5]
           :cells [[:green :green :green :green :green]
                   [:green nil    :green :green :green]
                   [:green nil    :green :green :green]]}
          {:id :key :shape :blocks
           :at [2 36] :size [0.96 1.96 0.5]
           :cells [[[:blue :id]]
                   [[:blue :name]]]}
          {:id :brick :shape :blocks
           :at [4 36] :size [0.96 1.96 0.5]
           :cells [[[:red :zip]]
                   [[:red :code]]]}]
 :frames [{:key {:at [2 33]} :brick {:at [4 33.5]}}
          {:key {:at [2 30]}
           :brick {:at [4 34] :tip 90}}
          {:key {:scale 0} :brick {:scale 0}
           :wall {:raise -3.1}}
          {:key {:at [2 36]}
           :brick {:at [4 36] :tip 0}
           :wall {:raise 0}}]
 :ease :linear}
```
