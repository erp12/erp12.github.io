(ns blog.iso
  "Isometric 3D diagrams: components drawn as blocks on a grid, seen from a
  fixed isometric angle. Readers drag to pan, Ctrl/⌘-scroll or pinch to zoom,
  and click a block to open its details. Experimental.

      ```component
      [:iso/diagram
       {:title    \"A Spark Connect deployment\"
        :captions [\"Step 0 caption\" \"Step 1 caption\"]
        :nodes [{:id :client :label \"Clojure client\" :at [0 0] :size [2 1 2]
                 :color :blue :details \"Markdown shown when the block is clicked.\"}
                {:id :server :label \"Server\" :at [6 0] :size [2 2 2] :color :orange}]
        :edges [{:from :client :to :server :step 1 :color :blue}]}]
      ```

  Nodes:
    :id       keyword, referenced by edges
    :label    text over the block
    :at       [x z] grid position of the block's centre
    :size     [width height depth] in grid units
    :shape    :box (default) or :cylinder
    :color    a palette keyword (see `palette`) or a CSS colour string
    :step     the step the block appears at (default 0)
    :details  Markdown for the dialog opened by clicking the block

  Edges run along the ground in an L shape, with packets travelling from
  `:from` to `:to`:
    :from :to  node ids
    :step      the step it starts flowing at (default 0)
    :color     as for nodes
    :lane      sideways offset in grid units, to separate parallel edges
    :packet    :cube (default) or :batch (a flatter, wider packet)

  Options: :title, :captions (one per step, from step 0), :height (CSS
  length of the stage). Steps behave like `blog.diagrams/animated`: Prev/Next
  buttons on a post, the build counter in a talk."
  (:require [blog.markdown :as markdown]
            [blog.ui :as ui]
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
  (cond (keyword? c) (or (palette c) (throw (ex-info (str "Unknown iso colour " c) {:color c})))
        (string? c)  c
        :else        (:slate palette)))

(defn world-data
  "Nodes and edges as the browser module reads them."
  [{:keys [nodes edges]}]
  {:nodes (for [{:keys [id label at size shape step] :as n} nodes]
            {:id (name id) :label label :at at :size size
             :shape (name (or shape :box)) :color (color (:color n)) :step (or step 0)})
   :edges (for [{:keys [from to step lane packet] :as e} edges]
            {:from (name from) :to (name to) :step (or step 0) :lane (or lane 0)
             :color (color (:color e)) :packet (name (or packet :cube))})})

(defn json-script
  "A <script type=application/json> holding `data`. `</` is escaped so the
  JSON can't close the element."
  [class data]
  [:script {:type "application/json" :class class}
   (h/raw (str/replace (json/generate-string data) "</" "<\\/"))])

(defn render-details
  "Each node's :details Markdown rendered to Hiccup, by node id."
  [nodes]
  (into {} (for [{:keys [id details]} nodes :when details]
             [id (markdown/render details)])))

(defn details-templates
  "The <template> elements a block's dialog is filled from."
  [details]
  (for [[id body] details]
    [:template {:data-node (name id)} body]))

(defn diagram [{:keys [title captions nodes edges height] :or {height "26rem"} :as spec}]
  (let [last-step (reduce max (dec (max 1 (count captions))) (keep :step (concat nodes edges)))
        {:keys [expr attrs controls]} (ui/step-state "iso" last-step 0)
        details (render-details nodes)]
    [:figure (merge {:class "c-diagram c-iso not-prose"
                     :data-attr (ui/js-obj {"data-step" expr})}
                    attrs)
     (when title [:div {:class "c-diagram__title"} title])
     [:div {:class "c-iso__stage" :style (str "height: " height)}
      [:div {:class "c-iso__hint" :aria-hidden "true"} "Hold Ctrl or ⌘ and scroll to zoom"]
      [:button {:type "button" :class "c-btn c-btn--ghost c-iso__reset"} "Reset view"]]
     ;; What readers without JavaScript or WebGL (and feed readers) get; kept
     ;; for screen readers once the 3D view mounts.
     [:ul {:class "c-iso__list"}
      (for [{:keys [id label]} nodes]
        [:li [:strong label] (get details id)])]
     (details-templates details)
     (json-script "c-iso__scene" (world-data spec))
     (when (seq captions)
       [:figcaption {:class "c-diagram__captions"}
        (for [[i caption] (map-indexed vector captions)]
          [:p (merge {:class "c-diagram__caption"}
                     (ui/hidden-unless (str expr " === " i) (zero? i)))
           [:span {:class "c-diagram__num"} (if (zero? i) "↓" i)] caption])])
     controls
     [:script {:type "module" :src "/js/iso.js"}]]))
