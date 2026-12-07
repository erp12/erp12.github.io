(ns blog.post
  "The post page: the post's text in sections over its 3D scene. Each section
  starts at a ```clojure :shot fence that says what the camera frames and where the
  text sits. The section's position is the scene's step."
  (:require [blog.layouts :as layouts]
            [blog.markdown :as markdown]
            [blog.scene :as scene]
            [cheshire.core :as json]
            [hiccup2.core :as h]))

(defn- resolve-shots
  "Fills each shot's missing options from the one before it, and sets its
  :step to its position. :zoom applies only to the shot that sets it."
  [{:keys [path]} shots]
  (when-let [s (first (filter :step shots))]
    (throw (ex-info (str path ": shots take no :step; the scene advances one step per section. "
                         "Remove it from " (pr-str s))
                    {:shot s})))
  (map-indexed #(assoc %2 :step %1)
               (rest (reductions (fn [prev s]
                                   (let [s (cond-> (or s {}) (keyword? (:focus s)) (update :focus vector))]
                                     (merge (dissoc prev :zoom) s)))
                                 {:text :left :focus []}
                                 shots))))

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
        parts  (let [[opening & more] (markdown/sections body)]
                 ;; A post that starts with a shot has no text before it, so the
                 ;; first shot's section becomes the opening one, with any scene
                 ;; elements defined before it.
                 (if (and (empty? (:content opening)) (seq more))
                   (cons (update (first more) :scene #(into (:scene opening) %)) (rest more))
                   (cons opening more)))
        world  (scene/world post parts)
        shots  (resolve-shots post (map :shot parts))]
    (doseq [msg (distinct
                 (for [{:keys [step focus]} shots, id focus
                       :let [defined-at (get (:defined world) id)]
                       :when (not (and defined-at (<= defined-at step)))]
                   (str "A shot focuses on " id ", which "
                        (if defined-at
                          "a later section defines"
                          "isn't a mesh in a ```clojure :scene fence or a panel code block"))))]
      (markdown/warn! msg))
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
