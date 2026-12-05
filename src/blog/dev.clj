(ns blog.dev
  "Local dev server and file watcher.

  The watcher polls modification times (no extra dependency) and rebuilds in
  a fresh `bb build --drafts` process, so edits to src/*.clj take effect
  without restarting anything. There is no live reload: refresh the browser."
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]
            [org.httpkit.server :as http])
  (:import [java.net URLDecoder]))

(def watched ["content" "src" "styles" "static" "site.edn"])

(def ^:private content-types
  {"html" "text/html; charset=utf-8" "css" "text/css; charset=utf-8"
   "js" "text/javascript; charset=utf-8" "xml" "application/xml; charset=utf-8"
   "svg" "image/svg+xml" "png" "image/png" "jpg" "image/jpeg" "jpeg" "image/jpeg"
   "gif" "image/gif" "webp" "image/webp" "ico" "image/x-icon" "json" "application/json"
   "txt" "text/plain; charset=utf-8" "pdf" "application/pdf" "woff2" "font/woff2"})

(defn- file-response [f status]
  {:status  status
   :headers {"Content-Type" (get content-types (str/lower-case (or (fs/extension f) "")) "application/octet-stream")
             "Cache-Control" "no-store"}
   :body    (fs/file f)})

(defn handler
  "Serves `root` with clean URLs: /posts/x/ → /posts/x/index.html and
  /posts/x → 301 /posts/x/."
  [root]
  (fn [{:keys [uri]}]
    (let [path (URLDecoder/decode uri "UTF-8")
          f    (fs/path root (str/replace path #"^/+" ""))]
      (cond
        (str/includes? path "..") {:status 400 :body "bad path"}
        (and (fs/directory? f) (not (str/ends-with? path "/"))) {:status 301 :headers {"Location" (str uri "/")}}
        (and (fs/directory? f) (fs/exists? (fs/path f "index.html"))) (file-response (fs/path f "index.html") 200)
        (fs/regular-file? f) (file-response f 200)
        (fs/exists? (fs/path root "404.html")) (file-response (fs/path root "404.html") 404)
        :else {:status 404 :body "not found"}))))

(defn- snapshot []
  (into {}
        (for [w watched
              :when (fs/exists? w)
              f (if (fs/directory? w) (fs/glob w "**") [(fs/path w)])
              :when (fs/regular-file? f)]
          [(str f) (fs/file-time->millis (fs/last-modified-time f))])))

(defn- rebuild! [drafts?]
  (apply p/shell {:continue true} (cond-> ["bb" "build"] drafts? (conj "--drafts"))))

(defn watch!
  "Builds once, then rebuilds whenever a watched file changes. Blocks."
  [{:keys [drafts?]}]
  (rebuild! drafts?)
  (println "Watching" (str/join ", " watched) "for changes…")
  (loop [before (snapshot)]
    (Thread/sleep 400)
    (let [now (snapshot)]
      (when (not= before now)
        (let [changed (->> (keys (merge before now)) (filter #(not= (before %) (now %))) sort)]
          (println "\nChanged:" (str/join ", " (take 5 changed)) (if (> (count changed) 5) "…" ""))
          (rebuild! drafts?)))
      (recur now))))

(defn serve!
  "Starts the server on `port`, then watches (drafts included). Blocks."
  [{:keys [port] :or {port 8080}}]
  (http/run-server (handler "public") {:port port})
  (println (str "Serving public/ at http://localhost:" port "/"))
  (watch! {:drafts? true}))
