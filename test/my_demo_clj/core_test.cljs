(ns my-demo-clj.core-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [my-demo-clj.core :as core]))

(defn- js-result->clj
  [value]
  (js->clj value :keywordize-keys true))

(deftest greet-test
  (testing "returns the exported greeting message"
    (is (= "Hello, Ada! Welcome to ClojureScript."
           (core/greet "Ada")))))

(deftest process-transactions-summarizes-valid-transactions
  (testing "normalizes, scores, groups, and sorts valid transactions"
    (let [result (js-result->clj
                  (core/process-transactions
                   #js {:transactions
                        #js [#js {:id "tx-1"
                                  :amount "2500"
                                  :category "books"
                                  :status "disputed"
                                  :customerId "customer-1"
                                  :timestamp "2026-04-21T00:00:00.000Z"}
                             #js {:id "tx-2"
                                  :amount 900
                                  :category "games"
                                  :status "paid"
                                  :customerId "customer-1"
                                  :timestamp "2026-04-22T00:00:00.000Z"}]
                        :rules #js {:highValueThreshold 1000}}))
          processed (:processed result)
          high-risk (first processed)
          low-risk (second processed)]
      (is (= 2 (:totalCount result)))
      (is (= 2 (:validCount result)))
      (is (= 0 (:invalidCount result)))
      (is (= 3400 (:totalAmount result)))
      (is (= 1700 (:averageAmount result)))
      (is (= 1000 (:threshold result)))
      (is (= {:disputed 1 :paid 1} (:statusSummary result)))
      (is (= {:books {:count 1 :amount 2500}
              :games {:count 1 :amount 900}}
             (:categorySummary result)))
      (is (= "tx-1" (:id high-risk)))
      (is (true? (:valid high-risk)))
      (is (= "critical" (:riskLevel high-risk)))
      (is (= 90 (:riskScore high-risk)))
      (is (= "customer-1" (:customerId high-risk)))
      (is (= "tx-2" (:id low-risk)))
      (is (= "low" (:riskLevel low-risk)))
      (is (= ["tx-1"] (mapv :id (:highValue result)))))))

(deftest process-transactions-reports-invalid-transactions
  (testing "keeps invalid transactions with validation errors"
    (let [result (js-result->clj
                  (core/process-transactions
                   #js {:transactions
                        #js [#js {:id "bad-amount"
                                  :amount "not-a-number"
                                  :timestamp "2026-04-21T00:00:00.000Z"}
                             #js {:id "bad-date"
                                  :amount 25
                                  :timestamp "not-a-date"}]}))
          invalid (:invalid result)]
      (is (= 2 (:totalCount result)))
      (is (= 0 (:validCount result)))
      (is (= 2 (:invalidCount result)))
      (is (= 0 (:totalAmount result)))
      (is (= 0 (:averageAmount result)))
      (is (= ["amount must be a finite number"]
             (:errors (first invalid))))
      (is (false? (:valid (first invalid))))
      (is (= ["timestamp must be a valid date"]
             (:errors (second invalid)))))))

(deftest process-transactions-accepts-array-payload
  (testing "uses defaults when the payload is a raw JS array"
    (let [result (js-result->clj
                  (core/process-transactions
                   #js [#js {:amount 1000
                             :category "uncategorized"
                             :status "paid"
                             :timestamp "2026-04-21T00:00:00.000Z"}]))
          transaction (first (:processed result))]
      (is (= 1000 (:threshold result)))
      (is (= "tx-1" (:id transaction)))
      (is (= "anonymous" (:customerId transaction)))
      (is (= "medium" (:riskLevel transaction)))
      (is (= ["tx-1"] (mapv :id (:highValue result)))))))
