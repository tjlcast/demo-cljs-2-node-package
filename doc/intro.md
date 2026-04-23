# 用这个工程做例子：把 ClojureScript 函数打包成 ES Module，给 TypeScript 直接调用

这篇文章会用当前仓库 `my-demo-clj` 作为完整示例，带你从 0 到 1 走通下面这件事：

1. 写一个 ClojureScript 函数。
2. 用 `shadow-cljs` 把它打包成 ES Module。
3. 给它补上 TypeScript 类型声明。
4. 用 `npm pack` 打出一个可安装的包。
5. 在 TypeScript 项目里直接 `import` 并调用。

这篇文章是按新人视角写的。你不需要先懂 ClojureScript 编译原理，只要能跟着命令一步步操作，就能把自己的 ClojureScript 库交给 TypeScript 使用。

## 一、先看最终效果

这个仓库最终会产出一个 npm 风格的包，包的运行时代码是：

```text
out/lib/main.js
```

给 TypeScript 使用的声明文件是：

```text
types/index.d.ts
```

TypeScript 项目中可以这样写：

```ts
import { greet, processTransactions } from "cljs-lib";

console.log(greet("Ada"));

const result = processTransactions({
  transactions: [
    {
      id: "tx-1",
      amount: "2500",
      category: "books",
      status: "disputed",
      customerId: "customer-1",
      timestamp: "2026-04-21T00:00:00.000Z",
    },
  ],
  rules: {
    highValueThreshold: 1000,
  },
});

console.log(result.totalCount);
console.log(result.processed[0].riskScore);
```

也就是说，对 TypeScript 调用方来说，它看起来就像一个普通的 ESM npm 包。

## 二、这个示例工程里有哪些关键文件

先认识一下本文会用到的几个文件：

```text
src/my_demo_clj/core.cljs   ClojureScript 源码
shadow-cljs.edn             shadow-cljs 构建配置
package.json                npm 包配置
types/index.d.ts            TypeScript 类型声明
test/my_demo_clj/core_test.cljs  ClojureScript 测试
```

它们的职责可以先粗暴理解成：

- `core.cljs`：写你的业务逻辑。
- `shadow-cljs.edn`：告诉编译器“我要打成 ESM，并导出哪些函数”。
- `package.json`：告诉 npm 和 TypeScript“入口文件和类型文件在哪里”。
- `types/index.d.ts`：告诉 TypeScript“这些函数长什么样，返回什么类型”。

## 三、工具安装与环境准备

### 1. 必装工具

这个示例最少需要下面三个工具：

- `Node.js`
- `npm`
- `Java`（`shadow-cljs` 依赖 JVM）

可以先检查版本：

```bash
node -v
npm -v
java -version
```

只要这三个命令都能正常执行，就可以继续。

### 2. 这个示例是否必须安装 Leiningen 或 Clojure CLI

严格来说，**按本文这条“打包给 TypeScript 用”的路径，不是必须**。

因为当前项目已经在 `package.json` 中通过 npm 安装了 `shadow-cljs`：

```json
"devDependencies": {
  "shadow-cljs": "^2.28.18"
}
```

也就是说，本文里的核心命令都是通过 `npx shadow-cljs ...` 来跑的。

仓库里虽然有 `project.clj`，但你照着这篇文章做，不必先学会 Leiningen 才能打包成功。

## 四、安装项目依赖

进入项目根目录后执行：

```bash
npm install
```

这一步会安装 `shadow-cljs` 等 npm 依赖。

当前仓库里已经定义好了常用脚本：

```json
"scripts": {
  "build": "npx shadow-cljs release my-library",
  "test": "npx shadow-cljs compile test && node out/test/node-tests.cjs"
}
```

所以后面你只需要记住：

```bash
npm test
npm run build
```

## 五、写 ClojureScript 函数

这个工程的源码在：

[`src/my_demo_clj/core.cljs`](/Users/jialiangtang/code/clj/my-demo-clj/src/my_demo_clj/core.cljs)

里面有两个对外暴露的函数：

- `greet`
- `process-transactions`

先看一个最简单的导出函数：

```clojure
(defn ^:export greet
  [name]
  (let [message (str "Hello, " name "! Welcome to ClojureScript.")]
    (js/console.log message)
    message))
```

这里有几个新人最该注意的点：

### 1. `defn` 就是在定义函数

```clojure
(defn greet [name] ...)
```

它对应你熟悉的 JavaScript 大概就是：

```ts
function greet(name) {
  ...
}
```

### 2. `^:export` 表示这个函数可以被导出

```clojure
(defn ^:export greet ...)
```

它的作用是告诉编译器：这个函数是对外接口，不要在优化时把它变成不可引用的内部名字。

不过在这个项目里，真正决定“JS 最后能 import 到谁”的核心配置，还是 `shadow-cljs.edn` 里的 `:exports`。你可以把 `^:export` 理解成一个很好的补充标记。

### 3. ClojureScript 和 JavaScript 的数据互转很重要

当前示例的另一个导出函数：

```clojure
(defn ^:export process-transactions
  [payload]
  (let [data (js->clj payload :keywordize-keys true)
        ...
        ]
    ...
    (clj->js :keyword-fn kebab->camel)))
```

这里出现了两个高频工具：

- `js->clj`：把 JS 对象转成 ClojureScript 数据
- `clj->js`：把 ClojureScript 数据转回 JS 对象

这一步非常关键，因为：

- TypeScript 调用你时，传进来的是 JavaScript 对象。
- 你在 ClojureScript 里处理时，更适合用 map、vector、keyword。
- 返回给 TypeScript 时，又必须还原成 JS 对象。

如果你将来想把自己的函数暴露给 JS/TS，基本都会碰到这两个函数。

## 六、最关键的配置：用 shadow-cljs 打成 ES Module

这个项目的构建配置在：

[`shadow-cljs.edn`](/Users/jialiangtang/code/clj/my-demo-clj/shadow-cljs.edn)

当前核心配置如下：

```clojure
{:source-paths ["src" "test"]

 :dependencies []

 :builds
 {:my-library
  {:target :esm
   :output-dir "out/lib"
   :modules
   {:main
    {:entries [my-demo-clj.core]
     :exports {greet my-demo-clj.core/greet
               processTransactions my-demo-clj.core/process-transactions}}}}

  :test
  {:target :node-test
   :output-to "out/test/node-tests.cjs"}}}
```

下面逐项解释。

### 1. `:target :esm`

```clojure
:target :esm
```

这句是全文最重要的一句之一。

它告诉 `shadow-cljs`：

> 这次构建的目标产物是 ES Module。

所以打出来的 `out/lib/main.js`，是可以被现代 TypeScript / Vite / React / Node ESM 项目直接 `import` 的。

### 2. `:output-dir "out/lib"`

```clojure
:output-dir "out/lib"
```

表示构建产物输出到 `out/lib`。

打包后，你会看到类似：

```text
out/lib/main.js
```

### 3. `:entries [my-demo-clj.core]`

```clojure
:entries [my-demo-clj.core]
```

表示这个模块从哪个命名空间开始打包。

你可以把它理解成 JavaScript 里的入口文件概念。

### 4. `:exports`

```clojure
:exports {greet my-demo-clj.core/greet
          processTransactions my-demo-clj.core/process-transactions}
```

这句非常重要，它决定了最后 JavaScript 世界里能看到哪些导出名字。

这里的意思是：

- 把 `my-demo-clj.core/greet` 暴露成 ESM 导出名 `greet`
- 把 `my-demo-clj.core/process-transactions` 暴露成 ESM 导出名 `processTransactions`

所以最后 TypeScript 才能这样写：

```ts
import { greet, processTransactions } from "cljs-lib";
```

注意这里故意把：

- ClojureScript 里的 `process-transactions`
- 映射成 JavaScript 世界更常见的 `processTransactions`

这是个很推荐的习惯。因为 TS/JS 用户天然更熟悉 camelCase。

## 七、告诉 npm 和 TypeScript：入口文件在哪里

这部分配置在：

[`package.json`](/Users/jialiangtang/code/clj/my-demo-clj/package.json)

当前关键字段如下：

```json
{
  "name": "cljs-lib",
  "version": "1.0.0",
  "type": "module",
  "main": "./out/lib/main.js",
  "module": "./out/lib/main.js",
  "types": "./types/index.d.ts",
  "exports": {
    ".": {
      "types": "./types/index.d.ts",
      "import": "./out/lib/main.js",
      "default": "./out/lib/main.js"
    }
  },
  "files": [
    "out/lib",
    "types"
  ]
}
```

下面分开理解。

### 1. `type: "module"`

```json
"type": "module"
```

表示这个 npm 包按 ESM 方式工作。

### 2. `main` / `module`

```json
"main": "./out/lib/main.js",
"module": "./out/lib/main.js"
```

表示运行时代码入口是 `out/lib/main.js`。

### 3. `types`

```json
"types": "./types/index.d.ts"
```

表示 TypeScript 类型入口是 `types/index.d.ts`。

### 4. `exports`

```json
"exports": {
  ".": {
    "types": "./types/index.d.ts",
    "import": "./out/lib/main.js",
    "default": "./out/lib/main.js"
  }
}
```

这是现在非常推荐写的包导出方式。

它明确告诉 Node / 打包器 / TypeScript：

- 包根入口 `.` 的 ESM 代码在哪里
- 对应类型文件在哪里

### 5. `files`

```json
"files": [
  "out/lib",
  "types"
]
```

这表示执行 `npm pack` 或 `npm publish` 时，只把这些目录带上。

也就是说，消费者真正拿到的是“编译后的 JS + 类型声明”，而不是你的源码、测试和开发缓存。

这正是一个库包应有的样子。

## 八、给 TypeScript 补上类型声明

这一部分在：

[`types/index.d.ts`](/Users/jialiangtang/code/clj/my-demo-clj/types/index.d.ts)

这是当前示例里最关键的导出声明：

```ts
export function greet(name: string): string;

export function processTransactions(
  payload: TransactionInput[] | TransactionPayload
): TransactionSummary;
```

这一步非常重要，因为 **ClojureScript 编译出来的 JS 不会自动替你生成一份适合 TypeScript 使用的高质量 `.d.ts` 文件**。

所以最稳妥、也最容易控制的方式就是：

1. 让 ClojureScript 只负责生成运行时代码。
2. 你手写一个 `types/index.d.ts` 来描述公开 API。

对于库作者来说，这样做反而更清晰：

- 哪些函数对外公开，一眼能看出来。
- 入参和返回值的结构，可以按 TypeScript 习惯精确定义。
- JavaScript/TypeScript 调用者有完整编辑器提示。

### 为什么这个示例里的字段名是 camelCase

你会注意到 ClojureScript 内部经常写的是：

- `:customer-id`
- `:risk-score`
- `:high-value`

但 `types/index.d.ts` 里写的是：

- `customerId`
- `riskScore`
- `highValue`

这是因为 `core.cljs` 返回结果时做了这一步：

```clojure
(clj->js :keyword-fn kebab->camel)
```

也就是把 ClojureScript 的 kebab-case key 转成了 JavaScript 常见的 camelCase key。

这件事非常值，能大幅减少 TS 使用者的心智负担。

## 九、先跑测试，确保你的库没坏

当前项目已经提供了测试：

[`test/my_demo_clj/core_test.cljs`](/Users/jialiangtang/code/clj/my-demo-clj/test/my_demo_clj/core_test.cljs)

执行命令：

```bash
npm test
```

这个仓库里我实际执行的结果是通过的：

```text
Ran 4 tests containing 30 assertions.
0 failures, 0 errors.
```

对于新人，我非常建议养成这个顺序：

1. 改代码
2. `npm test`
3. `npm run build`

这样你很快就能知道问题出在“逻辑”还是“构建”。

## 十、如果你手里已经有一个现存的 cljs 项目，怎么补上 npm/package.json 这一套

这部分非常值得单独讲，因为很多人手里的项目并不是从零开始的新仓库，而是已经存在了这些情况之一：

- 已经有 `src/`，里面写了不少 `.cljs`
- 可能已经有 `project.clj`
- 或者已经有 `deps.edn`
- 但还没有 `package.json`
- 也没有给 TypeScript 消费准备的 ESM 导出

如果你是这种情况，可以按下面的迁移步骤做。

### 场景目标

把一个已有 cljs 项目，补造成这种结构：

```text
src/...                   你的现有 ClojureScript 源码
shadow-cljs.edn           新增：shadow-cljs 构建配置
package.json              新增：npm 包配置
types/index.d.ts          新增：TypeScript 类型声明
out/lib/main.js           构建后生成
```

### 第 1 步：在项目根目录初始化 npm

如果项目里还没有 `package.json`，先执行：

```bash
npm init -y
```

执行完后，项目根目录会多出一个最基础的 `package.json`。

### 第 2 步：安装 `shadow-cljs`

然后安装构建工具：

```bash
npm install
npm install --save-dev shadow-cljs
```

如果你是第一次接入 npm，第一条命令可能什么都不用装，但执行一下没坏处；第二条命令会真正把 `shadow-cljs` 放进 `devDependencies`。

安装后你的 `package.json` 里通常会出现：

```json
"devDependencies": {
  "shadow-cljs": "^2.28.18"
}
```

### 第 3 步：补一个 `shadow-cljs.edn`

如果原项目没有这个文件，就在根目录新建 `shadow-cljs.edn`：

```clojure
{:source-paths ["src"]

 :dependencies []

 :builds
 {:library
  {:target :esm
   :output-dir "out/lib"
   :modules
   {:main
    {:entries [my-lib.core]
     :exports {add my-lib.core/add}}}}}}
```

这里你需要改三处：

1. `:entries` 改成你的入口命名空间
2. `:exports` 改成你真的想暴露给 TS 的函数
3. 如果你的源码不在 `src`，把 `:source-paths` 一起改掉

### 第 4 步：在现有源码里挑一个对外入口命名空间

比如你现有项目里有这个文件：

```text
src/my_lib/core.cljs
```

里面可以先整理出一批明确的公共函数：

```clojure
(ns my-lib.core)

(defn ^:export add
  [a b]
  (+ a b))

(defn ^:export greet
  [name]
  (str "Hello, " name))
```

这里建议你把“给 TypeScript 用的对外 API”集中收敛到 1 个命名空间中，这样后面维护 `:exports` 和 `.d.ts` 都更简单。

### 第 5 步：把 `package.json` 改成一个 npm 库配置

你可以把初始化出来的 `package.json` 改成类似这样：

```json
{
  "name": "my-cljs-lib",
  "version": "1.0.0",
  "description": "ClojureScript library packaged as ES module",
  "type": "module",
  "main": "./out/lib/main.js",
  "module": "./out/lib/main.js",
  "types": "./types/index.d.ts",
  "exports": {
    ".": {
      "types": "./types/index.d.ts",
      "import": "./out/lib/main.js",
      "default": "./out/lib/main.js"
    }
  },
  "files": [
    "out/lib",
    "types"
  ],
  "scripts": {
    "build": "npx shadow-cljs release library"
  },
  "devDependencies": {
    "shadow-cljs": "^2.28.18"
  }
}
```

这一步的本质是：把你的 cljs 项目同时变成一个 npm 包。

### 第 6 步：新增 TypeScript 声明文件

在项目里新建：

```text
types/index.d.ts
```

内容例如：

```ts
export function add(a: number, b: number): number;
export function greet(name: string): string;
```

这一步不是可选优化，而是推荐你一开始就补上。否则 TypeScript 用户即使能 import，也很容易失去类型提示。

### 第 7 步：第一次执行构建命令

现在可以正式执行：

```bash
npx shadow-cljs release library
```

或者如果你已经写了 `scripts.build`：

```bash
npm run build
```

构建成功后，应该能看到：

```text
out/lib/main.js
```

### 第 8 步：验证 npm 包内容

建议继续执行：

```bash
npm pack
```

然后检查生成的 `.tgz` 包里，是否真的包含：

- `out/lib/main.js`
- `types/index.d.ts`
- `package.json`

如果没有，优先检查 `package.json` 的 `files` 字段和路径是否写对。

### 一个现存项目最常见的迁移顺序

如果你想要一个最实用的顺序，我建议这样做：

1. 保持现有 cljs 代码先不要大改
2. 补 `package.json`
3. 安装 `shadow-cljs`
4. 新增 `shadow-cljs.edn`
5. 指定一个最小可用入口命名空间
6. 先只导出 1 到 2 个函数验证链路
7. 补 `types/index.d.ts`
8. `npm run build`
9. `npm pack`
10. 在一个小的 TS demo 项目里安装验证

这样迁移最稳。先把链路打通，再慢慢扩大导出面。

## 十一、正式构建 ESM 包

执行：

```bash
npm run build
```

这个命令对应的是：

```bash
npx shadow-cljs release my-library
```

当前仓库里我实际执行后，构建成功。

构建产物会出现在：

```text
out/lib/main.js
```

这就是 TypeScript 最终 import 的运行时代码。

## 十二、把它打成可安装的 npm 包

如果你想把这个库交给另一个前端项目使用，推荐继续执行：

```bash
npm pack
```

这会生成一个类似下面这样的文件：

```text
cljs-lib-1.0.0.tgz
```

这个 `.tgz` 文件就是你可以分发给别的项目的包。

推荐的完整打包前流程是：

```bash
npm test
npm run build
npm pack
```

## 十三、TypeScript 项目里怎么安装和导入

### 1. 安装这个本地打好的包

假设你已经在当前项目根目录生成了：

```text
cljs-lib-1.0.0.tgz
```

那么在另一个 TypeScript 项目里执行：

```bash
npm install /你的路径/cljs-lib-1.0.0.tgz
```

如果你是把包文件复制到了当前 TS 项目目录，也可以这样：

```bash
npm install ./cljs-lib-1.0.0.tgz
```

### 2. 在 TypeScript 中导入

```ts
import { greet } from "cljs-lib";

const message = greet("Ada");
console.log(message);
```

### 3. 调用复杂一点的函数

```ts
import { processTransactions } from "cljs-lib";

const summary = processTransactions({
  transactions: [
    {
      id: "tx-1",
      amount: "1200",
      category: "books",
      status: "paid",
      customerId: "customer-1",
      timestamp: "2026-04-21T00:00:00.000Z",
    },
    {
      id: "tx-2",
      amount: 2500,
      category: "games",
      status: "disputed",
      customerId: "customer-2",
      timestamp: "2026-04-22T00:00:00.000Z",
    },
  ],
  rules: {
    highValueThreshold: 1000,
  },
});

console.log(summary.totalCount);
console.log(summary.validCount);
console.log(summary.processed[0].riskLevel);
console.log(summary.highValue.map((item) => item.id));
```

因为包里已经通过 `package.json` 声明了：

```json
"types": "./types/index.d.ts"
```

所以大多数 TypeScript 工程都会自动拿到类型提示，不需要你额外配置。

## 十四、如果你想把自己的 ClojureScript 工程也改造成这样

你可以直接按下面 checklist 操作。

### 第 1 步：准备一个 ClojureScript 命名空间

例如：

```clojure
(ns my-lib.core)

(defn ^:export add
  [a b]
  (+ a b))
```

### 第 2 步：写 `shadow-cljs.edn`

最小可用版本可以长这样：

```clojure
{:source-paths ["src"]

 :builds
 {:library
  {:target :esm
   :output-dir "out/lib"
   :modules
   {:main
    {:entries [my-lib.core]
     :exports {add my-lib.core/add}}}}}}
```

### 第 3 步：写 `package.json`

最小示例：

```json
{
  "name": "my-cljs-lib",
  "version": "1.0.0",
  "type": "module",
  "main": "./out/lib/main.js",
  "module": "./out/lib/main.js",
  "types": "./types/index.d.ts",
  "exports": {
    ".": {
      "types": "./types/index.d.ts",
      "import": "./out/lib/main.js",
      "default": "./out/lib/main.js"
    }
  },
  "files": ["out/lib", "types"],
  "scripts": {
    "build": "npx shadow-cljs release library"
  },
  "devDependencies": {
    "shadow-cljs": "^2.28.18"
  }
}
```

### 第 4 步：写 `types/index.d.ts`

```ts
export function add(a: number, b: number): number;
```

### 第 5 步：安装依赖并构建

```bash
npm install
npm run build
```

### 第 6 步：打包并给 TS 项目安装

```bash
npm pack
```

然后在 TS 项目里：

```bash
npm install ./my-cljs-lib-1.0.0.tgz
```

最后：

```ts
import { add } from "my-cljs-lib";

console.log(add(1, 2));
```

## 十五、新人最容易踩的坑

### 1. 只写了 `^:export`，但没在 `shadow-cljs.edn` 里配置 `:exports`

如果你想让外部世界稳定地 `import { xxx } from "your-lib"`，最稳妥的做法还是显式写：

```clojure
:exports {xxx your.ns/xxx}
```

不要把“对外 API”只靠猜。

### 2. 构建成功了，但 TypeScript 没有类型提示

先检查三件事：

1. `types/index.d.ts` 文件是否存在。
2. `package.json` 的 `types` 是否指向了正确路径。
3. `exports["."].types` 是否也配置好了。

### 3. ClojureScript 返回的是 kebab-case key，TS 侧用起来很别扭

强烈建议在返回 JS 时统一做一层 key 转换，就像这个示例一样：

```clojure
(clj->js :keyword-fn kebab->camel)
```

这样 TS 使用体验会好很多。

### 4. 传进来的明明是 JS 对象，为什么 ClojureScript 里取不到值

因为你拿到的是 JS 对象，不是 ClojureScript map。

记得先转：

```clojure
(js->clj payload :keywordize-keys true)
```

### 5. 包里带了太多开发文件

用 `package.json` 的 `files` 字段把发布内容收紧：

```json
"files": ["out/lib", "types"]
```

这样消费者拿到的包会更干净。

## 十六、推荐你照着执行一遍的完整命令清单

在当前仓库根目录：

```bash
npm install
npm test
npm run build
npm pack
```

如果你只是想验证“这个仓库是否已经能打给 TypeScript 用”，看到这四步都成功，就说明链路已经通了。

## 十七、最后做个总结

把 ClojureScript 打包给 TypeScript 使用，核心其实只有四件事：

1. 用 `shadow-cljs` 的 `:target :esm` 产出 ES Module。
2. 用 `:exports` 显式声明哪些函数对外开放。
3. 用 `package.json` 告诉 npm/TypeScript 入口和类型文件在哪里。
4. 手写 `.d.ts`，把你的公共 API 清楚地描述出来。

这个仓库已经把这四步都串起来了，所以它是一个很好的模板。你完全可以把自己的业务函数替换进 `src/my_demo_clj/core.cljs`，然后沿着这篇文章里的步骤，把自己的 ClojureScript 能力暴露给 TypeScript 项目使用。

如果你准备继续扩展这个示例，下一步最值得做的通常是：

- 增加更多导出函数
- 按公开 API 继续补全 `types/index.d.ts`
- 给每个导出函数补测试
- 最后再考虑发布到私有 npm 仓库或公开 npm
