(ns blog.build
  "Builds the site from content/, styles/ and static/ into public/. Reads
  committed outputs.edn files and never runs example code, so it needs only
  Babashka and the Tailwind binary."
  (:require [babashka.fs :as fs]
            [blog.content :as content]
            [blog.feeds :as feeds]
            [blog.layouts :as layouts]
            [blog.markdown :as markdown]
            [blog.post :as post]
            [blog.tailwind :as tailwind]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(defn site-config [] (edn/read-string (slurp "site.edn")))

(defn- write! [out-dir url s]
  (let [f (fs/path out-dir (subs url 1) (if (str/ends-with? url "/") "index.html" ""))]
    (fs/create-dirs (fs/parent f))
    (spit (fs/file f) s)))

(defn- copy-post-assets!
  "Copies a post's other files (images, downloads) next to its page."
  [out-dir {:keys [dir url]}]
  (doseq [f (fs/glob dir "**")
          :when (and (fs/regular-file? f)
                     (not (#{"index.md" "outputs.edn" "scene.edn"} (str (fs/file-name f)))))]
    (let [dest (fs/path out-dir (subs url 1) (str (fs/relativize dir f)))]
      (fs/create-dirs (fs/parent dest))
      (fs/copy f dest {:replace-existing true}))))

(defn- render-post
  "The post's page. Problems are passed to `warn!`."
  [site post warn!]
  (doseq [problem (content/missing-keys post)] (warn! problem))
  (binding [markdown/*env* {:post    post
                            :outputs (:results (content/outputs post) {})
                            :warn!   warn!}]
    (post/post-page site post)))

(defn build!
  "Builds the site into `out-dir`. With `drafts?`, drafts are included and
  CSS isn't minified."
  [{:keys [drafts? out-dir] :or {out-dir "public"}}]
  (let [t0       (System/currentTimeMillis)
        site     (site-config)
        warnings (atom [])
        posts    (content/load-posts drafts?)
        tag->posts (->> (for [p posts, t (get-in p [:meta :tags])] [t p])
                        (reduce (fn [m [t p]] (update m t (fnil conj []) p)) {}))
        published  (remove #(get-in % [:meta :draft]) posts)]
    (fs/delete-tree out-dir)
    (fs/create-dirs out-dir)
    (when (fs/directory? "static")
      (fs/copy-tree "static" out-dir {:replace-existing true}))
    (tailwind/compile! {:version (:tailwind-version site)
                        :out     (str (fs/path out-dir "css" "site.css"))
                        :minify? (not drafts?)})

    (doseq [p posts]
      (write! out-dir (:url p) (render-post site p #(swap! warnings conj [(:path p) %])))
      (copy-post-assets! out-dir p))

    (write! out-dir "/" (layouts/index-page site posts))
    (write! out-dir "/tags/" (layouts/tags-index-page site tag->posts))
    (doseq [[tag tagged] tag->posts]
      (write! out-dir (layouts/tag-url tag) (layouts/tag-page site tag tagged)))
    (write! out-dir "/404.html" (layouts/not-found-page site))
    (write! out-dir "/feed.xml" (feeds/atom-feed site published))
    (write! out-dir "/sitemap.xml"
            (feeds/sitemap site (concat [{:url "/"} {:url "/tags/"}]
                                        (for [t (sort (keys tag->posts))] {:url (layouts/tag-url t)})
                                        (for [p published] {:url (:url p) :date (get-in p [:meta :date])}))))
    (write! out-dir "/robots.txt" (str "User-agent: *\nAllow: /\nSitemap: " (:base-url site) "/sitemap.xml\n"))
    ;; GitHub Pages: serve files as they are (no Jekyll), on an optional custom domain
    (spit (fs/file out-dir ".nojekyll") "")
    (when-let [domain (:domain site)]
      (spit (fs/file out-dir "CNAME") (str domain "\n")))

    (doseq [[path msg] @warnings]
      (println (str "WARN " path ": " msg)))
    (println (format "Built %d post(s) into %s/ in %d ms%s"
                     (count posts) out-dir (- (System/currentTimeMillis) t0)
                     (if (seq @warnings) (str " with " (count @warnings) " warning(s)") "")))
    {:warnings @warnings}))
