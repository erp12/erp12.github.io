(ns blog.diagrams
  "Hand-authored SVG diagrams, animated with CSS.

  `animated` wraps an SVG and keeps a step number in a Datastar signal. On
  each step it toggles classes on the wrapper:

    .at-1 … .at-N   step >= k (cumulative, so earlier parts stay visible)
    .is-K           step == K (only the current step)

  The diagram's elements carry classes such as `d-show-2` (appears at step 2)
  or `d-play-3` (its animation runs at step 3), styled in styles/site.css.
  The SVG itself has no JavaScript.

  Triggers:
    :step   Prev/Next buttons (the default)
    :scroll plays through every step once the diagram scrolls into view,
            with a Replay button
  In talks the talk's build counter drives the steps and the trigger is
  ignored."
  (:require [blog.ui :as ui]
            [clojure.string :as str]))

(defn- step-classes [expr n]
  (ui/js-obj (into {}
                   (concat (for [k (range 1 (inc n))] [(str "at-" k) (str expr " >= " k)])
                           (for [k (range 0 (inc n))] [(str "is-" k) (str expr " === " k)])))))

(defn animated
  "Wraps `svg` (Hiccup) with step state. `steps` is the last step number
  (step 0 is the initial frame). `captions` is an optional vector of strings,
  one per step 0..steps, shown under the diagram."
  [{:keys [steps trigger captions title interval-ms]
    :or   {trigger :step interval-ms 1800}}
   svg]
  (let [scroll? (and (= trigger :scroll) (not ui/*step-expr*))
        {:keys [expr attrs controls]}
        (if scroll?
          (let [sig (ui/next-id "diag")
                s   (str "$" sig)]
            {:expr  s
             :attrs {:data-signals (str "{" sig ": 0}")
                     :data-on-intersect__once__half (str s " = 1")
                     (keyword (str "data-on-interval__duration." interval-ms "ms"))
                     (str "(" s " > 0 && " s " < " steps ") && (" s " = " s " + 1)")}
             :controls [:div {:class "c-steps__controls"}
                        [:button {:type "button" :class "c-btn c-btn--ghost"
                                  (ui/on :click) (str s " = 1")}
                         "↻ Replay"]]})
          (ui/step-state "diag" steps 0))]
    [:figure (merge {:class "c-diagram not-prose"
                     :data-class (step-classes expr steps)}
                    attrs)
     (when title [:div {:class "c-diagram__title"} title])
     [:div {:class "c-diagram__stage"} svg]
     (when (seq captions)
       [:figcaption {:class "c-diagram__captions"}
        (for [[i caption] (map-indexed vector captions)]
          [:p (merge {:class "c-diagram__caption"}
                     (ui/hidden-unless (str expr " === " i) (zero? i)))
           [:span {:class "c-diagram__num"} (if (zero? i) "↓" i)] caption])])
     controls]))

;; ---------------------------------------------------------------------------
;; Spark Connect request flow

(defn- box [{:keys [x y w h class]} & children]
  (into [:g {:class class}
         [:rect {:x x :y y :width w :height h :rx 14 :class "d-box"}]]
        children))

(defn- label [x y text & [class]]
  [:text {:x x :y y :class (or class "d-label")} text])

(defn- arrow-batch
  "A small columnar Arrow record batch: three coloured column strips."
  [x y]
  [:g {:transform (str "translate(" x " " y ")")}
   [:rect {:x 0 :y 0 :width 46 :height 30 :rx 4 :class "d-batch"}]
   (for [i (range 3)]
     [:rect {:x (+ 5 (* i 13)) :y 5 :width 10 :height 20 :rx 2
             :class (str "d-batch__col d-batch__col--" i)}])])

(def ^:private spark-connect-captions
  ["A query, from the REPL to the cluster and back. Step through it."
   "Clark builds an unresolved logical plan as Clojure data. Nothing runs yet."
   "The plan is encoded as a protobuf message and sent over gRPC (HTTP/2)."
   "The Spark Connect server resolves, optimizes and executes it with Catalyst on the cluster."
   "Results stream back as Apache Arrow record batches, column by column."
   "Clark decodes the Arrow batches into Clojure data you can keep working with."])

(defn spark-connect-flow
  "Clojure client → protobuf plan over gRPC → Spark server → Arrow results."
  [opts]
  (animated
   (merge {:steps 5 :captions spark-connect-captions
           :title "How a Spark Connect query travels"}
          opts)
   [:svg {:viewBox "0 0 960 330" :class "d-svg" :role "img"
          :aria-label "Diagram: a Clojure client sends a protobuf plan over gRPC to a Spark Connect server, which streams Arrow record batches back."}
    ;; the wire
    [:g {:class "d-wire"}
     (label 480 52 "gRPC · HTTP/2" "d-label d-label--wire")
     [:line {:x1 262 :y1 118 :x2 700 :y2 118 :class "d-lane d-lane--req"}]
     [:path {:d "M 692 110 L 704 118 L 692 126" :class "d-lane-head"}]
     [:line {:x1 268 :y1 214 :x2 706 :y2 214 :class "d-lane d-lane--res"}]
     [:path {:d "M 276 206 L 264 214 L 276 222" :class "d-lane-head"}]
     (label 480 100 "ExecutePlanRequest" "d-label d-label--lane d-show-2")
     (label 480 244 "ExecutePlanResponse ×n" "d-label d-label--lane d-show-4")]

    ;; client
    (box {:x 24 :y 54 :w 226 :h 222 :class "d-node d-client"}
         (label 137 88 "Clojure client" "d-label d-label--title")
         (label 137 108 "Clark · your REPL" "d-label d-label--sub")
         ;; step 1: a little plan tree
         [:g {:class "d-show-1"}
          [:rect {:x 92 :y 128 :width 90 :height 24 :rx 5 :class "d-plan-node"}]
          (label 137 145 "Aggregate" "d-label d-label--mono")
          [:line {:x1 137 :y1 152 :x2 137 :y2 166 :class "d-plan-edge"}]
          [:rect {:x 92 :y 166 :width 90 :height 24 :rx 5 :class "d-plan-node"}]
          (label 137 183 "Filter" "d-label d-label--mono")
          [:line {:x1 137 :y1 190 :x2 137 :y2 204 :class "d-plan-edge"}]
          [:rect {:x 92 :y 204 :width 90 :height 24 :rx 5 :class "d-plan-node"}]
          (label 137 221 "Read" "d-label d-label--mono")]
         ;; step 5: decoded rows
         [:g {:class "d-show-5 d-rows"}
          (for [i (range 4)]
            [:g
             [:rect {:x 44 :y (+ 128 (* i 26)) :width 186 :height 20 :rx 4 :class "d-row"}]
             (label 56 (+ 142 (* i 26)) (nth ["{:city \"Boston\" :n 42}" "{:city \"Lisbon\" :n 17}"
                                              "{:city \"Osaka\"  :n 9}" "…"] i)
                    "d-label d-label--mono d-label--left")])])

    ;; server
    (box {:x 710 :y 54 :w 226 :h 222 :class "d-node d-server"}
         (label 823 88 "Spark Connect" "d-label d-label--title")
         (label 823 108 "server + cluster" "d-label d-label--sub")
         [:g {:class "d-show-3"}
          (for [[i step] (map-indexed vector ["resolve" "optimize" "execute"])]
            [:g {:class (str "d-stage d-stage--" i)}
             [:rect {:x 752 :y (+ 132 (* i 38)) :width 142 :height 28 :rx 14 :class "d-pill"}]
             (label 823 (+ 151 (* i 38)) step "d-label d-label--mono")])])

    ;; step 2: the plan travels right
    [:g {:class "d-packet d-play-2"}
     [:g {:class "d-packet__body d-packet--req"}
      [:rect {:x 270 :y 104 :width 70 :height 28 :rx 6 :class "d-proto"}]
      (label 305 123 "plan.pb" "d-label d-label--mono d-label--on-accent")]]

    ;; step 4: three Arrow batches travel left, staggered
    (for [i (range 3)]
      [:g {:class (str "d-packet d-play-4 d-packet--res d-delay-" i)}
       [:g {:class "d-packet__body"} (arrow-batch 640 199)]])]))
