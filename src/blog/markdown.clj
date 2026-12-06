(ns blog.markdown
  "Markdown → Hiccup with nextjournal/markdown, plus the blog's code-fence
  conventions:

    ```clojure              static, highlighted, never executed
    ```clojure :run         executed by `bb examples`; output read from outputs.edn
    ```clojure :run :steps  same, revealed one top-level form at a time
    ```clojure :tab \"Clark\" consecutive :tab blocks become one tabbed group
    ```output               hand-written output for the block just above
    ```output :edn          …as an EDN value map, e.g. {:kind :dataframe …}
    ```component            an EDN call like [:diagram/spark-connect-flow {:trigger :scroll}]

  Rendering is driven by `*env*`, bound by the build to
    {:doc doc :outputs {key result} :warn! (fn [msg]) :components {kw fn}}"
  (:require [blog.code :as code]
            [blog.highlight :as hl]
            [blog.output :as out]
            [blog.ui :as ui]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [hiccup2.core :as h]
            [nextjournal.markdown :as md]))

(def ^:dynamic *env* {})

(defn- warn! [msg]
  (if-let [f (:warn! *env*)] (f msg) (println "WARN" msg)))

(defn- node-text [node]
  (str/join (map :text (filter #(= :text (:type %)) (tree-seq :content :content node)))))

(defn- code-node? [node] (= :code (:type node)))

(defn- code-source [node]
  (str/replace (node-text node) #"\n$" ""))

;; ---------------------------------------------------------------------------
;; extracting runnable blocks (used by bb examples)

(defn parse [markdown] (md/parse markdown))

(defn runnable-blocks
  "All `:run` blocks of a parsed document, in order, as
  {:key … :code … :forms […] :opts {…}}. Keys are content hashes (see
  blog.code/block-keys)."
  [ast]
  (let [blocks (->> (tree-seq :content :content ast)
                    (filter code-node?)
                    (map (fn [node] (merge (code/parse-info (:info node)) {:code (code-source node)})))
                    (filter #(get-in % [:opts :run])))
        ks (code/block-keys (map :code blocks))]
    (mapv (fn [b k]
            (assoc b :key k
                   :forms (or (code/split-forms (:code b)) [(:code b)])))
          blocks ks)))

;; ---------------------------------------------------------------------------
;; pre-processing top-level nodes: attach outputs, group tabs

(defn- annotate-code
  "Adds parsed info, source and (for :run blocks) the output key to every code
  node. Keys are assigned in document order, the same order
  `runnable-blocks` uses, so the renderer and `bb examples` agree."
  [nodes]
  (let [run-sources (->> (tree-seq :content :content {:content nodes})
                         (filter #(and (code-node? %) (get-in (code/parse-info (:info %)) [:opts :run])))
                         (map code-source))
        ks      (code/block-keys run-sources)
        counter (atom -1)]
    (walk/prewalk
     (fn [node]
       (if (and (map? node) (code-node? node))
         (let [info (code/parse-info (:info node))]
           (cond-> (assoc node ::info info ::source (code-source node))
             (get-in info [:opts :run]) (assoc ::key (nth ks (swap! counter inc)))))
         node))
     nodes)))

(defn- attach-outputs [nodes]
  (reduce (fn [acc node]
            (let [prev (peek acc)]
              (if (and (code-node? node) (= "output" (get-in node [::info :lang])))
                (if (and prev (code-node? prev) (not= "output" (get-in prev [::info :lang])))
                  (conj (pop acc) (assoc prev ::manual-output
                                         {:text (::source node)
                                          :edn? (boolean (get-in node [::info :opts :edn]))}))
                  (do (warn! "An ```output block has no code block directly above it; showing it on its own.")
                      (conj acc node)))
                (conj acc node))))
          [] nodes))

(defn- group-tabs [nodes]
  (reduce (fn [acc node]
            (let [prev (peek acc)
                  tab? (and (code-node? node) (get-in node [::info :opts :tab]))]
              (cond
                (and tab? (= ::tabs (:type prev))) (conj (pop acc) (update prev :items conj node))
                tab?  (conj acc {:type ::tabs :items [node]})
                :else (conj acc node))))
          [] nodes))

(defn preprocess [ast]
  (update ast :content (comp group-tabs attach-outputs annotate-code)))

;; ---------------------------------------------------------------------------
;; rendering code blocks

(defn- code-pre [lang src]
  [:pre {:class "c-code__pre"}
   [:code {:class (str "language-" (or (hl/canonical-lang lang) "text"))}
    (hl/highlight lang src)]])

(defn- missing-output [k]
  (warn! (str "No captured output for a :run block (key " k "). Run: bb examples "
              (get-in *env* [:doc :slug])))
  [:div {:class "c-output c-output--missing not-prose"}
   "Output not captured yet. Run "
   [:code (str "bb examples " (get-in *env* [:doc :slug]))] "."])

(defn- block-output
  "Rendered output for a code node (captured, hand-written, or a warning)."
  [node]
  (let [{:keys [opts]} (::info node)
        captured (when (:run opts) (get (:outputs *env*) (::key node)))
        manual   (::manual-output node)]
    (cond
      captured (out/panel (out/render-captured captured) {:source :captured})
      manual   (out/panel (out/render-manual (:text manual) (:edn? manual)) {:source :manual})
      (:run opts) (missing-output (::key node)))))

(defn- code-header [lang opts]
  (let [badges (cond-> []
                 (:run opts)   (conj [:span {:class "c-code__badge c-code__badge--run" :title "Output captured by running this code"} "evaluated"])
                 (:steps opts) (conj [:span {:class "c-code__badge"} "step through"]))]
    (when (or lang (seq badges) (:title opts))
      [:div {:class "c-code__header"}
       [:span {:class "c-code__lang"} (or (:title opts) lang)]
       (when (seq badges) [:span {:class "c-code__badges"} (seq badges)])])))

(defn- stepped-block [node]
  (let [{:keys [lang opts]} (::info node)
        src      (::source node)
        steps    (code/split-steps lang src)
        captured (when (:run opts) (get (:outputs *env*) (::key node)))
        forms    (:forms captured)
        aligned? (= (count forms) (count steps))
        manual   (::manual-output node)]
    (when (and captured (not aligned?))
      (warn! (str "Captured output has " (count forms) " forms but the block has "
                  (count steps) " steps; re-run bb examples.")))
    [:div {:class "c-code c-code--steps not-prose"}
     (code-header lang opts)
     (ui/stepper
      (for [[i step] (map-indexed vector steps)]
        {:code (code-pre lang step)
         :output (cond
                   aligned? (out/panel (out/render-form (nth forms i)) {:source :captured})
                   (and manual (= i (dec (count steps))))
                   (out/panel (out/render-manual (:text manual) (:edn? manual)) {:source :manual}))}))
     (when (and (:run opts) (not captured)) (missing-output (::key node)))]))

(defn render-code-node [node]
  (let [{:keys [lang opts]} (or (::info node) (code/parse-info (:info node)))
        src (or (::source node) (code-source node))]
    (cond
      ;; `:panel id` marks a block that a scene post shows on a panel in its 3D
      ;; scene (see blog.scene). Anywhere else it renders inline as usual.
      (:panel opts)
      [:div {:class "c-scene-panel" :data-panel (name (:panel opts))}
       (render-code-node (-> node
                             (assoc ::info {:lang lang :opts (dissoc opts :panel)})
                             (assoc ::source src)))]

      (= "component" lang) (let [form (try (edn/read-string src)
                                           (catch Exception e
                                             (warn! (str "Bad component EDN: " (ex-message e))) nil))
                                 f (get (:components *env*) (first form))]
                             (if f
                               (f (or (second form) {}))
                               (do (warn! (str "Unknown component " (pr-str (first form))))
                                   [:div {:class "c-output__error"} "Unknown component " (pr-str (first form))])))
      (= "output" lang)    (out/panel (out/render-manual src (:edn opts)) {:source :manual})
      (:steps opts)        (stepped-block node)
      :else
      [:div {:class "c-code not-prose"}
       (code-header lang opts)
       (code-pre lang src)
       (block-output node)])))

(defn- render-tabs [{:keys [items]}]
  (ui/tabs (for [node items]
             {:label   (str (get-in node [::info :opts :tab]))
              :content (render-code-node (assoc-in node [::info :opts :tab] nil))})))

;; ---------------------------------------------------------------------------
;; headings with anchors, raw HTML

(defn slugify [s]
  (-> (str/lower-case s)
      (str/replace #"[^\p{L}\p{N}\s-]" "")
      str/trim
      (str/replace #"\s+" "-")))

(defn- heading [ctx node]
  (let [level (:heading-level node)
        id    (or (get-in node [:attrs :id]) (slugify (node-text node)))]
    (md/into-hiccup
     [(keyword (str "h" level)) {:id id}
      [:a {:class "c-anchor" :href (str "#" id) :aria-hidden "true"} "#"]]
     ctx node)))

(defn- unfragment
  "nextjournal/markdown emits [:<> …] fragments (a Reagent idiom). Hiccup
  doesn't know them, so splice their children into the parent."
  [hiccup]
  (walk/postwalk
   (fn [x]
     (if (and (vector? x) (= :<> (first x)) (not (map-entry? x)))
       (seq (rest x))
       x))
   hiccup))

(def renderers
  (assoc md/default-hiccup-renderers
         :code        (fn [_ node] (render-code-node node))
         ::tabs       (fn [_ node] (render-tabs node))
         :heading     heading
         :html-block  (fn [_ node] (h/raw (node-text node)))
         :html-inline (fn [_ node] (h/raw (node-text node)))
         :doc         (fn [ctx node] (md/into-hiccup [:div {:class "md"}] ctx node))))

(defn ->hiccup
  "Renders a parsed (and pre-processed) document node to Hiccup."
  [node]
  (unfragment (md/->hiccup renderers node)))

(defn render
  "Markdown string → Hiccup, with the code-fence conventions applied."
  [markdown]
  (->hiccup (preprocess (parse markdown))))
