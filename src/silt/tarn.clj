(ns silt.tarn
  "Runs tarn query trees (tarn.ast) on a silt.sqlite connection, through
  either of tarn's interpreters: query prints the tree as SQL (tarn.sql),
  run evaluates it with closures (tarn.run) over leaves read from the
  connection. The caller supplies tarn on the classpath."
  (:require [silt.sqlite :as sqlite]
            [tarn.cps :as cps]
            [tarn.run :as run]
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

(defn- leaves
  "The schema's leaf keywords that occur in tree."
  [schema tree]
  (into #{} (filter #(and (keyword? %) (contains? schema %))) (tree-seq vector? seq tree)))

(defn- load-leaf
  "One leaf as a probe-able tarn.cps/many keyed by id, read with the SQL the
  printer emits for it, so a composite key reads as it joins."
  [db schema leaf]
  (cps/many (mapv (juxt :x :v1) (sqlite/execute! db [(:sql (sql/emit schema leaf (atom [])))]))))

(defn- flat [v] (if (vector? v) (into [] (mapcat flat) v) [v]))

(defn run
  "Runs tree against db with tarn's closure interpreter: each leaf the tree
  names is read once from db, keyed by id, and the tree is evaluated
  in-process. Returns rows in the shape query returns, so the two can be
  compared as sets."
  [db schema tree]
  (let [rels (into {} (map (fn [k] [k (load-leaf db schema k)])) (leaves schema tree))]
    (into [] (map (fn [[x v]] (into [x] (flat v))))
          (cps/rows (run/run schema rels (constantly identity) tree)))))
