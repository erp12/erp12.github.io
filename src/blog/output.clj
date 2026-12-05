(ns blog.output
  "Rendering example outputs.

  A captured block (see examples/src/blog/examples/runner.clj) looks like

    {:forms [{:code  \"(c/show df)\"
              :out   \"+---+…\"          ; stdout, may be empty
              :value {:kind :nil}      ; see `render-value`
              :error {:class … :message …}}]}

  Hand-written outputs (an ```output fence) are just text, or an EDN value
  map with ```output :edn. Text is scanned for Spark show() tables,
  printSchema() trees and explain() plans, each rendered as HTML."
  (:require [blog.highlight :as hl]
            [blog.spark-text :as spark]
            [blog.ui :as ui]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(defn- cell [v]
  (cond
    (nil? v)    [:span {:class "c-table__null"} "null"]
    (= "null" v) [:span {:class "c-table__null"} "null"]
    :else       (str v)))

(defn- numeric? [v]
  (or (number? v)
      (and (string? v) (re-matches #"-?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?" v))))

(defn table
  "HTML table for a dataframe-ish value. Columns are strings or
  {:name … :type …} maps; numeric columns are right-aligned."
  [{:keys [columns rows note total]}]
  (let [cols    (mapv #(if (map? %) % {:name (str %)}) columns)
        numeric (set (for [[i _] (map-indexed vector cols)
                           :when (and (seq rows)
                                      (every? #(let [v (nth % i nil)] (or (nil? v) (= "null" v) (numeric? v))) rows))]
                       i))]
    [:div {:class "c-table"}
     [:div {:class "c-table__scroll"}
      [:table
       [:thead
        [:tr (for [{:keys [name type]} cols]
               [:th [:span {:class "c-table__col"} name]
                (when type [:span {:class "c-table__type"} type])])]]
       [:tbody
        (for [row rows]
          [:tr (for [[i v] (map-indexed vector row)]
                 [:td (when (numeric i) {:class "is-num"}) (cell v)])])]]]
     (when (or note total)
       [:div {:class "c-table__note"}
        (or note (str (count rows) " of " total " rows"))])]))

(defn- schema-fields [fields]
  [:ul {:class "c-schema__fields"}
   (for [{:keys [name type nullable fields]} fields]
     [:li
      [:span {:class "c-schema__name"} name]
      [:span {:class "c-schema__type"} type]
      (when-not nullable [:span {:class "c-schema__req" :title "not nullable"} "not null"])
      (when (seq fields) (schema-fields fields))])])

(defn schema [{:keys [fields]}]
  [:div {:class "c-schema"}
   [:div {:class "c-schema__root"} "root"]
   (schema-fields fields)])

(defn plan [{:keys [text]}]
  [:div {:class "c-plan"}
   (for [{:keys [kind] :as line} (spark/plan-lines text)]
     (if (= kind :header)
       [:div {:class "c-plan__header"} (:text line)]
       [:div {:class "c-plan__line"}
        [:span {:class "c-plan__tree"} (:tree line)]
        (when (:op line) [:span {:class "c-plan__op"} (:op line)])
        [:span {:class "c-plan__args"} (:rest line)]]))])

(defn- labelled [label body]
  [:div {:class "c-output__item"}
   (when label [:div {:class "c-output__label"} label])
   body])

(defn- render-segment [{:keys [kind] :as seg}]
  (case kind
    :text      [:pre {:class "c-output__text"} (:text seg)]
    :dataframe (ui/raw-table-toggle {:label "DataFrame" :table (table seg) :raw (:raw seg)})
    :schema    (labelled "Schema" (schema seg))
    :plan      (labelled "Plan" (plan seg))))

(defn render-text
  "Text output, with any Spark tables, schemas and plans rendered as HTML."
  [text]
  (when-not (str/blank? text)
    (map render-segment (spark/segments text))))

(defn render-value
  "One evaluated value. Kinds come from the runner's `present` multimethod."
  [{:keys [kind] :as v}]
  (case kind
    (:nil :var) nil
    :string    (let [segs (spark/segments (:text v))]
                 (if (every? #(= :text (:kind %)) segs)
                   (labelled "⇒" [:pre {:class "c-output__value"} (hl/highlight "clojure" (pr-str (:text v)))])
                   (map render-segment segs)))
    :dataframe (ui/raw-table-toggle {:label "DataFrame"
                                     :table (table v)
                                     :raw   (or (:raw v) (pr-str (:rows v)))})
    :schema    (labelled "Schema" (schema v))
    :plan      (labelled "Plan" (plan v))
    :html      (:hiccup v)
    ;; :value and anything unknown: pretty-printed Clojure
    (labelled "⇒" [:pre {:class "c-output__value"} (hl/highlight "clojure" (str/trimr (or (:text v) (pr-str v))))])))

(defn render-error [{:keys [class message]}]
  [:div {:class "c-output__error"}
   [:span {:class "c-output__error-class"} class]
   [:span message]])

(defn render-form
  "Output of a single evaluated form: stdout, then the value or error."
  [{:keys [out value error]}]
  (let [parts (concat (render-text out)
                      (when error [(render-error error)])
                      (when value [(render-value value)]))]
    (when (seq (remove nil? parts)) parts)))

(defn render-captured
  "Output for a whole block: every form's stdout and errors, and the value of
  the last form (earlier values are usually defs)."
  [{:keys [forms]}]
  (let [n (count forms)
        parts (concat
               (mapcat (fn [i {:keys [out error value]}]
                         (concat (render-text out)
                                 (when error [(render-error error)])
                                 (when (and value (= i (dec n))) [(render-value value)])))
                       (range) forms))]
    (when (seq (remove nil? parts)) parts)))

(defn render-manual
  "A hand-written ```output block. `edn?` means `text` is an EDN value map
  ({:kind :dataframe :columns … :rows …}); otherwise it is plain text."
  [text edn?]
  (if edn?
    (render-value (edn/read-string text))
    (render-text text)))

(defn panel
  "Wraps rendered output under a code block. `source` is :captured or
  :manual, shown as a small label so readers know what they're looking at."
  [content {:keys [source]}]
  (when (seq (remove nil? content))
    [:div {:class "c-output not-prose" :data-source (name source)}
     content]))
