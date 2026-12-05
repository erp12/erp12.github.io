(ns blog.layouts
  "Page layouts as plain functions: data in, Hiccup out.

  Layout-level styling uses Tailwind utilities in :class strings (Tailwind
  scans these .clj files for class names). Write classes as strings, not
  Hiccup's :div.foo.bar shorthand, so the scanner always finds them.
  Component styling (c-* classes) lives in styles/site.css."
  (:require [blog.content :as content]
            [clojure.string :as str]
            [hiccup2.core :as h])
  (:import [java.time LocalDate]
           [java.time.format DateTimeFormatter]
           [java.util Locale]))

;; ---------------------------------------------------------------------------
;; small helpers

(defn fmt-date
  ([d] (fmt-date d "MMMM d, yyyy"))
  ([^LocalDate d pattern]
   (when d (.format d (DateTimeFormatter/ofPattern pattern Locale/ENGLISH)))))

(defn abs-url [site path]
  (str (:base-url site) path))

(defn tag-url [tag] (str "/tags/" tag "/"))

(defn reading-minutes [markdown]
  (max 1 (Math/round (/ (count (re-seq #"\S+" markdown)) 230.0))))

(defn clark-label
  "Human label for a :clark-version coordinate, or nil for the local default."
  [v]
  (cond
    (string? v) v
    (:git/tag v) (:git/tag v)
    (:git/sha v) (subs (:git/sha v) 0 (min 7 (count (:git/sha v))))
    (:mvn/version v) (:mvn/version v)
    :else nil))

(defn- tag-list [tags]
  (when (seq tags)
    [:ul {:class "flex flex-wrap gap-x-3 gap-y-1"}
     (for [t tags]
       [:li [:a {:class "c-tag" :href (tag-url t)} t]])]))

;; ---------------------------------------------------------------------------
;; document shell

(defn- head [site {:keys [title description url og-type image noindex? extra-head inline-css?]}]
  (let [full-title (if (= title (:title site)) title (str title " · " (:title site)))
        description (or description (:description site))
        image (when image (if (str/starts-with? image "http") image (abs-url site image)))]
    [:head
     [:meta {:charset "utf-8"}]
     [:meta {:name "viewport" :content "width=device-width, initial-scale=1"}]
     [:title full-title]
     [:meta {:name "description" :content description}]
     [:link {:rel "canonical" :href (abs-url site url)}]
     (when noindex? [:meta {:name "robots" :content "noindex"}])
     ;; OpenGraph / social cards
     [:meta {:property "og:site_name" :content (:title site)}]
     [:meta {:property "og:title" :content title}]
     [:meta {:property "og:description" :content description}]
     [:meta {:property "og:type" :content (or og-type "website")}]
     [:meta {:property "og:url" :content (abs-url site url)}]
     (when image [:meta {:property "og:image" :content image}])
     [:meta {:name "twitter:card" :content (if image "summary_large_image" "summary")}]
     [:link {:rel "alternate" :type "application/atom+xml" :title (:title site) :href "/feed.xml"}]
     [:link {:rel "preconnect" :href "https://fonts.googleapis.com"}]
     [:link {:rel "preconnect" :href "https://fonts.gstatic.com" :crossorigin ""}]
     [:link {:rel "stylesheet" :href (:fonts-url site)}]
     (when-not inline-css? [:link {:rel "stylesheet" :href "/css/site.css"}])
     extra-head
     ;; Lets ES modules import Three.js by bare name; must precede any module script.
     (when-let [three (:three-url site)]
       [:script {:type "importmap"}
        (h/raw (str "{\"imports\": {\"three\": \"" three "build/three.module.js\", "
                    "\"three/addons/\": \"" three "examples/jsm/\"}}"))])
     [:script {:type "module" :src (:datastar-url site)}]]))

(defn html-page
  "A complete HTML document as a string. `opts` feed <head>; `body` is Hiccup."
  [site opts body]
  (str "<!DOCTYPE html>\n"
       (h/html {:mode :html}
               [:html {:lang (:lang site "en")}
                (head site opts)
                body])))

(defn- masthead [site current]
  [:header {:class "c-masthead"}
   [:div {:class "mx-auto flex max-w-6xl flex-wrap items-baseline justify-between gap-4 px-6 py-5"}
    [:a {:class "c-masthead__name" :href "/"} (:title site)]
    [:nav {:class "c-masthead__nav flex gap-6" :aria-label "Main"}
     (for [[k href label] [[:writing "/" "Writing"] [:talks "/talks/" "Talks"]
                           [:tags "/tags/" "Tags"] [:feed "/feed.xml" "Feed"]]]
       [:a {:href href :class (when (= k current) "is-current")} label])]]])

(defn- footer [site]
  [:footer {:class "c-footer"}
   [:div {:class "mx-auto flex max-w-6xl flex-wrap justify-between gap-4 px-6 py-10"}
    [:p (:title site) " · " [:a {:href (get-in site [:author :url])} (get-in site [:author :name])]]
    [:p [:a {:href "/feed.xml"} "Atom feed"] " · " [:a {:href "/tags/"} "Tags"]]]])

(defn shell
  "Masthead + main + footer, used by every blog page (not talks)."
  [site {:keys [current] :as opts} & body]
  (html-page site opts
             [:body {:class "c-page"}
              (masthead site current)
              (into [:main {:id "main" :class "mx-auto max-w-6xl px-6"}] body)
              (footer site)]))

;; ---------------------------------------------------------------------------
;; listings

(defn- post-entry [{:keys [meta url body kind]}]
  [:li {:class "c-entry"}
   [:div {:class "c-entry__date"}
    [:time {:datetime (str (:date meta))} (fmt-date (:date meta) "MMM d")]]
   [:div {:class "c-entry__main"}
    [:h3 {:class "c-entry__title"}
     [:a {:href url} (:title meta)]
     (when (:draft meta) [:span {:class "c-badge c-badge--draft"} "draft"])
     (when (= kind :talk) [:span {:class "c-badge"} "talk"])]
    (when (:summary meta) [:p {:class "c-entry__summary"} (:summary meta)])
    [:div {:class "c-entry__meta"}
     (when body [:span (str (reading-minutes body) " min read")])
     (tag-list (:tags meta))]]])

(defn- by-year [docs]
  (->> docs
       (group-by #(some-> % :meta :date .getYear))
       (sort-by key >)))

(defn index-page [site posts talks]
  (shell site {:title (:title site) :url "/" :current :writing}
         [:section {:class "c-hero"}
          [:p {:class "c-kicker"} "Writing & talks"]
          [:h1 {:class "c-hero__title"} (:tagline site)]]
         [:div {:class "grid gap-16 pb-24 lg:grid-cols-[minmax(0,1fr)_18rem]"}
          [:section {:aria-label "Posts"}
           (if (empty? posts)
             [:p {:class "c-empty"} "Nothing here yet."]
             (for [[year docs] (by-year posts)]
               [:div {:class "c-year"}
                [:h2 {:class "c-year__label"} year]
                [:ol {:class "c-entries"} (map post-entry docs)]]))]
          [:aside {:class "c-aside"}
           [:h2 {:class "c-kicker"} "Talks"]
           (if (empty? talks)
             [:p {:class "c-empty"} "None yet."]
             [:ul {:class "space-y-5"}
              (for [{:keys [meta url]} talks]
                [:li
                 [:a {:class "c-aside__link" :href url} (:title meta)]
                 [:div {:class "c-aside__meta"}
                  (str/join " · " (remove nil? [(:event meta) (fmt-date (:date meta) "MMM yyyy")]))]])])
           [:a {:class "c-more" :href "/talks/"} "All talks →"]]]))

(defn talks-page [site talks]
  (shell site {:title "Talks" :url "/talks/" :current :talks}
         [:section {:class "c-hero c-hero--small"}
          [:p {:class "c-kicker"} "Talks"]
          [:h1 {:class "c-hero__title"} "Slides, code and diagrams from talks."]
          [:p {:class "c-hero__dek"} "Each talk is a single page. Use the arrow keys to step through it, and press F for fullscreen."]]
         [:ol {:class "c-entries pb-24"}
          (for [{:keys [meta url]} talks]
            [:li {:class "c-entry"}
             [:div {:class "c-entry__date"} (fmt-date (:date meta) "MMM yyyy")]
             [:div {:class "c-entry__main"}
              [:h3 {:class "c-entry__title"} [:a {:href url} (:title meta)]
               (when (:draft meta) [:span {:class "c-badge c-badge--draft"} "draft"])]
              (when (:summary meta) [:p {:class "c-entry__summary"} (:summary meta)])
              [:div {:class "c-entry__meta"}
               (when (:event meta) [:span (:event meta)])
               (tag-list (:tags meta))]]])]))

(defn tags-index-page [site tag->docs]
  (shell site {:title "Tags" :url "/tags/" :current :tags}
         [:section {:class "c-hero c-hero--small"}
          [:p {:class "c-kicker"} "Index"]
          [:h1 {:class "c-hero__title"} "Tags"]]
         [:ul {:class "c-tag-cloud pb-24"}
          (for [[tag docs] (sort-by key tag->docs)]
            [:li [:a {:href (tag-url tag)} tag [:span {:class "c-tag-cloud__n"} (count docs)]]])]))

(defn tag-page [site tag docs]
  (shell site {:title (str "Tagged “" tag "”") :url (tag-url tag) :current :tags}
         [:section {:class "c-hero c-hero--small"}
          [:p {:class "c-kicker"} [:a {:href "/tags/"} "Tags"] " / "]
          [:h1 {:class "c-hero__title"} tag]]
         [:ol {:class "c-entries pb-24"} (map post-entry docs)]))

(defn not-found-page [site]
  (shell site {:title "Not found" :url "/404.html" :noindex? true}
         [:section {:class "c-hero"}
          [:p {:class "c-kicker"} "404"]
          [:h1 {:class "c-hero__title"} "There's nothing at this address."]
          [:p {:class "c-hero__dek"} [:a {:href "/"} "Go back to the front page →"]]]))

;; ---------------------------------------------------------------------------
;; post

(defn post-page
  "`outdated-hiccup` is the rendered :outdated note (Markdown), if any."
  [site {:keys [meta url body]} content-hiccup outdated-hiccup]
  (let [{:keys [title summary date tags outdated draft clark-version image]} meta
        clark (clark-label clark-version)]
    (shell site {:title title :description summary :url url :og-type "article" :image image
                 :noindex? draft :current :writing
                 :extra-head (list [:meta {:property "article:published_time" :content (str date)}]
                                   (for [t tags] [:meta {:property "article:tag" :content t}]))}
           [:article {:class "c-post"}
            [:header {:class "c-post__header"}
             [:p {:class "c-kicker"} (interpose " · " (for [t tags] [:a {:href (tag-url t)} t]))]
             [:h1 {:class "c-post__title"} title]
             (when summary [:p {:class "c-post__dek"} summary])
             [:div {:class "c-post__byline"}
              [:span (get-in site [:author :name])]
              [:time {:datetime (str date)} (fmt-date date)]
              [:span (str (reading-minutes body) " min read")]
              (when clark [:span {:class "c-post__clark" :title "Examples were run against this Clark version"}
                           "Clark " clark])]]
            (when draft
              [:div {:class "c-banner c-banner--draft"} [:strong "Draft. "] "Not included in the production build."])
            (when outdated
              [:div {:class "c-banner c-banner--outdated" :role "note"}
               [:strong "This post may be out of date. "]
               (or outdated-hiccup "Clark has changed since it was written, and some examples may behave differently.")])
            [:div {:class "c-post__body prose"} content-hiccup]
            [:footer {:class "c-post__footer"}
             (tag-list tags)
             [:a {:class "c-more" :href "/"} "← All writing"]]])))
