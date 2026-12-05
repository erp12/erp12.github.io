(ns blog.examples.present
  "Turns evaluated values into plain data for outputs.edn.

  Each result is a map with a :kind the site knows how to render
  (src/blog/output.clj):

    {:kind :nil}
    {:kind :var       :text \"#'user/df\"}            hidden in posts
    {:kind :string    :text \"…\"}                   Spark text (show/printSchema/explain) is detected at build time
    {:kind :dataframe :columns [\"id\" {:name \"n\" :type \"bigint\"}] :rows [[…]] :raw \"…\" :total 1000}
    {:kind :schema    :fields [{:name :type :nullable :fields}]}
    {:kind :plan      :text \"== Physical Plan == …\"}
    {:kind :value     :text \"pretty-printed value\"}

  Adding Clark types: `present` dispatches on class, so add a defmethod for
  Clark's DataFrame, schema or plan type below. The method bodies are the only
  place this project depends on Clark's API. For example:

    (defmethod present clark.core.DataFrame [df]
      (let [rows (clark/collect (clark/limit df 20))]
        {:kind :dataframe :columns (clark/columns df) :rows (mapv vals rows)
         :raw (with-out-str (clark/show df))}))"
  (:require [clojure.pprint :as pp]
            [clojure.string :as str]))

(def max-rows 50)

(defmulti present
  "Value → plain data with a :kind. See the namespace docstring."
  class)

(defmethod present nil [_] {:kind :nil})

(defmethod present clojure.lang.Var [v] {:kind :var :text (pr-str v)})

(defmethod present String [s] {:kind :string :text s})

(defn- rows-of-maps
  "A non-empty sequential collection of maps → a dataframe-style table."
  [coll]
  (let [head (take (inc max-rows) coll)]
    (when (and (seq head) (every? map? head))
      (let [shown (take max-rows head)
            cols  (vec (distinct (mapcat keys shown)))]
        (cond-> {:kind    :dataframe
                 :columns (mapv #(if (keyword? %) (name %) (str %)) cols)
                 :rows    (mapv (fn [m] (mapv #(let [v (get m %)]
                                                 (if (or (nil? v) (number? v) (string? v) (boolean? v))
                                                   v
                                                   (pr-str v)))
                                              cols))
                                shown)
                 :raw     (with-out-str (pp/print-table cols shown))}
          (> (count head) max-rows) (assoc :note (str "first " max-rows " rows")))))))

(defmethod present :default [v]
  (or (when (and (sequential? v) (not (string? v))) (rows-of-maps v))
      {:kind :value
       :text (binding [*print-length* 50 *print-level* 8 *print-namespace-maps* false]
               (str/trimr (with-out-str (pp/pprint v))))}))
