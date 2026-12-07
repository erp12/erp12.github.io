(ns blog.scene
  "The 3D scene behind a post, gathered from the ```clojure :scene fences and panel
  code blocks in its sections and written into the page for static/js/post.js."
  (:require [babashka.fs :as fs]
            [blog.markdown :as markdown]
            [cheshire.core :as json]
            [clojure.string :as str]
            [hiccup2.core :as h]))

(def palette
  {:blue   "#5b7fbf"
   :orange "#e07a3f"
   :violet "#9a82d1"
   :green  "#4f9a72"
   :sand   "#c9b48a"
   :red    "#cf3f24"
   :slate  "#6b7480"})

(defn- color [c]
  (cond (keyword? c) (or (palette c) (throw (ex-info (str "Unknown scene colour " c) {:color c})))
        (string? c)  c
        :else        (:slate palette)))

(def ^:private collections #{:seq :map})
(def ^:private fitted "Shapes that fit what they hold, so take no :size." (conj collections :table))
(def ^:private shapes (into #{:box :cylinder :svg :grid :region} fitted))
(def ^:private svg-tilts #{:flat :upright-left :upright-right})
(def ^:private label-sides #{:back :front})
(def ^:private sign-sides #{:front :top})
(def ^:private routes #{:elbow :straight})

(defn- default-size
  "`mesh` with `size` unless it has its own or its shape takes none."
  [size mesh]
  (if (fitted (:shape mesh)) mesh (merge {:size size} mesh)))

(defn- text [s] {:shape :text :text s})

(defn- point? [v] (and (vector? v) (= 2 (count v)) (every? number? v)))

(defn- centre
  "The centre of a resolved mesh placed :at `at`, which is the top left corner of
  a region and already the centre of any other mesh."
  [{:keys [shape size]} at]
  (if (= :region shape)
    (let [[w _ h] size, [x z] at] [(+ x (/ w 2.0)) (+ z (/ h 2.0))])
    at))

(declare resolve-entry)

(defn- resolve-mesh
  "Checks a mesh and the entries inside it, and points the :src of each SVG at
  the file's URL. The :at of the result is its centre. `what` names the mesh in
  errors."
  [{:keys [dir path url] :as post} what
   {:keys [shape at src tilt size entries cells columns rows details label-side sign sign-side studs] :or {shape :box} :as mesh}]
  (let [fail! #(throw (ex-info (str path ": " what " " %) {:mesh mesh}))
        entry #(resolve-entry post (str %1 " of " what) %2)]
    (when-not (shapes shape)
      (fail! (str "has :shape " (pr-str shape) ", but :shape is one of " (str/join ", " (sort shapes)))))
    (when (and entries (not (collections shape)))
      (fail! (str "has :entries, which only " (str/join " and " (sort collections)) " meshes take")))
    (when-not (or (nil? sign) (and (= :box shape) (string? sign) (not (str/blank? sign))))
      (fail! (str "has :sign " (pr-str sign) ", but :sign is text for the front or top of a :box")))
    (when-not (or (nil? sign-side) (and sign (sign-sides sign-side)))
      (fail! (str "has :sign-side " (pr-str sign-side) ", but :sign-side is where its :sign is, one of "
                  (str/join ", " (sort sign-sides)))))
    (when-not (or (nil? studs) (and (= :box shape) (pos-int? studs)))
      (fail! (str "has :studs " (pr-str studs) ", but :studs is how many are on the front of a :box")))
    (case shape
      :svg
      (do (when-not (and (string? src) (fs/exists? (fs/path dir src)))
            (fail! "needs :src, the name of an SVG file next to index.md"))
          (when-not (or (nil? tilt) (svg-tilts tilt))
            (fail! (str "has :tilt " tilt ", but an SVG mesh's :tilt is one of " (str/join ", " (sort svg-tilts)))))
          (assoc mesh :src (str url src)))

      :grid
      (if (and (sequential? cells) (seq cells) (every? #(and (sequential? %) (seq %)) cells)
               (apply = (map count cells)))
        mesh
        (fail! "needs :cells, a vector of rows of colours, all the same length, with nil for an empty cell"))

      :table
      (do (when size
            (fail! "has :size, but the size of a :table follows from its text"))
          (when-not (and (sequential? columns) (seq columns) (every? string? columns))
            (fail! "needs :columns, a vector of one or more strings"))
          (when-not (and (sequential? rows)
                         (every? #(and (sequential? %) (= (count columns) (count %)) (not-any? coll? %)) rows))
            (fail! (str "needs :rows, a vector of rows, each a vector of " (count columns)
                        " strings, numbers or other single values, with nil for a null")))
          (assoc mesh
                 :columns (map text columns)
                 :rows (for [row rows] (for [v row] (if (nil? v) (assoc (text "null") :muted true) (text (pr-str v)))))))

      :region
      (do (when-not (point? size)
            (fail! "needs :size [width height]"))
          (when-not (point? at)
            (fail! "needs :at [x z], its top left corner"))
          (when details
            (fail! "has :details, but regions can't be clicked"))
          (when-not (or (nil? label-side) (label-sides label-side))
            (fail! (str "has :label-side " (pr-str label-side) ", but :label-side is one of "
                        (str/join ", " (sort label-sides)))))
          (let [mesh (assoc mesh :size [(size 0) 0 (size 1)])]
            (assoc mesh :at (centre mesh at))))

      (:seq :map)
      (do (when size
            (fail! (str "has :size, but the size of a " shape " follows from its :entries")))
          (when-not (and (sequential? entries) (seq entries))
            (fail! (str "needs :entries, a vector of one or more " (if (= :map shape) "[key value] pairs" "meshes or values"))))
          (assoc mesh :entries
                 (vec (map-indexed
                       (fn [i e]
                         (cond (not= :map shape) (entry (str "entry " i) e)
                               (and (vector? e) (= 2 (count e)))
                               [(entry (str "the key of entry " i) (e 0)) (entry (str "the value of entry " i) (e 1))]
                               :else (fail! (str "has the entry " (pr-str e)
                                                 ", but each entry of a :map is a [key value] pair"))))
                       entries))))

      mesh)))

(defn- resolve-entry
  "Checks an entry of a collection, which is a mesh that the collection places,
  or a value such as :name or 42, which becomes a mesh of its text."
  [{:keys [path] :as post} what entry]
  (let [fail! #(throw (ex-info (str path ": " what " " %) {:entry entry}))]
    (cond
      (not (coll? entry))
      (text (pr-str entry))

      (not (map? entry))
      (fail! (str "is " (pr-str entry) ", but an entry is a mesh, such as {:shape :cylinder :color :blue}, "
                  "or a keyword, string, number or other single value"))

      (= :region (:shape entry))
      (fail! "is a :region, which can't be an entry")

      :else
      (if-let [ks (seq (filter entry [:id :at :details :scale :hide]))]
        (fail! (str "has " (str/join ", " ks) ", which entries don't take"))
        (resolve-mesh post what (default-size [0.5 0.3 0.5] entry))))))

(defn- resolve-edge
  "Checks an edge's :route, :payload and :speed and fills in what they leave out. The
  result's :payload is a mesh, or nil for an edge without one."
  [{:keys [path] :as post} {:keys [from to color route payload speed] :or {route :elbow payload false speed 0.72} :as edge}]
  (let [what  (str "the edge from " from " to " to)
        fail! #(throw (ex-info (str path ": " what " " %) {:edge edge}))]
    (when-not (routes route)
      (fail! (str "has :route " (pr-str route) ", but :route is one of " (str/join ", " (sort routes)))))
    (when-not (or (false? payload) (map? payload))
      (fail! (str "has :payload " (pr-str payload) ", but :payload is a mesh, such as "
                  "{:shape :cylinder :size [0.4 0.2 0.4]}, or false for none")))
    (when (and payload (= :region (:shape payload)))
      (fail! "has a :region as its :payload, which payloads can't be"))
    (when-let [ks (and payload (seq (filter payload [:id :at :details :scale :hide])))]
      (fail! (str "has a :payload with " (str/join ", " ks) ", which payloads don't take")))
    (when-not (and (number? speed) (pos? speed))
      (fail! (str "has :speed " (pr-str speed) ", but :speed is a positive number")))
    (assoc edge
           :route route
           :speed speed
           :payload (when payload
                      (resolve-mesh post (str "the payload of " what)
                                    (default-size [0.3 0.3 0.3] (merge {:color color} payload)))))))

(defn- fields
  "The names of a resolved mesh's fields, as they print: the keys of a :map or
  of the maps in a :seq, or the columns of a :table."
  [{:keys [shape entries columns]}]
  (case shape
    :seq   (distinct (mapcat fields (filter #(= :map (:shape %)) entries)))
    :map   (keep (comp :text first) entries)
    :table (map (comp pr-str :text) columns)
    nil))

(defn- shown
  "Which parts of a resolved mesh show when it hides those in `hide`, a vector of
  fields and of positions in a :seq or :table. Returns [columns rows entries],
  with a 1 or 0 for each column and row of boxes that the mesh is drawn as, and
  the same again for each entry of a :seq. A mesh without boxes gives []. Calls
  `fail!` with the problem if `hide` isn't valid."
  [fail! {:keys [shape entries columns rows] :as mesh} hide]
  (let [positions (range (count (case shape :seq entries :table rows nil)))
        parts     (concat positions (fields mesh))
        hidden    (when (sequential? hide)
                    (set (map #(if (and (int? %) (not= :map shape)) % (pr-str %)) hide)))
        show      #(if (contains? hidden %) 0 1)
        pairs     (fn [{:keys [entries]}] [[1 1] (for [[k] entries] (show (:text k))) []])]
    (cond
      (nil? hide) nil
      (not (fitted shape))
      (fail! (str "has :hide, which only " (str/join ", " (sort fitted)) " meshes take"))
      (not (and hidden (every? (set parts) hidden)))
      (fail! (str "has :hide " (pr-str hide) ", but :hide is a vector of any of " (str/join ", " parts))))
    (case shape
      :seq   [(map show positions) [1] (for [e entries] (if (= :map (:shape e)) (pairs e) []))]
      :map   (pairs mesh)
      :table [(for [c columns] (show (pr-str (:text c)))) (cons 1 (map show positions)) []]
      [])))

(def ^:private patch-keys
  "What a frame can change about a mesh: a check for each value, and what it
  should be."
  {:at    [point? "[x z]"]
   :turn  [number? "a number of degrees"]
   :scale [#(and (number? %) (not (neg? %))) "a number that isn't negative"]
   :hide  [sequential? "a vector of fields and positions"]})

(defn- resolve-loop
  "Checks the :frames of a scene fence and turns them into
  {:transition :pause :ease :poses {id [pose …]}}. Each mesh or panel they patch has a
  pose for each frame, after one for the scene as written unless the loop starts
  from its :frames. A pose has all of :at, :turn, :scale and :shown. `meshes`,
  `panels` and `edges` are those defined so far, with the meshes resolved."
  [{:keys [path]} meshes panels edges
   {:keys [frames start transition pause ease] :or {start :scene transition 1 pause 0 ease :smooth}}]
  (let [fail!   #(throw (ex-info (str path ": " %) {:frames frames}))
        by-id   (into {} (map (juxt :id identity)) (concat meshes (map #(assoc % :shown []) panels)))
        panel?  (into #{} (map :id) panels)
        joined? (into #{} (mapcat (juxt :from :to)) edges)
        change  (fn [id {:keys [at hide] :as patch}]
                  (cond-> (dissoc patch :hide)
                    at   (assoc :at (centre (by-id id) at))
                    hide (assoc :shown (shown #(fail! (str "in a frame, " id " " %)) (by-id id) hide))))]
    (when-not (and (vector? frames) (seq frames)
                   (every? #(and (map? %) (every? map? (vals %))) frames))
      (fail! (str ":frames is a vector of maps from mesh ids to what changes, such as [{:client {:at [3 0]}}], not "
                  (pr-str frames))))
    (when-not (and (number? transition) (pos? transition))
      (fail! (str ":transition is the seconds it takes to reach each frame, a positive number, not " (pr-str transition))))
    (when-not (and (number? pause) (not (neg? pause)))
      (fail! (str ":pause is the seconds each frame stays, a number that isn't negative, not " (pr-str pause))))
    (when-not (#{:scene :frames} start)
      (fail! (str ":start is :scene or :frames, not " (pr-str start))))
    (when-not (#{:smooth :linear} ease)
      (fail! (str ":ease is :smooth or :linear, not " (pr-str ease))))
    (doseq [frame frames, [id patch] frame]
      (when-not (by-id id)
        (fail! (str "a frame changes " id ", which isn't a mesh or panel in this section or an earlier one")))
      (when-let [ks (and (panel? id) (seq (remove #{:scale} (keys patch))))]
        (fail! (str "a frame changes " (str/join ", " ks) " of " id ", but frames only change the :scale of a panel")))
      (doseq [[k v] patch :let [[valid? expected] (patch-keys k)]]
        (cond (nil? valid?)    (fail! (str "a frame changes " k " of " id ", but frames only change "
                                           (str/join ", " (sort (keys patch-keys)))))
              (not (valid? v)) (fail! (str "a frame gives " id " " k " " (pr-str v) ", but " k " is " expected))))
      (when-let [k (and (joined? id) (some #{:at :hide} (keys patch)))]
        (fail! (str "a frame changes " k " of " id ", but it has edges, which would stay in place"))))
    {:transition transition
     :pause pause
     :ease  ease
     :poses (into {} (for [id (distinct (mapcat keys frames))]
                       [id (cond-> (vec (reductions merge
                                                    (merge {:turn 0} (select-keys (by-id id) [:at :scale :shown]))
                                                    (map #(change id (id %)) frames)))
                             (= :frames start) (subvec 1))]))}))

(defn world
  "The post's scene from its `sections` (see blog.markdown/sections): the
  meshes, edges and frames of each ```clojure :scene fence and each panel code
  block, at the step of the section that holds them, which is the section's
  position. Returns {:meshes :edges :loops :panels :defined}, where :loops has
  the poses that each fence's frames put meshes in, and :defined maps each id to
  its step."
  [{:keys [dir path] :as post} sections]
  (let [fail! #(throw (ex-info (str path ": " %1) %2))]
    (when (fs/exists? (fs/path dir "scene.edn"))
      (fail! (str "scene.edn is no longer read. Move its meshes and edges into ```clojure :scene fences in the "
                  "sections where they appear, and each panel's :at, :width and :tilt onto its code fence.")
             {}))
    (reduce
     (fn [w [step {:keys [scene panels]}]]
       (let [panels (map #(merge {:scale 1} %) panels)
             meshes (mapcat :meshes scene)
             edges  (mapcat :edges scene)]
         (doseq [e (concat meshes edges panels) :when (contains? e :step)]
           (fail! (str "scene elements appear in the section that defines them, so they take no :step: "
                       (pr-str (select-keys e [:id :from :to :step])))
                  {:element e}))
         (doseq [{:keys [id at]} panels :when (not (and (vector? at) (= 3 (count at))))]
           (fail! (str "panel " id " needs :at [x y z] on its code fence, the centre of the panel in the scene")
                  {:panel id}))
         (doseq [{:keys [id scale]} panels :let [[valid? expected] (patch-keys :scale)] :when (not (valid? scale))]
           (fail! (str "panel " id " has :scale " (pr-str scale) ", but :scale is " expected) {:panel id}))
         (let [defined (reduce (fn [d {:keys [id]}]
                                 (cond (not (keyword? id)) (fail! (str "a mesh needs an :id keyword, not " (pr-str id)) {:id id})
                                       (d id)              (fail! (str "two scene elements have the id " id) {:id id})
                                       :else               (assoc d id step)))
                               (:defined w) (concat meshes panels))
               mesh? (into (set (map :id (:meshes w))) (map :id meshes))
               meshes (mapv #(let [what (str "scene mesh " (:id %))
                                   mesh (resolve-mesh post what (merge {:scale 1} % {:step step}))
                                   fail! (fn [problem] (fail! (str what " " problem) {:mesh mesh}))
                                   [valid? expected] (patch-keys :scale)]
                               (when-not (valid? (:scale mesh))
                                 (fail! (str "has :scale " (pr-str (:scale mesh)) ", but :scale is " expected)))
                               (assoc mesh :shown (shown fail! mesh (:hide mesh))))
                            meshes)
               loops (mapv #(resolve-loop post (concat (:meshes w) meshes) (concat (:panels w) panels) (concat (:edges w) edges) %)
                           (filter :frames scene))]
           (doseq [{:keys [from to]} edges, id [from to] :when (not (mesh? id))]
             (fail! (str "an edge from " from " to " to " refers to " id
                         ", which isn't a mesh in this section or an earlier one")
                    {:edge [from to]}))
           (doseq [[id n] (frequencies (mapcat (comp keys :poses) loops)) :when (< 1 n)]
             (fail! (str "two ```clojure :scene fences in a section have frames that change " id) {:id id}))
           (-> w
               (assoc :defined defined)
               (update :loops into (map #(assoc % :step step)) loops)
               (update :meshes into meshes)
               (update :edges into (map #(resolve-edge post (assoc % :step step))) edges)
               (update :panels into (map #(assoc % :step step)) panels)))))
     {:meshes [] :edges [] :loops [] :panels [] :defined {}}
     (map-indexed vector sections))))

(defn- mesh-data [{:keys [label size shape src tilt entries cells columns rows text muted label-side sign sign-side studs] :as mesh}]
  (cond-> {:label label :size size :shape (name (or shape :box)) :color (color (:color mesh))}
    src        (assoc :src src :tilt (name (or tilt :flat)))
    cells      (assoc :cells (for [row cells] (map #(some-> % color) row)))
    columns    (assoc :columns (map mesh-data columns) :rows (for [row rows] (map mesh-data row)))
    text       (assoc :text text :muted muted)
    label-side (assoc :labelSide (name label-side))
    sign       (assoc :sign sign :signSide (name (or sign-side :front)))
    studs      (assoc :studs studs)
    entries    (assoc :entries (for [e entries] (if (vector? e) (map mesh-data e) (mesh-data e))))))

(defn- details? [mesh] (not (str/blank? (:details mesh))))

(defn- world-data [{:keys [meshes edges loops panels]}]
  {:meshes (for [{:keys [id at step] :as mesh} meshes]
             (assoc (mesh-data mesh) :id (name id) :at at :step step :scale (:scale mesh) :shown (:shown mesh)
                    :details (details? mesh)))
   :edges  (for [{:keys [from to step lane route payload speed] :as e} edges]
             {:from (name from) :to (name to) :step step :lane (or lane 0) :route (name route) :color (color (:color e))
              :payload (some-> payload mesh-data) :speed speed})
   :loops  loops
   :panels (into {} (for [{:keys [id at width tilt scale step]} panels]
                      [(name id) {:at at :width (or width 6) :tilt (name (or tilt :facing)) :scale scale :step (or step 0)}]))})

(defn elements
  "The scene as JSON for the browser, and a <template> per mesh with
  :details, which fills the dialog shown when the mesh is clicked."
  [scene]
  (list
   [:script {:type "application/json" :class "c-scene__world"}
    ;; escape `</` so the JSON can't close the element
    (h/raw (str/replace (json/generate-string (world-data scene)) "</" "<\\/"))]
   (for [{:keys [id details] :as mesh} (:meshes scene) :when (details? mesh)]
     [:template {:data-mesh (name id)} (markdown/render details)])))
