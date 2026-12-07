{:title   "Following a query through Spark Connect"
 :date    "2026-12-05"
 :summary "One 3D scene behind the whole post, with the camera moving to each part as you read."
 :tags    ["clark" "meta"]
 :draft   true}

```clojure :scene
{:meshes [{:id :client :label "Clojure client" :at [0 0] :size [2.2 1 2.2] :color :blue
           :details "Clark in your REPL. It builds an **unresolved logical plan** as Clojure data and sends it to the server."}
          {:id :server :label "Spark Connect server" :at [6 0] :size [2.4 1.8 2.4] :color :orange
           :details "Runs inside the Spark driver. It resolves the plan, optimizes it with Catalyst and schedules tasks."}]}
```

Every post on this blog is told over one 3D scene. As you scroll, the camera moves to the part of the scene the text is talking about, and the code lives in the scene too. Click any block for details, or press **Present** to step through it like a talk. The Clark calls are placeholders.

```clojure :shot
{:focus [:client :query] :text :left}
```

## You write a query

Everything starts in the REPL. You describe the query as a chain of transformations on a DataFrame. Nothing has run yet: Clark only records what you asked for.

```clojure :panel query :at [-3.5 2.4 2] :width 7
(require '[clark.core :as clark])

(-> (clark/read-parquet spark "s3://data/cities")
    (clark/where (clark/> :population 1000000))
    (clark/group-by :country)
    (clark/agg {:cities (clark/count :name)})
    (clark/show 5))
```

```clojure :shot
{:focus [:client :server] :text :right}
```

```clojure :scene
{:edges [{:from :client :to :server :color :blue :lane -0.45 :payload {}}]}
```

## The plan travels

When you ask for results, Clark turns the recorded chain into an **unresolved logical plan**. It's a protobuf message describing the query, not code. The client sends it to the Spark Connect server over gRPC, so the client never needs a JVM on the cluster.

```clojure :shot
{:focus [:server :plan] :text :left}
```

## Catalyst plans it

The server resolves names against the catalog and hands the plan to Catalyst. Catalyst pushes the filter down to the Parquet scan and picks a two-stage aggregation. This is the physical plan it settles on:

```text :panel plan :at [4 3.4 -5] :width 7.5
== Physical Plan ==
HashAggregate(keys=[country], functions=[count(name)])
+- Exchange hashpartitioning(country, 200)
   +- HashAggregate(keys=[country], functions=[partial_count(name)])
      +- Filter (population > 1000000)
         +- FileScan parquet [name,country,population]
            PushedFilters: [GreaterThan(population,1000000)]
```

```clojure :shot
{:focus [:server :e1 :e2 :e3 :store] :text :bottom}
```

```clojure :scene
{:meshes [{:id :e1 :label "Executor" :at [10.5 -3] :size [1.4 0.8 1.4] :color :violet
           :details "A JVM on a worker node that runs tasks for one stage at a time."}
          {:id :e2 :label "Executor" :at [10.5 0] :size [1.4 0.8 1.4] :color :violet
           :details "A JVM on a worker node that runs tasks for one stage at a time."}
          {:id :e3 :label "Executor" :at [10.5 3] :size [1.4 0.8 1.4] :color :violet
           :details "A JVM on a worker node that runs tasks for one stage at a time."}
          {:id :store :label "Object storage" :shape :cylinder :at [15 0] :size [2.2 1.4 2.2] :color :green
           :details "Parquet files in object storage. Each executor reads only its own partitions."}]
 :edges [{:from :server :to :e1 :color :orange :payload {}}
         {:from :server :to :e2 :color :orange :payload {}}
         {:from :server :to :e3 :color :orange :payload {}}
         {:from :store :to :e1 :color :green :payload {}}
         {:from :store :to :e2 :color :green :payload {}}
         {:from :store :to :e3 :color :green :payload {}}]}
```

## Executors fan out

The driver splits the work into tasks. Each executor reads only the Parquet files for its partitions, filters and partially counts them, then shuffles the partial counts so each country ends up on one executor.

```clojure :shot
{:focus [:client :result] :text :right}
```

```clojure :scene
{:edges [{:from :server :to :client :color :violet :lane 0.45 :payload {:size [0.5 0.28 0.36]}}]}
```

## Results stream back

The final counts come back to the client as Apache Arrow record batches, streamed as they're ready. Clark decodes them into Clojure data, and `show` prints the first rows:

```text :panel result :at [-1.5 1.6 7.5] :width 6.5
+-------------+------+
|country      |cities|
+-------------+------+
|China        |   102|
|India        |    46|
|United States|    10|
|Brazil       |    17|
|Japan        |    12|
+-------------+------+
```

```clojure :shot
{:focus [] :text :left}
```

## The whole trip

One `show` call crossed the network twice and touched every machine in the cluster. The client only ever held a plan going out and Arrow batches coming back.
