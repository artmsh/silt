(ns silt.sqlite
  "libsqlite3 through babashka.ffi: open, execute!, with-transaction."
  (:require [babashka.ffi :as ffi]))

(ffi/load-system-library "sqlite3")

(ffi/defcfn ^:private open-v2       "sqlite3_open_v2"       [:string :pointer :int :pointer] :int)
(ffi/defcfn close                   "sqlite3_close_v2"      [:pointer] :int)
(ffi/defcfn ^:private errmsg        "sqlite3_errmsg"        [:pointer] :string)
(ffi/defcfn ^:private exec          "sqlite3_exec"          [:pointer :string :pointer :pointer :pointer] :int)
(ffi/defcfn ^:private prepare-v2    "sqlite3_prepare_v2"    [:pointer :string :int :pointer :pointer] :int)
(ffi/defcfn ^:private step          "sqlite3_step"          [:pointer] :int)
(ffi/defcfn ^:private finalize      "sqlite3_finalize"      [:pointer] :int)
(ffi/defcfn ^:private bind-null     "sqlite3_bind_null"     [:pointer :int] :int)
(ffi/defcfn ^:private bind-int64    "sqlite3_bind_int64"    [:pointer :int :int64] :int)
(ffi/defcfn ^:private bind-blob     "sqlite3_bind_blob"     [:pointer :int :pointer :int :pointer] :int)
(ffi/defcfn ^:private bind-double   "sqlite3_bind_double"   [:pointer :int :double] :int)
(ffi/defcfn ^:private bind-text     "sqlite3_bind_text"     [:pointer :int :string :int :pointer] :int)
(ffi/defcfn ^:private column-count  "sqlite3_column_count"  [:pointer] :int)
(ffi/defcfn ^:private column-name   "sqlite3_column_name"   [:pointer :int] :string)
(ffi/defcfn ^:private column-type   "sqlite3_column_type"   [:pointer :int] :int)
(ffi/defcfn ^:private column-int64  "sqlite3_column_int64"  [:pointer :int] :int64)
(ffi/defcfn ^:private column-double "sqlite3_column_double" [:pointer :int] :double)
(ffi/defcfn ^:private column-blob   "sqlite3_column_blob"   [:pointer :int] :pointer)
(ffi/defcfn ^:private column-bytes  "sqlite3_column_bytes"  [:pointer :int] :int)
(ffi/defcfn ^:private column-text   "sqlite3_column_text"   [:pointer :int] :string)

;; SQLITE_TRANSIENT, the destructor value -1: SQLite copies the text before
;; sqlite3_bind_text returns, because the C string babashka.ffi made for the
;; call is freed when the call ends.
(def ^:private transient (ffi/segment -1))

(defn- check [db rc]
  (if (#{0 100 101} rc) ; SQLITE_OK, SQLITE_ROW, SQLITE_DONE
    rc
    (throw (ex-info (errmsg db) {:code rc}))))

(defn open
  "Opens file, creating it if need be, and returns the connection. With
  {:read-only true} the file must exist and the connection cannot write."
  ([file] (open file {}))
  ([file {:keys [read-only]}]
  (with-open [arena (ffi/confined-arena)]
    (let [out   (ffi/alloc arena :pointer)
          flags (if read-only 1 6)          ; SQLITE_OPEN_READONLY, or READWRITE | CREATE
          rc    (open-v2 file out flags ffi/null)
          db    (ffi/read out :pointer)]
      (when-not (zero? rc)
        (let [message (errmsg db)]
          (close db)
          (throw (ex-info (str file ": " message) {:code rc}))))
      db))))

(defn- bind! [db stmt params]
  (doseq [[i v] (map-indexed vector params)
          :let [n (inc i)]]
    (check db (cond (nil? v)    (bind-null stmt n)
                    (string? v) (bind-text stmt n v -1 transient)
                    (bytes? v)  (with-open [arena (ffi/confined-arena)]
                                  (let [p (ffi/alloc arena (max (alength ^bytes v) 1))]
                                    (ffi/write-array p :byte v)
                                    (bind-blob stmt n p (alength ^bytes v) transient)))
                    (double? v) (bind-double stmt n v)
                    :else       (bind-int64 stmt n (long v))))))

(defn- column [stmt i]
  (case (column-type stmt i)
    1 (column-int64 stmt i)                  ; SQLITE_INTEGER
    2 (column-double stmt i)                 ; SQLITE_FLOAT
    3 (column-text stmt i)                   ; SQLITE_TEXT
    4 (let [n (column-bytes stmt i)]         ; SQLITE_BLOB, copied out before the next step
        (if (zero? n)
          (byte-array 0)
          (ffi/read-array (ffi/reinterpret (column-blob stmt i) n) :byte n)))
    5 nil))                                  ; SQLITE_NULL

(defn execute!
  "Runs one SQL statement with its parameters on db and returns the rows it
  produced, each a map keyed by column name."
  [db [sql & params]]
  (with-open [arena (ffi/confined-arena)]
    (let [out (ffi/alloc arena :pointer)]
      (check db (prepare-v2 db sql -1 out ffi/null))
      (let [stmt (ffi/read out :pointer)]
        (try
          (bind! db stmt params)
          (let [ks (mapv #(keyword (column-name stmt %))
                         (range (column-count stmt)))]
            (loop [rows []]
              (if (= 100 (check db (step stmt)))
                (recur (conj rows (zipmap ks (map #(column stmt %) (range (count ks))))))
                rows)))
          (finally (finalize stmt)))))))

(defn execute-one! [db query]
  (first (execute! db query)))

(defn execute-script!
  "Runs every statement of sql, a string of ;-separated statements without
  parameters, on db; returns nil. Stops at the first statement that fails."
  [db sql]
  (check db (exec db sql ffi/null ffi/null ffi/null))
  nil)

(defmacro with-transaction
  "Runs body between BEGIN IMMEDIATE and COMMIT on db, and rolls back instead
  if body throws."
  [db & body]
  `(let [db# ~db]
     (execute! db# ["BEGIN IMMEDIATE"])
     (try
       (let [result# (do ~@body)]
         (execute! db# ["COMMIT"])
         result#)
       (catch Throwable t#
         (execute! db# ["ROLLBACK"])
         (throw t#)))))
