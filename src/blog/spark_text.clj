(ns blog.spark-text
  "Recognizes Spark's text formats in captured stdout or hand-written output,
  so they can be rendered as HTML instead of monospace dumps:

    +---+-----+        root                      == Physical Plan ==
    | id| name|         |-- id: long (nullable…   *(1) Project [id#0L]
    +---+-----+         |-- name: string …        +- *(1) Range (0, 3, …)

  `segments` splits text into a vector of
    {:kind :text      :text …}
    {:kind :dataframe :columns […] :rows [[…]] :raw … :note …}
    {:kind :schema    :fields [{:name :type :nullable :fields […]}] :raw …}
    {:kind :plan      :text …}"
  (:require [clojure.string :as str]))

(def ^:private border-re #"^\+[-+]+\+\s*$")
(def ^:private row-re #"^\|.*\|\s*$")
(def ^:private showing-re #"^only showing top \d+ rows?\s*$")
;; Matches struct fields, array elements and map keys/values:
;;  |-- name: string (nullable = true)
;;  |    |-- element: long (containsNull = false)
;;  |    |-- key: string
(def ^:private schema-field-re
  #"^((?: \|   ?)*) \|-- ([^:]+): (.+?)(?: \((?:nullable|containsNull|valueContainsNull) = (true|false)\))?\s*$")
(def ^:private plan-header-re #"^== .+ ==\s*$")

(defn- split-row [line]
  (let [inner (subs line 1 (dec (count (str/trimr line))))]
    (mapv str/trim (str/split inner #"\|" -1))))

(defn- parse-table [lines]
  (let [rows (->> lines (filter #(re-matches row-re %)) (map split-row))]
    {:kind    :dataframe
     :columns (vec (first rows))
     :rows    (vec (rest rows))
     :raw     (str/join "\n" lines)}))

(defn- depth [prefix]
  (count (re-seq #"\|" prefix)))

(defn- parse-schema
  "Builds a nested field tree from `root` + ` |-- name: type (nullable = …)`
  lines."
  [lines]
  (let [fields (keep (fn [line]
                       (when-let [[_ prefix nm type nullable] (re-matches schema-field-re line)]
                         {:depth (depth prefix) :name nm :type type
                          :nullable (not= "false" nullable)}))
                     (rest lines))
        build (fn build [fs d]
                ;; consume fields at depth d, attaching deeper ones as children
                (loop [fs fs, acc []]
                  (let [[f & more] fs]
                    (cond
                      (nil? f) [acc nil]
                      (< (:depth f) d) [acc fs]
                      (> (:depth f) d) (let [[children remaining] (build fs (:depth f))
                                             parent (peek acc)]
                                         (recur remaining
                                                (if parent
                                                  (conj (pop acc) (assoc parent :fields children))
                                                  (into acc children))))
                      :else (recur more (conj acc (dissoc f :depth)))))))]
    {:kind   :schema
     :fields (first (build fields 0))
     :raw    (str/join "\n" lines)}))

(defn segments
  "Splits `text` into recognized Spark outputs and plain text."
  [text]
  (let [lines (str/split-lines (or text ""))
        flush (fn [acc buf]
                (if (seq buf)
                  (conj acc {:kind :text :text (str/join "\n" buf)})
                  acc))]
    (loop [lines lines, buf [], acc []]
      (if-not (seq lines)
        (flush acc buf)
        (let [[line & more] lines]
          (cond
            ;; show() table: border, rows, border, …, optional "only showing" note
            (and (re-matches border-re line) (some-> (first more) (->> (re-matches row-re))))
            (let [[tbl rest-lines] (split-with #(or (re-matches border-re %) (re-matches row-re %)) lines)
                  [note rest-lines] (if (some->> (first rest-lines) (re-matches showing-re))
                                      [(str/trim (first rest-lines)) (rest rest-lines)]
                                      [nil rest-lines])]
              (recur rest-lines []
                     (conj (flush acc buf) (cond-> (parse-table tbl) note (assoc :note note)))))

            ;; printSchema()
            (and (= "root" (str/trim line)) (some-> (first more) (str/starts-with? " |--")))
            (let [[body rest-lines] (split-with #(str/starts-with? % " |") more)]
              (recur rest-lines [] (conj (flush acc buf) (parse-schema (cons line body)))))

            ;; explain(): everything from the first == Section == to the end
            (re-matches plan-header-re line)
            (recur nil [] (conj (flush acc buf) {:kind :plan :text (str/join "\n" lines)}))

            :else (recur more (conj buf line) acc)))))))

(defn plan-lines
  "Splits a plan into [{:kind :header :text} | {:kind :node :tree :op :rest}]
  so operators can be styled. `:tree` is the indentation/branch prefix."
  [text]
  (for [line (str/split-lines text)]
    (if (re-matches plan-header-re line)
      {:kind :header :text (str/replace line #"^==\s*|\s*==\s*$" "")}
      (if-let [[_ tree op rest] (re-matches #"^([\s:|+\-*()\d]*?)([A-Z][A-Za-z]+)(.*)$" line)]
        {:kind :node :tree tree :op op :rest rest}
        {:kind :node :tree "" :op nil :rest line}))))
