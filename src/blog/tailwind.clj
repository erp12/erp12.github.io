(ns blog.tailwind
  "Runs the Tailwind v4 standalone CLI: a single binary, no Node. The official
  first-party plugins, including @tailwindcss/typography, are built into the
  binary, so `@plugin \"@tailwindcss/typography\"` works without npm.

  Where the binary comes from, in order:
    1. $TAILWIND_BIN
    2. .bin/tailwindcss-v<version>, downloaded on first use (version in site.edn)"
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]))

(defn- asset-name []
  (let [os   (str/lower-case (System/getProperty "os.name"))
        arch (str/lower-case (System/getProperty "os.arch"))
        os'  (cond (str/includes? os "mac") "macos"
                   (str/includes? os "win") "windows"
                   :else "linux")
        arch' (if (#{"aarch64" "arm64"} arch) "arm64" "x64")]
    (str "tailwindcss-" os' "-" arch' (when (= os' "windows") ".exe"))))

(defn- local-path [version]
  (str (fs/path ".bin" (str "tailwindcss-v" version (when (fs/windows?) ".exe")))))

(defn install!
  "Downloads the pinned standalone CLI into .bin/ unless it's already there."
  [version]
  (let [dest (local-path version)]
    (when-not (fs/exists? dest)
      (fs/create-dirs ".bin")
      (let [url (str "https://github.com/tailwindlabs/tailwindcss/releases/download/v"
                     version "/" (asset-name))]
        (println "Downloading" url)
        (p/shell "curl" "-fsSL" "--retry" "3" "-o" dest url)
        (when-not (fs/windows?)
          (fs/set-posix-file-permissions dest "rwxr-xr-x"))))
    dest))

(defn binary [version]
  (or (System/getenv "TAILWIND_BIN")
      (install! version)))

(defn compile!
  "Compiles styles/site.css to `out`."
  [{:keys [version out minify?]}]
  (fs/create-dirs (fs/parent out))
  (let [{:keys [exit err]}
        (apply p/shell {:continue true :err :string :out :string}
               (cond-> [(binary version) "-i" "styles/site.css" "-o" (str out)]
                 minify? (conj "--minify")))]
    (when-not (zero? exit)
      (binding [*out* *err*] (println err))
      (throw (ex-info "Tailwind failed" {:exit exit})))))
