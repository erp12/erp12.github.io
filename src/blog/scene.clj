(ns blog.scene
  "The 3D scene behind a post, gathered from the ```clojure :scene fences and panel
  code blocks in its sections and written into the page for static/js/post.js."
  (:require [babashka.fs :as fs]
            [blog.markdown :as markdown]
            [cheshire.core :as json]
            [clojure.string :as str]
            [hiccup2.core :as h]))

(def palette
  {:blue   "#5b7fbf"
   :orange "#e07a3f"
   :violet "#9a82d1"
   :green  "#4f9a72"
   :sand   "#c9b48a"
   :red    "#cf3f24"
   :slate  "#6b7480"})

(defn- color [c]
  (cond (keyword? c) (or (palette c) (throw (ex-info (str "Unknown scene colour " c) {:color c})))
        (string? c)  c
        :else        (:slate palette)))

(def ^:private collections #{:seq :map})
(def ^:private fitted "Shapes that fit what they hold, so take no :size." (conj collections :table))
(def ^:private shapes (into #{:box :cylinder :svg :grid :region} fitted))
(def ^:private svg-tilts #{:flat :upright-left :upright-right})
(def ^:private label-sides #{:back :front})

(defn- default-size
  "`mesh` with `size` unless it has its own or its shape takes none."
  [size mesh]
  (if (fitted (:shape mesh)) mesh (merge {:size size} mesh)))

(defn- text [s] {:shape :text :text s})

(declare resolve-entry)

(defn- resolve-mesh
  "Checks a mesh and the entries inside it, and points the :src of each SVG at
  the file's URL. `what` names the mesh in errors."
  [{:keys [dir path url] :as post} what
   {:keys [shape src tilt size entries cells columns rows details label-side] :or {shape :box} :as mesh}]
  (let [fail! #(throw (ex-info (str path ": " what " " %) {:mesh mesh}))
        entry #(resolve-entry post (str %1 " of " what) %2)]
    (when-not (shapes shape)
      (fail! (str "has :shape " (pr-str shape) ", but :shape is one of " (str/join ", " (sort shapes)))))
    (when (and entries (not (collections shape)))
      (fail! (str "has :entries, which only " (str/join " and " (sort collections)) " meshes take")))
    (case shape
      :svg
      (do (when-not (and (string? src) (fs/exists? (fs/path dir src)))
            (fail! "needs :src, the name of an SVG file next to index.md"))
          (when-not (or (nil? tilt) (svg-tilts tilt))
            (fail! (str "has :tilt " tilt ", but an SVG mesh's :tilt is one of " (str/join ", " (sort svg-tilts)))))
          (assoc mesh :src (str url src)))

      :grid
      (if (and (sequential? cells) (seq cells) (every? #(and (sequential? %) (seq %)) cells)
               (apply = (map count cells)))
        mesh
        (fail! "needs :cells, a vector of rows of colours, all the same length, with nil for an empty cell"))

      :table
      (do (when size
            (fail! "has :size, but the size of a :table follows from its text"))
          (when-not (and (sequential? columns) (seq columns) (every? string? columns))
            (fail! "needs :columns, a vector of one or more strings"))
          (when-not (and (sequential? rows)
                         (every? #(and (sequential? %) (= (count columns) (count %)) (not-any? coll? %)) rows))
            (fail! (str "needs :rows, a vector of rows, each a vector of " (count columns)
                        " strings, numbers or other single values, with nil for a null")))
          (assoc mesh
                 :columns (map text columns)
                 :rows (for [row rows] (for [v row] (if (nil? v) (assoc (text "null") :muted true) (text (str v)))))))

      :region
      (do (when-not (and (vector? size) (= 2 (count size)))
            (fail! "needs :size [width depth]"))
          (when details
            (fail! "has :details, but regions can't be clicked"))
          (when-not (or (nil? label-side) (label-sides label-side))
            (fail! (str "has :label-side " (pr-str label-side) ", but :label-side is one of "
                        (str/join ", " (sort label-sides)))))
          (assoc mesh :size [(size 0) 0 (size 1)]))

      (:seq :map)
      (do (when size
            (fail! (str "has :size, but the size of a " shape " follows from its :entries")))
          (when-not (and (sequential? entries) (seq entries))
            (fail! (str "needs :entries, a vector of one or more " (if (= :map shape) "[key value] pairs" "meshes or values"))))
          (assoc mesh :entries
                 (vec (map-indexed
                       (fn [i e]
                         (cond (not= :map shape) (entry (str "entry " i) e)
                               (and (vector? e) (= 2 (count e)))
                               [(entry (str "the key of entry " i) (e 0)) (entry (str "the value of entry " i) (e 1))]
                               :else (fail! (str "has the entry " (pr-str e)
                                                 ", but each entry of a :map is a [key value] pair"))))
                       entries))))

      mesh)))

(defn- resolve-entry
  "Checks an entry of a collection, which is a mesh that the collection places,
  or a value such as :name or 42, which becomes a mesh of its text."
  [{:keys [path] :as post} what entry]
  (let [fail! #(throw (ex-info (str path ": " what " " %) {:entry entry}))]
    (cond
      (not (coll? entry))
      (text (pr-str entry))

      (not (map? entry))
      (fail! (str "is " (pr-str entry) ", but an entry is a mesh, such as {:shape :cylinder :color :blue}, "
                  "or a keyword, string, number or other single value"))

      (= :region (:shape entry))
      (fail! "is a :region, which can't be an entry")

      :else
      (if-let [ks (seq (filter entry [:id :at :details]))]
        (fail! (str "has " (str/join ", " ks) ", which entries don't take"))
        (resolve-mesh post what (default-size [0.5 0.3 0.5] entry))))))

(defn- resolve-edge
  "Checks an edge's :payload and :speed and fills in what they leave out. The
  result's :payload is a mesh, or nil for an edge without one."
  [{:keys [path] :as post} {:keys [from to color payload speed] :or {payload false speed 0.72} :as edge}]
  (let [what  (str "the edge from " from " to " to)
        fail! #(throw (ex-info (str path ": " what " " %) {:edge edge}))]
    (when-not (or (false? payload) (map? payload))
      (fail! (str "has :payload " (pr-str payload) ", but :payload is a mesh, such as "
                  "{:shape :cylinder :size [0.4 0.2 0.4]}, or false for none")))
    (when (and payload (= :region (:shape payload)))
      (fail! "has a :region as its :payload, but regions can't move"))
    (when-let [ks (and payload (seq (filter payload [:id :at :details])))]
      (fail! (str "has a :payload with " (str/join ", " ks) ", which payloads don't take")))
    (when-not (and (number? speed) (pos? speed))
      (fail! (str "has :speed " (pr-str speed) ", but :speed is a positive number")))
    (assoc edge
           :speed speed
           :payload (when payload
                      (resolve-mesh post (str "the payload of " what)
                                    (default-size [0.3 0.3 0.3] (merge {:color color} payload)))))))

(defn world
  "The post's scene from its `sections` (see blog.markdown/sections): the
  meshes and edges of each ```clojure :scene fence and each panel code block, at the
  step of the section that holds them, which is the section's position.
  Returns {:meshes :edges :panels :defined}, where :defined maps each id to its
  step."
  [{:keys [dir path] :as post} sections]
  (let [fail! #(throw (ex-info (str path ": " %1) %2))]
    (when (fs/exists? (fs/path dir "scene.edn"))
      (fail! (str "scene.edn is no longer read. Move its meshes and edges into ```clojure :scene fences in the "
                  "sections where they appear, and each panel's :at, :width and :tilt onto its code fence.")
             {}))
    (reduce
     (fn [w [step {:keys [scene panels]}]]
       (let [meshes (mapcat :meshes scene)
             edges  (mapcat :edges scene)]
         (doseq [e (concat meshes edges panels) :when (contains? e :step)]
           (fail! (str "scene elements appear in the section that defines them, so they take no :step: "
                       (pr-str (select-keys e [:id :from :to :step])))
                  {:element e}))
         (doseq [{:keys [id at]} panels :when (not (and (vector? at) (= 3 (count at))))]
           (fail! (str "panel " id " needs :at [x y z] on its code fence, the centre of the panel in the scene")
                  {:panel id}))
         (let [defined (reduce (fn [d {:keys [id]}]
                                 (cond (not (keyword? id)) (fail! (str "a mesh needs an :id keyword, not " (pr-str id)) {:id id})
                                       (d id)              (fail! (str "two scene elements have the id " id) {:id id})
                                       :else               (assoc d id step)))
                               (:defined w) (concat meshes panels))
               mesh? (into (set (map :id (:meshes w))) (map :id meshes))]
           (doseq [{:keys [from to]} edges, id [from to] :when (not (mesh? id))]
             (fail! (str "an edge from " from " to " to " refers to " id
                         ", which isn't a mesh in this section or an earlier one")
                    {:edge [from to]}))
           (-> w
               (assoc :defined defined)
               (update :meshes into (map #(resolve-mesh post (str "scene mesh " (:id %)) (assoc % :step step))) meshes)
               (update :edges into (map #(resolve-edge post (assoc % :step step))) edges)
               (update :panels into (map #(assoc % :step step)) panels)))))
     {:meshes [] :edges [] :panels [] :defined {}}
     (map-indexed vector sections))))

(defn- mesh-data [{:keys [label size shape src tilt entries cells columns rows text muted label-side] :as mesh}]
  (cond-> {:label label :size size :shape (name (or shape :box)) :color (color (:color mesh))}
    src        (assoc :src src :tilt (name (or tilt :flat)))
    cells      (assoc :cells (for [row cells] (map #(some-> % color) row)))
    columns    (assoc :columns (map mesh-data columns) :rows (for [row rows] (map mesh-data row)))
    text       (assoc :text text :muted muted)
    label-side (assoc :labelSide (name label-side))
    entries    (assoc :entries (for [e entries] (if (vector? e) (map mesh-data e) (mesh-data e))))))

(defn- world-data [{:keys [meshes edges panels]}]
  {:meshes (for [{:keys [id at step] :as mesh} meshes]
             (assoc (mesh-data mesh) :id (name id) :at at :step step))
   :edges  (for [{:keys [from to step lane payload speed] :as e} edges]
             {:from (name from) :to (name to) :step step :lane (or lane 0) :color (color (:color e))
              :payload (some-> payload mesh-data) :speed speed})
   :panels (into {} (for [{:keys [id at width tilt step]} panels]
                      [(name id) {:at at :width (or width 6) :tilt (name (or tilt :facing)) :step (or step 0)}]))})

(defn elements
  "The scene as JSON for the browser, and a <template> per mesh with
  :details, which fills the dialog shown when the mesh is clicked."
  [scene]
  (list
   [:script {:type "application/json" :class "c-scene__world"}
    ;; escape `</` so the JSON can't close the element
    (h/raw (str/replace (json/generate-string (world-data scene)) "</" "<\\/"))]
   (for [{:keys [id details]} (:meshes scene) :when details]
     [:template {:data-mesh (name id)} (markdown/render details)])))
