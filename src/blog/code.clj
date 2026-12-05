(ns blog.code
  "Fenced code block metadata, snippet hashing and form splitting. Shared by
  the renderer and `bb examples` so both agree on what a block is."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [rewrite-clj.node :as n]
            [rewrite-clj.parser :as p])
  (:import [java.security MessageDigest]))

(defn parse-info
  "Parses a fence info string such as `clojure :run :tab \"Clark\"`.

  The first word is the language; the rest is read as EDN. A keyword followed
  by a non-keyword value is an option with that value, and a bare keyword is a
  flag:

    \"clojure :run :steps\"      => {:lang \"clojure\" :opts {:run true :steps true}}
    \"python :tab \\\"PySpark\\\"\"  => {:lang \"python\"  :opts {:tab \"PySpark\"}}"
  [info]
  (let [info (str/trim (or info ""))
        [lang rest-s] (str/split info #"\s+" 2)
        tokens (when-not (str/blank? rest-s)
                 (try (edn/read-string (str "[" rest-s "]"))
                      (catch Exception _ [])))]
    {:lang (when-not (str/blank? lang) lang)
     :opts (loop [[t & more] tokens, opts {}]
             (cond
               (nil? t) opts
               (and (keyword? t) (seq more) (not (keyword? (first more))))
               (recur (rest more) (assoc opts t (first more)))
               (keyword? t) (recur more (assoc opts t true))
               :else (recur more opts)))}))

(defn snippet-hash
  "Stable key for a snippet's captured output: the first 16 hex chars of the
  SHA-256 of its trimmed source. Edit the code and the key changes, so stale
  output is never shown for new code."
  [code]
  (let [md (MessageDigest/getInstance "SHA-256")
        bs (.digest md (.getBytes (str/trim code) "UTF-8"))]
    (subs (apply str (map #(format "%02x" (bit-and % 0xff)) bs)) 0 16)))

(defn block-keys
  "Output keys for a sequence of snippets in document order. A snippet that
  appears again gets a suffix (abc…, abc…-2) so each occurrence has its own
  output."
  [codes]
  (first
   (reduce (fn [[ks seen] code]
             (let [h (snippet-hash code)
                   k (get seen h 0)]
               [(conj ks (if (zero? k) h (str h "-" (inc k)))) (assoc seen h (inc k))]))
           [[] {}] codes)))

(defn- trim-blank-lines [s]
  (-> s (str/replace #"^(?:[ \t]*\n)+" "") str/trimr))

(defn split-forms
  "Splits Clojure source into top-level forms, keeping comments and #_ forms
  attached to the form that follows them. Returns nil if the code doesn't
  parse (fragments, pseudo-code); callers fall back to lines."
  [code]
  (try
    (let [nodes (:children (p/parse-string-all code))
          {:keys [forms pending]}
          (reduce (fn [{:keys [forms pending]} node]
                    (if (#{:whitespace :newline :comma :comment :uneval} (n/tag node))
                      {:forms forms :pending (str pending (n/string node))}
                      {:forms (conj forms (str pending (n/string node))) :pending ""}))
                  {:forms [] :pending ""}
                  nodes)
          forms (if (and (seq forms) (not (str/blank? pending)))
                  (conj (pop forms) (str (peek forms) pending))
                  forms)]
      (when (seq forms)
        (mapv trim-blank-lines forms)))
    (catch Exception _ nil)))

(defn split-steps
  "Steps for a stepped block: top-level forms for Clojure, otherwise lines."
  [lang code]
  (or (when (#{"clojure" "clj" "cljc" "edn"} lang) (split-forms code))
      (vec (remove str/blank? (str/split-lines code)))))
