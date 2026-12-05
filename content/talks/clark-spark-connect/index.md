{:title    "Spark from the REPL with Clark"
 :date     "2026-12-05"
 :event    "Sample talk"
 :location "Anywhere"
 :summary  "A sample talk: what Spark Connect changes for Clojure, and how Clark uses it."
 :tags     ["clark" "talks"]
 :clark-version {:git/tag "v0.1.0" :git/sha "0000000"}}

# Spark used to live inside your JVM

Classic Spark clients embed the driver: the same JVM, classpath and Scala version.

- Heavy dependencies
- Version lock-step with the cluster
- Hard to use from a REPL on a laptop

---

# Spark Connect splits client and server

```component
[:diagram/spark-connect-flow {}]
```

---

## The same query, two clients

```clojure :tab "Clark"
(-> (clark/read-parquet spark "data/cities.parquet")
    (clark/group-by :country)
    (clark/agg {:cities (clark/count-all)})
    (clark/show))
```

```python :tab "PySpark"
(spark.read.parquet("data/cities.parquet")
      .groupBy("country")
      .agg(F.count("*").alias("cities"))
      .show())
```

---

## Step by step

```clojure :run :steps
(def big-cities
  (clark/where cities (clark/> :population 5000000)))

(clark/count big-cities)

(clark/collect (clark/limit big-cities 3))
```

---

# Thanks

Slides and code: this page. Press **Home** to start over.
