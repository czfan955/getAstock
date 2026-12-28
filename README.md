# 选股台 · A 股条件选股工作台

项目名：**getAstock**（路径 `D:\project\getAstock`）。

JDK 21 + Spring Boot 3 + 静态前端（原生 HTML/CSS/JS + 本地 ECharts）+ Redis。启动后端后直接打开
`http://localhost:8088/` 即可使用，无需另开前端服务。

## 功能对照需求

1. **Redis 持久化（TTL 30 天）**：模板、模板顺序、模板排序规则、交易日历、历史分时缓存全部存 Redis，默认过期时间 30 天（模板读取/写入都会续期）。
2. **输入模板 + 模拟调用 `/search-code`**：预置 5 个模板，可新建/改名/改条件/删除；点击模板自动填入条件输入框，点击「搜索」调用东方财富 `search-code` 接口。
3. **结果表格 + 按模板保存排序**：表头可点击临时排序；点击「保存排序到模板」把排序字段与方向写回当前模板。之后无论直接用模板条件还是修改输入框内容再搜索，都按该模板保存的排序排列（后端全量排序后再分页，序号重排为 1..N）。模板列表可拖拽或 ↑↓ 按钮调整顺序并持久化。
4. **悬停分时图 + 日 K 图**：鼠标移到股票名称弹出卡片，调用 `trends2`、`kline` 接口绘图，卡片为两列网格布局：**左上**最新交易日的分时图、**右上**日 K 图、**左下**所选日期分时图、**右下**所选日期次日分时图；未选择日期时只显示上排两图（最新分时 + 日 K）。列表上方有交易日选择器（仅交易日可选）。
5. **分页**：默认每页 15 条，可选 20 / 30 / 50。
6. **界面**：按 impeccable（Operate 模式）规范设计：浅色专业终端、数据优先、完整状态（空/加载/错误/禁用/焦点）、响应式（≥390px）。产物见 `PRODUCT.md`、`DESIGN.md`、`.impeccable/surfaces/`。
   > 说明：工作区中没有名为 `oil-ui` 的 skill，实际使用的是已安装的 `impeccable` skill（v4.13.2）。

## 环境要求

| 组件 | 版本 / 地址 | 说明 |
| --- | --- | --- |
| JDK | 21 | 本机：`D:\Java21\jdk-21.0.13.1+2`（Temurin 21.0.13.1） |
| Maven | 3.10+ | 本机已有 |
| Redis | `8.148.233.152:6379` | 远程 Redis 7.4；账号 `czf`，密码见 `application.yml`（`spring.data.redis.username/password`） |

## 构建与启动

```bat
:: 一键启动（Windows，自动使用本机 JDK 21 路径）
start.cmd
```

或手动：

```bash
export JAVA_HOME="D:/Java21/jdk-21.0.13.1+2"
mvn -DskipTests package
"$JAVA_HOME/bin/java" -jar target/astock-desk-1.0.0.jar
```

启动后访问 <http://localhost:8088/>。健康检查：`GET /api/health` → `{"status":"ok","redis":"up"}`。

## 使用说明

1. 左侧点击模板 → 条件自动填入输入框（右上角出现「排序跟随模板…」）。
2. 点击「搜索」→ 列表按模板保存的排序展示，带计数、排序来源与耗时。
3. 点击可排序表头 → 临时切换排序，出现「保存排序到模板」→ 点击后写回模板；再点「搜索」仍沿用模板排序。
4. 模板卡片：拖动左侧手柄（或 ↑↓ 按钮）调整顺序；悬停/聚焦后可用编辑、删除。
5. 工具栏：日期选择（只启用近 30 个交易日，非交易日/超范围置灰不可选）、每页条数（15/20/30/50）。
6. 悬停股票名称（触屏点击）→ 弹出分时 + 日 K 卡片；选了日期后追加所选日期分时与次一交易日分时；若选的是最新交易日，次一交易日显示「尚未到来」。

## 后端 API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/templates` | 模板列表（含排序规则） |
| POST | `/api/templates` | 新建 `{name, keyword, sort?}` |
| PUT | `/api/templates/{id}` | 修改 `{name?, keyword?}`（`sort` 省略则保留） |
| DELETE | `/api/templates/{id}` | 删除 |
| PUT | `/api/templates/{id}/sort` | 保存排序 `{key, indexName, order}` |
| POST | `/api/templates/reorder` | 调整顺序 `{ids:[...]}` |
| POST | `/api/search` | `{keyword, templateId?, page?, pageSize?, sort?}`；`sort` 为临时覆盖，缺省用模板保存排序 |
| GET | `/api/calendar` | 交易日历 `{today, latest, tradingDays[30]}` |
| GET | `/api/quote/minute?secid=&date=` | 分时序列；`date` 省略为最新交易日；近 5 日 1 分钟，近 30 日 5 分钟兜底 |
| GET | `/api/quote/kline?secid=&lmt=60` | 日 K（前复权） |
| GET | `/api/health` | 服务与 Redis 健康状态 |

`secid` 格式 `市场.代码`：`0`=深/北，`1`=沪，例 `0.002439`。

## Redis 键与 TTL（均为 30 天）

| Key | 内容 |
| --- | --- |
| `astock:templates` | 模板数组 JSON（含顺序与排序规则） |
| `astock:calendar` | 交易日历（按当天缓存，跨日/30 分钟后自动刷新） |
| `astock:minute:{secid}:{date}` | 历史（非最新）交易日分时缓存 |

## 东方财富接口（网页内部接口，无官方文档）

- 选股：`POST https://np-tjxg-g.eastmoney.com/api/smart-tag/stock/v3/pw/search-code`（`keyWordNew` 中文条件、`pageNo/pageSize`；`fingerprint` 必填随机 32 位 hex）
- 交易日历：`push2his.eastmoney.com/api/qt/stock/kline/get?secid=1.000001&klt=101...`（上证指数日 K 日期）
- 分时（近 5 日 1 分钟）：`push2his.eastmoney.com/api/qt/stock/trends2/get?...&ndays=5`
- 历史分时（近约 30 交易日 5 分钟）：`push2his.eastmoney.com/api/qt/stock/kline/get?...&klt=5&beg=YYYYMMDD&end=YYYYMMDD`
- 日 K：`push2his.eastmoney.com/api/qt/stock/kline/get?...&klt=101&fqt=1&lmt=60`

**已知限制**：历史分时上游仅提供近 30 个交易日（其中近 5 日 1 分钟粒度，其余为 5 分钟粒度），日期选择器据此限定可选范围；`push2` 系接口有 IP 限流，页面按需懒加载且缓存历史分时；接口字段/路径可能随上游调整。

## 目录结构

```
pom.xml
start.cmd / start.sh / build.cmd
src/main/java/com/get/astock/
  AStockDeskApplication.java  config/  model/  service/  web/
src/main/resources/
  application.yml
  static/index.html  static/css/app.css  static/js/{api,app,charts}.js
  static/js/vendor/echarts.min.js
PRODUCT.md  DESIGN.md  README.md
.impeccable/  （设计简报、方向契约、设计 token、审查截图）
```
