(ns my-demo-clj.core
  (:gen-class))

(defn greet
  "一个简单的打招呼函数，感受 Clojure 的函数式魅力"
  [name]
  (let [message (str "Hello, " name "! Welcome to Clojure.")]
    (println message)
    (print "123")
    message)) ;; 函数会自动返回最后一个表达式的值

(defn -main
  "I don't do a whole lot ... yet."
  [& args]
  (println "Hello, World!")
  (greet "Clojure Learner")
  )

(greet "Ada")



