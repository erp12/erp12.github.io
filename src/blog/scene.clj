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

(def ^:private svg-tilts #{:flat :upright-left :upright-right})

(defn- resolve-svg
  "Checks a `:shape :svg` mesh and points its :src at the file's URL. `what`
  names the mesh in errors."
  [{:keys [dir path url]} what {:keys [shape src tilt] :as mesh}]
  (if (not= :svg shape)
    mesh
    (do (when-not (and (string? src) (fs/exists? (fs/path dir src)))
          (throw (ex-info (str path ": " what " needs :src, the name of an SVG file next to index.md")
                          {:mesh mesh})))
        (when-not (or (nil? tilt) (svg-tilts tilt))
          (throw (ex-info (str path ": " what " has :tilt " tilt ", but an SVG mesh's :tilt is one of "
                               (str/join ", " (sort svg-tilts)))
                          {:mesh mesh})))
        (assoc mesh :src (str url src)))))

(defn- resolve-edge
  "Checks an edge's :payload and :speed and fills in what they leave out. The
  result's :payload is a mesh, or nil for an edge with `:payload false`."
  [{:keys [path] :as post} {:keys [from to color payload speed] :or {payload {} speed 0.72} :as edge}]
  (let [what  (str "the edge from " from " to " to)
        fail! #(throw (ex-info (str path ": " what " " %) {:edge edge}))]
    (when-not (or (false? payload) (map? payload))
      (fail! (str "has :payload " (pr-str payload) ", but :payload is a mesh, such as "
                  "{:shape :cylinder :size [0.4 0.2 0.4]}, or false for no payloads")))
    (when-let [ks (and payload (seq (filter payload [:id :at :details])))]
      (fail! (str "has a :payload with " (str/join ", " ks) ", which payloads don't take")))
    (when-not (and (number? speed) (pos? speed))
      (fail! (str "has :speed " (pr-str speed) ", but :speed is a positive number. Use :payload false for no payloads")))
    (assoc edge
           :speed speed
           :payload (when payload
                      (resolve-svg post (str "the payload of " what)
                                   (merge {:size [0.3 0.3 0.3] :color color} payload))))))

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
               (update :meshes into (map #(resolve-svg post (str "scene mesh " (:id %)) (assoc % :step step))) meshes)
               (update :edges into (map #(resolve-edge post (assoc % :step step))) edges)
               (update :panels into (map #(assoc % :step step)) panels)))))
     {:meshes [] :edges [] :panels [] :defined {}}
     (map-indexed vector sections))))

(defn- mesh-data [{:keys [label size shape src tilt] :as mesh}]
  (cond-> {:label label :size size :shape (name (or shape :box)) :color (color (:color mesh))}
    src (assoc :src src :tilt (name (or tilt :flat)))))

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
