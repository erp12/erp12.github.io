(ns blog.components
  "Components that Markdown can call from a ```component fence:

      ```component
      [:diagram/spark-connect-flow {:trigger :scroll}]
      ```

  The fence holds EDN (it is read, never evaluated): a keyword naming an entry
  in `registry` and an options map. To add a component, write a function from
  options to Hiccup and register it here."
  (:require [blog.diagrams :as diagrams]
            [blog.iso :as iso]
            [blog.scene :as scene]))

(def registry
  {:diagram/spark-connect-flow diagrams/spark-connect-flow
   :iso/diagram                 iso/diagram
   :scene/shot                  scene/shot})
