# 08 — EPUB 3 生成规范

## 1. 目标

每个 DeliveryBatch 生成一个可验证的 EPUB 3 文件，适合 Kindle Send-to-Kindle 邮件转换与目标设备阅读。系统自行控制封面、目录、章节和 CSS；不把某个未验证 EPUB 库视为既定决策。设备兼容性以用户的 Kindle 账户和实际设备测试为准。

## 2. 容器结构

~~~text
book.epub (ZIP)
├── mimetype                         # 第一项，内容 application/epub+zip，STORED
├── META-INF/
│   └── container.xml                # 指向 EPUB/package.opf
└── EPUB/
    ├── package.opf                  # EPUB 3 package document
    ├── nav.xhtml                    # TOC navigation document
    ├── styles/book.css
    ├── images/cover.png             # 纯净 PNG 封面图
    ├── images/<hash>.jpg|png        # 模板 v7 起可选：正文内嵌图片（按内容哈希命名）
    └── text/
        ├── cover.xhtml
        └── chapter-0001.xhtml ...   # 按快照 ordinal 与分章顺序编号
~~~

压缩文件路径使用 POSIX 分隔符、不含绝对路径或 `..`。OPF manifest/spine 中每个资源路径和媒体类型准确。`mimetype` 必须是 ZIP 第一项且不压缩；其他包结构遵循 EPUB 3 规范。

阶段 5.3 已实现（本项目候选，非原版事实）：由 `epub.adapter.DefaultEpubGenerator` 使用 JDK `java.util.zip` 与 StAX 自行生成，顺序固定为 `mimetype`、`META-INF/container.xml`、`EPUB/package.opf`、`EPUB/nav.xhtml`、`EPUB/styles/book.css`、`EPUB/images/cover.png`、`EPUB/text/cover.xhtml`、`EPUB/text/chapter-*.xhtml`。`mimetype` 预置大小、CRC 与 STORED，避免 data descriptor 与 extra field；其余条目使用 DEFLATED。EPUBCheck `5.4.0` 仅作为测试/验收依赖（`test` scope），不进入生产运行时。

## 3. 元数据

- package identifier 为批次稳定 UUID/URN；title 使用用户可理解的日期或批次名称，具体文案待验证。
- creator 可为来源作者；缺失时不捏造。publisher 可标记 Open Kindle RSS personal edition；语言未知时省略或用已知语言。
- modified 使用 EPUB 规范 UTC 时间格式；每篇文章可以有原文 URL、来源、发布时间和作者元数据。
- 包含 `dcterms:modified`、唯一 identifier、required package properties 和 navigation manifest 项。
- Cover 指向 manifest 中 cover-image 属性资源；封面样式与品牌素材可后续定制。

阶段 5.3 实现细节：OPF 版本 `3.0`，唯一 identifier 为 `urn:uuid:{batchId}`，title 为 `Open Kindle RSS - {windowStart 在计划时区的本地日期}`，publisher 为 `Open Kindle RSS personal edition`，`dcterms:modified` 取批次 `createdAt` 截断到 UTC 秒（`yyyy-MM-dd'T'HH:mm:ss'Z'`）。语言元数据自模板 `v3` 起使用本项目候选默认 `zh-CN`（写入 `dc:language` 与 nav/cover/chapter 的 `xml:lang`/`lang`）；原 `und` 是 Kindle Send-to-Kindle 转换常见失败原因，可能触发退信或不可重排等可读性问题。来源语言自动识别/可配置及多语言内容语义仍为 TBD，当前不推断来源语言。manifest 登记 `nav`（`properties="nav"`）、`css`、`cover-image`（模板 `v4` 起指向 `images/cover.png`，`image/png`，`properties="cover-image"`）、`cover`、各章节与模板 `v7` 起章节内嵌的正文图片（`image/jpeg`/`image/png`，按内容哈希命名且重复内容只登记一次）；OPF metadata 自模板 `v5` 起同时输出 EPUB 2 兼容声明 `<meta name="cover" content="cover-image"/>` 指向同一 manifest 项，以改善 Kindle Send-to-Kindle 的封面识别；`nav.xhtml` 含隐藏 landmarks（`cover` 指向 `text/cover.xhtml`、`toc` 指向 `nav.xhtml`）；spine 顺序为封面、`nav`（`linear="no"`，使章节“返回目录”链接符合 EPUB 3 引用约束）与全部章节。章节内的作者逐篇展示，不作为 package `dc:creator` 汇总。

## 4. 章节内容

- 每篇文章包含标题、来源、作者（若有）、发布时间（若有效）、可读正文、原文链接和批次导航锚点。
- 正文优先取 ArticleContent READY；否则使用 FeedEntry 的安全摘要并标明这是摘要/正文未取得，确保仍可回到原文。
- 用自定义模板生成有效 XHTML；对 HTML 实体、非法控制字符、命名空间、空标题和图片 alt 文本做规范处理。
- 目录默认含封面和每篇文章标题，可按长度拆分章节避免单个 XHTML 过大。文章顺序由批次快照 ordinal 固定。
- 页面布局保持可重排；避免固定像素宽高、横向滚动和小字号。CSS 仅使用本地静态样式，不引用外部 stylesheet/font。
- 批次空内容时默认不生成可投递空书；是否发送空包为 TBD，API 应给出无内容状态。

阶段 5.3 实现细节：

- 每篇按快照 `title_snapshot`/`author_snapshot`/`source_title_snapshot`/`url_snapshot`/`published_at_snapshot` 渲染，标题为空或仅空白时回退为“无标题”，作者与来源缺失时不输出对应行，发布时间以 UTC 展示；原文链接仅在通过 http/https 且含主机名校验时输出，带 `rel="nofollow noopener noreferrer"`；每章末尾有“返回目录”链接指向 `EPUB/nav.xhtml`。
- `FULL_TEXT` 将快照净化 HTML 作为不可信输入重新解析并输出平衡 XHTML：仅保留段落、标题、列表、引用、表格、代码、强调、链接、`div`/`span`、`figure`/`figcaption` 等语义元素，表格仅保留经校验的 `colspan`/`rowspan`；模板 `v6` 起 `ul`/`ol` 仅输出 `li` 直接子元素，原文中直接落入列表的文本/非 `li` 元素（如 `<ul><span>…</span></ul>`）归并入 `li`，空白/空渲染跳过并递归处理嵌套列表，避免 EPUBCheck `RSC-005` 内容模型错误；移除 `script`/`style`/`iframe`/`frame`/`object`/`embed`/`form`/`svg`/`math`/音视频等嵌入元素、事件属性、内联样式与远程资源，链接仅允许安全 http/https（拒绝控制字符、空白、反斜杠、相对地址、`javascript:`/`data:` 等）；模板 `v7` 起 `<img>` 按原始 `src` 与快照图片 `source_url` 精确匹配，命中则输出本地相对路径 `../images/<hash>.<jpg|png>`（仅允许可映射到当前书稿快照的本地资源），未匹配（下载失败/被跳过/旧快照无图）则替换为含 `alt`/`title` 或默认文案的可读占位符 `[图片：...]`。
- `SUMMARY` 先移除混入的脚本/嵌入类元素，再按纯文本段落输出，并在文章头部标明“摘要（正文未取得）”；正文为空时输出可读提示，不伪造内容。
- 目录 `EPUB/nav.xhtml` 含“封面”与每篇文章标题（长文拆章只列首章链接）；单篇内容或单个顶级块超过 `epub.max-chapter-chars`（`EPUB_MAX_CHAPTER_CHARS`，默认 200000，范围 4096–1000000）时按完整块拆分到多个 `chapter-*.xhtml`，超长单块回退为按码点切分的纯文本段落；ZIP 条目数超过 `epub.max-zip-entries`（`EPUB_MAX_ZIP_ENTRIES`，默认 500，范围 20–10000）或总字节超过 `delivery.max-epub-bytes` 时明确失败（`EPUB_LIMIT_EXCEEDED`/`EPUB_TOO_LARGE`），不生成可投递空书或静默截断。
- 批次条目为空、条目数超过 `delivery.max-items`、生成异常或生成后内存结构自校验失败时，分别以稳定错误码 `EPUB_EMPTY_BATCH`/`EPUB_LIMIT_EXCEEDED`/`EPUB_GENERATION_FAILED` 失败。

## 5. 图片与其他资源

- 仅嵌入已通过 docs/07 的 URL、MIME、大小、像素和数量检查的图片；重新编码到安全的 JPEG/PNG/WebP（WebP 的 Kindle 兼容性需验证，保守默认转 JPEG/PNG）。
- 资源文件名由内容哈希生成，防路径注入和重复复制；图片获取失败时显示可读占位文本。
- 不允许脚本、远程资源、SVG 脚本或外部媒体。Kindle Send-to-Kindle 的 E016 排障说明将 SVG 图片列为与流式布局不兼容、会触发固定版式回退的元素；模板 `v4` 起封面不再使用 SVG，改为纯净 PNG，正文渲染也继续移除 SVG。
- 限制文章数、总输出大小、单图大小、单章尺寸和 ZIP entry 数量。这些值为配置，实测后写入 docs/12 或部署配置文档。

模板 `v7`（2027-01-01 起）已实现正文图片内嵌：图片由正文抓取阶段经 URL/MIME/大小/像素/数量/SSRF 校验并在内存中重编码为 JPEG/PNG 后写入 `article_image`，批次创建/重发时复制为 `delivery_batch_item_image` 不可变快照；EPUB 生成器只读取快照字节、不访问网络，按内容哈希去重写入 `EPUB/images/<hash>.<jpg|png>` 并登记 OPF manifest，章节按 `source_url` 精确映射为相对路径，未匹配或失败图片显示可读占位文本；校验器拒绝远程/越界/未登记图片引用、MIME 与哈希冲突。封面仍使用生成器内置的确定性 PNG（`EpubCoverImage`，模板 `v5` 起为 1200x1600、24 位 RGB，使用内置 5x7 点阵字形绘制标题与日期，不依赖系统字体或 AWT，使用 JDK `Deflater` 编码，无脚本、无外链、无渐变）。模板 `v1`–`v6` 历史产物不自动重建；正文图片在目标 Kindle 的实际显示/压缩效果仍待实机验证（V-07/V-08 未完全关闭）。

## 6. 命名与重现

- 文件名由日期窗口和短批次标识生成，并清理路径分隔、控制字符和用户输入；Content-Disposition 使用 ASCII fallback 与 UTF-8 filename*。
- EPUB 只使用 BatchItem 快照和与批次绑定的正文版本生成；重复运行应得到语义相同的内容，容器时间戳可归一以便哈希稳定。
- 记录 epub_sha256、文件大小、生成器版本和模板版本。下载和投递引用相同 artifact；如果不持久存文件，应能从稳定快照重新生成相同内容。

阶段 5.3 实现细节：EPUB 文件名为 `open-kindle-rss-{窗口起始本地日期}-{batchId 前 8 位}.epub`；ZIP 条目时间统一归一为 `2000-01-01T00:00:00`，`dcterms:modified` 由批次 `createdAt` 稳定派生，同一书稿重跑得到相同字节与 SHA-256。构建完成后在 `delivery_batch` 记录 `epub_filename`、`epub_sha256`、`epub_size_bytes`（迁移 `V5`）、`epub_generator_version=epub3-java-1`、`epub_template_version`（当前为 `v7`；历史批次保留构建时版本）与不通过 API 暴露的相对 `artifact_location`。2026-12-31 实机反馈：首封真实投递 EPUB 在 Kindle 端显示为固定版式 PDF 且默认字号偏小。据此 `book.css` 正文由未显式字号调整为相对字号 `1.25em`（模板 `v2`，不引入固定 px，保留设备字号缩放），并将 OPF/XHTML 语言元数据由 `und` 改为候选默认 `zh-CN`（模板 `v3`，`und` 是 Kindle 个人文档转换常见失败原因，可能造成退信或不可重排）；`v3` 实机收到 Amazon E016 通知（格式与 Kindle 流式布局不兼容、按原始布局推送），按 Amazon E016 排障说明将封面 SVG 替换为内置确定性 PNG（模板 `v4`，`image/png`）；`v4` 经用户实机确认已恢复可正常阅读/可重排，但 Kindle 未显示封面；模板 `v5` 将封面提升到 1200x1600，并补充 EPUB 2 兼容 `<meta name="cover" content="cover-image"/>` 与 nav landmarks（`cover`/`toc`）以改善 Send-to-Kindle 封面识别；真实 RSS 19 篇批次生成的 `v5` EPUB 经 EPUBCheck `5.4.0` 发现 2 个 `RSC-005` 错误（列表内直接出现 `<span>`），模板 `v6` 修复 `ul`/`ol` 直接子元素结构规范化；模板 `v7` 起内嵌经校验的正文图片并映射本地资源、未匹配图片显示占位文本。既有已构建批次的 `v1`–`v6` 产物不自动重建，后续新构建使用 `v7`。artifact 默认写入 `delivery.artifact-directory`（`DELIVERY_ARTIFACT_DIR`，默认 `data/epubs`；Compose 注入 `/var/lib/open-kindle-rss/epubs` 并使用 `app_data` 卷），采用 `<batchId>/<随机尝试>.epub` 独立路径、同目录临时文件 + 原子移动写入，拒绝绝对路径、反斜杠、空字符、越界路径与符号链接读取；每次构建尝试独立文件名避免租约丢失或完成失败清理时误删新持有者产物。读取时重新校验大小与 SHA-256。

## 7. 校验与实机验证

构建完成后验证 ZIP 结构、mimetype 位置/压缩方式、XML well-formed、所有 manifest 项存在、链接本地化、没有未允许的脚本/外链，并在 CI 或阶段验收运行 EPUBCheck（其安装方式作为构建依赖固定）。

验收需在至少一个目标 Kindle 投递端到端：邮件接收、转换、目录、字体缩放、长文、中文标题、图片、链接、缺失正文回退和不同文章数量。设备端结果记录在 docs/17-implementation-status.md；未验证时不能宣称完全兼容 Kindle。

阶段 5.3 实际证据：生成器在返回前执行 `EpubValidator` 内存结构校验（mimetype 第一项且 STORED、ZIP 路径安全、XML 良构、container/OPF manifest/spine 项存在、nav 与章节本地链接可解析）；`EpubCheckValidationTest` 使用固定版本 `org.w3c:epubcheck:5.4.0` API 对生成器产物执行真实校验，断言 fatal/error/warning 均为 0，并自模板 `v6` 起覆盖含非法列表子元素的输入；`DefaultEpubGeneratorTest` 覆盖 `ul`/`ol` 非法子元素归并为 `li` 的回归用例以及模板 `v7` 图片按哈希去重、manifest 登记、URL 精确映射、缺失图片占位与哈希不一致失败；`EpubCheckValidationTest` 使用真实 PNG 图片嵌入并通过 EPUBCheck；`DeliveryEpubIntegrationTest` 对经 HTTP 下载的产物再次运行 EPUBCheck 并断言 0 错误/警告。2026-12-31 真实 RSS 19 篇批次生成的 `v5` EPUB（125,846 字节）经 EPUBCheck 发现 2 个 `RSC-005` 错误；修复后的 `v6` 已通过定向与全量自动化测试，但尚未重新生成/发送该真实批次复检。阶段 6 已用 mock `MailSender` 与本地 GreenMail SMTP sink 自动化验证 MIME EPUB 附件投递与 Message-ID 记录；2026-12-31 已通过真实外部 SMTP 多次成功发送测试 EPUB 并由用户确认在目标 Kindle 收到。设备端先将首封书写显示为固定版式 PDF 且字号偏小；据此已调整 `book.css` 为 `v2`、语言元数据为 `v3`（`zh-CN`）；`v3` 实机收到 Amazon E016（格式与流式布局不兼容、按原版式推送），按官方排障说明确认封面 SVG 属不兼容元素后改为内置确定性 PNG 封面（模板 `v4`），用户已实机确认 `v4` 可正常阅读/重排但未显示封面；模板 `v5` 提升封面尺寸并补充 legacy cover 元数据与 landmarks，用户反馈“好像是封面”（封面可见）；真实 19 篇 `v5` 批次已由 SMTP 接受，但尚未取得 Kindle 设备接收/阅读确认且该文件含上述 2 个列表结构错误；`v6` 修复与设备端验证记录见 docs/17；模板 `v7` 正文图片内嵌已通过自动化与 EPUBCheck 校验，2027-01-01 真实 19 篇含图片批次已生成、SMTP 接受并由用户在目标 Kindle 实机确认图片正常加载、清晰度可以、排版正常；真实长期 Send-to-Kindle 兼容性与原版设备行为仍见 docs/17 阻塞项。

## 8. 与邮件投递的关系

邮件附件使用 `application/epub+zip`，文件名为安全化 `.epub`。最终附件大小必须在投递前检查；超过上限时按产品策略拒绝并提示，不静默截断文章。SMTP 和 Kindle 侧限制均待验证，见 docs/09。

阶段 5.3 实现受保护下载 `GET /api/v1/delivery/batches/{id}/download`：成功时返回 `application/epub+zip`、`Content-Length`、`Cache-Control: private, no-store` 与 ASCII fallback + UTF-8 `filename*` 的 `Content-Disposition`，不泄露内部存储路径；未就绪返回 409 `DELIVERY_EPUB_NOT_READY`，产物缺失/不可读/大小或哈希不符返回 410 `DELIVERY_EPUB_UNAVAILABLE`。下载与构建均不调用 `MailSender`。阶段 6 已实现显式发送 `POST /api/v1/delivery/batches/{id}/send`：发送前复核 EPUB 文件名/大小/SHA-256 并以 `application/epub+zip` MIME 附件经 SMTP 发送，结果映射为 `delivery_attempt` `ACCEPTED`/`REJECTED`/`UNKNOWN` 与批次 `SENT`/`FAILED`/`UNCERTAIN`；自动化覆盖 mock `MailSender` 与本地 GreenMail SMTP sink。2026-12-31 真实外部 SMTP 已多次接受测试 EPUB 与 19 篇真实 RSS 批次；SMTP `ACCEPTED` 仅证明服务器接受，不等同于 Kindle 设备收到/阅读，真实 19 篇 `v5` 批次与修复后的 `v6` 设备验证仍待确认（见 docs/17）。
