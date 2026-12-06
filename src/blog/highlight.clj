(ns blog.highlight
  "Build-time syntax highlighting with a small regex tokenizer.

  Why not Pygments/Chroma/Shiki? Each needs another runtime or binary in CI
  (Python, Go, or Node). This blog shows Clojure, Python and shell, which are
  easy to tokenize, and a highlighter we own can't break on fragments or
  pseudo-code: anything it doesn't recognize passes through as plain text.
  To add a language, add a rule vector and an entry in `languages`.

  Output is Hiccup: [:span {:class \"tok-…\"} text] for each token. Colours come
  from the --syntax-* CSS variables in styles/site.css."
  (:require [clojure.string :as str]))

;; A rule is [token-type regex]. Regexes are anchored at the current position;
;; the first rule that matches wins.

(def ^:private clojure-rules
  [[:comment  #"^;[^\n]*"]
   [:string   #"^#?\"(?:\\[\s\S]|[^\"\\])*\"?"]
   [:char     #"^\\(?:newline|space|tab|formfeed|backspace|return|u[0-9a-fA-F]{4}|o[0-7]{1,3}|[^\s])"]
   [:keyword  #"^::?[^\s()\[\]{}\"';@^`~,\\]+"]
   [:number   #"^[-+]?\d[\w.+/]*"]
   [:discard  #"^#_"]
   [:punct    #"^(?:#\{|#\(|#\?@?\(|[()\[\]{}])"]
   [:meta     #"^(?:#'|#[a-zA-Z][\w.-]*|#|@|\^|'|`|~@|~)"]
   [:ws       #"^[\s,]+"]
   [:symbol   #"^[^\s()\[\]{}\"';@^`~,\\]+"]
   [:text     #"^[\s\S]"]])

(def ^:private clojure-special
  #{"def" "defn" "defn-" "defmacro" "defmulti" "defmethod" "defprotocol" "defrecord"
    "deftype" "defonce" "ns" "let" "letfn" "fn" "fn*" "if" "if-let" "if-some" "when"
    "when-let" "when-some" "when-not" "cond" "condp" "case" "cond->" "cond->>" "loop"
    "recur" "do" "doto" "try" "catch" "finally" "throw" "quote" "var" "->" "->>"
    "as->" "some->" "some->>" "for" "doseq" "dotimes" "binding" "with-open"
    "require" "import" "and" "or" "not" "comment" "reify" "proxy" "new" "set!"})

(def ^:private clojure-defs
  #{"def" "defn" "defn-" "defmacro" "defmulti" "defmethod" "defprotocol" "defrecord"
    "deftype" "defonce" "ns"})

(def ^:private python-rules
  [[:comment  #"^#[^\n]*"]
   [:string   #"^(?i:[rbuf]{0,2})(?:\"\"\"[\s\S]*?(?:\"\"\"|$)|'''[\s\S]*?(?:'''|$)|\"(?:\\.|[^\"\\\n])*\"?|'(?:\\.|[^'\\\n])*'?)"]
   [:meta     #"^@[\w.]+"]
   [:number   #"^(?:0[xob][\da-fA-F_]+|\d[\d_]*(?:\.\d*)?(?:[eE][-+]?\d+)?j?|\.\d+)"]
   [:symbol   #"^[A-Za-z_]\w*"]
   [:punct    #"^[()\[\]{}]"]
   [:ws       #"^\s+"]
   [:operator #"^[-+*/%=<>!&|^~:.,;]+"]
   [:text     #"^[\s\S]"]])

(def ^:private python-keywords
  #{"and" "as" "assert" "async" "await" "break" "class" "continue" "def" "del" "elif"
    "else" "except" "finally" "for" "from" "global" "if" "import" "in" "is" "lambda"
    "nonlocal" "not" "or" "pass" "raise" "return" "try" "while" "with" "yield" "match" "case"})

(def ^:private python-constants #{"None" "True" "False" "self"})

(def ^:private shell-rules
  [[:comment  #"^#[^\n]*"]
   [:string   #"^(?:\"(?:\\.|[^\"\\])*\"?|'[^']*'?)"]
   [:keyword  #"^\$(?:\{[^}]*\}|\w+)"]
   [:meta     #"^--?[\w-]+=?"]
   [:prompt   #"^\$ "]
   [:ws       #"^\s+"]
   [:symbol   #"^[^\s\"'$#|&;<>()]+"]
   [:operator #"^[|&;<>()]+"]
   [:text     #"^[\s\S]"]])

(def ^:private sql-rules
  [[:comment  #"^--[^\n]*"]
   [:string   #"^'(?:''|[^'])*'?"]
   [:number   #"^\d+(?:\.\d+)?"]
   [:symbol   #"^[A-Za-z_][\w$]*"]
   [:ws       #"^\s+"]
   [:punct    #"^[()]"]
   [:operator #"^[-+*/%=<>!,.;]+"]
   [:text     #"^[\s\S]"]])

(def ^:private sql-keywords
  #{"select" "from" "where" "group" "by" "order" "having" "limit" "join" "left" "right"
    "inner" "outer" "full" "on" "as" "and" "or" "not" "in" "is" "null" "with" "union"
    "all" "distinct" "case" "when" "then" "else" "end" "insert" "into" "values" "update"
    "set" "delete" "create" "table" "view" "asc" "desc" "over" "partition" "between" "like"})

(defn tokenize
  "Splits `s` into [[type text] ...] using `rules`. Concatenating the texts
  always gives back `s`."
  [rules s]
  (loop [i 0, acc (transient [])]
    (if (>= i (count s))
      (persistent! acc)
      (let [rest-s (subs s i)
            [type text] (some (fn [[type re]]
                                (when-let [m (re-find re rest-s)]
                                  (let [m (if (string? m) m (first m))]
                                    (when (seq m) [type m]))))
                              rules)]
        (recur (+ i (count text)) (conj! acc [type text]))))))

(defn- classify-clojure
  "Refines :symbol tokens: special forms, the name after a def-form, the head
  of a call, and literal constants."
  [tokens]
  (loop [[[type text :as t] & more] tokens, prev nil, acc []]
    (if-not t
      acc
      (let [type' (if (= type :symbol)
                    (cond
                      (#{"nil" "true" "false"} text) :constant
                      (= prev :open) (if (clojure-special text) :special :head)
                      (= prev :def)  :name
                      :else          :symbol)
                    type)
            prev' (cond
                    (#{:ws :comment} type)                         prev
                    (and (= prev :def) (#{:meta :keyword} type))   prev ; (defn ^:private foo ...)
                    (and (= type :punct) (str/ends-with? text "(")) :open
                    (and (= type' :special) (clojure-defs text))   :def
                    :else nil)]
        (recur more prev' (conj acc [type' text]))))))

(defn- classify-python [tokens]
  (loop [[[type text :as t] & more] tokens, prev nil, acc []]
    (if-not t
      acc
      (let [type' (if (= type :symbol)
                    (cond
                      (python-keywords text)        :special
                      (python-constants text)       :constant
                      (#{"def" "class"} prev)       :name
                      (some-> more first second (= "(")) :head
                      :else :symbol)
                    type)]
        (recur more (if (= type :ws) prev text) (conj acc [type' text]))))))

(defn- classify-sql [tokens]
  (mapv (fn [[type text]]
          [(if (and (= type :symbol) (sql-keywords (str/lower-case text))) :special type) text])
        tokens))

(def languages
  {"clojure" [clojure-rules classify-clojure]
   "python"  [python-rules classify-python]
   "shell"   [shell-rules identity]
   "sql"     [sql-rules classify-sql]})

(def ^:private aliases
  {"clj" "clojure" "cljs" "clojure" "cljc" "clojure" "edn" "clojure" "bb" "clojure"
   "py" "python" "pyspark" "python"
   "sh" "shell" "bash" "shell" "zsh" "shell" "console" "shell"
   "sparksql" "sql"})

(defn canonical-lang [lang]
  (when lang
    (let [l (str/lower-case lang)]
      (get aliases l l))))

(defn highlight
  "Hiccup for `code` in `lang`. Unknown languages come back as plain text."
  [lang code]
  (if-let [[rules classify] (languages (canonical-lang lang))]
    (for [[type text] (classify (tokenize rules code))]
      (if (#{:ws :text :symbol :punct :operator} type)
        (if (= type :punct) [:span {:class "tok-punct"} text] text)
        [:span {:class (str "tok-" (name type))} text]))
    (list code)))
