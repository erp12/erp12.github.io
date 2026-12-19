{:title   "Clojure and Spark belong together"
 :date    "2026-12-05"
 :summary "Spark's DataFrame API and Clojure share a design: open data, generic functions, declarative pipelines and an interactive workflow. Using them together historically had rough edges, but that changes with Spark Connect."
 :tags    ["clojure" "spark"]
 :draft   true}

```clojure :shot
{:focus [:clj-logo :spark-logo] :text :left}
```

```clojure :scene
{:meshes [{:id :clj-logo :shape :svg :src "clojure-logo.svg" :tilt :upright-left :at [-11 -23] :size [3 3 0.01]}
          {:id :spark-logo :shape :svg :src "spark-logo.svg" :tilt :upright-left :at [-11 -17] :size [5 3 0.01]}]}
```

Apache Spark is a dominante framework for distributed computing, especially for large-scale processing of structured data. Spark is often associated with throughput. 

Clojure and Apache Spark both run on the JVM, but sharing a runtime isn't why they fit together. Over its first few years, Spark's API moved from distributed collections of arbitrary objects to DataFrames: open, generic data transformed by a library of generic functions in declarative pipelines, often written interactively. Clojure has been built on those ideas from the start. This post walks through the similarities, then through the technical problems that make using Spark from Clojure harder than it should be, and the open source projects that have tried to solve them.

```clojure :scene
{:meshes [;; the same products in Clojure and in Spark
          {:id :clj-data :label "Clojure vector of maps" :shape :seq :at [44 -23.2] :color :green
           :entries [{:shape :map :color :blue
                      :entries [[:product "Zapper"]
                                [:category "Gadget"]
                                [:price 59.99]]}
                     {:shape :map :color :blue
                      :entries [[:product "Beeper"]
                                [:category "Gizmo"]
                                [:price 44.99]]}
                     {:shape :map :color :blue
                      :entries [[:product "Winder"]
                                [:category "Widget"]
                                [:price 9.99]]}]}
          {:id :spark-data :label "Spark DataFrame" :shape :table :at [40.22 -17.6] :color :orange
           :columns ["product" "category" "price"]
           :rows [["Zapper" "Gadget" 59.99]
                  ["Beeper" "Gizmo" 44.99]
                  ["Winder" "Widget" 9.99]]}]}
```

```clojure :shot
{:focus [:clj-data :spark-data] :text :right :zoom 1.1}
```

```clojure :scene
{:frames [;; keep the premium products
          {:clj-data {:hide [2]} :spark-data {:hide [2]}}
          ;; keep their names and categories
          {:clj-data {:hide [2 :price]} :spark-data {:hide [2 "price"]}}
          ;; add their prices back
          {:clj-data {:hide [2]} :spark-data {:hide [2]}}]
          ;; the loop returns to the start: concat the product that was filtered out
 :transition 1.2
 :pause 2}
```

## Open data built from generic types

The examples in this post use a shop's data. A product has a price and a category, which is Gadget, Gizmo or Widget. A purchase has a customer's name, a product and a date.

Clojure programs model information with a few generic collections (maps, vectors and sets) holding strings, numbers, keywords and other plain values. A product is a map, not an instance of a `Product` class, so every function that works on maps works on products. Rich Hickey directly credited databases for getting this design choice right.

Since the transition to a DataFrame first model, Spark models data as rows of generic column types: numbers, strings, timestamps, and structs, arrays and maps nested to any depth. Because Spark can see inside the data, it can read only the columns a query uses, push filters into the file reader, and store rows in a compact binary format instead of as objects.

```clojure :tab "Clojure"
{:product   "Zapper"
 :category  "Gadget"
 :price     59.99
 :purchases [{:customer "Ada" :date #inst "2026-11-27"}
             {:customer "Grace" :date #inst "2026-11-30"}]}
```

```text :tab "Spark"
root
 |-- product: string
 |-- category: string
 |-- price: double
 |-- purchases: array
 |    |-- element: struct
 |    |    |-- customer: string
 |    |    |-- date: timestamp
```

#### This is powerful

Spark's informaiton model is the same as a relational database. It models structured information as tables -- a collection of records conforming to a common set of attributes called the schema. A DataFrame is a represention of a query over some tables. It references a subset of the table's fields, typically by name.

Transformations over DataFrames are generic to any DataFrame that has the required fields with compatible data types. It is totally acceptable for tables to have additional fields that a query does not use, and adding more fields will not break existing DataFrames. This method of representing data has suvived (and thrived) for over more than 4 decades beacuse it lets data be data. Self-describing. Portable.

Interacting with a typical relational database in an OO language like Python (where most Spark code is written) typically involves defining conrete classes that align to the expected shape of the rows coming off a table. This is often accomplished with an ORM framework that tries to make maintaining this coupling less painful via some code-generation magic. **It is not surprising that very little PySpark is written this way.** The `DataFrame` allows you to stay in the world of an open, self-describing, data structure without having to write SQL where you lose all control flow and the ability to modularize reusable transformations.

One of Clojure core design philosopies is to allow make it easier to build "situated" programs that process informaiton coming from outside systems, like a database. It does this by modeling all information inside generic, open, data strutures with a built-in library of functions to inspect and manipulate these structures. Just like `DataFrame`.

> We've adopted a view of the world our programming language put upon us and it's a misfit for the way the database is thinking about things. And rather than say, "I wonder if we're wrong on our end", we're like, "oh no, we got to fix that...that relational algebra, it can't possibly be a good idea. - Rich Hickey, Effective Programs

```clojure :shot
{:focus [:clojure-names :spark-names] :text :right :zoom 1.1}
```

```clojure :scene
{:meshes [;; the operations in each library, next to the data they apply to
          {:id :clojure-names :label "Clojure" :shape :region :at [34 -25.6] :size [16.8 4.6] :color :green}
          {:id :spark-names :label "Spark" :shape :region :label-side :front :at [34 -20] :size [9.3 4.8] :color :orange}
          {:id :clj-filter :sign "filter" :sign-side :top :at [35.9 -24.78] :size [2.6 0.4 0.75] :color :green
           :details "`(filter pred rows)` in Clojure, `rows.where(condition)` in Spark. Spark also accepts `filter`. `clojure.set/select` does the same to a set, while `select` in Spark keeps columns."}
          {:id :clj-project :sign "set/project" :sign-side :top :at [35.9 -23.73] :size [2.6 0.4 0.75] :color :green
           :details "`(set/project rows [:product :category])` in Clojure, `rows.select(\"product\", \"category\")` in Spark. Clojure returns a set, so rows that become equal are merged. Spark keeps them all."}
          {:id :clj-assoc :sign "map assoc" :sign-side :top :at [35.9 -22.68] :size [2.6 0.4 0.75] :color :green
           :details "`(map #(assoc % :price (prices (:product %))) rows)` in Clojure, which looks each price up in a map from product to price. `rows.join(prices, \"product\")` in Spark."}
          {:id :clj-concat :sign "concat" :sign-side :top :at [35.9 -21.63] :size [2.6 0.4 0.75] :color :green
           :details "`(concat a b)` in Clojure, `a.union(b)` in Spark. Both keep duplicates. Spark lines columns up by position, and `unionByName` lines them up by name."}
          {:id :spark-where :sign "where" :sign-side :top :at [35.9 -19.18] :size [2.6 0.4 0.75] :color :orange
           :details "`(filter pred rows)` in Clojure, `rows.where(condition)` in Spark. Spark also accepts `filter`. `clojure.set/select` does the same to a set, while `select` in Spark keeps columns."}
          {:id :spark-select :sign "select" :sign-side :top :at [35.9 -18.13] :size [2.6 0.4 0.75] :color :orange
           :details "`(set/project rows [:product :category])` in Clojure, `rows.select(\"product\", \"category\")` in Spark. Clojure returns a set, so rows that become equal are merged. Spark keeps them all."}
          {:id :spark-join :sign "join" :sign-side :top :at [35.9 -17.08] :size [2.6 0.4 0.75] :color :orange
           :details "`(map #(assoc % :price (prices (:product %))) rows)` in Clojure, which looks each price up in a map from product to price. `rows.join(prices, \"product\")` in Spark."}
          {:id :spark-union :sign "union" :sign-side :top :at [35.9 -16.03] :size [2.6 0.4 0.75] :color :orange
           :details "`(concat a b)` in Clojure, `a.union(b)` in Spark. Both keep duplicates. Spark lines columns up by position, and `unionByName` lines them up by name."}]
 :frames [;; filter, the same step as in the section before
          {:clj-filter {:scale 1.2} :spark-where {:scale 1.2}
           :clj-data {:hide [2]} :spark-data {:hide [2]}}
          ;; then project
          {:clj-filter {:scale 1} :spark-where {:scale 1} :clj-project {:scale 1.2} :spark-select {:scale 1.2}
           :clj-data {:hide [2 :price]} :spark-data {:hide [2 "price"]}}
          ;; join
          {:clj-project {:scale 1} :spark-select {:scale 1} :clj-assoc {:scale 1.2} :spark-join {:scale 1.2}
           :clj-data {:hide [2]} :spark-data {:hide [2]}}
          ;; and concat
          {:clj-assoc {:scale 1} :spark-join {:scale 1} :clj-concat {:scale 1.2} :spark-union {:scale 1.2}
           :clj-data {:hide []} :spark-data {:hide []}}]
          ;; the loop returns to the start, where no operation stands out
 :transition 1
 :pause 1.6}
```

## A generic library of transformations

Clojure's rationale quotes Alan Perlis: "It is better to have 100 functions operate on one data structure than 10 functions on 10 data structures." `clojure.core` is that library: `map`, `filter`, `reduce`, `group-by`, `frequencies` and hundreds more work on any collection. `clojure.set` even includes relational algebra: `select`, `project`, `rename`, `join` and `index` over sets of maps.

Spark SQL is a library of the same kind. A DataFrame has relational operators (`select`, `where`, `join`, `groupBy`, `agg`), and `org.apache.spark.sql.functions` adds hundreds of functions on columns for strings, dates, arrays, maps, windows and aggregation. None of them know what your data means, so all of them apply to every DataFrame.

```clojure :tab "Clojure"
(require '[clojure.set :as set])

(def purchases #{{:customer "Ada"   :product "Zapper"}
                 {:customer "Grace" :product "Zapper"}})
(def products  #{{:product "Zapper" :category "Gadget"}})

(set/project (set/join purchases products) [:customer :category])
;; => #{{:customer "Ada"   :category "Gadget"}
;;      {:customer "Grace" :category "Gadget"}}
```

```scala :tab "Spark"
purchases
  .join(products, "product")
  .select("customer", "category")
```

```clojure :shot
{:focus [:clojure-names :spark-names :function :out-label] :text :left :zoom 1.1}
```

```clojure :scene
{:meshes [;; a function with a slot for each column it needs, and a sign over it that shows whether it's filled
          {:id :function :sign "λ label" :sign-side :top :at [54.5 -21.84] :size [5 1.3 4] :color :violet
           :details "In Clojure, `(defn label [{:keys [product price]}] (str product \" $\" price))`.\n\nIn Spark, `def label(df: DataFrame) = df.select(concat($\"product\", lit(\" $\"), $\"price\").as(\"label\"))`."}
          {:id :product-slot :at [53.4 -19.78] :size [1.95 0.24 0.12] :color "#1d1830"}
          {:id :price-slot :at [55.6 -19.78] :size [1.95 0.24 0.12] :color "#1d1830"}
          {:id :product-sign :sign "product" :at [53.4 -19.82] :size [1.95 1.1 0.04] :color "#4d3f78"}
          {:id :price-sign :sign "price" :at [55.6 -19.82] :size [1.95 1.1 0.04] :color "#4d3f78"}
          {:id :product-filled :sign "product" :at [53.4 -19.8] :size [1.95 1.1 0.04] :color :green}
          {:id :price-filled :sign "price" :at [55.6 -19.8] :size [1.95 1.1 0.04] :color :green}
          {:id :price-missing :sign "price" :at [55.6 -19.8] :size [1.95 1.1 0.04] :color :red :scale 0}
          ;; the columns that go into the slots
          {:id :product-col :shape :table :at [53.4 -21.84] :color :green
           :columns ["product"] :rows [["Zapper"] ["Beeper"] ["Winder"]]}
          {:id :price-col :shape :table :at [55.6 -21.84] :color :green
           :columns ["price"] :rows [[59.99] [44.99] [9.99]]}
          ;; and what comes out of the back
          {:id :out-label :shape :table :at [55.4 -26.18] :color :violet
           :columns ["label"] :rows [["Zapper $59.99"] ["Beeper $44.99"] ["Winder $9.99"]]}]
 :frames [;; keep the premium products, which have both columns
          {:clj-filter {:scale 1.2} :spark-where {:scale 1.2}
           :clj-data {:hide [2]} :spark-data {:hide [2]}
           :product-filled {:scale 0} :price-filled {:scale 0}
           :product-col {:scale 0 :at [53.27 -15.5] :hide [2]} :price-col {:scale 0 :at [56.6 -15.5] :hide [2]}
           :out-label {:scale 0 :at [55.4 -21.84] :hide [2]}}
          {:spark-data {:at [54.8 -15.5]}}
          {:product-col {:scale 1} :price-col {:scale 1}}
          {:product-col {:at [53.4 -21.84]} :price-col {:at [55.6 -21.84]}
           :product-filled {:scale 1} :price-filled {:scale 1} :out-label {:scale 1 :at [55.4 -26.18]}}
          ;; keep their names and categories, which leaves no price, so nothing comes out
          {:clj-filter {:scale 1} :spark-where {:scale 1} :clj-project {:scale 1.2} :spark-select {:scale 1.2}
           :clj-data {:hide [2 :price]} :spark-data {:at [40.22 -17.6] :hide [2 "price"]}
           :product-filled {:scale 0} :price-filled {:scale 0}
           :product-col {:scale 0 :at [53.27 -15.5]} :price-col {:scale 0 :at [56.6 -15.5]}
           :out-label {:scale 0 :at [55.4 -21.84]}}
          {:spark-data {:at [54.8 -15.5]}}
          {:product-col {:scale 1}}
          {:product-col {:at [53.4 -21.84]} :product-filled {:scale 1} :price-missing {:scale 1}}
          ;; add their prices back
          {:clj-project {:scale 1} :spark-select {:scale 1} :clj-assoc {:scale 1.2} :spark-join {:scale 1.2}
           :clj-data {:hide [2]} :spark-data {:at [40.22 -17.6] :hide [2]}
           :product-filled {:scale 0} :price-missing {:scale 0} :product-col {:scale 0 :at [53.27 -15.5]}}
          {:spark-data {:at [54.8 -15.5]}}
          {:product-col {:scale 1} :price-col {:scale 1}}
          {:product-col {:at [53.4 -21.84]} :price-col {:at [55.6 -21.84]}
           :product-filled {:scale 1} :price-filled {:scale 1} :out-label {:scale 1 :at [55.4 -26.18]}}
          ;; concat the product that was filtered out
          {:clj-assoc {:scale 1} :spark-join {:scale 1} :clj-concat {:scale 1.2} :spark-union {:scale 1.2}
           :clj-data {:hide []} :spark-data {:at [40.22 -17.6] :hide []}
           :product-filled {:scale 0} :price-filled {:scale 0}
           :product-col {:scale 0 :at [53.27 -15.5] :hide []} :price-col {:scale 0 :at [56.6 -15.5] :hide []}
           :out-label {:scale 0 :at [55.4 -21.84] :hide []}}
          {:spark-data {:at [54.8 -15.5]}}
          {:product-col {:scale 1} :price-col {:scale 1}}
          {:product-col {:at [53.4 -21.84]} :price-col {:at [55.6 -21.84]}
           :product-filled {:scale 1} :price-filled {:scale 1} :out-label {:scale 1 :at [55.4 -26.18]}}]
          ;; the loop returns to the start: the DataFrame slides back
 :transition 0.7
 :pause 0.5}
```

## Structure is all you need

A Clojure function states what it needs from its argument by destructuring the keys it uses, and ignores everything else. spec and Malli describe data the same way, by the keys it has and predicates on their values. Malli's map schemas accept extra keys unless they're declared closed.

Spark checks queries the same way. A DataFrame's schema is structural: a list of named, typed fields, not a class. When Spark analyzes a query, it resolves every column the query mentions against the schema of its inputs and reports a missing column or a type mismatch before any task runs. A query that uses only `product` and `price` works on any input with those columns, whatever else it holds.

```clojure :tab "Clojure"
(require '[malli.core :as m])

(def Product
  [:map
   [:product :string]
   [:category [:enum "Gadget" "Gizmo" "Widget"]]
   [:price :double]])

(m/validate Product {:product "Zapper" :category "Gadget"
                     :price 59.99 :discount 10})
;; => true

(defn premium? [{:keys [price]}]
  (> price 40))
```

```text :tab "Spark"
scala> products.where($"pirce" > 40)
org.apache.spark.sql.AnalysisException: [UNRESOLVED_COLUMN.WITH_SUGGESTION]
A column or function parameter with name `pirce` cannot be resolved.
Did you mean one of the following? [`price`, `product`, `category`].
```

```clojure :shot
{:focus [:products-in :orders-in :join :filter :project :aggregate :revenue-out] :text :left}
```

```clojure :scene
{:meshes [;; the stages, assembled
          {:id :join :sign "join" :sign-side :top :studs 6 :at [94 -22.7] :size [6.4 1 1.8] :color :slate
           :details "Gives each order the price of its product.\n\nIn Clojure, `(set/join products orders)`. It returns a set, so identical orders are merged. Spark keeps them all.\n\nIn Spark, `orders.join(products, \"product\")`."}
          {:id :filter :sign "filter" :sign-side :top :studs 6 :at [94 -20.9] :size [6.4 1 1.8] :color :green
           :details "Keeps the orders from 2026.\n\nIn Clojure, `(filter #(= 2026 (year (:date %))))`.\n\nIn Spark, `.where(F.year(\"date\") == 2026)`."}
          {:id :project :sign "project" :sign-side :top :studs 6 :at [94 -19.1] :size [6.4 1 1.8] :color :orange
           :details "Keeps only the quarter and the price.\n\nIn Clojure, `(map (fn [{:keys [date price]}] {:quarter (quarter date) :price price}))`.\n\nIn Spark, `.select(F.quarter(\"date\").alias(\"quarter\"), \"price\")`."}
          {:id :aggregate :sign "aggregate" :sign-side :top :studs 6 :at [94 -17.3] :size [6.4 1 1.8] :color :violet
           :details "Adds up the prices in each quarter.\n\nIn Clojure, `(group-by :quarter)`, then a `map` that adds up each group's prices with `(reduce + (map :price rows))`.\n\nIn Spark, `.groupBy(\"quarter\").agg(F.sum(\"price\").alias(\"revenue\"))`."}
          ;; what goes into the first and comes out of the last
          {:id :products-in :shape :table :at [91.59 -26.95] :color :blue
           :columns ["product" "price"]
           :rows [["Zapper" 59.99]
                  ["Beeper" 44.99]
                  ["Winder" 9.99]]}
          {:id :orders-in :shape :table :at [95.78 -27.87] :color :blue
           :columns ["product" "date"]
           :rows [["Beeper" "2025-12-30"]
                  ["Beeper" "2026-02-14"]
                  ["Zapper" "2026-05-03"]
                  ["Winder" "2026-05-21"]
                  ["Zapper" "2026-08-09"]]}
          {:id :revenue-out :shape :table :at [94 -12] :color :blue
           :columns ["quarter" "revenue"]
           :rows [[1 44.99]
                  [2 69.98]
                  [3 59.99]]}
          ;; The tables' labels, on specks of their own. Labels are drawn over
          ;; everything, so they would show while the tables are in the pipeline.
          {:id :products-name :label "products" :at [91.59 -28.8] :size [0.01 0.01 0.01] :color :blue}
          {:id :orders-name :label "orders" :at [95.78 -30.64] :size [0.01 0.01 0.01] :color :blue}
          {:id :revenue-name :label "quarterly revenue" :at [94 -13.85] :size [0.01 0.01 0.01] :color :blue}]
 :frames [{}
          ;; take it apart
          {:products-in {:scale 0} :orders-in {:scale 0} :revenue-out {:scale 0}
           :products-name {:scale 0} :orders-name {:scale 0} :revenue-name {:scale 0}
           :join {:at [93.4 -25] :turn 12} :filter {:at [94.7 -19.6] :turn -13}
           :project {:at [93.2 -15.2] :turn 10} :aggregate {:at [94.5 -10.8] :turn -11}}
          ;; line the stages up, then push them together
          {:join {:at [94 -24.35] :turn 0} :filter {:at [94 -21.45] :turn 0}
           :project {:at [94 -18.55] :turn 0} :aggregate {:at [94 -15.65] :turn 0}
           :revenue-out {:at [94 -20]}}
          {:join {:at [94 -22.7]} :filter {:at [94 -20.9]}
           :project {:at [94 -19.1]} :aggregate {:at [94 -17.3]}}
          ;; put the inputs in
          {:products-in {:scale 1} :orders-in {:scale 1} :products-name {:scale 1} :orders-name {:scale 1}}
          {:products-in {:at [92.16 -20] :scale 0.82} :orders-in {:at [95.33 -20] :scale 0.82}
           :products-name {:scale 0} :orders-name {:scale 0}}
          {:products-in {:scale 0} :orders-in {:scale 0} :revenue-out {:scale 1}}
          ;; take the output out
          {:revenue-out {:at [94 -12]} :revenue-name {:scale 1}
           :products-in {:at [91.59 -26.95]} :orders-in {:at [95.78 -27.87]}}
          {}]
          ;; the loop returns to the start: the inputs are shown again next to their output
 :transition 0.6
 :pause 0.25}
```

## Declarative pipelines

Clojure code that processes data reads as a pipeline: `->` and `->>` pass a value through a series of steps. Transducers go further. `(comp (filter …) (map …))` describes the steps without saying where the data comes from, and applying it to a collection, a lazy sequence or a channel fuses the steps into a single pass with no intermediate collections.

A chain of DataFrame methods is the same kind of description. Building it runs nothing. When an action asks for results, Catalyst optimizes the whole chain, and whole-stage code generation compiles neighbouring operators into one generated function that loops over the rows once. That's the fusion transducers perform, applied to a query plan.

```python :tab "Spark"
from pyspark.sql import functions as F

revenue = (
    orders
    .join(products, "product")
    .where(F.year("date") == 2026)
    .select(F.quarter("date").alias("quarter"), "price")
    .groupBy("quarter")
    .agg(F.sum("price").alias("revenue"))
)

revenue.collect()
revenue.explain()  # *(2) marks operators compiled together
```

```output
== Physical Plan ==
...
*(2) HashAggregate(keys=[quarter], functions=[partial_sum(price)])
+- *(2) Project [quarter(date) AS quarter, price]
   +- *(2) BroadcastHashJoin [product], [product], Inner
      :- *(2) Filter (year(date) = 2026)
      :  +- *(2) ColumnarToRow
      :     +- FileScan parquet [product, date]
      +- BroadcastExchange
         +- *(1) ColumnarToRow
            +- FileScan parquet [product, price]
```

```clojure :tab "Clojure"
(->> orders
     (set/join products)
     (filter #(= 2026 (year (:date %))))
     (map (fn [{:keys [date price]}]
            {:quarter (quarter date) :price price}))
     (group-by :quarter)
     (map (fn [[quarter rows]]
            {:quarter quarter
             :revenue (reduce + (map :price rows))})))
```

```clojure :shot
{:focus [:repl-area :production-area] :text :right}
```

```clojure :scene
{:meshes [{:id :repl-area :label "REPL" :shape :region :at [88.5 -32.5] :size [11 23] :color :blue}
          {:id :production-area :label "Production" :shape :region :at [102.5 -32.5] :size [11 23] :color :slate}
          ;; what the newest stage returns, looked at in the REPL as the pipeline is built
          {:id :peek :shape :table :at [95.4 -18.64] :color :blue :scale 0
           :columns ["quarter" "product" "date" "price"]
           :rows [[4 "Beeper" "2025-12-30" 44.99]
                  [1 "Beeper" "2026-02-14" 44.99]
                  [2 "Zapper" "2026-05-03" 59.99]
                  [2 "Winder" "2026-05-21" 9.99]
                  [3 "Zapper" "2026-08-09" 59.99]]
           :hide ["quarter"]}
          ;; a first try at the filter, with the wrong year
          {:id :filter-typo :sign "filter" :sign-side :top :studs 6 :at [94 -20.9] :size [6.4 1 1.8] :color :green :scale 0
           :details "A first try with the wrong year, which keeps nothing.\n\nIn Clojure, `(filter #(= 2027 (year (:date %))))`.\n\nIn Spark, `.where(F.year(\"date\") == 2027)`."}
          ;; all of the data, which the pipeline runs over in production
          {:id :all-products :shape :grid :at [106.3 -27.2] :size [3 0.2 4.2] :scale 0
           :cells [[:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]
                   [:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]
                   [:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]]}
          {:id :all-orders :shape :grid :at [109.7 -28.4] :size [3 0.2 6.6] :scale 0
           :cells [[:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]
                   [:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]
                   [:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]
                   [:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]
                   [:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]]}
          {:id :all-revenue :shape :grid :at [108 -20] :size [3 0.2 1.6] :scale 0
           :cells [[:blue :blue] [:blue :blue] [:blue :blue] [:blue :blue]]}]
 :frames [;; the REPL starts with only the samples
          {:join {:scale 0} :filter {:scale 0} :project {:scale 0} :aggregate {:scale 0}
           :revenue-out {:scale 0} :revenue-name {:scale 0}}
          ;; build the pipeline a stage at a time, looking at what the newest returns
          {:join {:scale 1} :peek {:scale 1}}
          {:filter-typo {:scale 1} :peek {:at [95.4 -16.84] :hide ["quarter" 0 1 2 3 4]}}
          {}
          ;; the first filter keeps nothing, so swap in a fixed one
          {:filter-typo {:at [86.5 -21.5] :turn 25 :scale 0} :filter {:scale 1} :peek {:hide ["quarter" 0]}}
          {:project {:scale 1} :peek {:at [95.4 -15.04] :hide [0 "product" "date"]}}
          {:aggregate {:scale 1} :peek {:scale 0} :revenue-out {:scale 1} :revenue-name {:scale 1}}
          {}
          ;; deploy the finished pipeline as it is
          {:products-in {:scale 0} :orders-in {:scale 0} :revenue-out {:scale 0}
           :products-name {:scale 0} :orders-name {:scale 0} :revenue-name {:scale 0}
           :join {:at [108 -22.7]} :filter {:at [108 -20.9]} :project {:at [108 -19.1]} :aggregate {:at [108 -17.3]}}
          ;; and run it over all of the data
          {:all-products {:scale 1} :all-orders {:scale 1}}
          {:all-products {:at [106.6 -20] :scale 0.82} :all-orders {:at [109.4 -20] :scale 0.82}}
          {:all-products {:scale 0} :all-orders {:scale 0} :all-revenue {:scale 1}}
          {:all-revenue {:at [108 -12]}}
          {}
          ;; clear production before the loop returns to the REPL
          {:join {:scale 0} :filter {:scale 0} :project {:scale 0} :aggregate {:scale 0} :all-revenue {:scale 0}}]
 :start :frames
 :transition 0.6
 :pause 0.35}
```

## Interactive and production work

Clojure developers write programs by evaluating forms in a running REPL connected to their editor, then ship the same code as a jar. The REPL is the main way to write Clojure, not a toy beside it.

Spark is built for the same workflow. `spark-shell` and `pyspark` start a session with the cluster attached, and much Spark work starts in a notebook, often on a sample of the data. The same DataFrame code then runs unchanged over all of it as a scheduled job through `spark-submit`. A Clojure REPL attached to a Spark session combines the two: the session holds cached DataFrames and the cluster's executors while you redefine functions around it.

```clojure :shot
{:focus [:dataframes :ab :gh] :text :right}
```

```clojure :scene
{:meshes [;; a query plan, with the DataFrame that each operator returns
          {:id :plan-orders :sign "orders" :sign-side :top :at [-0.2 30.5] :size [2.6 0.5 1.2] :color :blue}
          {:id :plan-products :sign "products" :sign-side :top :at [4.2 30.5] :size [2.6 0.5 1.2] :color :blue}
          {:id :plan-sales :label "sales" :sign "join" :sign-side :top :at [2 27.3] :size [2.6 0.5 1.2] :color :slate}
          {:id :plan-recent :label "recent" :sign "filter" :sign-side :top :at [2 24.1] :size [2.6 0.5 1.2] :color :green}
          {:id :plan-revenue :label "revenue" :sign "aggregate" :sign-side :top :at [-0.2 20.9] :size [2.6 0.5 1.2] :color :violet}
          {:id :plan-units :label "units" :sign "aggregate" :sign-side :top :at [4.2 20.9] :size [2.6 0.5 1.2] :color :violet}
          ;; three versions of a vector, each in the colour of the nodes it adds
          {:id :ab :sign ":a :b" :sign-side :top :at [-2.2 30.5] :size [2 0.5 1.2] :color :blue :scale 0}
          {:id :cd :sign ":c :d" :sign-side :top :at [0.6 30.5] :size [2 0.5 1.2] :color :blue :scale 0}
          {:id :v1 :sign "v1" :sign-side :top :at [-0.8 25.7] :size [1.6 0.5 1.2] :color :blue :scale 0}
          {:id :ef :sign ":e :f" :sign-side :top :at [3.4 30.5] :size [2 0.5 1.2] :color :orange :scale 0}
          {:id :v2-right :at [3.4 25.7] :size [1.2 0.5 1.2] :color :orange :scale 0}
          {:id :v2 :sign "v2" :sign-side :top :at [0.4 20.9] :size [1.6 0.5 1.2] :color :orange :scale 0}
          {:id :gh :sign ":g :h" :sign-side :top :at [6.2 30.5] :size [2 0.5 1.2] :color :green :scale 0}
          {:id :v3-right :at [6.2 25.7] :size [1.2 0.5 1.2] :color :green :scale 0}
          {:id :v3 :sign "v3" :sign-side :top :at [4.8 20.9] :size [1.6 0.5 1.2] :color :green :scale 0}]
 :edges [{:from :plan-sales :to :plan-orders :route :straight :color :slate}
         {:from :plan-sales :to :plan-products :route :straight :color :slate}
         {:from :plan-recent :to :plan-sales :route :straight :color :green}
         {:from :plan-revenue :to :plan-recent :route :straight :color :violet}
         {:from :plan-units :to :plan-recent :route :straight :color :violet}
         {:from :v1 :to :ab :route :straight :color :blue}
         {:from :v1 :to :cd :route :straight :color :blue}
         {:from :v2-right :to :ef :route :straight :color :orange}
         {:from :v2 :to :v1 :route :straight :color :orange}
         {:from :v2 :to :v2-right :route :straight :color :orange}
         {:from :v3-right :to :ef :route :straight :color :green}
         {:from :v3-right :to :gh :route :straight :color :green}
         {:from :v3 :to :v1 :route :straight :color :green}
         {:from :v3 :to :v3-right :route :straight :color :green}]
 :frames [;; build the plan, from the tables up, without the last section's table behind the code
          {:revenue-out {:scale 0} :revenue-name {:scale 0}
           :plan-orders {:scale 0} :plan-products {:scale 0} :plan-sales {:scale 0}
           :plan-recent {:scale 0} :plan-revenue {:scale 0} :plan-units {:scale 0}}
          {:plan-orders {:scale 1} :plan-products {:scale 1}}
          {:plan-sales {:scale 1}}
          {:plan-recent {:scale 1}}
          {:plan-revenue {:scale 1}}
          {:plan-units {:scale 1}}
          {}
          {}
          {}
          ;; swap the code
          {:plan-orders {:scale 0} :plan-products {:scale 0} :plan-sales {:scale 0}
           :plan-recent {:scale 0} :plan-revenue {:scale 0} :plan-units {:scale 0}
           :dataframes {:scale 0}}
          {:vectors {:scale 1}}
          ;; build the vectors, from the values up
          {:ab {:scale 1} :cd {:scale 1}}
          {:v1 {:scale 1}}
          {}
          {:ef {:scale 1}}
          {:v2-right {:scale 1}}
          {:v2 {:scale 1}}
          {}
          {:gh {:scale 1}}
          {:v3-right {:scale 1}}
          {:v3 {:scale 1}}
          {}
          {}
          {}
          ;; swap back
          {:ab {:scale 0} :cd {:scale 0} :v1 {:scale 0} :ef {:scale 0} :v2-right {:scale 0} :v2 {:scale 0}
           :gh {:scale 0} :v3-right {:scale 0} :v3 {:scale 0}
           :vectors {:scale 0}}
          {:dataframes {:scale 1}}]
 :start :frames
 :transition 0.6
 :pause 0.4}
```

## Immutable values

DataFrames are immutable. Every transformation returns a new DataFrame, whose plan is a new root on top of its parent's plan. The parent doesn't change, so any number of DataFrames can be built on it.

```python :panel dataframes :at [-0.4 2.6 17] :width 13.5
sales   = orders.join(products, "product")
recent  = sales.where(F.year("date") == 2026)
revenue = recent.agg(F.sum("price"))
units   = recent.groupBy("product").count()
```

Clojure's collections are persistent, which works the same way. Adding to a vector returns a new vector and leaves the old one unchanged, so values can be shared freely between threads and functions. This doesn't copy the whole collection. A vector is a tree, and a change creates a new root and the few nodes that differ, which point to the old nodes for everything else.^[The trees here have two branches at each node. Clojure's have up to 32, so they stay shallow.]

```clojure :panel vectors :at [-0.4 2.6 17] :width 13.5 :scale 0
(def v1 [:a :b :c :d])
(def v2 (into v1 [:e :f]))
(def v3 (into v2 [:g :h]))
v1 ;; => [:a :b :c :d]
```

Immutability is also what makes Spark's fault tolerance work. A lost partition is recomputed from its lineage, which is correct only if the transformations are deterministic functions of their input, the kind of function Clojure encourages.

```clojure :shot
{:focus [:dataframes :threaded :plan-orders :plan-products] :text :right}
```

```clojure :scene
{:meshes [;; the plan of recent after Catalyst pushes the filter below the join, onto orders alone
          {:id :opt-filter :sign "filter" :sign-side :top :at [-0.2 27.3] :size [2.6 0.5 1.2] :color :green :scale 0}
          {:id :opt-join :label "recent" :sign "join" :sign-side :top :at [2 24.1] :size [2.6 0.5 1.2] :color :slate :scale 0}]
 :edges [{:from :opt-filter :to :plan-orders :route :straight :color :green}
         {:from :opt-join :to :opt-filter :route :straight :color :slate}
         {:from :opt-join :to :plan-products :route :straight :color :slate}
         {:from :plan-revenue :to :opt-join :route :straight :color :violet}
         {:from :plan-units :to :opt-join :route :straight :color :violet}]
 :frames [;; push the filter below the join
          {:plan-sales {:scale 0} :plan-recent {:scale 0} :opt-filter {:scale 1} :opt-join {:scale 1}}
          {}
          {}
          ;; put the plan back and swap the code
          {:plan-sales {:scale 1} :plan-recent {:scale 1} :opt-filter {:scale 0} :opt-join {:scale 0}
           :dataframes {:scale 0}}
          {:threaded {:scale 1}}
          {}
          ;; expand the macro
          {:threaded {:scale 0}}
          {:expanded {:scale 1}}
          {}
          {}
          {:expanded {:scale 0}}]
          ;; the loop returns to the start: the DataFrame code comes back
 :transition 0.6
 :pause 0.5}
```

## Programs as data

In Clojure, code is data. A form is a list that macros can inspect and rewrite before it's compiled.

```clojure :panel threaded :at [-0.4 2.6 17] :width 13.5 :scale 0
(macroexpand
  '(->> orders
        (set/join products)
        (filter recent?)
        (map :price)
        (reduce +)))
```

```clojure :panel expanded :at [-0.4 2.6 17] :width 13.5 :scale 0
;; =>
(reduce +
  (map :price
    (filter recent?
      (set/join products orders))))
```

Spark's queries are data too. A DataFrame is a tree of logical operators, and Catalyst optimizes it with rules that pattern-match on subtrees and return rewritten trees: pushing a filter below a join, folding constants, pruning unused columns. Clojure developers write the same kind of program with `clojure.walk` or Meander. Spark Connect makes the plan literal data on the wire. The client sends an unresolved plan as a Protocol Buffers message, which a Clojure client can build from ordinary maps and vectors.

```clojure :shot
{:focus [:dataframes :clj-taken :spark-taken :partitions] :text :right}
```

```clojure :scene
{:meshes [;; the partitions of orders, which an action reads one at a time
          {:id :partitions :label "partitions of orders" :label-side :front :shape :region :at [-3.35 31.5] :size [4.6 2.1] :color :blue :scale 0}
          {:id :part-1 :at [-2.9 32.15] :size [0.6 0.35 0.7] :color :blue :scale 0}
          {:id :part-2 :at [-2.18 32.15] :size [0.6 0.35 0.7] :color :blue :scale 0}
          {:id :part-3 :at [-1.46 32.15] :size [0.6 0.35 0.7] :color :blue :scale 0}
          {:id :part-4 :at [-0.74 32.15] :size [0.6 0.35 0.7] :color :blue :scale 0}
          {:id :part-5 :at [-0.02 32.15] :size [0.6 0.35 0.7] :color :blue :scale 0}
          {:id :part-6 :at [0.7 32.15] :size [0.6 0.35 0.7] :color :blue :scale 0}
          ;; an action on the rewritten plan, and the five rows each side computes for it
          {:id :take :sign "take 5" :sign-side :top :at [2 20.9] :size [2.6 0.5 1.2] :color :orange :scale 0}
          {:id :spark-taken :label "Spark rows" :shape :seq :at [6.1 20.9] :color :orange :scale 0
           :entries [{:color :orange} {:color :orange} {:color :orange} {:color :orange} {:color :orange}]}
          {:id :clj-taken :label "Clojure lazy sequence" :shape :seq :at [-4.6 20.9] :color :green :scale 0
           :entries [{:color :green} {:color :green} {:color :green} {:color :green} {:color :green}]}]
 :edges [{:from :take :to :opt-join :route :straight :color :orange}]
 :frames [;; take five rows from the plan as Catalyst rewrote it
          {:plan-sales {:scale 0} :plan-recent {:scale 0} :opt-filter {:scale 1} :opt-join {:scale 1}
           :plan-revenue {:scale 0} :plan-units {:scale 0} :take {:scale 1}
           :spark-taken {:scale 1 :hide [0 1 2 3 4]} :clj-taken {:scale 1 :hide [0 1 2 3 4]}
           :partitions {:scale 1} :part-1 {:scale 1} :part-2 {:scale 1} :part-3 {:scale 1}
           :part-4 {:scale 1} :part-5 {:scale 1} :part-6 {:scale 1}}
          {}
          ;; the first two partitions hold five recent orders, so the rest are never read
          {:part-1 {:scale 1.4} :spark-taken {:hide [3 4]} :clj-taken {:hide [3 4]}}
          {:part-2 {:scale 1.4} :spark-taken {:hide []} :clj-taken {:hide []}}
          {}
          {}
          ;; ask again: Spark reads the partitions again, and the lazy sequence keeps what it computed
          {:take {:scale 1.2} :part-1 {:scale 1} :part-2 {:scale 1} :spark-taken {:hide [0 1 2 3 4]}}
          {:take {:scale 1} :part-1 {:scale 1.4} :spark-taken {:hide [3 4]}}
          {:part-2 {:scale 1.4} :spark-taken {:hide []}}
          {}
          {}]
 :start :frames
 :transition 0.6
 :pause 0.5}
```

## Deferred work

Clojure and Spark both defer work. A lazy sequence computes elements as they're consumed, and a DataFrame computes nothing until an action asks for results.

Deferring work makes it possible to skip some of it. `(take 5 (filter recent? orders))` stops filtering soon after it finds five recent orders, and `recent.take(5)` stops reading partitions of `orders` once it has five rows. The two differ in what they keep. A lazy sequence holds on to the elements it has computed, while a DataFrame runs its plan again for each action unless it's cached.

```clojure :shot
{:focus [:clj-logo :spark-names :production-area] :text :bottom}
```

## Problems

Despite the many alignments between the design principles of both Clojure and Spark, it is relatively rare to see the two technologies used together. 

Ultimately this comes down to some technical implementation friction. Over the years many ambitious projects have attempted to engineer clever solutions. After all, both projects are JVM hosted and Clojure has robust interop constructs. Just use the Spark classes directly ... right?


```clojure :shot
{:focus [:repl :scala :driver] :text :left}
```

```clojure :scene
{:meshes [{:id :repl :label "Clojure REPL" :at [-1 62.5] :size [2.2 1 2.2] :color :blue
           :details "Functions defined here are compiled to classes held in memory by the REPL's class loader."}
          {:id :scala :label "Scala API" :at [3 62.5] :size [0.8 1.8 2.6] :color :sand
           :details "Spark's API as the Scala compiler emits it: `MODULE$`, `Seq`, `Tuple2`, implicits and per-Scala-version artifacts."}
          {:id :driver :label "Spark driver" :at [7.5 62.5] :size [2.4 1.6 2.4] :color :orange
           :details "Plans the job and serializes the functions its tasks call."}]
 :edges [{:from :repl :to :scala :color :blue}
         {:from :scala :to :driver :color :sand}]}
```

## Calling Scala from Clojure

The ideas line up, but the implementation is where friction starts. Spark is written in Scala, and calling Scala from Clojure means calling the bytecode the Scala compiler emits, which doesn't always look like the Scala source. A Scala `object` is reached through a static `MODULE$` field. Varargs parameters are Scala `Seq`s unless they're annotated for Java. Scala collections, `Option` and `Tuple2` must be converted to and from Clojure's equivalents. Implicit parameters, such as the `Encoder` a typed `Dataset` needs, must be passed explicitly, and default arguments become separate synthetic methods. Spark's artifacts are also built per Scala version (`spark-sql_2.12`, `spark-sql_2.13`), and every Scala library on the classpath must match the cluster's.

Spark softens some of this. It has a Java API for RDDs (`JavaSparkContext`, `JavaRDD` and the function interfaces in `org.apache.spark.api.java.function`), and the DataFrame API annotates most varargs methods for Java. [Flambo](https://github.com/sorenmacbeth/flambo), [Sparkling](https://github.com/gorillalabs/sparkling) and [Sparkplug](https://github.com/amperity/sparkplug) wrap the Java RDD API. [Geni](https://github.com/zero-one-group/geni) wraps the DataFrame and Column API in Clojure functions that accept keywords, strings and collections.

```clojure :tab "Clojure"
(import '(org.apache.spark.sql Column functions))

(-> df
    (.groupBy "category" (into-array String []))
    (.agg (.as (functions/count "*") "products")
          (into-array Column [])))
```

```scala :tab "Scala"
df.groupBy("category").agg(count("*").as("products"))
```

```clojure :shot
{:focus [:jar :driver] :text :right}
```

```clojure :scene
{:meshes [{:id :jar :label "AOT uberjar" :at [3 67] :size [2 0.8 2] :color :green
           :details "Classes compiled ahead of time, which is how Spark expects to receive an application's code."}]
 :edges [{:from :jar :to :driver :color :green}]}
```

## Compiled ahead of time, or as it loads

Spark is a set of compiled jars, and a Spark application is expected to be one too. `spark-submit` takes a jar and a main class, and executors load the application's classes from that jar. Clojure libraries ship as source and are compiled as they load, and a namespace defined at the REPL exists only as classes in memory.

To give Spark the classes it expects, Clojure projects compile ahead of time (AOT), which has costs of its own. AOT compilation also compiles every namespace the compiled one loads, libraries included, so your jar carries copies of their classes that can shadow other versions on the classpath. Classes compiled ahead of time can also go stale next to source reloaded at the REPL, at which point protocols and records defined in both no longer match. Flambo and Sparkling require AOT. Flambo's README says to AOT-compile every namespace that requires its API, and both libraries need their Kryo registration namespaces compiled ahead of time.

```clojure :shot
{:focus [:driver :ex1 :ex2 :ex3 :missing-class] :text :left}
```

```clojure :scene
{:meshes [{:id :ex1 :label "Executor" :at [12.5 59.5] :size [1.4 0.8 1.4] :color :violet
           :details "Loads classes from the application's jars. It can't see classes defined at the REPL."}
          {:id :ex2 :label "Executor" :at [12.5 62.5] :size [1.4 0.8 1.4] :color :violet
           :details "Loads classes from the application's jars. It can't see classes defined at the REPL."}
          {:id :ex3 :label "Executor" :at [12.5 65.5] :size [1.4 0.8 1.4] :color :violet
           :details "Loads classes from the application's jars. It can't see classes defined at the REPL."}]
 :edges [{:from :driver :to :ex1 :color :red}
         {:from :driver :to :ex2 :color :red}
         {:from :driver :to :ex3 :color :red}]}
```

## Code defined at the REPL never reaches the executors

When a transformation takes a function, such as `map` on an RDD or a user-defined function (UDF) on a DataFrame, Spark serializes the function object on the driver and deserializes it on every executor. Deserializing an object needs its class. Clojure compiles each `fn` to a JVM class, but a function defined at the REPL is a class held by the REPL's dynamic class loader in the driver's memory. Executors can't find it, and the job fails.

```text :panel missing-class :at [11 3.4 56] :width 8
Job aborted due to stage failure: Task 0 in stage 3.0 failed 4 times
...
Caused by: java.lang.ClassNotFoundException: user$eval2041$reify__2042
    at java.net.URLClassLoader.findClass(URLClassLoader.java:445)
    at org.apache.spark.util.Utils$.classForName(Utils.scala:239)
```

The class isn't all a Clojure function needs. Its body refers to vars such as `#'my.app/grade`, which are bound only after their namespace has loaded on the executor. A function class compiled ahead of time can load without its namespace, and then fails with "Attempting to call unbound fn".

Spark has solved the first half of this for Scala. `spark-shell` writes the classes it compiles for each line to a directory that executors load classes from, and Spark Connect's Scala client uploads REPL class files to the server as session artifacts.

```clojure :shot
{:focus [:repl :driver :ex1 :ex2 :ex3] :text :right}
```

## How Clojure projects have handled it

- **[Flambo](https://github.com/sorenmacbeth/flambo)** and **[Sparkling](https://github.com/gorillalabs/sparkling)** require AOT compilation and an uberjar. Both provide macros for defining serializable functions and use Kryo to serialize Clojure data. Flambo's last release targets Spark 2.
- **[Powderkeg](https://github.com/HCADatalab/powderkeg)** offered a REPL against a real cluster with no AOT step, and treated the cluster as a place to run transducers. It supports Spark 1.5 to 2.1.
- **[Sparkplug](https://github.com/amperity/sparkplug)** serializes each function together with the namespaces it depends on, found by reflecting on the function object. On the executor it requires those namespaces before calling the function, under a lock, because `require` isn't thread-safe.
- **[Geni](https://github.com/zero-one-group/geni)** steers you toward Column expressions, which are part of the plan and ship no code. For Clojure UDFs over Spark Connect, it uploads Clojure's and Geni's jars and the source of the namespaces a function uses. Functions defined at the REPL work after an option that writes compiled classes to disk for upload.

```clojure :shot
{:focus [:repl :jar :driver] :text :left}
```

## Other friction

- **Dependency conflicts.** Spark puts its own dependencies (Jackson, Guava, Netty, Protocol Buffers and a specific Scala) on the classpath of every driver and executor. A Clojure library that needs a different version fails at runtime, and the fixes are marking Spark as provided, shading, or Spark's experimental "user classpath first" settings.
- **Converting data at every boundary.** Spark's `Row` is positional and its column names are strings, while Clojure code expects maps with keyword keys. Collecting results, building DataFrames from Clojure data and passing arguments to UDFs all need a conversion. Clojure's persistent collections in RDDs need Kryo registration, which is why Flambo and Sparkling ship registrators.
- **An ecosystem built for other languages.** Spark's documentation, examples, notebooks and managed platforms assume Python, Scala, SQL or R. Clojure developers translate as they go.

```clojure :shot
{:focus [:repl :connect :driver] :text :right}
```

```clojure :scene
{:meshes [{:id :connect :label "Spark Connect" :at [3 58] :size [2 0.8 2] :color :slate
           :details "Plans go over gRPC as Protocol Buffers and results come back as Arrow batches. The client needs no Spark runtime."}]
 :edges [{:from :repl :to :connect :color :blue :lane -0.45}
         {:from :connect :to :driver :color :slate :lane -0.45}]}
```

## Spark Connect changes the problem

Spark Connect, added in Spark 3.4, moves most of these problems out of the client. A Connect client builds an unresolved plan, sends it to a Spark Connect server over gRPC, and receives results as Apache Arrow batches. The client needs only the protocol, not Spark's runtime, so Scala interop and Spark's dependencies stay on the server. Queries written with Spark's built-in functions ship no code at all. Shipping code defined at runtime remains a problem for UDFs, but it becomes uploading artifacts to a session rather than getting classes onto every executor's classpath.

```clojure :shot
{:focus [] :text :bottom}
```

## Where this leaves us

Clojure and Spark agree on how data work should look: open data, generic functions, declarative pipelines and a live session. The friction comes from how Spark is packaged and how it ships code, and each Clojure project above has paid for it in a different place. Spark Connect makes most of that friction avoidable. Later posts follow Clark, a Clojure client for Spark Connect, through each of these problems.
