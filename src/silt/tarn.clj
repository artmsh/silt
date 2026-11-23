(ns silt.tarn
  "Runs tarn query trees (tarn.ast) on a silt.sqlite connection through
  tarn.sql. The caller supplies tarn on the classpath."
  (:require [silt.sqlite :as sqlite]
            [tarn.sql :as sql]))

(defn query
  "Runs tree against db, its leaves resolved by schema (leaf keyword ->
  {:table :key :val}). Returns a vector of rows: [x v] for a one-value
  relation, flat [x v1 .. vn] for a product (tarn.ast/both), the shape
  tarn.part4/flat gives the closure interpreter's output."
  [db schema tree]
  (let [params (atom [])
        {:keys [sql n]} (sql/emit schema tree params)
        vs (mapv #(keyword (str "v" (inc %))) (range n))]
    (mapv (fn [row] (into [(:x row)] (map row) vs))
          (sqlite/execute! db (into [sql] @params)))))
