(ns blog.scene
  "The 3D scene behind a post, read from the scene.edn next to its index.md
  and written into the page for static/js/post.js."
  (:require [babashka.fs :as fs]
            [blog.markdown :as markdown]
            [cheshire.core :as json]
            [clojure.edn :as edn]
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
  "Checks an `:shape :svg` node and points its :src at the file's URL."
  [{:keys [dir path url]} {:keys [id shape src tilt] :as node}]
  (if (not= :svg shape)
    node
    (do (when-not (and (string? src) (fs/exists? (fs/path dir src)))
          (throw (ex-info (str path ": scene node " id " needs :src, the name of an SVG file next to index.md")
                          {:node id :src src})))
        (when-not (or (nil? tilt) (svg-tilts tilt))
          (throw (ex-info (str path ": scene node " id " has :tilt " tilt ", but an SVG node's :tilt is one of "
                               (str/join ", " (sort svg-tilts)))
                          {:node id :tilt tilt})))
        (assoc node :src (str url src)))))

(defn load-scene
  "Reads the scene.edn in a post's directory."
  [{:keys [dir path] :as post}]
  (let [f (fs/path dir "scene.edn")]
    (if (fs/exists? f)
      (update (edn/read-string (slurp (fs/file f))) :nodes #(mapv (partial resolve-svg post) %))
      (throw (ex-info (str path ": every post needs a scene.edn next to it") {:dir dir})))))

(defn ids
  "The ids a shot can focus on: every node and panel."
  [{:keys [nodes panels]}]
  (set (concat (map :id nodes) (keys panels))))

(defn- world-data [{:keys [nodes edges panels]}]
  {:nodes  (for [{:keys [id label at size shape step src tilt] :as n} nodes]
             (cond-> {:id (name id) :label label :at at :size size
                      :shape (name (or shape :box)) :color (color (:color n)) :step (or step 0)}
               src (assoc :src src :tilt (name (or tilt :flat)))))
   :edges  (for [{:keys [from to step lane packet] :as e} edges]
             {:from (name from) :to (name to) :step (or step 0) :lane (or lane 0)
              :color (color (:color e)) :packet (name (or packet :cube))})
   :panels (into {} (for [[id {:keys [at width tilt step]}] panels]
                      [(name id) {:at at :width (or width 6) :tilt (name (or tilt :facing)) :step (or step 0)}]))})

(defn elements
  "The scene as JSON for the browser, and a <template> per node with
  :details, which fills the dialog shown when the block is clicked."
  [scene]
  (list
   [:script {:type "application/json" :class "c-scene__world"}
    ;; escape `</` so the JSON can't close the element
    (h/raw (str/replace (json/generate-string (world-data scene)) "</" "<\\/"))]
   (for [{:keys [id details]} (:nodes scene) :when details]
     [:template {:data-node (name id)} (markdown/render details)])))
