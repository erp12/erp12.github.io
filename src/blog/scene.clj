(ns blog.scene
  "Scene posts: the whole post is told over one isometric 3D scene. The text
  scrolls as usual, and at each shot the camera moves to frame part of the
  scene, the text moves to the side the shot names, and the scene advances to
  the shot's step. Experimental.

  A scene post has `:layout :scene` in its front matter and a scene.edn next
  to its index.md:

      {:nodes  [...]              ; as for blog.iso diagrams
       :edges  [...]
       :panels {:query {:at [-2 2 -4] :width 7}}}

  A panel shows a code block from the post inside the scene. Tag the fence
  with `:panel` and the panel's id:

      ```clojure :panel query
      (clark/show df)
      ```

  Panel options: :at is the panel's centre [x y z], :width its width in grid
  units (the height follows from the content), :tilt is :facing (square to
  the camera, the default), :upright (standing on the ground) or :flat (lying
  on it), and :step is the step it appears at (default 0).

  A shot starts a new section of the post. Everything after it, up to the
  next shot, is that section's text:

      ```component
      [:scene/shot {:focus [:client :query] :text :left :step 1}]
      ```

  Shot options, each carried over from the previous shot when left out:
    :focus  node and panel ids for the camera to frame
    :text   where the text sits: :left, :right or :bottom
    :step   the scene's step: nodes and edges at or below it are shown
    :zoom   multiplies the framing zoom (not carried over)

  The text before the first shot, with the post's title, is an opening
  section that frames the whole scene. Without JavaScript or WebGL the post
  reads as an ordinary post with its code inline. Adding #present to the URL
  (or the Present button) shows one section at a time, stepped with the
  arrow keys, for giving it as a talk."
  (:require [babashka.fs :as fs]
            [blog.iso :as iso]
            [blog.layouts :as layouts]
            [cheshire.core :as json]
            [clojure.edn :as edn]))

(defn shot
  "The `[:scene/shot {...}]` component: an empty marker the page splits on."
  [opts]
  [:div {:class "c-scene__shot" :data-shot (pr-str opts)}])

(defn- shot-marker [x]
  (when (and (vector? x) (map? (second x)) (= "c-scene__shot" (:class (second x))))
    (edn/read-string (:data-shot (second x)))))

(defn- children
  "The top-level children of rendered Markdown ([:div {:class \"md\"} …]),
  with nested seqs spliced in."
  [hiccup]
  (let [kids (if (map? (second hiccup)) (drop 2 hiccup) (rest hiccup))]
    (mapcat #(if (seq? %) % [%]) kids)))

(defn- sections
  "Splits content at shot markers. Returns [{:shot opts :content [...]} …]; the
  first section holds whatever comes before the first shot."
  [hiccup]
  (reduce (fn [acc x]
            (if-let [s (shot-marker x)]
              (conj acc {:shot s :content []})
              (update-in acc [(dec (count acc)) :content] conj x)))
          [{:shot nil :content []}]
          (children hiccup)))

(defn- resolve-shots
  "Fills each shot's missing options from the one before it."
  [shots]
  (rest (reductions (fn [prev s]
                      (let [s (cond-> (or s {}) (keyword? (:focus s)) (update :focus vector))]
                        (merge {:text :left :step 0 :focus []} (dissoc prev :zoom) s)))
                    {} shots)))

(defn- shot-json [{:keys [focus text step zoom]}]
  (json/generate-string {:focus (map name focus) :text (name text) :step step :zoom (or zoom 1)}))

(defn- panels-data [panels]
  (into {} (for [[id {:keys [at width tilt step]}] panels]
             [(name id) {:at at :width (or width 6) :tilt (name (or tilt :facing)) :step (or step 0)}])))

(defn load-scene
  "Reads scene.edn from a post's directory."
  [{:keys [dir path]}]
  (let [f (fs/path dir "scene.edn")]
    (if (fs/exists? f)
      (edn/read-string (slurp (fs/file f)))
      (throw (ex-info (str path ": a :scene post needs a scene.edn next to it") {:dir dir})))))

(defn scene-page
  "A scene post. `content-hiccup` is the rendered body."
  [site {:keys [meta url body] :as doc} content-hiccup warn!]
  (let [{:keys [title summary date tags draft]} meta
        scene   (load-scene doc)
        ids     (set (concat (map :id (:nodes scene)) (keys (:panels scene))))
        parts   (let [[opening & more] (sections content-hiccup)]
                  ;; A post that opens with a shot has nothing before it: that shot
                  ;; becomes the opening section's.
                  (if (and (empty? (:content opening)) (seq more))
                    (cons (assoc (first more) :opening? true) (rest more))
                    (cons (assoc opening :opening? true) more)))
        shots   (resolve-shots (map :shot parts))
        details (iso/render-details (:nodes scene))]
    (doseq [s shots, id (:focus s) :when (not (ids id))]
      (warn! (str "Shot focuses on " id ", which isn't a node or panel in scene.edn")))
    (layouts/html-page
     site
     {:title title :description summary :url url :og-type "article" :image (:image meta) :noindex? draft}
     [:body {:class "c-page c-scene-page"}
      (layouts/masthead site :writing)
      [:div {:class "c-scene"}
       [:div {:class "c-scene__stage" :aria-hidden "true"}]
       (iso/json-script "c-scene__world" (assoc (iso/world-data scene) :panels (panels-data (:panels scene))))
       (iso/details-templates details)
       [:article {:class "c-scene__story"}
        (for [[{:keys [content opening?]} s] (map vector parts shots)]
          [:section {:class (str "c-scene__section" (when opening? " c-scene__section--opening"))
                     :data-side (name (:text s))
                     :data-shot (shot-json s)}
           [:div {:class "c-scene__card prose"}
            (when opening?
              [:header {:class "c-scene__header not-prose"}
               [:p {:class "c-kicker"} (interpose " · " (for [t tags] [:a {:href (layouts/tag-url t)} t]))]
               [:h1 {:class "c-post__title"} title]
               (when summary [:p {:class "c-post__dek"} summary])
               [:div {:class "c-post__byline"}
                [:span (get-in site [:author :name])]
                [:time {:datetime (str date)} (layouts/fmt-date date)]
                [:span (str (layouts/reading-minutes body) " min read")]]])
            (seq content)]])]
       [:button {:type "button" :class "c-btn c-scene__present"} "Present"]]
      (layouts/footer site)
      [:script {:type "module" :src "/js/scene.js"}]])))
