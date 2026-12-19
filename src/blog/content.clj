(ns blog.content
  "Reads posts from content/posts/. Each post is a directory whose index.md
  starts with an EDN map of front matter, followed by Markdown."
  (:require [babashka.fs :as fs]
            [clojure.edn :as edn]
            [clojure.string :as str])
  (:import [java.io PushbackReader StringReader]
           [java.time LocalDate]))

(def posts-dir "content/posts")

(defn- split-front-matter
  "Returns [front-matter-map markdown-body]."
  [s]
  (let [rdr (PushbackReader. (StringReader. (str/triml s)))
        fm  (edn/read rdr)]
    (when-not (map? fm)
      (throw (ex-info "index.md must start with an EDN map of front matter" {})))
    [fm (slurp rdr)]))

(defn load-post
  "Reads the post in `dir`. Returns {:slug :dir :path :url :meta :body}.
  :date in :meta is a LocalDate and :tags are lower-case."
  [dir]
  (let [path (fs/path dir "index.md")
        slug (str (fs/file-name dir))
        [fm body] (try (split-front-matter (slurp (fs/file path)))
                       (catch Exception e
                         (throw (ex-info (str "Could not read the front matter in " path ": " (ex-message e))
                                         {:path (str path)} e))))]
    {:slug slug
     :dir  (str dir)
     :path (str path)
     :url  (str "/posts/" slug "/")
     :meta (-> fm
               (update :date #(some-> % LocalDate/parse))
               (update :tags #(vec (distinct (map str/lower-case %)))))
     :body body}))

(defn load-posts
  "All posts, newest first. Drafts are left out unless `drafts?`."
  [drafts?]
  (->> (when (fs/directory? posts-dir) (fs/list-dir posts-dir))
       (filter #(fs/exists? (fs/path % "index.md")))
       (map load-post)
       (remove #(and (get-in % [:meta :draft]) (not drafts?)))
       (sort-by (juxt #(or (get-in % [:meta :date]) LocalDate/MIN) :slug))
       reverse
       vec))

(defn find-post
  "The post with `slug`, drafts included, or nil."
  [slug]
  (let [dir (fs/path posts-dir slug)]
    (when (fs/exists? (fs/path dir "index.md"))
      (load-post dir))))

(defn missing-keys
  "Front matter problems worth warning about."
  [{:keys [meta]}]
  (cond-> []
    (str/blank? (:title meta)) (conj ":title is missing")
    (nil? (:date meta))        (conj ":date is missing")
    (empty? (:tags meta))      (conj ":tags is empty")))

(defn outputs-path [post] (str (fs/path (:dir post) "outputs.edn")))

(defn outputs
  "The post's outputs.edn (written by `bb examples`), or {}."
  [post]
  (let [p (outputs-path post)]
    (if (fs/exists? p) (edn/read-string (slurp p)) {})))
