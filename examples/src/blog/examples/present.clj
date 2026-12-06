(ns blog.examples.present
  "Turns evaluated values into plain data for outputs.edn. Each result is a
  map with a :kind that src/blog/output.clj renders:

    {:kind :nil}
    {:kind :var       :text \"#'user/df\"}            hidden in posts
    {:kind :string    :text \"…\"}                   Spark text is recognised at build time
    {:kind :dataframe :columns [\"id\" {:name \"n\" :type \"bigint\"}] :rows [[…]] :raw \"…\" :total 1000}
    {:kind :schema    :fields [{:name :type :nullable :fields}]}
    {:kind :plan      :text \"== Physical Plan == …\"}
    {:kind :value     :text \"pretty-printed value\"}

  To render Clark's own types richly, add a `present` method for each class."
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
