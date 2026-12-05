(ns blog.feeds
  "Atom feed and sitemap.

  Written with a tiny Hiccup-style XML emitter instead of clojure.data.xml:
  data.xml treats a literal :xmlns attribute as a namespaced attribute
  (emitting xmlns:a=…), which leaves every element outside the Atom namespace
  and breaks feed readers."
  (:require [blog.layouts :as layouts]
            [clojure.string :as str]))

(defn- esc [s]
  (-> (str s)
      (str/replace "&" "&amp;") (str/replace "<" "&lt;")
      (str/replace ">" "&gt;") (str/replace "\"" "&quot;")))

(defn- emit
  "[:tag {attrs} & children] → XML string. Seqs are spliced; nil is skipped."
  [node]
  (cond
    (nil? node) ""
    (seq? node) (apply str (map emit node))
    (vector? node)
    (let [[tag & more] node
          [attrs children] (if (map? (first more)) [(first more) (rest more)] [{} more])
          attr-str (apply str (for [[k v] attrs :when (some? v)] (str " " (name k) "=\"" (esc v) "\"")))]
      (if (empty? (remove nil? children))
        (str "<" (name tag) attr-str "/>")
        (str "<" (name tag) attr-str ">" (apply str (map emit children)) "</" (name tag) ">")))
    :else (esc node)))

(defn- xml-doc [root]
  (str "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" (emit root) "\n"))

(defn- instant [d] (str d "T00:00:00Z"))

(defn atom-feed
  "Atom 1.0 feed of the newest posts. Entries carry the summary and a link;
  the full HTML would include interactive components that feed readers can't
  run."
  [site posts]
  (let [posts (take 30 posts)
        updated (or (some-> posts first :meta :date instant) "1970-01-01T00:00:00Z")]
    (xml-doc
     [:feed {:xmlns "http://www.w3.org/2005/Atom"}
      [:title (:title site)]
      [:subtitle (:tagline site)]
      [:link {:href (layouts/abs-url site "/feed.xml") :rel "self"}]
      [:link {:href (layouts/abs-url site "/")}]
      [:id (layouts/abs-url site "/")]
      [:updated updated]
      [:author [:name (get-in site [:author :name])] [:uri (get-in site [:author :url])]]
      (for [{:keys [meta url]} posts]
        [:entry
         [:title (:title meta)]
         [:link {:href (layouts/abs-url site url)}]
         [:id (layouts/abs-url site url)]
         [:published (instant (:date meta))]
         [:updated (instant (or (:updated meta) (:date meta)))]
         (for [t (:tags meta)] [:category {:term t}])
         [:summary (or (:summary meta) (:title meta))]])])))

(defn sitemap [site urls]
  (xml-doc
   [:urlset {:xmlns "http://www.sitemaps.org/schemas/sitemap/0.9"}
    (for [{:keys [url date]} urls]
      [:url
       [:loc (layouts/abs-url site url)]
       (when date [:lastmod (str date)])])]))
