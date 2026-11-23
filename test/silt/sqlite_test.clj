(ns silt.sqlite-test
  (:require [clojure.test :refer [deftest is]]
            [silt.sqlite :as sqlite]))

(defn- mem [] (sqlite/open ":memory:"))

(deftest round-trip
  (let [db (mem)]
    (try
      (sqlite/execute! db ["CREATE TABLE t (i INTEGER, r REAL, s TEXT, b BLOB, n)"])
      (sqlite/execute! db ["INSERT INTO t VALUES (?, ?, ?, ?, ?)"
                           (long 1e12) 2.5 "Nação" (byte-array [0 1 -1]) nil])
      (let [{:keys [i r s b n]} (sqlite/execute-one! db ["SELECT * FROM t"])]
        (is (= (long 1e12) i))
        (is (= 2.5 r))
        (is (= "Nação" s))
        (is (= [0 1 -1] (vec b)))
        (is (nil? n)))
      (finally (sqlite/close db)))))

(deftest transaction-rolls-back
  (let [db (mem)]
    (try
      (sqlite/execute! db ["CREATE TABLE t (i INTEGER)"])
      (is (thrown? Exception
                   (sqlite/with-transaction db
                     (sqlite/execute! db ["INSERT INTO t VALUES (1)"])
                     (sqlite/execute! db ["no such statement"]))))
      (is (= 0 (:n (sqlite/execute-one! db ["SELECT count(*) AS n FROM t"]))))
      (finally (sqlite/close db)))))
