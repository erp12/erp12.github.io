(ns blog.talks
  "Talks: one standalone page per talk at /talks/<slug>/.

  A talk is Markdown like a post. Slides are separated by `---` (a thematic
  break). It uses the same code fences, components and diagrams.

  Stepping: the talk keeps one `$step` signal. Each step is a (slide, build)
  pair: a slide with no stepped components is one step, and a slide with a
  stepper or diagram (which declare `data-builds`) gets one extra step per
  build. Two lookup tables computed at build time map $step to $slide and
  $build, so the browser does no counting.

  Keys: → / PageDown next, ← / PageUp previous, Home/End, F fullscreen.
  The URL hash (#1, #2, …) follows the step, so reloading or sharing a link
  returns to the same place."
  (:require [blog.layouts :as layouts]
            [blog.markdown :as markdown]
            [blog.ui :as ui]
            [clojure.string :as str]
            [hiccup2.core :as h]))

(defn- split-slides [nodes]
  (->> (partition-by #(= :ruler (:type %)) nodes)
       (remove #(= :ruler (:type (first %))))
       (map vec)))

(defn- count-builds
  "The most builds any stepped component on the slide declares."
  [hiccup]
  (->> (tree-seq coll? seq hiccup)
       (keep #(when (map? %) (:data-builds %)))
       (reduce max 0)))

(defn- title-slide [site {:keys [title summary event date location]}]
  [:div {:class "c-slide__title-card"}
   [:p {:class "c-kicker"} (str/join " · " (remove nil? [event location (layouts/fmt-date date "MMMM yyyy")]))]
   [:h1 {:class "c-slide__title"} title]
   (when summary [:p {:class "c-slide__dek"} summary])
   [:p {:class "c-slide__author"} (get-in site [:author :name])]])

(defn- js-array [xs] (str "[" (str/join "," xs) "]"))

(defn render-slides
  "Returns {:slides [hiccup …] :step->slide […] :step->build […]}."
  [site doc]
  (let [ast    (markdown/preprocess (markdown/parse (:body doc)))
        slides (binding [ui/*step-expr* "$build"]
                 (into [(title-slide site (:meta doc))]
                       (for [nodes (split-slides (:content ast))]
                         (markdown/->hiccup {:type :doc :content nodes}))))
        builds (mapv count-builds slides)
        steps  (vec (for [[i b] (map-indexed vector builds), k (range (inc b))] [i k]))]
    {:slides      slides
     :step->slide (mapv first steps)
     :step->build (mapv second steps)}))

(defn- key-handler [last-step]
  ;; Datastar splits expressions on top-level `;` and returns the last one, so
  ;; this is a list of guarded expressions rather than if/else blocks.
  (str/join ";\n"
            [(str "['ArrowRight','PageDown'].includes(evt.key) && (evt.preventDefault(), $step = Math.min(" last-step ", $step + 1))")
             "['ArrowLeft','PageUp'].includes(evt.key) && (evt.preventDefault(), $step = Math.max(0, $step - 1))"
             "evt.key === 'Home' && ($step = 0)"
             (str "evt.key === 'End' && ($step = " last-step ")")
             "(evt.key === 'f' || evt.key === 'F') && (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen())"]))

(defn- step-from-hash [last-step]
  (str "$step = Math.max(0, Math.min(" last-step ", (parseInt(location.hash.slice(1)) || 1) - 1))"))

(defn talk-page
  "The standalone talk page. `css` is the compiled stylesheet, inlined so the
  page doesn't depend on the rest of the site."
  [site {:keys [meta url] :as doc} css]
  (let [{:keys [slides step->slide step->build]} (binding [ui/*ids* (atom 0)] (render-slides site doc))
        last-step (dec (count step->slide))
        n-slides  (count slides)]
    (layouts/html-page
     site
     {:title (:title meta) :description (:summary meta) :url url :image (:image meta)
      :noindex? (:draft meta)
      :inline-css? true
      :extra-head [:style (h/raw css)]}
     [:body {:class "c-talk" :data-signals "{step: 0}"}
      [:div {:class "c-talk__root"
             :data-computed:slide (str (js-array step->slide) "[$step]")
             :data-computed:build (str (js-array step->build) "[$step]")}
       [:div {:class "c-talk__nav-state"
              :data-init (step-from-hash last-step)
              (ui/on :hashchange "window") (step-from-hash last-step)
              (ui/on :keydown "window") (key-handler last-step)
              :data-effect "history.replaceState(null, '', '#' + ($step + 1))"}]
       [:main {:class "c-talk__stage"}
        (for [[i slide] (map-indexed vector slides)]
          [:section (merge {:class (str "c-slide" (when (zero? i) " c-slide--title"))
                            :aria-label (str "Slide " (inc i) " of " n-slides)}
                           (ui/hidden-unless (str "$slide === " i) (zero? i)))
           [:div {:class "c-slide__inner prose"} slide]])]
       [:nav {:class "c-talk__nav" :aria-label "Slide controls"}
        [:a {:class "c-talk__home" :href "/talks/"} "← Talks"]
        [:div {:class "c-talk__buttons"}
         [:button {:type "button" :class "c-btn" (ui/on :click) "$step = Math.max(0, $step - 1)"
                   :aria-label "Previous"} "←"]
         [:span {:class "c-talk__count"}
          [:span {:data-text "$slide + 1"} "1"] " / " n-slides]
         [:button {:type "button" :class "c-btn" (ui/on :click) (str "$step = Math.min(" last-step ", $step + 1)")
                   :aria-label "Next"} "→"]
         [:button {:type "button" :class "c-btn c-btn--ghost" :title "Fullscreen (F)"
                   (ui/on :click) "document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()"}
          "⛶"]]]
       [:div {:class "c-talk__progress"}
        [:div {:class "c-talk__bar"
               :data-style:width (str "(($step + 1) / " (inc last-step) " * 100) + '%'")}]]]])))
