(ns blog.build
  "The static build: content/ + styles/ + static/ → public/.

  Reads committed outputs.edn files and never runs example code, so it needs
  only Babashka and the Tailwind binary."
  (:require [babashka.fs :as fs]
            [blog.components :as components]
            [blog.content :as content]
            [blog.feeds :as feeds]
            [blog.layouts :as layouts]
            [blog.markdown :as markdown]
            [blog.outputs :as outputs]
            [blog.scene :as scene]
            [blog.tailwind :as tailwind]
            [blog.talks :as talks]
            [blog.ui :as ui]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(defn site-config [] (edn/read-string (slurp "site.edn")))

(defn- write! [out-dir url s]
  (let [f (if (str/ends-with? url "/")
            (fs/path out-dir (subs url 1) "index.html")
            (fs/path out-dir (subs url 1)))]
    (fs/create-dirs (fs/parent f))
    (spit (fs/file f) s)))

(defn- copy-doc-assets!
  "Copies everything in a document's directory except index.md, outputs.edn
  and scene.edn (images, downloads) next to its page."
  [out-dir {:keys [dir url]}]
  (doseq [f (fs/glob dir "**")
          :when (and (fs/regular-file? f)
                     (not (#{"index.md" "outputs.edn" "scene.edn"} (str (fs/file-name f)))))]
    (let [dest (fs/path out-dir (subs url 1) (str (fs/relativize dir f)))]
      (fs/create-dirs (fs/parent dest))
      (fs/copy f dest {:replace-existing true}))))

(defn- doc-env [doc warn!]
  {:doc        doc
   :outputs    (outputs/results doc)
   :components components/registry
   :warn!      warn!})

(defn render-body
  "Document Markdown → Hiccup, with its captured outputs available."
  [doc warn!]
  (binding [markdown/*env* (doc-env doc warn!)
            ui/*ids* (atom 0)]
    (markdown/render (:body doc))))

(defn build!
  "Builds the site into `out-dir`. With `drafts?`, drafts are included and
  CSS isn't minified (for the dev server)."
  [{:keys [drafts? out-dir] :or {out-dir "public"}}]
  (let [t0       (System/currentTimeMillis)
        site     (site-config)
        warnings (atom [])
        posts    (content/load-docs :post {:include-drafts? drafts?})
        talk-docs (content/load-docs :talk {:include-drafts? drafts?})]
    (fs/delete-tree out-dir)
    (fs/create-dirs out-dir)
    (when (fs/directory? "static")
      (fs/copy-tree "static" out-dir {:replace-existing true}))

    ;; CSS first: talk pages inline it.
    (let [css-file (str (fs/path out-dir "css" "site.css"))]
      (tailwind/compile! {:version (:tailwind-version site) :out css-file :minify? (not drafts?)})

      (doseq [doc (concat posts talk-docs)]
        (let [warn! (fn [msg] (swap! warnings conj [(:path doc) msg]))]
          (doseq [problem (content/missing-keys doc)] (warn! problem))
          (write! out-dir (:url doc)
                  (case (:kind doc)
                    :post (if (= :scene (get-in doc [:meta :layout]))
                            (scene/scene-page site doc (render-body doc warn!) warn!)
                            (layouts/post-page site doc (render-body doc warn!)
                                             (let [o (get-in doc [:meta :outdated])]
                                               (when (string? o) (markdown/render o)))))
                    :talk (binding [markdown/*env* (doc-env doc warn!)]
                            (talks/talk-page site doc (slurp css-file)))))
          (copy-doc-assets! out-dir doc))))

    ;; listings
    (let [tag->docs (->> (concat posts talk-docs)
                         (mapcat (fn [d] (for [t (get-in d [:meta :tags])] [t d])))
                         (reduce (fn [m [t d]] (update m t (fnil conj []) d)) {}))]
      (write! out-dir "/" (layouts/index-page site posts talk-docs))
      (write! out-dir "/talks/" (layouts/talks-page site talk-docs))
      (write! out-dir "/tags/" (layouts/tags-index-page site tag->docs))
      (doseq [[tag docs] tag->docs]
        (write! out-dir (layouts/tag-url tag) (layouts/tag-page site tag docs)))
      (write! out-dir "/404.html" (layouts/not-found-page site))
      (write! out-dir "/feed.xml" (feeds/atom-feed site (remove #(get-in % [:meta :draft]) posts)))
      (write! out-dir "/sitemap.xml"
              (feeds/sitemap site (concat [{:url "/"} {:url "/talks/"} {:url "/tags/"}]
                                          (for [t (sort (keys tag->docs))] {:url (layouts/tag-url t)})
                                          (for [d (concat posts talk-docs)
                                                :when (not (get-in d [:meta :draft]))]
                                            {:url (:url d) :date (get-in d [:meta :date])}))))
      (write! out-dir "/robots.txt" (str "User-agent: *\nAllow: /\nSitemap: " (:base-url site) "/sitemap.xml\n")))

    ;; GitHub Pages: serve files as-is (no Jekyll), optional custom domain
    (spit (fs/file out-dir ".nojekyll") "")
    (when-let [domain (:domain site)]
      (spit (fs/file out-dir "CNAME") (str domain "\n")))

    (doseq [[path msg] @warnings]
      (println (str "WARN " path ": " msg)))
    (println (format "Built %d post(s), %d talk(s) into %s/ in %d ms%s"
                     (count posts) (count talk-docs) out-dir (- (System/currentTimeMillis) t0)
                     (if (seq @warnings) (str " with " (count @warnings) " warning(s)") "")))
    {:warnings @warnings}))
