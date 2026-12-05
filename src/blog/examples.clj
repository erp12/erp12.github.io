(ns blog.examples
  "`bb examples`: run a document's `clojure :run` blocks on the JVM and store
  the results in its outputs.edn.

    bb examples <slug>...           capture (rewrites outputs.edn)
    bb examples --check [<slug>...] re-run and report drift; writes nothing
    bb examples --check --latest    …against the newest Clark, not the pinned one

  The work happens in a separate `clojure -X:examples` process (see deps.edn
  and examples/src/blog/examples/runner.clj). Clark is added to it with
  -Sdeps using the document's :clark-version:

    {:git/tag \"v0.3.0\" :git/sha \"abc1234\"} a release
    \"abc1234\"                                a bare git sha
    \"../clark\" or {:local/root \"../clark\"}  a local checkout
    (absent)                                 :default-clark from site.edn"
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [blog.content :as content]
            [blog.markdown :as markdown]
            [blog.outputs :as outputs]
            [clojure.edn :as edn]
            [clojure.string :as str])
  (:import [java.time Instant]
           [java.time.temporal ChronoUnit]))

(defn clark-coord
  "The tools.deps coordinate to run `doc` against."
  [site doc latest?]
  (let [{:keys [default-clark latest-clark clark-url]} (:examples site)
        v     (get-in doc [:meta :clark-version])
        coord (cond
                latest? latest-clark
                (nil? v) default-clark
                (map? v) v
                (and (string? v) (re-find #"^[./~]" v)) {:local/root v}
                (and (string? v) (re-matches #"[0-9a-f]{7,40}" v)) {:git/sha v}
                :else (throw (ex-info (str "Can't turn :clark-version " (pr-str v) " into a dependency. "
                                           "Use a path, a git sha, or {:git/tag \"v1.0.0\" :git/sha \"abc1234\"}.")
                                      {:clark-version v})))]
    (cond-> coord
      (and clark-url (:git/sha coord) (not (:git/url coord))) (assoc :git/url clark-url))))

(defn pinned-jdk
  "The JDK home pinned by the project's .sdkmanrc (java=<identifier>), if
  SDKMAN has it installed. `bb examples` runs the JVM with it, so the pin
  applies whether or not the current shell ran `sdk env`. Returns nil (with
  a warning when a pin exists but isn't installed) to fall back to the
  `java` on PATH."
  []
  (when (fs/exists? ".sdkmanrc")
    (when-let [id (second (re-find #"(?m)^\s*java\s*=\s*(\S+)" (slurp ".sdkmanrc")))]
      (let [sdkman (or (System/getenv "SDKMAN_DIR") (str (fs/path (fs/home) ".sdkman")))
            home   (fs/path sdkman "candidates" "java" id)]
        (if (fs/exists? (fs/path home "bin" "java"))
          (str home)
          (do (println (str "WARN .sdkmanrc pins java=" id " but it isn't installed under " sdkman
                            "; using the java on PATH. Install it with: sdk env install"))
              nil))))))

(defn- run-blocks!
  "Runs `blocks` in a fresh JVM. Returns {key result}."
  [site doc blocks coord]
  (when-not (fs/which "clojure")
    (throw (ex-info "The Clojure CLI (`clojure`) isn't on PATH. See https://clojure.org/guides/install_clojure" {})))
  (let [tmp (fs/create-dirs ".examples-tmp")
        in  (str (fs/path tmp (str (:slug doc) "-request.edn")))
        out (str (fs/path tmp (str (:slug doc) "-results.edn")))
        lib (get-in site [:examples :clark-lib])
        request {:doc        (:slug doc)
                 :timeout-ms (get-in site [:examples :timeout-ms] 120000)
                 :blocks     (mapv (fn [{:keys [key forms opts]}]
                                     {:key key :forms forms :throws? (boolean (:throws opts))})
                                   blocks)}]
    (fs/delete-if-exists out)
    (spit in (pr-str request))
    (println (str "→ " (:slug doc) ": " (count blocks) " block(s) against " (pr-str coord)))
    (let [jdk (pinned-jdk)
          _   (when jdk (println (str "  JDK " jdk " (from .sdkmanrc)")))
          {:keys [exit]} (p/shell (cond-> {:continue true}
                                    ;; the clojure script prefers $JAVA_CMD over java on PATH
                                    jdk (assoc :extra-env {"JAVA_HOME" jdk
                                                           "JAVA_CMD"  (str (fs/path jdk "bin" "java"))}))
                                  "clojure" "-Sdeps" (pr-str {:deps {lib coord}})
                                  "-X:examples" ":in" (pr-str in) ":out" (pr-str out))]
      (when (or (not (zero? exit)) (not (fs/exists? out)))
        (throw (ex-info (str "The examples JVM exited with " exit " for " (:slug doc)) {:exit exit})))
      (:results (edn/read-string (slurp out))))))

(defn- failed? [result] (and (:error? result) (not (:throws? result))))

(defn- normalize
  "Drops fields that change from run to run (timings)."
  [result]
  (update result :forms (fn [forms] (mapv #(dissoc % :ms) forms))))

(defn- first-line [s]
  (let [l (first (str/split-lines (str/trim (or s ""))))]
    (if (> (count l) 70) (str (subs l 0 67) "…") l)))

(defn- docs-with-blocks
  "Documents (drafts included) named by `targets`, or every document with
  :run blocks when `targets` is empty."
  [targets]
  (let [docs (if (seq targets)
               (mapv (fn [t] (or (content/find-doc t)
                                 (throw (ex-info (str "No post or talk named " t) {:target t}))))
                     targets)
               (concat (content/load-docs :post {:include-drafts? true})
                       (content/load-docs :talk {:include-drafts? true})))]
    (for [doc docs
          :let [blocks (markdown/runnable-blocks (markdown/parse (:body doc)))]
          :when (or (seq blocks) (seq targets))]
      [doc blocks])))

(defn capture!
  "Runs every :run block of each target and rewrites its outputs.edn.
  A block that fails unexpectedly keeps its previous output, if any."
  [site targets]
  (when (empty? targets)
    (throw (ex-info "Which post? Usage: bb examples <slug>... (or --check)" {})))
  (let [problems (atom 0)]
    (doseq [[doc blocks] (docs-with-blocks targets)]
      (if (empty? blocks)
        (println (str "· " (:slug doc) ": no `clojure :run` blocks"))
        (let [coord   (clark-coord site doc false)
              fresh   (run-blocks! site doc blocks coord)
              old     (outputs/results doc)
              merged  (into (sorted-map)
                            (keep (fn [{:keys [key code]}]
                                    (let [r (get fresh key)]
                                      (cond
                                        (not (failed? r)) [key r]
                                        :else (do (swap! problems inc)
                                                  (println (str "  ✗ " (first-line code)))
                                                  (doseq [f (:forms r) :when (:error f)
                                                          :let [e (:error f)]]
                                                    (println (str "    " (:class e) ": " (:message e)))
                                                    (when-let [c (:cause e)]
                                                      (println (str "    caused by " (:class c) ": " (:message c)))))
                                                  (when-let [prev (get old key)]
                                                    (println "    (kept the previously captured output)")
                                                    [key prev]))))))
                            blocks)]
          (outputs/write-file! doc {:clark       coord
                                    :captured-at (str (.truncatedTo (Instant/now) ChronoUnit/SECONDS))
                                    :results     merged})
          (println (str "  wrote " (outputs/path doc) " (" (count merged) " result(s))")))))
    (when (pos? @problems)
      (println (str @problems " block(s) failed. Mark a block `:run :throws` if the exception is the point."))
      (System/exit 1))))

(defn check!
  "Re-runs blocks and reports documents whose output would change. Never
  writes. Exits 1 when anything drifted, so it can gate a scheduled job."
  [site targets latest?]
  (let [drifted (atom [])]
    (doseq [[doc blocks] (docs-with-blocks targets)
            :when (seq blocks)]
      (let [coord (clark-coord site doc latest?)
            fresh (run-blocks! site doc blocks coord)
            old   (outputs/results doc)
            report (for [{:keys [key code]} blocks
                         :let [n (get fresh key) o (get old key)
                               status (cond
                                        (failed? n) :error
                                        (nil? o) :missing
                                        (= (normalize n) (normalize o)) :same
                                        :else :changed)]
                         :when (not= status :same)]
                     [status code])]
        (if (empty? report)
          (println (str "  ✓ " (:slug doc) ": unchanged"))
          (do (swap! drifted conj (:slug doc))
              (println (str "  ≠ " (:slug doc) ":"))
              (doseq [[status code] report]
                (println (str "      " (name status) "  " (first-line code))))))))
    (if (seq @drifted)
      (do (println (str "\nDrift in: " (str/join ", " @drifted)
                        (when latest? "\nRe-capture with a newer :clark-version, or set :outdated in the front matter.")))
          (System/exit 1))
      (println "\nNo drift."))))

(defn -main [site args]
  (let [flags   (set (filter #(str/starts-with? % "--") args))
        targets (remove #(str/starts-with? % "--") args)]
    (if (flags "--check")
      (check! site targets (boolean (flags "--latest")))
      (capture! site targets))))
