# 07 — RSS、抓取与内容处理

## 1. 输入与流程

~~~text
安全校验 feed URL → HTTP GET/条件请求 → Rome 解析 RSS/Atom
→ 字段规范化 → dedupe_key → upsert FeedEntry
→ 排队 ArticleContent → 安全抓取 canonical URL
→ Jsoup DOM 解析 → Readability4J 提取 → 净化/限长
→ 保存正文状态及处理版本
~~~

Feed 拉取、文章抓取和 HTML 提取分别记录耗时、状态和可重试错误。网络调用始终在数据库事务之外执行。一个来源的坏条目不得中断同一 feed 其余项目的持久化。

## 2. Feed URL 校验

- 只接受 HTTP/HTTPS；拒绝含用户名/密码、危险 scheme、控制字符和超长 URL。
- 规范化主机名、默认端口和路径时保留真实路径语义；不要随意删除查询参数。
- DNS 解析后拒绝 localhost、私有地址、loopback、link-local、multicast、保留网络及云元数据目标；IPv4-mapped IPv6 同样校验。
- 每个重定向都重新解析和校验目标，限制重定向次数；禁止跨协议降级；限制压缩后响应大小，防解压炸弹。
- 连接、读超时、每主机并发和整体并发需配置；HTTPS 证书校验必须开启。
- 地址重新解析与实际连接之间存在 DNS rebinding 风险；HTTP client 应绑定已校验地址或通过 egress 网络策略约束，并在阶段 0 明确实现方案。

## 3. 轮询和解析

- 优先使用 If-None-Match/ETag 和 If-Modified-Since/Last-Modified；304 记录成功轮询，无条目变更。
- Rome 解析 RSS 2.x、RDF/RSS 1.0、Atom 常见结构；未知/畸形 feed 记录 parse error，不应吞掉原始定位信息。
- 对每条 feed entry 映射：external id/GUID、canonical URL、title、author、summary、published/updated 日期、language 及受限白名单内的扩展字段。
- 缺失/不可解析日期时保留 null 与 first_seen_at；不得用当前时间伪装发布日期。
- Feed 重定向后的最终 URL可作为候选 canonical feed URL，但合并两个 FeedSource 前需严格验证身份，避免意外合并。
- 来源轮询频率按全局和单源配置限制；失败指数退避加抖动；401/403/404/410 与临时 5xx/超时分开分类。是否自动禁用 410 源为 TBD。

## 4. 去重

依次选择：规范化 GUID/Atom ID；规范化条目 URL；由 feed_source_id、规范化标题、published_at 的稳定哈希。所有算法带版本标记，以便将来改变规则时避免静默碰撞。无 GUID、URL 和标题的项目作为无效记录计入 poll_run 统计，不进文章库。

URL 规范化只移除明确可安全忽略的片段；跟踪参数清理列表不能误删内容身份参数。不能只用标题去重，也不能跨来源无条件合并文章。

## 5. 正文抓取

- 首选 feed entry 的链接；禁止跟随至非公网地址，设置重定向上限、总超时、内容类型白名单和响应字节上限。
- `text/html`、`application/xhtml+xml` 可处理；PDF、视频、登录页等不支持类型标记为 UNAVAILABLE 或稍后扩展，不返回伪造空正文。
- Jsoup 解析响应编码，限制 DOM 大小和节点数量；Readability4J 提取正文候选。
- 提取结果做最低合理内容判定（文本长度、有效标题等）；阈值先作为配置，在实测文章集上校准。提取失败保留原始 feed 摘要供前端和 EPUB 回退。
- ArticleContent 保存 extractor_name 和 processor_version。升级提取器可通过显式重处理任务生成新版本，不静默覆盖已固定的历史批次快照。
- 站点 robots、速率限制、版权与服务条款的遵守策略在实现前核验；不得规避身份验证、付费墙、CAPTCHA 或访问控制。

## 6. HTML 净化和链接

- 使用 allowlist 净化器，仅保留正文所需的语义元素（标题、段落、列表、引用、表格、代码、强调、链接、图片等）；禁用 script/style 中的脚本、form、iframe、object、embed、事件属性、危险 CSS 和 `javascript:` / `data:` URL。
- 清理 `target`、外部字体、远程样式和刷新标签；链接保留为绝对 HTTPS/HTTP 并标记来源。
- UI 不直接渲染未净化 HTML；若使用 HTML renderer，增加隔离和 CSP。EPUB 对净化后的 XHTML 再做 XML 安全校验。
- 图片平台候选实现（2027-01-01）：默认下载并内嵌经 URL、MIME、大小、像素与数量校验的 JPEG/PNG，复用 SSRF 校验并在内存中重新编码去除原始元数据；超限/失败图片保留安全 `<img>` 并通过 EPUB 占位文本回退。是否在目标 Kindle 正常显示仍待实机验证。
- 不抓取 CSS、脚本、跟踪像素或第三方 iframe。

## 7. 失败分类、重试与诊断

错误码示例：FEED_DNS_FAILED、FEED_TIMEOUT、FEED_HTTP_4XX、FEED_PARSE_FAILED、ENTRY_NO_URL、ARTICLE_BLOCKED、ARTICLE_UNSUPPORTED_TYPE、ARTICLE_TOO_LARGE、ARTICLE_EXTRACT_EMPTY。错误码稳定、日志中不含令牌、cookie、完整敏感查询参数或大段文章正文。

临时网络错误可进入 RETRY_WAIT；永久/不支持情况进入 UNAVAILABLE。最大尝试次数、退避时长、每源并发和响应限制应集中配置并在 NAS 验证后定值。失败详情保存受限长度的清洁摘要和 correlation id。

## 8. 数据源和测试语料

使用自建 fixture feed 覆盖 RSS、Atom、无 GUID、重复项、无效 XML、缺失日期、HTTP validators 和多种文章 HTML。不要把真实私有站点响应或凭据提交到仓库。站点特定解析器须有可共享的脱敏 fixture，并评估后续维护成本。

## 9. 阶段 2 已实现范围（手动发现）

- URL 策略 `FeedUrlPolicy`：仅允许绝对 `http`/`https`，拒绝凭据、控制字符/空白、非法端口、超过 `FEED_FETCH_MAX_URL_LENGTH`（默认 2048）；规范化 scheme/主机小写、默认端口移除、空路径补 `/`、路径 normalize，保留查询参数和真实路径语义，移除 fragment。显式阻止 `localhost`、`.localhost`、`.local`、`.internal`、`.home.arpa`、`metadata.google.internal` 等主机名。
- 公网地址策略 `PublicAddressPolicy` 为默认拒绝：loopback、私网 RFC1918、链路本地（含 `169.254.169.254`）、CGNAT `100.64/10`、组播、保留/文档/基准测试网段、IPv6 ULA/link-local/组播/文档/Teredo/6to4/NAT64 及 IPv4-mapped IPv6 均拒绝。预校验与 Apache HttpClient 5 连接时 `ValidatingDnsResolver` 都会解析并校验；DNS 解析有 3 秒超时。
- `SafeFeedFetcher`：禁用自动重定向、自动重试与 Cookie；手动跟随重定向时逐个重新校验 URL/公网地址，禁止 HTTPS→HTTP 降级；默认最多 3 次重定向（`FEED_FETCH_MAX_REDIRECTS`）、连接超时 5 秒、读取超时 10 秒（`FEED_FETCH_CONNECT_TIMEOUT`/`READ_TIMEOUT`）、响应体最大 2 MiB（`FEED_FETCH_MAX_RESPONSE_BYTES`，声明长度与实际流式读取都检查）、连接池总连接 20/每路由 5。TLS 证书校验保持开启；错误映射为 `FEED_TIMEOUT`/`FEED_DNS_FAILED`/`FEED_TLS_FAILED`/`FEED_FETCH_FAILED`/`FEED_HTTP_ERROR`/`FEED_REDIRECT_INVALID`/`FEED_REDIRECT_LIMIT`/`FEED_TOO_LARGE`/`FEED_URL_BLOCKED`，不返回远端正文。响应 `Content-Type` 规范化时保留 `charset` 等参数（如 `text/xml;charset=UTF-8` 规范化为 `text/xml; charset=UTF-8`、`gbk` 原样保留），避免 Rome `XmlReader` 因丢失字符集按 US-ASCII 解码中文；真实 RSS 文本仍不进入错误响应。
- `RomeFeedParser` 解析 RSS 2.x、RDF/RSS 1.0、Atom，解析前禁用 DOCTYPE/实体扩展以降低 XXE 风险；解析失败返回空并把展示字段截断（标题 500、描述 4000、语言 32 字符），站点 URL 仅保留无凭据的 HTTP/HTTPS 地址。
- `JsoupAlternateFeedDiscoverer` 只解析响应体，不执行脚本/加载资源，检查 `link[rel~=alternate][href]` 且 `type` 为 RSS/Atom/RDF/XML，候选相对页面最终 URL 绝对化、去重并受 `FEED_FETCH_MAX_ALTERNATE_FEEDS`（默认 5）限制。
- 手动发现成功只 upsert `FeedSource`，不创建订阅。
- 测试覆盖：`FeedUrlPolicyTest`（IPv4/IPv6/本机/私网/metadata/保留网段）、`SafeFeedFetcherTest`（重定向、降级拒绝、次数限制、HTTP 错误分类、大小限制、响应 `Content-Type` 保留并规范化 `charset`）、`ValidatingDnsResolverTest`（连接时 DNS 二次校验）、`RomeFeedParserTest`（RSS/Atom/畸形/DOCTYPE、`text/xml; charset=UTF-8` 中文解析）、`JsoupAlternateFeedDiscovererTest`、`FeedDiscoveryServiceTest`、集成测试使用假抓取器避免外网依赖。2026-12-31 已对 `https://www.tmtpost.com/rss.xml` 完成一次真实公网抓取（HTTP 200、19 条目入库，见 docs/17）；其他真实站点、真实 DNS rebinding/重定向服务器和容器出站策略验证仍未执行。

## 10. 阶段 3 已实现范围（轮询与条目入库）

- **条件请求与 304**：`SafeFeedFetcher` 支持 `If-None-Match`（ETag）与 `If-Modified-Since`（Last-Modified）；响应 304 不读取响应体，`FetchedDocument` 标记 `notModified=true` 并保留旧 validators。成功 200 时保存新 validators（缺失则清空旧值，避免发送过期条件）；304 记录 `poll_run.status=NOT_MODIFIED`、不改变 `feed_entry`，源回到 `IDLE`。重定向仍逐跳执行原有 SSRF/降级/次数/超时/大小限制。
- **条目解析**：`RomeFeedParser` 为每个条目提取 GUID/Atom ID、链接、标题、作者、摘要、发布时间与源更新时间；缺失日期保持 null，不用当前时间伪装发布日期；标题缺失时可退回链接/GUID 作为展示标题。Rome 在 RSS 缺少 GUID 时可能回退 link 作为 uri，去重键仍按 GUID → URL → fallback 顺序统一计算。
- **去重与幂等入库**：`FeedEntryNormalizer` 使用带版本前缀 `v1:` 的去重键：规范化 GUID/Atom ID → 规范化条目 URL → `(feed_source_id, 规范化标题, published_at)` 的 SHA-256 哈希。URL 采用 `FeedUrlPolicy` 语法规范化（相对链接基于响应最终 URL 解析；非法或显式被阻止主机名如 localhost/内部后缀的链接不入库为 canonical URL，可退回其他身份字段；IP 字面量/域名的公网地址校验按设计在抓取阶段执行，正文抓取前仍须经过完整 SSRF 校验）。无 GUID/URL/标题的条目计入 `poll_run.entries_seen` 但不写入 `feed_entry`。`JdbcFeedEntryStore` 以 `(feed_source_id, dedupe_key)` 唯一约束 + `ON CONFLICT DO NOTHING` + 批量更新保证重复/并发轮询不产生重复条目。
- **轮询租约与幂等**：`JdbcFeedSourcePollStore` 用条件 `UPDATE` 原子领取 `ACTIVE` 源（`poll_status`、`lease_owner`、`lease_until`），租约过期可恢复；外部网络调用在数据库事务外执行。单源成功/失败与 `poll_run` 回写在同一短事务内；单源失败被隔离记录，不影响同批其他源。手动刷新端点同步执行并受同一租约保护。
- **错误分类与退避（本项目候选）**：可重试错误（超时、DNS/TLS、一般网络失败、5xx/429 `FEED_HTTP_ERROR`）写入 `RETRY_WAIT` 并按 `polling.retry-base` 为起点指数退避、受 `polling.retry-max` 封顶并加 `polling.jitter-ratio` 抖动；当前没有最大重试次数自动停用，命中 `retry-max` 后保持该间隔继续重试。不可重试错误（4xx 等非重试 `FEED_HTTP_ERROR`、`FEED_PARSE_FAILED`、`FEED_TOO_LARGE`、`FEED_URL_BLOCKED`、`FEED_REDIRECT_INVALID`、`FEED_REDIRECT_LIMIT`）将源标记 `INVALID` 并保留订阅关系；原版对 401/403/404/410 及“410 是否自动禁用”的精确语义仍为 TBD，本项目暂按上述候选策略实现。
- **调度恢复**：Quartz JDBC JobStore 使用独立 `quartz` schema（`V3` 迁移），`SourcePollJob` 按固定间隔调用 `FeedPollService.pollDueSources()`，单次最多领取 `polling.batch-size` 个到期源；`polling.enabled=false` 可关闭自动任务但保留手动刷新。Quartz 禁止同一作业并发执行，数据库租约作为跨进程/重复触发与崩溃恢复的第二道保护；`polling.schedule-interval` 范围 10s–24h，`lease-duration` 范围 10s–1h。
- **测试覆盖**：`PollingIntegrationTest`（6 项，嵌入式 PostgreSQL 17.12.0 + 假抓取器）覆盖首次轮询入库与重复轮询幂等、条件请求/304、暂时失败退避与单源隔离、永久失败标记 `INVALID` 并拒绝后续刷新、租约并发阻断与过期恢复、refresh 端点认证/CSRF/越权隔离/成功结果；`FeedEntryNormalizerTest`（5 项）覆盖去重优先级、URL 规范化/阻止主机回落、无效条目跳过、标题哈希归一化；`RomeFeedParserTest` 覆盖条目字段与日期映射；`QuartzSchedulingIntegrationTest` 验证启用自动轮询时作业与触发器持久化到 `quartz` schema；`DatabaseMigrationIntegrationTest` 验证 V3 与 Quartz 表/列注释。2026-12-31 已用 `https://www.tmtpost.com/rss.xml` 真实首次轮询入库 19 条并处理正文 19 篇；真实公网条件请求/304、真实 Quartz misfire/重启进程故障注入仍未执行。

## 11. 阶段 4.1 已实现范围（正文抓取与净化）

- **抓取复用与边界**：新增 `content` 模块与 `ArticleFetcher`/`SafeArticleFetcher`，委托既有 `FeedFetcher`（`SafeFeedFetcher`）执行受限 HTTP 抓取，复用 `FeedUrlPolicy`/`PublicAddressPolicy`、连接时 `ValidatingDnsResolver` 二次校验、逐跳重定向校验、HTTPS→HTTP 降级拒绝、TLS 校验、响应体 2 MiB 上限与超时配置；不发送调用方 Cookie 或凭据。仅接受 `text/html` 与 `application/xhtml+xml`，其他类型映射为 `ARTICLE_UNSUPPORTED_TYPE`；Feed 抓取错误码在正文边界映射为 `INVALID_ARTICLE_URL`、`ARTICLE_BLOCKED`、`ARTICLE_TOO_LARGE`、`ARTICLE_HTTP_ERROR`、`ARTICLE_TIMEOUT`、`ARTICLE_DNS_FAILED`、`ARTICLE_TLS_FAILED`、`ARTICLE_REDIRECT_INVALID`、`ARTICLE_REDIRECT_LIMIT`、`ARTICLE_FETCH_FAILED`，保留原可重试标记，错误消息不包含远端响应体或完整敏感 URL。
- **提取与净化**：新增 `ArticleExtractor`/`ReadabilityArticleExtractor`，引入 Readability4J `1.0.8`（`net.dankito.readability4j:readability4j`）。解析前移除 `script`/`style`/`noscript`/`iframe`/`frame`/`frameset`/`object`/`embed`/`form`/`input`/`button`/`textarea`/`select`/`option`/`link`/`meta`/`base`/`svg`/`math`；Jsoup 解析按 BOM/meta 探测编码并以最终响应 URL 为基准；解析后 DOM 元素数超过 `content.fetch.max-dom-nodes`（默认 50,000）或净化 HTML 超过 `content.fetch.max-sanitized-chars`（默认 500,000 字符）标记 `ARTICLE_TOO_LARGE`；Readability4J 提取正文后用 Jsoup allowlist 净化，仅保留语义标题/段落/列表/引用/表格/代码/强调/链接/图片/figcaption 等元素，拒绝事件属性、内联样式、`javascript:`/`data:` 协议与嵌入内容，相对链接和图片地址转为绝对 HTTP(S)，链接附加 `rel="nofollow noopener noreferrer"`；纯文本超过 `content.fetch.max-plain-text-chars`（默认 500,000 字符）截断保存，短于 `content.fetch.min-text-length`（默认 200 字符）返回空并标记 `ARTICLE_EXTRACT_EMPTY`。
- **状态、租约与重试**：新增 `ArticleContentService`、`ArticleContentStore`/`JdbcArticleContentStore`、`ArticleFetchJob` 与 `ContentScheduleConfiguration`（Quartz 作业 `article-fetch-job`，由 `content.fetch.enabled` 控制；关闭自动任务时手动重试端点仍可用）。每次自动任务先按批量上限为缺失记录的条目补建 `PENDING`，再以 `FOR UPDATE SKIP LOCKED` 原子领取到期 `PENDING`/`RETRY_WAIT` 或租约过期 `FETCHING` 并增加尝试次数；每次领取使用独立 `lease_owner`，抓取/提取/净化在数据库事务外执行，回写 `READY`/`RETRY_WAIT`/`UNAVAILABLE` 时校验 `lease_owner` 与 `FETCHING` 状态，避免慢任务或手动重试后的旧任务覆盖新结果。成功时写入净化 HTML、纯文本、`extractor_name=readability4j+jsoup`、`processor_version=v2`（图片内嵌前为 `v1`）、`fetched_at` 并把纯文本 SHA-256 写入 `feed_entry.content_hash`。可重试失败在未达 `content.fetch.max-attempts`（默认 3，范围 1–10）时进入 `RETRY_WAIT`；无原文链接、非法 URL、不支持类型、永久提取失败与达到最大尝试次数进入 `UNAVAILABLE`。未新增数据库迁移，复用 `article_content` 既有约束与索引。
- **图片抓取与内嵌（2027-01-01 扩展）**：新增 `ArticleImage`/`ArticleImageFetcher`/`SafeArticleImageFetcher` 与 `ArticleImageQuery`/`JdbcArticleImageQuery`。`ArticleContentService` 在净化后按 `<img src>` 顺序提取去重且符合绝对 HTTP(S)、无控制字符/空白/反斜杠、含主机、长度 ≤ 2048 的图片地址，最多 `content.fetch.max-images-per-article`（默认 8，1–50）张；逐张调用 `ArticleImageFetcher`，其 `SafeArticleImageFetcher` 委托 `FeedFetcher`/`SafeFeedFetcher` 复用 SSRF、连接时 DNS 校验、逐跳重定向、TLS、超时与响应体限制，仅接受 `image/jpeg`/`image/png` 且要求实际编码格式与声明 MIME 一致，先读取宽高拒绝超 `content.fetch.max-image-pixels`（默认 16,000,000）再解码，在内存中重编码为无原始元数据的 JPEG/PNG，重新编码后字节数不得超过 `content.fetch.max-image-bytes`（默认 2 MiB，1024–2097152），以重新编码字节 SHA-256 作为内容哈希；单篇累计不超过 `content.fetch.max-total-image-bytes-per-article`（默认 6 MiB，不小于单图上限且不超过 64 MiB），超限图片跳过。单张抓取失败、超时、SSRF 拦截、格式不符、畸形/空字节、解码失败或超限均返回空并跳过该图，不使文章失败；`content.fetch.images-enabled=false` 时完全不抓取图片，已有正文/旧批次不受影响。仅在 `markReady` 事务内与正文一起替换写入 `article_image`（迁移 `V12`）；手动重试、正文保留期清理与条目删除同步清除图片，保证失败重试不遗留旧图。
- **测试覆盖**：`ReadabilityArticleExtractorTest`（4 项）验证正文提取、脚本/表单/iframe/事件属性/危险 URL 清理、相对链接图片绝对化、过短/空内容返回空、净化 HTML 大小与 DOM 节点上限；`SafeArticleFetcherTest`（3 项）验证内容类型白名单与错误码映射/可重试性；`SafeArticleImageFetcherTest`（3 项）验证 JPEG/PNG 重编码与内容哈希、MIME 与实际格式不符/畸形/空字节/超字节/超像素/禁用开关/SSRF 与非法 URL 均返回空；`ContentFetchPropertiesTest`（2 项）验证图片配置默认值、边界与非法组合；`ArticleContentIntegrationTest`（7 项，嵌入式 PostgreSQL 17.12.0 + 假正文/图片抓取器，不访问外网）覆盖净化后 `READY` 存储与内容哈希、`GET /entries/{id}` 未认证 401/订阅或收藏可见/他人 404、正文重试 CSRF 403 与重置、图片持久化与重试清除、单篇图片数量与总字节上限及单张图片失败仍 `READY`、可重试退避到最大尝试次数转 `UNAVAILABLE` 及手动恢复、永久失败与无 URL、过期租约回收、第二用户不可重试、抓取中手动重置后旧任务不能覆盖。2026-12-31 已通过真实 Feed 与正文抓取端到端处理 19 篇文章（`READY=19`，当时未内嵌图片）；真实 HTTP 客户端异常/重定向、DNS rebinding、恶意超大页面/图片与真实图片抓取实测仍未执行。搜索与收藏由阶段 4.2 实现，见下节。

## 12. 阶段 4.2 已实现范围（条目列表、搜索与收藏）

- **搜索数据边界**：阶段 4.2 的 `GET /api/v1/entries` 关键词搜索只读取 `feed_entry.title/author/summary` 与 `article_content.status=READY` 的 `plain_text`；不搜索 `sanitized_html` 或原始 HTML，不读取远端响应。关键词由服务端 trim 后限制长度（`library.search-query-max` 默认 200），使用参数化 `ILIKE` 与转义后的 `%`/`_`/`\`，不拼接 SQL；无正文条目仍可按元数据命中。当前未建立 `tsvector`/GIN 索引，相关度排序与分词策略保持 TBD。
- **列表与过滤**：`JdbcEntryQueryStore.listVisible` 通过 `EXISTS` 限定当前用户订阅关系（当前包含禁用订阅，候选语义待确认），支持 `feedSourceId`、生效时间 `COALESCE(published_at, first_seen_at)` 的 `[from, to)`、`favorite=true/false` 与关键词组合过滤，使用 `(生效时间 DESC, id DESC)` 稳定 opaque 游标分页；`favorite` 标记与过滤使用带 `user_id` 的 `EXISTS`/`NOT EXISTS` 子查询，不跨用户泄露关系。
- **收藏**：`JdbcFavoriteStore` 使用 `app.favorite` 复合主键与 `ON CONFLICT DO NOTHING` 实现幂等收藏/取消收藏，`GET /api/v1/favorites` 按 `(created_at DESC, feed_entry_id DESC)` 游标分页。收藏/取消收藏前由 `EntryListService` 校验条目对当前用户可见，未知或他人不可见条目统一 404 `ENTRY_NOT_FOUND`；收藏独立于订阅，取消订阅后仍保留收藏并在收藏列表/详情可见，但不再进入仅按订阅计算的 `/entries` 列表。
- **测试覆盖**：`LibraryCursorTest`（2 项）验证游标编解码与非法输入；`EntryLibraryIntegrationTest`（3 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）覆盖未认证 401、订阅来源用户隔离、稳定分页不重不漏、来源/时间/收藏/关键词过滤、标题/作者/摘要/正文纯文本命中、无正文元数据命中、LIKE 通配符转义、收藏 CSRF 403/幂等/按用户隔离/分页/取消订阅保留收藏、未知条目 404 与全部参数校验错误码。前端页面与浏览器 E2E、真实数据规模查询计划与全文检索未验证。

## 13. 阶段 4.3 已实现范围（过滤规则 CRUD 与预览）

- **规则存储与校验**：`library` 模块新增 `FilterRule` 领域模型、`FilterRuleService`、`FilterRuleEvaluator` 与 `JdbcFilterRuleStore`；`app.filter_rule` 通过带当前 `user_id` 的 SQL 读写，所有规则查询/修改/删除按用户隔离，未知或他人规则统一 404 `FILTER_RULE_NOT_FOUND`；作用域订阅必须属于当前用户，否则 404 `SUBSCRIPTION_NOT_FOUND`。首版支持 `TITLE`/`AUTHOR`/`SUMMARY`/`BODY` 与 `CONTAINS`/`NOT_CONTAINS`/`EQUALS`，明确拒绝 `REGEX`；`name`/`value` 去首尾空白后校验非空与长度上限（`value` 受 `library.filter-value-max` 默认 500 限制），`position` 非负。
- **预览评估边界**：`POST /api/v1/filter-rules/preview` 通过单条参数化 SQL 读取当前用户订阅可见的近期条目元数据及 `READY` 正文纯文本（不读取 `sanitized_html` 或原始 HTML，非 READY 正文视为空），按 `COALESCE(published_at, first_seen_at) DESC, id DESC` 限制 `limit`（默认 20、最大 100）；在内存中按启用规则与订阅作用域匹配并返回命中规则 ID/排除标记/汇总。预览不持久化任何规则或条目变更，不逐篇发起 N+1 查询；`FilterRuleEvaluator` 作为后续投递候选评估的共享语义入口。
- **订阅删除业务层清理**：不新增数据库迁移，也不使用数据库外键级联删除（`app.filter_rule.subscription_id` 外键保持默认 NO ACTION）。`subscription.application.SubscriptionDeletionHandler` 定义为订阅删除前的业务层清理端口；`SubscriptionService.delete` 在 `@Transactional` 事务内先校验订阅归属，再调用所有清理端口（当前为 `library.application.FilterRuleSubscriptionCleanup`，调用 `JdbcFilterRuleStore.deleteScopedToSubscription` 仅删除当前用户限定到该订阅的规则），最后删除订阅记录；任一步失败整个事务回滚，用户级规则保留。
- **测试覆盖**：`FilterRuleEvaluatorTest`（3 项）与 `FilterRuleIntegrationTest`（4 项，嵌入式 PostgreSQL 17.12.0 + MockMvc）覆盖字段/操作符/作用域/顺序、空字段与 READY 正文边界、REGEX 拒绝、CRUD/CSRF/401/用户隔离、PATCH 显式清除作用域、参数校验、近期预览与 limit、预览不落库与订阅删除时由业务层清理限定规则（数据库外键非级联由 `DatabaseMigrationIntegrationTest` 断言）。阶段 5.2 `DeliveryBatchIntegrationTest` 验证实际批次快照复用相同规则评估与 `FULL_TEXT`/`SUMMARY` 内容选择语义；原版过滤语义 V-04 仍为 TBD。

## 14. 待验证

- Rome 对目标 feed 扩展字段的覆盖；目标语言与正文长度分布。
- 原版正文提取、图片（是否内嵌、压缩/尺寸、失败占位）、发布时间筛选和失败展示行为；Kindle 设备对正文内嵌 JPEG/PNG 的实际显示与转换结果。
- 目标 NAS 网络/DNS 环境对 SSRF 防护的支持方式。
- 抓取频率和大小上限须在目标硬件和站点要求下确认，不在文档里预设未经验证的吞吐量。
