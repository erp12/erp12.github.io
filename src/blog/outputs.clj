(ns blog.outputs
  "The committed outputs.edn file next to each document:

    {:clark       {:git/tag \"v0.3.0\" :git/sha \"…\"} ; coordinate the outputs came from
     :captured-at \"2026-12-05T14:03:00Z\"
     :results     {\"<snippet hash>\" {:forms [{:code … :out … :value {…}} …]}}}

  The build only reads this file; `bb examples` writes it."
  (:require [babashka.fs :as fs]
            [clojure.edn :as edn]
            [clojure.pprint :as pp]))

(defn path [doc] (str (fs/path (:dir doc) "outputs.edn")))

(defn read-file [doc]
  (let [p (path doc)]
    (if (fs/exists? p)
      (edn/read-string (slurp p))
      {})))

(defn results [doc] (:results (read-file doc) {}))

(defn write-file! [doc data]
  (spit (path doc)
        (str ";; Captured by `bb examples " (:slug doc) "`. Committed so the site\n"
             ";; builds without a JVM or Spark. Keys are snippet hashes (blog.code/snippet-hash).\n"
             (with-out-str
               (binding [*print-namespace-maps* false
                         pp/*print-right-margin* 100]
                 (pp/pprint data))))))
