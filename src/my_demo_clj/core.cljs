(ns my-demo-clj.core)

;; 使用 ^:export 元数据确保函数名在混淆后依然保留（或者在 shadow-cljs.edn 中配置）
(defn ^:export greet
  [name]
  (let [message (str "Hello, " name "! Welcome to ClojureScript.")]
    (js/console.log message) ;; 使用浏览器或 Node 的 console
    (js/console.log "123") ;; 输出额外的调试信息
    message))