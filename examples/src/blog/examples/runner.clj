(ns blog.examples.runner
  "Evaluates a document's `clojure :run` blocks. Started by `bb examples` as

    clojure -Sdeps '{:deps {<clark> <coord>}}' -X:examples :in '\"req.edn\"' :out '\"res.edn\"'

  All blocks of one document run in order in one namespace, so later blocks
  see earlier defs, as a reader working through the post would. Each block
  arrives already split into top-level forms (blog.code/split-forms). Every
  form is evaluated separately, recording its stdout, its value (turned into
  plain data by `present`) and any exception.

  Only plain data goes into the results file: the site build reads it with
  clojure.edn and must never need Clark, Spark or a JVM."
  (:require [blog.examples.present :as present]
            [clojure.edn :as edn]
            [clojure.string :as str])
  (:import [java.io StringWriter]
           [java.util.concurrent TimeoutException TimeUnit]))

(defn- error-data [^Throwable t]
  (let [root (loop [t t] (if-let [c (.getCause t)] (recur c) t))]
    (cond-> {:class   (.getName (class t))
             :message (or (.getMessage t) "")}
      (not= root t) (assoc :cause {:class (.getName (class root)) :message (or (.getMessage root) "")})
      (ex-data t)   (assoc :data (pr-str (ex-data t))))))

(defn- eval-form
  "Evaluates one form (a source string) in `ns`, capturing *out* and *err*."
  [ns src timeout-ms]
  (let [out (StringWriter.)
        err (StringWriter.)
        start (System/nanoTime)
        task (bound-fn []
               (binding [*ns* ns *out* out *err* err]
                 (try
                   {:value (present/present (eval (read-string src)))}
                   (catch Throwable t {:error (error-data t)})
                   (finally (flush)))))
        fut (future-call task)
        result (try (.get ^java.util.concurrent.Future fut timeout-ms TimeUnit/MILLISECONDS)
                    (catch TimeoutException _
                      (future-cancel fut)
                      {:error {:class "java.util.concurrent.TimeoutException"
                               :message (str "Timed out after " timeout-ms " ms")}}))]
    (cond-> (assoc result
                   :code src
                   :ms (quot (- (System/nanoTime) start) 1000000))
      (seq (str out)) (assoc :out (str out))
      (seq (str err)) (assoc :err (str err)))))

(defn- doc-ns [slug]
  (let [ns (create-ns (symbol (str "blog.examples.doc." (str/replace slug #"[^A-Za-z0-9-]" "-"))))]
    (binding [*ns* ns] (refer-clojure))
    ns))

(defn run
  "Entry point for clojure -X:examples."
  [{:keys [in out]}]
  (let [{:keys [doc blocks timeout-ms]} (edn/read-string (slurp in))
        ns (doc-ns doc)
        results (into {}
                      (for [{:keys [key forms throws?]} blocks]
                        (let [evaluated (mapv #(eval-form ns % timeout-ms) forms)]
                          [key (cond-> {:forms evaluated}
                                 (some :error evaluated) (assoc :error? true)
                                 throws?                 (assoc :throws? true))])))]
    (spit out (binding [*print-length* nil *print-level* nil *print-namespace-maps* false]
                (pr-str {:results results})))
    (shutdown-agents)
    ;; Spark/gRPC clients can leave non-daemon threads running.
    (System/exit 0)))
