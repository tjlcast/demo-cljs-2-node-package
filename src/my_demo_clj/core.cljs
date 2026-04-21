(ns my-demo-clj.core
  (:require [clojure.string :as str]))

;; 使用 ^:export 元数据确保函数名在混淆后依然保留（或者在 shadow-cljs.edn 中配置）
(defn ^:export greet
  [name]
  (let [message (str "Hello, " name "! Welcome to ClojureScript.")]
    (js/console.log message) ;; 使用浏览器或 Node 的 console
    (js/console.log "123") ;; 输出额外的调试信息
    message))

(defn- finite-number?
  [value]
  (and (number? value)
       (js/Number.isFinite value)))

(defn- parse-number
  [value]
  (let [parsed (cond
                 (finite-number? value) value
                 (string? value) (js/parseFloat value)
                 :else js/NaN)]
    (if (finite-number? parsed) parsed nil)))

(defn- normalize-string
  [value fallback]
  (let [text (some-> value str .trim)]
    (if (seq text) text fallback)))

(defn- normalize-status
  [status]
  (-> status
      (normalize-string "unknown")
      .toLowerCase))

(defn- kebab->camel
  [value]
  (let [[head & tail] (str/split (name value) #"-")
        camel-key (apply str head (map str/capitalize tail))]
    (if (str/ends-with? camel-key "?")
      (subs camel-key 0 (dec (count camel-key)))
      camel-key)))

(defn- parse-date
  [value]
  (let [date (js/Date. value)
        time (.getTime date)]
    (when (finite-number? time)
      {:date date
       :epoch-ms time
       :iso (.toISOString date)})))

(defn- normalize-transaction
  [index transaction]
  (let [amount (parse-number (:amount transaction))
        timestamp (parse-date (:timestamp transaction))
        id (normalize-string (:id transaction) (str "tx-" (inc index)))
        category (normalize-string (:category transaction) "uncategorized")
        status (normalize-status (:status transaction))
        customer-id (normalize-string (or (:customer-id transaction)
                                          (:customerId transaction))
                                      "anonymous")
        errors (cond-> []
                 (nil? amount) (conj "amount must be a finite number")
                 (nil? timestamp) (conj "timestamp must be a valid date"))]
    (if (seq errors)
      {:valid? false
       :id id
       :index index
       :errors errors
       :raw transaction}
      {:valid? true
       :id id
       :amount amount
       :category category
       :status status
       :customer-id customer-id
       :timestamp (:iso timestamp)
       :epoch-ms (:epoch-ms timestamp)
       :raw transaction})))

(defn- risk-score
  [transaction high-value-threshold seen-customer?]
  (let [amount-score (cond
                       (>= (:amount transaction) (* high-value-threshold 2)) 45
                       (>= (:amount transaction) high-value-threshold) 25
                       :else 0)
        status-score (case (:status transaction)
                       "failed" 20
                       "refunded" 15
                       "disputed" 35
                       0)
        customer-score (if seen-customer? 0 10)]
    (min 100 (+ amount-score status-score customer-score))))

(defn- risk-level
  [score]
  (cond
    (>= score 70) "critical"
    (>= score 45) "high"
    (>= score 20) "medium"
    :else "low"))

(defn- add-valid-transaction
  [state transaction high-value-threshold]
  (let [seen-customer? (contains? (:seen-customers state) (:customer-id transaction))
        score (risk-score transaction high-value-threshold seen-customer?)
        enriched (assoc transaction
                        :risk-score score
                        :risk-level (risk-level score))]
    (-> state
        (update :valid-count inc)
        (update :total-amount + (:amount transaction))
        (update :seen-customers conj (:customer-id transaction))
        (update :processed conj enriched)
        (update-in [:category-summary (:category transaction) :count] (fnil inc 0))
        (update-in [:category-summary (:category transaction) :amount] (fnil + 0) (:amount transaction))
        (update-in [:status-summary (:status transaction)] (fnil inc 0))
        (cond-> (>= (:amount transaction) high-value-threshold)
          (update :high-value conj enriched)))))

(defn- summarize
  [state]
  (let [valid-count (:valid-count state)
        total-amount (:total-amount state)]
    (-> state
        (dissoc :seen-customers)
        (assoc :average-amount (if (pos? valid-count)
                                 (/ total-amount valid-count)
                                 0))
        (update :processed #(sort-by :risk-score > %))
        (update :high-value #(sort-by :amount > %)))))

(defn ^:export process-transactions
  "Process a JS payload of transactions and return a JS summary object.

  Accepts either an array of transaction objects or an object like:
  { transactions: [...], rules: { highValueThreshold: 1000 } }"
  [payload]
  (let [data (js->clj payload :keywordize-keys true)
        transactions (if (sequential? data) data (:transactions data []))
        rules (:rules data)
        high-value-threshold (or (parse-number (:high-value-threshold rules))
                                 (parse-number (:highValueThreshold rules))
                                 1000)
        initial-state {:valid-count 0
                       :invalid-count 0
                       :total-amount 0
                       :processed []
                       :invalid []
                       :high-value []
                       :category-summary {}
                       :status-summary {}
                       :seen-customers #{}}]
    (-> (reduce-kv
         (fn [state index transaction]
           (let [normalized (normalize-transaction index transaction)]
             (if (:valid? normalized)
               (add-valid-transaction state normalized high-value-threshold)
               (-> state
                   (update :invalid-count inc)
                   (update :invalid conj normalized)))))
         initial-state
         (vec transactions))
        summarize
        (assoc :threshold high-value-threshold
               :total-count (count transactions))
        (clj->js :keyword-fn kebab->camel))))
