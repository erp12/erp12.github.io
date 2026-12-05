(ns blog.content
  "Loading posts and talks from content/.

  Every document is a directory with an index.md that starts with an EDN map
  (the front matter), followed by Markdown:

      {:title \"Hello\" :date \"2026-12-05\" :tags [\"clark\"]}

      # Body starts here

  Captured example outputs live next to it in outputs.edn."
  (:require [babashka.fs :as fs]
            [clojure.edn :as edn]
            [clojure.string :as str])
  (:import [java.io PushbackReader StringReader]
           [java.time LocalDate ZoneOffset]
           [java.util Date]))

(def kinds
  {:post {:dir "content/posts" :url-prefix "/posts/" :default-layout :post}
   :talk {:dir "content/talks" :url-prefix "/talks/" :default-layout :talk}})

(defn split-front-matter
  "Returns [front-matter-map markdown-body]. A file that doesn't start with `{`
  has no front matter."
  [s]
  (let [s (str/triml s)]
    (if (str/starts-with? s "{")
      (let [rdr  (PushbackReader. (StringReader. s))
            fm   (edn/read rdr)
            body (slurp rdr)]
        (when-not (map? fm)
          (throw (ex-info "Front matter must be an EDN map" {:front-matter fm})))
        [fm body])
      [{} s])))

(defn ->local-date
  "Accepts \"2026-12-05\", #inst or a LocalDate."
  [d]
  (cond
    (nil? d)              nil
    (instance? LocalDate d) d
    (instance? Date d)    (.toLocalDate (.atOffset (.toInstant ^Date d) ZoneOffset/UTC))
    (string? d)           (LocalDate/parse (subs d 0 (min 10 (count d))))
    :else (throw (ex-info "Unrecognized :date" {:date d}))))

(defn- normalize-tags [tags]
  (->> (if (string? tags) [tags] tags)
       (map (comp str/lower-case str/trim name))
       (remove str/blank?)
       distinct
       vec))

(defn load-doc
  "Reads one document directory. Returns a map with :kind :slug :dir :meta
  :body :url."
  [kind dir]
  (let [{:keys [url-prefix default-layout]} (kinds kind)
        path (fs/path dir "index.md")
        slug (str (fs/file-name dir))
        [fm body] (try (split-front-matter (slurp (fs/file path)))
                       (catch Exception e
                         (throw (ex-info (str "Could not read front matter in " path ": " (ex-message e))
                                         {:path (str path)} e))))
        meta (-> fm
                 (update :date ->local-date)
                 (update :tags normalize-tags)
                 (update :layout #(or % default-layout)))]
    {:kind kind
     :slug slug
     :dir  (str dir)
     :path (str path)
     :meta meta
     :body body
     :url  (str url-prefix slug "/")}))

(defn doc-dirs [kind]
  (let [root (:dir (kinds kind))]
    (when (fs/directory? root)
      (->> (fs/list-dir root)
           (filter #(fs/exists? (fs/path % "index.md")))
           (sort-by str)))))

(defn load-docs
  "All documents of `kind`, newest first. Drafts are dropped unless
  `include-drafts?`."
  [kind {:keys [include-drafts?]}]
  (->> (doc-dirs kind)
       (map #(load-doc kind %))
       (remove #(and (get-in % [:meta :draft]) (not include-drafts?)))
       (sort-by (fn [d] [(or (get-in d [:meta :date]) LocalDate/MIN) (:slug d)]))
       reverse
       vec))

(defn find-doc
  "Looks a document up by slug (posts first, then talks) or by a path to its
  directory or index.md."
  [target]
  (let [p (fs/path target)
        p (if (= "index.md" (str (fs/file-name p))) (fs/parent p) p)]
    (or (when (fs/exists? (fs/path p "index.md"))
          (let [abs  (fs/canonicalize p)
                kind (some (fn [[k {:keys [dir]}]]
                             (when (and (fs/exists? dir)
                                        (= (fs/canonicalize dir) (fs/parent abs)))
                               k))
                           kinds)]
            (load-doc (or kind :post) p)))
        (some (fn [kind]
                (let [dir (fs/path (:dir (kinds kind)) target)]
                  (when (fs/exists? (fs/path dir "index.md"))
                    (load-doc kind dir))))
              [:post :talk]))))

(defn missing-keys
  "Front matter problems worth warning about."
  [{:keys [kind meta]}]
  (cond-> []
    (str/blank? (:title meta)) (conj ":title is missing")
    (nil? (:date meta))        (conj ":date is missing")
    (and (= kind :post) (empty? (:tags meta))) (conj ":tags is empty")))
