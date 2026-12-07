(ns blog.markdown
  "Markdown to Hiccup, with the blog's code-fence conventions (see the README)
  and the split of a post into sections at its `clojure :shot` fences."
  (:require [blog.code :as code]
            [blog.highlight :as hl]
            [blog.output :as out]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [hiccup2.core :as h]
            [nextjournal.markdown :as md]))

(def ^:dynamic *env*
  "Bound by the build for each post: {:post post :outputs {key result} :warn! f}."
  {})

(defn warn!
  "Reports a problem with the post being built, without failing the build."
  [msg]
  (if-let [f (:warn! *env*)] (f msg) (println "WARN" msg)))

(defn- node-text [node]
  (str/join (map :text (filter #(= :text (:type %)) (tree-seq :content :content node)))))

(defn- code-node? [node] (= :code (:type node)))

;; ---------------------------------------------------------------------------
;; pre-processing: annotate code blocks, attach hand-written outputs, group tabs

(defn- annotate-code
  "Adds the parsed fence info and source to every code node, and to each
  `:run` block the key its captured output is stored under."
  [ast]
  (let [info   #(code/parse-info (:info %))
        source #(str/replace (node-text %) #"\n$" "")
        run?   #(get-in (info %) [:opts :run])
        ;; prewalk visits nodes in the same order as tree-seq
        ks     (->> (tree-seq :content :content ast)
                    (filter #(and (code-node? %) (run? %)))
                    (map source)
                    code/block-keys
                    atom)
        next-key! #(let [k (first @ks)] (swap! ks rest) k)]
    (walk/prewalk
     (fn [node]
       (if (and (map? node) (code-node? node))
         (cond-> (assoc node ::info (info node) ::source (source node))
           (run? node) (assoc ::key (next-key!)))
         node))
     ast)))

(defn runnable-blocks
  "The `:run` blocks of `markdown`, in order, as {:key :code :forms :opts}."
  [markdown]
  (for [node (tree-seq :content :content (annotate-code (md/parse markdown)))
        :when (and (map? node) (::key node))]
    {:key   (::key node)
     :code  (::source node)
     :opts  (get-in node [::info :opts])
     :forms (or (code/split-forms (::source node)) [(::source node)])}))

(defn- output-fence? [node]
  (and (code-node? node) (= "output" (get-in node [::info :lang]))))

(defn- attach-outputs
  "Moves each ```output block onto the code block directly above it."
  [nodes]
  (reduce (fn [acc node]
            (let [prev (peek acc)]
              (cond
                (not (output-fence? node)) (conj acc node)
                (and (code-node? prev) (not (output-fence? prev)))
                (conj (pop acc) (assoc prev ::manual-output node))
                :else (do (warn! "An ```output block has no code block directly above it; showing it on its own.")
                          (conj acc node)))))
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

(defn- preprocess [markdown]
  (-> (annotate-code (md/parse markdown))
      (update :content (comp group-tabs attach-outputs))))

;; ---------------------------------------------------------------------------
;; code blocks

(defn- code-pre [lang src]
  [:pre {:class "c-code__pre"}
   [:code {:class (str "language-" (or (hl/canonical-lang lang) "text"))}
    (hl/highlight lang src)]])

(defn- manual-output [node]
  (out/panel (out/render-manual (::source node) (get-in node [::info :opts :edn])) :manual))

(defn- block-output [node]
  (let [slug     (get-in *env* [:post :slug])
        captured (get (:outputs *env*) (::key node))]
    (cond
      captured (out/panel (out/render-captured captured) :captured)
      (::manual-output node) (manual-output (::manual-output node))
      (::key node)
      (do (warn! (str "No captured output for a :run block (key " (::key node) "). Run: bb examples " slug))
          [:div {:class "c-output c-output--missing not-prose"}
           "Output not captured yet. Run " [:code (str "bb examples " slug)] "."]))))

(defn- code-block [node]
  (let [{:keys [lang opts]} (::info node)
        src (::source node)]
    (cond
      (= "output" lang) (manual-output node)
      (:shot opts)  (do (warn! "A ```clojure :shot fence only works at the top level of a post, not inside a list or quote.") nil)
      (:scene opts) (do (warn! "A ```clojure :scene fence only works at the top level of a post, not inside a list or quote.") nil)
      :else
      [:div {:class "c-code not-prose"}
       [:div {:class "c-code__header"}
        [:span {:class "c-code__lang"} (or (:title opts) lang)]
        (when (:run opts)
          [:span {:class "c-code__badge c-code__badge--run" :title "Output captured by running this code"} "evaluated"])]
       (code-pre lang src)
       (block-output node)])))

(defn- render-code-node
  "A code block, or for `:panel id` the same block wrapped so the post page
  can move it into the scene."
  [node]
  (if-let [panel (get-in node [::info :opts :panel])]
    [:div {:class "c-scene-panel" :data-panel (name panel)} (code-block node)]
    (code-block node)))

(defn- render-tabs
  "Consecutive `:tab \"Label\"` blocks as one tabbed group. Without JavaScript
  every block shows, one after another."
  [{:keys [items]}]
  [:div {:class "c-tabs not-prose"}
   [:div {:class "c-tabs__bar" :role "tablist" :hidden true}
    (for [node items]
      [:button {:type "button" :role "tab" :class "c-tabs__tab"} (str (get-in node [::info :opts :tab]))])]
   (for [node items]
     [:div {:class "c-tabs__panel" :role "tabpanel"} (render-code-node node)])])

;; ---------------------------------------------------------------------------
;; footnotes: numbered through the whole post, shown at the end of each section
;; that cites them, so a section has its notes when it's presented on its own

(defn- footnote-ref? [node] (= :footnote-ref (:type node)))

(defn- check-footnotes
  "Warns about citations in the parsed document that have no footnote to show."
  [{:keys [content footnotes]}]
  (let [nodes     (tree-seq #(not (#{:code :monospace} (:type %))) :content {:content content})
        defined   (set (map :ref footnotes))
        undefined (concat (mapcat #(map second (re-seq #"\[\^([^\]\s]+)\]" (:text % ""))) nodes)
                          (keep #(when (and (footnote-ref? %) (not (defined (:ref %)))) (:label %)) nodes))]
    (doseq [label (distinct undefined)]
      (warn! (str "[^" label "] has no footnote. Define it on a line of its own: `[^" label "]: …`")))
    (when (some footnote-ref? (tree-seq :content :content {:content footnotes}))
      (warn! "A footnote cites another footnote, which isn't supported."))))

(defn- add-footnotes
  "Ends the `nodes` of section number `section` with the footnotes they cite.
  `footnotes` maps each citation's :ref to its footnote."
  [section footnotes nodes]
  (let [id    #(str (inc section) "-" (inc %))
        cited (volatile! (sorted-set))
        nodes (walk/prewalk
               (fn [node]
                 (if (and (map? node) (footnote-ref? node))
                   (let [ref    (:ref node)
                         first? (not (contains? @cited ref))]
                     (vswap! cited conj ref)
                     (assoc node ::id (id ref) ::first? first?))
                   node))
               nodes)
        notes (for [ref @cited :when (footnotes ref)]
                (assoc (footnotes ref) ::id (id ref)))]
    (cond-> nodes
      (seq notes) (conj {:type ::footnotes :content (vec notes)}))))

(defn- render-footnote-ref
  "The number that links to a footnote. Only the first one in a section for
  each footnote has an id, which the footnote links back to."
  [_ {::keys [id first?] :keys [ref]}]
  [:sup {:class "c-footnote-ref"}
   [:a {:href (str "#note-" id) :id (when first? (str "cite-" id)) :role "doc-noteref"} (inc ref)]])

(defn- render-footnote [ctx {::keys [id] :keys [ref] :as node}]
  (conj (md/into-hiccup [:li {:id (str "note-" id) :value (inc ref)}] ctx node)
        " "
        ;; U+FE0E keeps the arrow from being drawn as an emoji
        [:a {:class "c-footnotes__back" :href (str "#cite-" id) :role "doc-backlink" :aria-label "Back to the text"}
         "↩\uFE0E"]))

(defn- render-footnotes [ctx node]
  [:aside {:class "c-footnotes" :aria-label "Footnotes"} (md/into-hiccup [:ol] ctx node)])

;; ---------------------------------------------------------------------------
;; headings, raw HTML, the whole document

(defn- slugify [s]
  (-> (str/lower-case s)
      (str/replace #"[^\p{L}\p{N}\s-]" "")
      str/trim
      (str/replace #"\s+" "-")))

(defn- heading [ctx node]
  (let [id (or (get-in node [:attrs :id]) (slugify (node-text node)))]
    (md/into-hiccup
     [(keyword (str "h" (:heading-level node))) {:id id}
      [:a {:class "c-anchor" :href (str "#" id) :aria-hidden "true"} "#"]]
     ctx node)))

(defn- unfragment
  "nextjournal/markdown emits [:<> …] fragments, which Hiccup doesn't know.
  Splices their children into the parent."
  [hiccup]
  (walk/postwalk
   (fn [x]
     (if (and (vector? x) (= :<> (first x)) (not (map-entry? x)))
       (seq (rest x))
       x))
   hiccup))

(defn- describe-node
  "The node's type and, for code, its fence line, followed by its source or
  text (cut short), for error messages."
  [node]
  (let [text (cond (::source node) (::source node)
                   (:items node)   (str/join "\n\n" (keep ::source (:items node)))
                   :else           (node-text node))
        text (if (> (count text) 400) (str (subs text 0 400) "…") text)]
    (str (pr-str (:type node))
         (when (code-node? node) (str " ```" (:info node)))
         (when-not (str/blank? text) (str "\n" text)))))

(defn- report-node-errors
  "Wraps a renderer so an exception names the post and shows the node that
  caused it."
  [render]
  (fn [ctx node]
    (try
      (render ctx node)
      (catch Exception e
        ;; Renderers nest. Keep the innermost node, which caused the error.
        (if (::node-type (ex-data e))
          (throw e)
          (throw (ex-info (str "Couldn't render a node in " (get-in *env* [:post :path] "Markdown")
                               ": " (or (ex-message e) (.getName (class e)))
                               "\n" (describe-node node))
                          {::node-type (:type node) :path (get-in *env* [:post :path])}
                          e)))))))

(def ^:private renderers
  (update-vals
   (assoc md/default-hiccup-renderers
          :code         (fn [_ node] (render-code-node node))
          ::tabs        (fn [_ node] (render-tabs node))
          :heading      heading
          :footnote-ref render-footnote-ref
          :footnote     render-footnote
          ::footnotes   render-footnotes
          :html-block   (fn [_ node] (h/raw (node-text node)))
          :html-inline  (fn [_ node] (h/raw (node-text node)))
          :doc          (fn [ctx node] (md/into-hiccup [:<>] ctx node)))
   report-node-errors))

(defn- ->hiccup [nodes]
  (unfragment (md/->hiccup renderers {:type :doc :content nodes})))

(defn render
  "Markdown to a seq of Hiccup elements. Footnotes aren't supported."
  [markdown]
  (let [{:keys [content footnotes]} (preprocess markdown)]
    (when (seq footnotes)
      (warn! "Footnotes only work in the text of a post, not in a mesh's :details or the :outdated banner."))
    (->hiccup content)))

(defn- fence?
  "Whether `node` is a code fence with the flag `flag`, such as :shot."
  [flag node]
  (and (code-node? node) (get-in node [::info :opts flag])))

(defn- post-path [] (get-in *env* [:post :path] "Markdown"))

(defn- read-scene
  "The map in a ```clojure :scene fence."
  [node]
  (let [v (try (edn/read-string (::source node))
               (catch Exception e
                 (throw (ex-info (str "Can't read a ```clojure :scene fence in " (post-path) ": " (ex-message e))
                                 {:source (::source node)} e))))]
    (when-not (and (map? v) (every? #{:meshes :edges :frames :start :transition :pause :ease} (keys v)))
      (throw (ex-info (str "A ```clojure :scene fence in " (post-path) " must hold a map of :meshes, :edges and "
                           ":frames, with :start, :transition, :pause and :ease to control the loop. "
                           "Panels are placed with options on their own code fences.")
                      {:source (::source node)})))
    v))

(defn- panels
  "The panel code blocks among `nodes`, as {:id … :at … :width … :tilt … :scale …}.
  The id and tilt are written as symbols, since a keyword after an option
  would read as a flag."
  [nodes]
  (for [node (tree-seq map? #(concat (:content %) (:items %)) {:content nodes})
        :let [{:keys [panel tilt] :as opts} (get-in node [::info :opts])]
        :when (and (code-node? node) panel)]
    (do (doseq [[k v example] [[:panel panel "query"] [:tilt tilt "upright-left"]] :when (true? v)]
          (throw (ex-info (str "A code fence in " (post-path) " has `" k "` without a value. Write the value "
                               "without a colon, as in `" k " " example "`: `" (:info node) "`")
                          {:info (:info node)})))
        (cond-> (assoc (select-keys opts [:at :width :scale :step]) :id (keyword (str panel)))
          tilt (assoc :tilt (keyword (str tilt)))))))

(defn sections
  "Splits a post at its top-level ```clojure :shot fences. Returns
  [{:shot opts-or-nil :scene [map …] :panels [panel …] :content hiccup} …],
  where :scene holds the section's ```clojure :scene fences and :panels its code
  blocks tagged :panel. :content ends with the footnotes the section cites. The
  first section holds whatever comes before the first shot."
  [markdown]
  (let [ast       (preprocess markdown)
        footnotes (into {} (map (juxt :ref identity)) (:footnotes ast))]
    (check-footnotes ast)
    (->> (:content ast)
         (reduce (fn [acc node]
                   (cond
                     (fence? :shot node)  (conj acc {:shot (edn/read-string (::source node)) :scene [] :nodes []})
                     (fence? :scene node) (update-in acc [(dec (count acc)) :scene] conj (read-scene node))
                     :else                 (update-in acc [(dec (count acc)) :nodes] conj node)))
                 [{:shot nil :scene [] :nodes []}])
         (map-indexed (fn [i {:keys [shot scene nodes]}]
                        {:shot shot :scene scene :panels (vec (panels nodes))
                         :content (->hiccup (add-footnotes i footnotes nodes))}))
         vec)))
