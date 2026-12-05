{:title   "Following a query through Spark Connect"
 :date    "2026-12-05"
 :summary "A scene post: one 3D scene behind the whole post, with the camera moving to each part as you read."
 :tags    ["clark" "meta"]
 :layout  :scene
 :draft   true}

This post is an experiment in a different shape of post. Instead of diagrams between paragraphs, one scene sits behind the whole post. As you scroll, the camera moves to the part of the scene the text is talking about, and the code lives in the scene too. Click any block for details. The Clark calls are placeholders.

```component
[:scene/shot {:focus [:client :query] :text :left :step 0}]
```

## You write a query

Everything starts in the REPL. You describe the query as a chain of transformations on a DataFrame. Nothing has run yet: Clark only records what you asked for.

```clojure :panel query
(require '[clark.core :as clark])

(-> (clark/read-parquet spark "s3://data/cities")
    (clark/where (clark/> :population 1000000))
    (clark/group-by :country)
    (clark/agg {:cities (clark/count :name)})
    (clark/show 5))
```

```component
[:scene/shot {:focus [:client :server] :text :right :step 1}]
```

## The plan travels

When you ask for results, Clark turns the recorded chain into an **unresolved logical plan**. It's a protobuf message describing the query, not code. The client sends it to the Spark Connect server over gRPC, so the client never needs a JVM on the cluster.

```component
[:scene/shot {:focus [:server :plan] :text :left :step 2}]
```

## Catalyst plans it

The server resolves names against the catalog and hands the plan to Catalyst. Catalyst pushes the filter down to the Parquet scan and picks a two-stage aggregation. This is the physical plan it settles on:

```text :panel plan
== Physical Plan ==
HashAggregate(keys=[country], functions=[count(name)])
+- Exchange hashpartitioning(country, 200)
   +- HashAggregate(keys=[country], functions=[partial_count(name)])
      +- Filter (population > 1000000)
         +- FileScan parquet [name,country,population]
            PushedFilters: [GreaterThan(population,1000000)]
```

```component
[:scene/shot {:focus [:server :e1 :e2 :e3 :store] :text :bottom :step 3}]
```

## Executors fan out

The driver splits the work into tasks. Each executor reads only the Parquet files for its partitions, filters and partially counts them, then shuffles the partial counts so each country ends up on one executor.

```component
[:scene/shot {:focus [:client :result] :text :right :step 4}]
```

## Results stream back

The final counts come back to the client as Apache Arrow record batches, streamed as they're ready. Clark decodes them into Clojure data, and `show` prints the first rows:

```text :panel result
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

```component
[:scene/shot {:focus [] :text :left}]
```

## The whole trip

One `show` call crossed the network twice and touched every machine in the cluster. The client only ever held a plan going out and Arrow batches coming back.
