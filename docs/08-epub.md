# 08 — EPUB 3 生成规范

## 1. 目标

每个 DeliveryBatch 生成一个可验证的 EPUB 3 文件，适合 Kindle Send-to-Kindle 邮件转换与目标设备阅读。系统自行控制封面、目录、章节和 CSS；不把某个未验证 EPUB 库视为既定决策。设备兼容性以用户的 Kindle 账户和实际设备测试为准。

## 2. 容器结构

~~~text
book.epub (ZIP)
├── mimetype                         # 第一项，内容 application/epub+zip，STORED
└── EPUB/
    ├── container.xml
    ├── package.opf                  # EPUB 3 package document
    ├── nav.xhtml                    # TOC navigation document
    ├── styles/book.css
    ├── images/cover.svg 或 cover.jpg
    ├── images/...                   # 通过安全策略内嵌的正文图片
    └── text/chapter-0001.xhtml ...
~~~

压缩文件路径使用 POSIX 分隔符、不含绝对路径或 `..`。OPF manifest/spine 中每个资源路径和媒体类型准确。`mimetype` 必须是 ZIP 第一项且不压缩；其他包结构遵循 EPUB 3 规范。

## 3. 元数据

- package identifier 为批次稳定 UUID/URN；title 使用用户可理解的日期或批次名称，具体文案待验证。
- creator 可为来源作者；缺失时不捏造。publisher 可标记 Open Kindle RSS personal edition；语言未知时省略或用已知语言。
- modified 使用 EPUB 规范 UTC 时间格式；每篇文章可以有原文 URL、来源、发布时间和作者元数据。
- 包含 `dcterms:modified`、唯一 identifier、required package properties 和 navigation manifest 项。
- Cover 指向 manifest 中 cover-image 属性资源；封面样式与品牌素材可后续定制。

## 4. 章节内容

- 每篇文章包含标题、来源、作者（若有）、发布时间（若有效）、可读正文、原文链接和批次导航锚点。
- 正文优先取 ArticleContent READY；否则使用 FeedEntry 的安全摘要并标明这是摘要/正文未取得，确保仍可回到原文。
- 用自定义模板生成有效 XHTML；对 HTML 实体、非法控制字符、命名空间、空标题和图片 alt 文本做规范处理。
- 目录默认含封面和每篇文章标题，可按长度拆分章节避免单个 XHTML 过大。文章顺序由批次快照 ordinal 固定。
- 页面布局保持可重排；避免固定像素宽高、横向滚动和小字号。CSS 仅使用本地静态样式，不引用外部 stylesheet/font。
- 批次空内容时默认不生成可投递空书；是否发送空包为 TBD，API 应给出无内容状态。

## 5. 图片与其他资源

- 仅嵌入已通过 docs/07 的 URL、MIME、大小、像素和数量检查的图片；重新编码到安全的 JPEG/PNG/WebP（WebP 的 Kindle 兼容性需验证，保守默认转 JPEG/PNG）。
- 资源文件名由内容哈希生成，防路径注入和重复复制；图片获取失败时显示可读占位文本。
- 不允许脚本、远程资源、SVG 脚本或外部媒体。封面 SVG 若采用需净化；更稳妥的默认可用纯净 PNG/JPEG。
- 限制文章数、总输出大小、单图大小、单章尺寸和 ZIP entry 数量。这些值为配置，实测后写入 docs/12 或部署配置文档。

## 6. 命名与重现

- 文件名由日期窗口和短批次标识生成，并清理路径分隔、控制字符和用户输入；Content-Disposition 使用 ASCII fallback 与 UTF-8 filename*。
- EPUB 只使用 BatchItem 快照和与批次绑定的正文版本生成；重复运行应得到语义相同的内容，容器时间戳可归一以便哈希稳定。
- 记录 epub_sha256、文件大小、生成器版本和模板版本。下载和投递引用相同 artifact；如果不持久存文件，应能从稳定快照重新生成相同内容。

## 7. 校验与实机验证

构建完成后验证 ZIP 结构、mimetype 位置/压缩方式、XML well-formed、所有 manifest 项存在、链接本地化、没有未允许的脚本/外链，并在 CI 或阶段验收运行 EPUBCheck（其安装方式作为构建依赖固定）。

验收需在至少一个目标 Kindle 投递端到端：邮件接收、转换、目录、字体缩放、长文、中文标题、图片、链接、缺失正文回退和不同文章数量。设备端结果记录在 docs/17-implementation-status.md；未验证时不能宣称完全兼容 Kindle。

## 8. 与邮件投递的关系

邮件附件使用 `application/epub+zip`，文件名为安全化 `.epub`。最终附件大小必须在投递前检查；超过上限时按产品策略拒绝并提示，不静默截断文章。SMTP 和 Kindle 侧限制均待验证，见 docs/09。
