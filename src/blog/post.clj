(ns blog.post
  "The post page: the post's text in sections over its 3D scene. Each section
  starts at a ```shot fence that says what the camera frames, where the text
  sits and which step the scene is at."
  (:require [blog.layouts :as layouts]
            [blog.markdown :as markdown]
            [blog.scene :as scene]
            [cheshire.core :as json]
            [hiccup2.core :as h]))

(defn- resolve-shots
  "Fills each shot's missing options from the one before it. :zoom applies
  only to the shot that sets it."
  [shots]
  (rest (reductions (fn [prev s]
                      (let [s (cond-> (or s {}) (keyword? (:focus s)) (update :focus vector))]
                        (merge (dissoc prev :zoom) s)))
                    {:text :left :step 0 :focus []}
                    shots)))

(defn- clark-label
  "A short label for a :clark-version coordinate."
  [v]
  (cond
    (string? v)  v
    (:git/tag v) (:git/tag v)
    (:git/sha v) (subs (:git/sha v) 0 (min 7 (count (:git/sha v))))
    :else nil))

(defn- header [site {:keys [meta body]}]
  (let [{:keys [title summary date tags draft outdated clark-version]} meta
        clark (clark-label clark-version)]
    [:header {:class "c-scene__header not-prose"}
     [:p {:class "c-kicker"} (interpose " · " (for [t tags] [:a {:href (layouts/tag-url t)} t]))]
     [:h1 {:class "c-post__title"} title]
     (when summary [:p {:class "c-post__dek"} summary])
     [:div {:class "c-post__byline"}
      [:span (get-in site [:author :name])]
      [:time {:datetime (str date)} (layouts/fmt-date date)]
      [:span (str (layouts/reading-minutes body) " min read")]
      (when clark
        [:span {:class "c-post__clark" :title "Examples were run against this Clark version"} "Clark " clark])]
     (when draft
       [:div {:class "c-banner c-banner--draft"} [:strong "Draft. "] "Not included in the production build."])
     (when outdated
       [:div {:class "c-banner c-banner--outdated" :role "note"}
        [:strong "This post may be out of date. "]
        (if (string? outdated)
          (markdown/render outdated)
          "Clark has changed since it was written, and some examples may behave differently.")])]))

(defn post-page
  "The post page as an HTML string."
  [site {:keys [meta url body] :as post}]
  (let [{:keys [title summary date tags draft image]} meta
        world  (scene/load-scene post)
        ids    (scene/ids world)
        parts  (let [[opening & more] (markdown/sections body)]
                 ;; A post that starts with a shot has no text before it, so the
                 ;; first shot's section becomes the opening one.
                 (if (and (empty? (:content opening)) (seq more)) more (cons opening more)))
        shots  (resolve-shots (map :shot parts))]
    (doseq [s shots, id (:focus s) :when (not (ids id))]
      (markdown/warn! (str "A shot focuses on " id ", which isn't a node or panel in scene.edn")))
    (layouts/html-page
     site
     {:title title :description summary :url url :og-type "article" :image image :noindex? draft
      :extra-head (list
                   [:meta {:property "article:published_time" :content (str date)}]
                   (for [t tags] [:meta {:property "article:tag" :content t}])
                   ;; lets the page's modules import Three.js by its bare name
                   [:script {:type "importmap"}
                    (h/raw (json/generate-string
                            {:imports {"three"         (str (:three-url site) "build/three.module.js")
                                       "three/addons/" (str (:three-url site) "examples/jsm/")}}))])}
     [:body {:class "c-page c-scene-page"}
      (layouts/masthead site :writing)
      [:div {:class "c-scene"}
       [:div {:class "c-scene__stage" :aria-hidden "true"}]
       (scene/elements world)
       [:article {:class "c-scene__story"}
        (for [[i {:keys [content]} shot] (map vector (range) parts shots)]
          [:section {:class (str "c-scene__section" (when (zero? i) " c-scene__section--opening"))
                     :data-side (name (:text shot))
                     :data-shot (json/generate-string (-> shot
                                                       (update :focus #(map name %))
                                                       (update :zoom #(or % 1))))}
           [:div {:class "c-scene__card prose"}
            (when (zero? i) (header site post))
            content]])]
       [:button {:type "button" :class "c-btn c-scene__present"} "Present"]]
      (layouts/footer site)
      [:script {:type "module" :src "/js/post.js"}]
      [:script {:type "module" :src "/js/tabs.js"}]])))
