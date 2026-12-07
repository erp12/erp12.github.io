(ns blog.cli
  "Entry points for the bb tasks in bb.edn."
  (:require [babashka.fs :as fs]
            [blog.build :as build]
            [blog.content :as content]
            [blog.dev :as dev]
            [blog.examples :as examples]
            [blog.tailwind :as tailwind]
            [clojure.string :as str])
  (:import [java.time LocalDate]))

(defn- fail! [msg]
  (binding [*out* *err*] (println msg))
  (System/exit 1))

(defn build [args]
  (build/build! {:drafts? (boolean (some #{"--drafts"} args))}))

(defn serve [args]
  (dev/serve! {:port (or (some->> args (drop-while #(not= "--port" %)) second parse-long) 8080)}))

(defn examples [args]
  (try
    (examples/-main (build/site-config) args)
    (catch clojure.lang.ExceptionInfo e
      (fail! (ex-message e)))))

(defn- post-template [slug]
  (str "{:title   \"" (str/join " " (map str/capitalize (str/split slug #"-"))) "\"\n"
       " :date    \"" (LocalDate/now) "\"\n"
       " :summary \"One sentence for the index, feeds and social cards.\"\n"
       " :tags    [\"clark\"]\n"
       " ;; Clark the :run blocks run against: {:git/tag \"v0.1.0\" :git/sha \"abc1234\"},\n"
       " ;; a sha string, or a path. Defaults to :default-clark in site.edn.\n"
       " #_#_:clark-version {:local/root \"../clark\"}\n"
       " :draft   true}\n\n"
       "Text before the first shot opens the post, over the whole scene.\n\n"
       "```clojure :scene\n"
       "{:meshes [{:id :client :label \"Client\" :at [0 0] :size [2 1 2] :color :blue\n"
       "           :details \"Markdown shown when the mesh is clicked.\"}]}\n"
       "```\n\n"
       "```clojure :shot\n{:focus [:client :server] :text :left}\n```\n\n"
       "## First section\n\n"
       "Scene elements appear in the section that defines them.\n\n"
       "```clojure :scene\n"
       "{:meshes [{:id :server :label \"Server\" :at [6 0] :size [2 2 2] :color :orange}]\n"
       " :edges [{:from :client :to :server :color :blue}]}\n"
       "```\n\n"
       "Code fences tagged `clojure :run` are run by `bb examples " slug "`.\n"))

(defn new-post [[slug]]
  (let [dir (fs/path content/posts-dir (str slug))]
    (cond
      (nil? slug) (fail! "Usage: bb new-post <slug>")
      (not (re-matches #"[a-z0-9]+(?:-[a-z0-9]+)*" slug)) (fail! "Slugs are lowercase words joined by hyphens, e.g. reading-parquet")
      (fs/exists? dir) (fail! (str dir " already exists"))
      :else (do (fs/create-dirs dir)
                (spit (fs/file dir "index.md") (post-template slug))
                (println "Created" (str dir "/index.md"))))))

(defn tailwind-install []
  (println (tailwind/install! (:tailwind-version (build/site-config)))))

(defn clean []
  (fs/delete-tree "public")
  (println "Deleted public/"))
