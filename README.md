# silt

libsqlite3 for babashka through `babashka.ffi`, and a runner for [tarn](../tarn) query trees on top of it. Extracted from vitrine's `vitrine.sqlite`.

Stage: early, personal use. Requires babashka with `babashka.ffi` and the system libsqlite3.

## Use

```clojure
;; bb.edn
{:deps {art/silt {:local/root "../silt"}}}
```

```clojure
(require '[silt.sqlite :as sqlite])
(def db (sqlite/open "app.db"))
(sqlite/execute! db ["SELECT id, name FROM tag WHERE name = ?" "sea"]) ; => [{:id 1 :name "sea"}]
(sqlite/execute-one! db ["SELECT count(*) AS n FROM tag"])
(sqlite/with-transaction db (sqlite/execute! db ["DELETE FROM tag"]))
(sqlite/execute-script! db "CREATE TABLE a (x); CREATE INDEX a_x ON a (x);") ; several statements, no parameters
(sqlite/close db)
(sqlite/open "app.db" {:read-only true})          ; the file must exist; writes fail with :code 8
```

Parameters bind by type: nil, string, byte array, double, else int64. Columns come back as long, double, string, byte array or nil.

## tarn

`silt.tarn/query` compiles a `tarn.ast` tree with `tarn.sql` and runs it on a silt connection. `silt.tarn/run` evaluates the same tree with tarn's closure interpreter instead: it reads each leaf the tree names once from the connection and returns rows in the same shape, so the two can be compared as sets. tarn is not a dependency of `silt.sqlite`; add it yourself, or use the `:tarn` alias from `deps.edn`.

```clojure
(require '[silt.tarn :as tarn] '[tarn.ast :refer [s eq]])
(def schema {:invoice-customer {:table "Invoice"  :key "InvoiceId"  :val "CustomerId"}
             :country          {:table "Customer" :key "CustomerId" :val "Country"}})
(tarn/query db schema (-> :invoice-customer (s :country) (eq "Brazil")))
;; => [[x v] ...], or flat [x v1 .. vn] for a tree built with both
(= (set (tarn/query db schema tree)) (set (tarn/run db schema tree)))
```

## Test

`bb test` runs the sqlite round-trip tests and tarn.part4's three queries against `../tarn/chinook.sqlite` (override with `CHINOOK`), checked against hand-written SQL and through both interpreters.

## License

Apache-2.0
