(ns blog.ui
  "Interactive components as plain functions that return Hiccup.

  All behaviour is Datastar attributes (https://data-star.dev, v1 syntax).
  The pieces to know:

    data-signals=\"{tab3: 0}\"     declares reactive state on an element
    data-on:click=\"$tab3 = 1\"     runs an expression on an event
    data-show=\"$tab3 === 1\"       toggles display
    data-class=\"{'is-on': …}\"     toggles classes

  Components that reveal things step by step (stepper, diagrams) take their
  current step from a JS expression. On a blog page each one creates its own
  signal and shows Prev/Next buttons. Inside a talk, `*step-expr*` is bound to
  the talk's `$build` signal, so the talk's arrow keys drive them instead.
  Those components put `data-builds` on their root element so the talk can
  count how many key presses a slide needs."
  (:require [clojure.string :as str]))

;; ---------------------------------------------------------------------------
;; ids and attribute helpers

(def ^:dynamic *ids*
  "Per-page counter, so ids are stable between builds (clean diffs)."
  nil)

(def ^:private fallback-ids (atom 0))

(defn next-id [prefix]
  (str prefix (swap! (or *ids* fallback-ids) inc)))

(def ^:dynamic *step-expr*
  "When bound (inside talks), the JS expression stepped components follow."
  nil)

(defn on
  "Attribute key for a Datastar event handler: (on :click) => :data-on:click.
  Modifiers: (on :keydown \"window\") => :data-on:keydown__window"
  ([event] (keyword (str "data-on:" (name event))))
  ([event & modifiers]
   (keyword (str "data-on:" (name event) (apply str (map #(str "__" %) modifiers))))))

(defn js-obj
  "Builds a JS object literal from a map of string keys to JS expressions:
  (js-obj {\"is-active\" \"$t === 0\"}) => \"{'is-active': $t === 0}\""
  [m]
  (str "{" (str/join ", " (for [[k v] m] (str "'" (name k) "': " v))) "}"))

(defn hidden-unless
  "Attributes that show an element only when `expr` is true. `initially?` says
  whether it is visible before Datastar loads (avoids a flash of every panel)."
  [expr initially?]
  (cond-> {:data-show expr}
    (not initially?) (assoc :style "display: none")))

;; ---------------------------------------------------------------------------
;; tabs

(defn tabs
  "Tabbed panels. `items` is a seq of {:label \"Clark\" :content hiccup}.
  Used for Clark-vs-PySpark comparisons, but works for anything."
  [items]
  (let [sig (next-id "tab")
        items (vec items)]
    [:div {:class "c-tabs not-prose" :data-signals (str "{" sig ": 0}")}
     [:div {:class "c-tabs__bar" :role "tablist"}
      (for [[i {:keys [label]}] (map-indexed vector items)]
        [:button {:type "button" :role "tab"
                  :class (str "c-tabs__tab" (when (zero? i) " is-active"))
                  (on :click) (str "$" sig " = " i)
                  :data-class (js-obj {"is-active" (str "$" sig " === " i)})
                  :data-attr  (js-obj {"aria-selected" (str "$" sig " === " i)})}
         label])]
     (for [[i {:keys [content]}] (map-indexed vector items)]
       [:div (merge {:class "c-tabs__panel" :role "tabpanel"}
                    (hidden-unless (str "$" sig " === " i) (zero? i)))
        content])]))

;; ---------------------------------------------------------------------------
;; step controls shared by the stepper and diagrams

(defn step-state
  "Returns {:expr js-expr :attrs root-attrs :controls hiccup-or-nil}.
  In a talk the expression is the talk's build counter and there are no
  buttons; elsewhere a local signal starts at `start` with Prev/Next/Reset."
  [prefix n-steps start]
  (if *step-expr*
    {:expr *step-expr* :attrs {:data-builds n-steps} :controls nil}
    (let [sig (next-id prefix)
          s   (str "$" sig)]
      {:expr s
       :attrs {:data-signals (str "{" sig ": " start "}")}
       :controls
       [:div {:class "c-steps__controls"}
        [:button {:type "button" :class "c-btn"
                  (on :click) (str s " = Math.max(" start ", " s " - 1)")
                  :data-attr (js-obj {"disabled" (str s " <= " start)})}
         "← Prev"]
        [:span {:class "c-steps__count"}
         [:span {:data-text (str s " - " start " + 1")} "1"] " / " (inc (- n-steps start))]
        [:button {:type "button" :class "c-btn c-btn--primary"
                  (on :click) (str s " = Math.min(" n-steps ", " s " + 1)")
                  :data-attr (js-obj {"disabled" (str s " >= " n-steps)})}
         "Next →"]
        [:button {:type "button" :class "c-btn c-btn--ghost"
                  (on :click) (str s " = " start)}
         "Reset"]]})))

;; ---------------------------------------------------------------------------
;; stepper

(defn stepper
  "Reveals code one step at a time, with each step's output under it.
  `steps` is a seq of {:code hiccup :output hiccup-or-nil}. Step 0 is visible
  from the start."
  [steps]
  (let [steps (vec steps)
        n     (dec (count steps))
        {:keys [expr attrs controls]} (step-state "step" n 0)]
    [:div (merge {:class "c-stepper"} attrs)
     [:ol {:class "c-stepper__list"}
      (for [[i {:keys [code output]}] (map-indexed vector steps)]
        [:li (merge {:class "c-stepper__step"
                     :data-class (js-obj {"is-current" (str expr " === " i)})}
                    (hidden-unless (str expr " >= " i) (zero? i)))
         [:div {:class "c-stepper__code"} code]
         (when output [:div {:class "c-stepper__output"} output])])]
     controls]))

;; ---------------------------------------------------------------------------
;; raw / table toggle

(defn raw-table-toggle
  "Shows `table` (hiccup) by default with a switch to `raw` text, e.g. the
  exact `show()` output a reader would see in their REPL."
  [{:keys [table raw label]}]
  (let [sig (next-id "view")
        s   (str "$" sig)]
    [:div {:class "c-toggle" :data-signals (str "{" sig ": 'table'}")}
     [:div {:class "c-toggle__bar"}
      (when label [:span {:class "c-toggle__label"} label])
      [:div {:class "c-toggle__switch" :role "group" :aria-label "Output view"}
       (for [[v text] [["table" "Table"] ["raw" "Raw"]]]
         [:button {:type "button"
                   :class (str "c-toggle__opt" (when (= v "table") " is-active"))
                   (on :click) (str s " = '" v "'")
                   :data-class (js-obj {"is-active" (str s " === '" v "'")})}
          text])]]
     [:div (hidden-unless (str s " === 'table'") true) table]
     [:div (hidden-unless (str s " === 'raw'") false)
      [:pre {:class "c-output__raw"} raw]]]))
