(ns silt.tarn-test
  "tarn.part4's trees and schema, run through silt.tarn against Chinook and
  checked against hand-written SQL."
  (:require [clojure.test :refer [deftest is]]
            [silt.sqlite :as sqlite]
            [silt.tarn :as tarn]
            [tarn.ast :refer [s both eq ge where group fold]]))

(def chinook (or (System/getenv "CHINOOK") "../tarn/chinook.sqlite"))

(def schema
  {:line             {:table "InvoiceLine" :key "InvoiceLineId" :val "InvoiceLineId"}
   :invoice          {:table "Invoice"     :key "InvoiceId"     :val "InvoiceId"}
   :line-invoice     {:table "InvoiceLine" :key "InvoiceLineId" :val "InvoiceId"}
   :line-track       {:table "InvoiceLine" :key "InvoiceLineId" :val "TrackId"}
   :invoice-customer {:table "Invoice"     :key "InvoiceId"     :val "CustomerId"}
   :invoice-total    {:table "Invoice"     :key "InvoiceId"     :val "Total"}
   :country          {:table "Customer"    :key "CustomerId"    :val "Country"}
   :track-name       {:table "Track"       :key "TrackId"       :val "Name"}
   :track-album      {:table "Track"       :key "TrackId"       :val "AlbumId"}
   :album-artist     {:table "Album"       :key "AlbumId"       :val "ArtistId"}
   :artist-name      {:table "Artist"      :key "ArtistId"      :val "Name"}})

(def brazilian (-> :invoice-customer (s :country) (eq "Brazil")))

(def bought-in-brazil
  (-> :line
      (where (-> :line-invoice (s brazilian)))
      (s (both (-> :line-track (s :track-name))
               (-> :line-track (s :track-album) (s :album-artist) (s :artist-name))))))

(def big-in-brazil
  (-> :line (where (-> :line-invoice (s brazilian)))
      (group (-> :line-track (s :track-album) (s :album-artist)))
      (fold [:count])
      (ge 9)
      (both :artist-name)))

(def revenue
  (-> :invoice (group (s :invoice-customer :country)) (s :invoice-total) (fold [:sum])))

(defn- with-chinook [f]
  (let [db (sqlite/open chinook)]
    (try (f db) (finally (sqlite/close db)))))

(defn- rows [db sql] (set (map (comp vec vals) (sqlite/execute! db [sql]))))

(deftest bought-in-brazil-matches-hand-written-sql
  (with-chinook
    (fn [db]
      (let [got (tarn/query db schema bought-in-brazil)]
        (is (= 190 (count got)))
        (is (= (set got) (set (tarn/run db schema bought-in-brazil))) "closures agree with SQL")
        (is (= (rows db "SELECT il.InvoiceLineId AS x, t.Name AS a, ar.Name AS b
                         FROM InvoiceLine il JOIN Invoice i ON il.InvoiceId = i.InvoiceId
                         JOIN Customer c ON i.CustomerId = c.CustomerId
                         JOIN Track t ON il.TrackId = t.TrackId
                         JOIN Album al ON t.AlbumId = al.AlbumId
                         JOIN Artist ar ON al.ArtistId = ar.ArtistId
                         WHERE c.Country = 'Brazil'")
               (set got)))))))

(deftest big-in-brazil-as-tarn-prints-it
  (with-chinook
    (fn [db]
      (let [want #{[18 9 "Chico Science & Nação Zumbi"] [88 9 "Guns N' Roses"]
                   [113 11 "Os Paralamas Do Sucesso"] [118 11 "Pearl Jam"]}]
        (is (= want (set (tarn/query db schema big-in-brazil))))
        (is (= want (set (tarn/run db schema big-in-brazil))) "closures agree with SQL")))))

(deftest revenue-to-the-cent
  (with-chinook
    (fn [db]
      (let [cents (fn [rs] (set (map (fn [[c t]] [c (Math/round (* 100.0 t))]) rs)))
            got   (tarn/query db schema revenue)]
        (is (= 24 (count got)))
        (is (= (cents (rows db "SELECT c.Country, sum(i.Total) FROM Invoice i
                                JOIN Customer c ON i.CustomerId = c.CustomerId GROUP BY c.Country"))
               (cents got)))
        (is (= (cents got) (cents (tarn/run db schema revenue))) "closures agree with SQL to the cent")))))
