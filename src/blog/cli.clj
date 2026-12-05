(ns blog.cli
  "Entry points for the bb tasks in bb.edn."
  (:require [babashka.fs :as fs]
            [blog.build :as build]
            [blog.dev :as dev]
            [blog.examples :as examples]
            [blog.tailwind :as tailwind]
            [clojure.string :as str])
  (:import [java.time LocalDate]))

(defn- flag? [args f] (some #{f} args))

(defn- opt [args k]
  (some->> args (drop-while #(not= k %)) second))

(defn- fail! [msg]
  (binding [*out* *err*] (println msg))
  (System/exit 1))

(defn build [args]
  (build/build! {:drafts? (boolean (flag? args "--drafts"))}))

(defn serve [args]
  (dev/serve! {:port (or (some-> (opt args "--port") parse-long) 8080)}))

(defn watch [args]
  (dev/watch! {:drafts? (boolean (flag? args "--drafts"))}))

(defn examples [args]
  (try
    (examples/-main (build/site-config) args)
    (catch clojure.lang.ExceptionInfo e
      (fail! (ex-message e)))))

(defn- titleize [slug]
  (str/join " " (map str/capitalize (str/split slug #"-"))))

(defn- new-doc! [kind args template]
  (let [slug (first args)
        dir  (fs/path (if (= kind :post) "content/posts" "content/talks") (str slug))]
    (cond
      (nil? slug) (fail! (str "Usage: bb new-" (name kind) " <slug>"))
      (not (re-matches #"[a-z0-9]+(?:-[a-z0-9]+)*" slug)) (fail! "Slugs are lowercase words joined by hyphens, e.g. reading-parquet")
      (fs/exists? dir) (fail! (str dir " already exists"))
      :else (do (fs/create-dirs dir)
                (spit (fs/file dir "index.md") (template slug))
                (println "Created" (str (fs/path dir "index.md")))))))

(defn new-post [args]
  (new-doc! :post args
            (fn [slug]
              (str "{:title   \"" (titleize slug) "\"\n"
                   " :date    \"" (LocalDate/now) "\"\n"
                   " :summary \"One sentence for the index, feeds and social cards.\"\n"
                   " :tags    [\"clark\"]\n"
                   " :layout  :post\n"
                   " ;; Clark the :run blocks were captured against: {:git/tag \"v0.1.0\" :git/sha \"abc1234\"},\n"
                   " ;; a sha string, or a path. Defaults to ../clark (see site.edn).\n"
                   " #_#_:clark-version {:local/root \"../clark\"}\n"
                   " :draft   true}\n\n"
                   "Write here. Code fences tagged `clojure :run` are executed by `bb examples " slug "`.\n"))))

(defn new-talk [args]
  (new-doc! :talk args
            (fn [slug]
              (str "{:title   \"" (titleize slug) "\"\n"
                   " :date    \"" (LocalDate/now) "\"\n"
                   " :event   \"Conference or meetup\"\n"
                   " :summary \"What the talk is about.\"\n"
                   " :tags    [\"clark\"]\n"
                   " :draft   true}\n\n"
                   "# First slide\n\n---\n\n# Second slide\n"))))

(defn tailwind-install []
  (println (tailwind/install! (:tailwind-version (build/site-config)))))

(defn clean []
  (fs/delete-tree "public")
  (println "Deleted public/"))
