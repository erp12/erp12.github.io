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

(defn world
  "The post's scene from its `sections` (see blog.markdown/sections): the
  nodes and edges of each ```clojure :scene fence and each panel code block, at the
  step of the section that holds them, which is the section's position.
  Returns {:nodes :edges :panels :defined}, where :defined maps each id to its
  step."
  [{:keys [dir path] :as post} sections]
  (let [fail! #(throw (ex-info (str path ": " %1) %2))]
    (when (fs/exists? (fs/path dir "scene.edn"))
      (fail! (str "scene.edn is no longer read. Move its nodes and edges into ```clojure :scene fences in the "
                  "sections where they appear, and each panel's :at, :width and :tilt onto its code fence.")
             {}))
    (reduce
     (fn [w [step {:keys [scene panels]}]]
       (let [nodes (mapcat :nodes scene)
             edges (mapcat :edges scene)]
         (doseq [e (concat nodes edges panels) :when (contains? e :step)]
           (fail! (str "scene elements appear in the section that defines them, so they take no :step: "
                       (pr-str (select-keys e [:id :from :to :step])))
                  {:element e}))
         (doseq [{:keys [id at]} panels :when (not (and (vector? at) (= 3 (count at))))]
           (fail! (str "panel " id " needs :at [x y z] on its code fence, the centre of the panel in the scene")
                  {:panel id}))
         (let [defined (reduce (fn [d {:keys [id]}]
                                 (cond (not (keyword? id)) (fail! (str "a node needs an :id keyword, not " (pr-str id)) {:id id})
                                       (d id)              (fail! (str "two scene elements have the id " id) {:id id})
                                       :else               (assoc d id step)))
                               (:defined w) (concat nodes panels))
               node? (into (set (map :id (:nodes w))) (map :id nodes))]
           (doseq [{:keys [from to]} edges, id [from to] :when (not (node? id))]
             (fail! (str "an edge from " from " to " to " refers to " id
                         ", which isn't a node in this section or an earlier one")
                    {:edge [from to]}))
           (-> w
               (assoc :defined defined)
               (update :nodes into (map #(resolve-svg post (assoc % :step step))) nodes)
               (update :edges into (map #(assoc % :step step)) edges)
               (update :panels into (map #(assoc % :step step)) panels)))))
     {:nodes [] :edges [] :panels [] :defined {}}
     (map-indexed vector sections))))

(defn- world-data [{:keys [nodes edges panels]}]
  {:nodes  (for [{:keys [id label at size shape step src tilt] :as n} nodes]
             (cond-> {:id (name id) :label label :at at :size size
                      :shape (name (or shape :box)) :color (color (:color n)) :step (or step 0)}
               src (assoc :src src :tilt (name (or tilt :flat)))))
   :edges  (for [{:keys [from to step lane packet] :as e} edges]
             {:from (name from) :to (name to) :step (or step 0) :lane (or lane 0)
              :color (color (:color e)) :packet (name (or packet :cube))})
   :panels (into {} (for [{:keys [id at width tilt step]} panels]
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
