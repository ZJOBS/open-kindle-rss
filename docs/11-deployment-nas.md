# 11 — Docker / NAS 部署

## 1. 部署目标

目标环境为常见 x86_64 或 ARM64 Linux NAS，Docker Engine + Compose 插件。部署包含单个 Spring Boot/React 服务和 PostgreSQL 17；反向代理可由 NAS 内置服务或单独容器承担 TLS。首版只运行一个应用实例，避免 Quartz 集群和本地临时文件共享复杂度。

镜像架构、NAS 型号、内存/CPU 最低值和外网访问方式需在目标设备测试后记录，本文不承诺未经验证的硬件兼容性。

## 2. Compose 服务边界

仓库根目录已提供阶段 1 Compose 基线 `compose.yaml`、`open-kindle-rss-backend/Dockerfile`、`open-kindle-rss-frontend/Dockerfile` 与 `open-kindle-rss-frontend/nginx.conf`。当前结构为三个服务：

- `db`：`postgres:17`，通过 `POSTGRES_PASSWORD_FILE=/run/secrets/db_password` 读取密码；不映射任何主机端口；数据持久化到 `postgres_data` 卷；`pg_isready` 健康检查。
- `app`：由后端多阶段 Dockerfile 构建（JDK 25 构建、JRE 25 运行、非 root UID `10001`）；通过 `SPRING_DATASOURCE_PASSWORD_FILE` 与 `SMTP_PASSWORD_FILE` 读取 secret；不映射主机端口，仅由 `web` 同源代理访问 `/api` 和健康探测端点；`app_data` 卷挂载到 `/var/lib/open-kindle-rss`；readiness 健康检查通过 `curl` 探测。
- `web`：由前端多阶段 Dockerfile 构建并用 `nginxinc/nginx-unprivileged` 非 root 运行；托管 SPA 静态文件，SPA 路由回退到 `index.html`，同源代理 `/api/` 与 `/actuator/health/liveness`、`/actuator/health/readiness`（不代理其他 Actuator 端点）；附加 CSP、`Referrer-Policy: no-referrer`、`X-Content-Type-Options`、`X-Frame-Options` 与 `Permissions-Policy` 响应头；仅暴露 `127.0.0.1:8080:8080`。

关键配置与拓扑摘要：

~~~yaml
services:
  db:
    image: postgres:17
    environment:
      POSTGRES_PASSWORD_FILE: /run/secrets/db_password
    secrets: [db_password]
    volumes: [postgres_data:/var/lib/postgresql/data]
    # 无 ports：仅内部网络可达

  app:
    build: ./open-kindle-rss-backend
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://db:5432/open_kindle_rss
      SPRING_DATASOURCE_PASSWORD_FILE: /run/secrets/db_password
      SMTP_PASSWORD_FILE: /run/secrets/smtp_password
      APP_PUBLIC_BASE_URL: ${APP_PUBLIC_BASE_URL:-http://127.0.0.1:8080}
      APP_ALLOWED_LOGIN_EMAILS: ${APP_ALLOWED_LOGIN_EMAILS:-}
    secrets: [db_password, smtp_password]
    depends_on:
      db: {condition: service_healthy}
    volumes: [app_data:/var/lib/open-kindle-rss]
    healthcheck:
      test: ["CMD", "curl", "-fsS", "http://127.0.0.1:8080/actuator/health/readiness"]
    # 无 ports：由 web 同源代理

  web:
    build: ./open-kindle-rss-frontend
    depends_on:
      app: {condition: service_healthy}
    ports: ["127.0.0.1:8080:8080"]

volumes:
  postgres_data:
  app_data:

secrets:
  db_password: {file: ./secrets/db_password}
  smtp_password: {file: ./secrets/smtp_password}
~~~

完整变量、健康检查间隔和注释以仓库根目录 `compose.yaml` 为准。该基线**尚未执行 `docker compose build/up` 或真实容器/独立 PostgreSQL 验证**（当前开发机无 Docker），不能视为已通过部署验收；基础镜像当前使用主版本/次版本 tag，发布到 NAS 前须在目标环境验证并固定到 patch 版本或 digest；资源限制、反向代理及用户权限仍需随交付产物确定。应用已支持 `SPRING_DATASOURCE_PASSWORD_FILE` 与 `SMTP_PASSWORD_FILE`（分别与直接密码变量二选一），且登录邮件通过 SMTP 配置发送。不得把 `.invalid` 示例值用于生产。

注意：`web` 容器代理 `/api/` 时，后端应用当前通过 `request.getRemoteAddr()` 获取来源 IP，看到的是 nginx 容器地址而非最终客户端地址；因此经 `web` 访问时所有客户端的单 IP 登录限流会共享同一计数桶。邮箱与全局限流仍有效；应用尚未解析可信代理转发头（`X-Forwarded-For` 等不应在未配置可信代理时信任）。在实现可信代理白名单之前，不要依赖单 IP 阈值做公网防滥用；当前基线适合 loopback/VPN/可信内网并配合全局限流。

## 3. 网络暴露

- PostgreSQL 只加入内部 Compose 网络，不映射 NAS 主机公网端口。
- 应用容器不直接映射主机端口，由 `web` 容器同源代理；`web` 默认仅绑定 loopback（`127.0.0.1:8080`），并由 HTTPS 反向代理访问；如 NAS 内置代理需要不同绑定，按实际网络做最小暴露。
- 不直接向公网暴露未启用 HTTPS 的 magic link 登录页面；生产环境 `APP_PUBLIC_BASE_URL` 必须为 `https://`，否则会话 Cookie 不带 `Secure` 且登录链接协议错误。
- 管理端点、Actuator 详细信息不公开；nginx 仅代理 `/actuator/health/liveness` 与 `/actuator/health/readiness`；反向代理设置上传/下载体积和超时与应用配置一致。
- 个人部署建议仅通过 VPN、可信 LAN 或带身份保护的 HTTPS 入口访问。具体入口由用户环境决定。

## 4. 持久化与权限

- PostgreSQL 数据卷必须使用 NAS 持久化目录；升级/重建容器不得删除卷。
- `app_data` 挂载到 `/var/lib/open-kindle-rss`，用于保存已生成的 EPUB artifact（Compose 注入 `DELIVERY_ARTIFACT_DIR=/var/lib/open-kindle-rss/epubs`）和必要本地状态（阶段 7.2 起含本地卷实例运行标记 `/var/lib/open-kindle-rss/runtime/instance-token`，通过 `DELIVERY_SAFETY_INSTANCE_MARKER_FILE` 配置，只保存随机 UUID 而非 secret；阶段 7.8 起可选包含外部备份流程写入的最近成功备份时间文件 `/var/lib/open-kindle-rss/runtime/last-backup-at`，通过 `OPERATIONS_BACKUP_STATUS_FILE` 配置，只含单行 UTC 时间戳，应用只读不创建）；阶段 5.3 每次构建尝试在 `<batchId>/<随机>.epub` 写入独立文件（同目录临时文件原子移动），失败/取消/租约丢失时由 Java 业务层清理本次产物；阶段 7.3 起由默认关闭的 `operations.cleanup.*` 周期 dry-run 统计并经受保护 `POST /api/v1/operations/cleanup/apply` 显式确认后按保留期（artifact 默认 90d）删除终态批次归档文件，不删除 `PLANNED`/`BUILDING`/`READY`/`SENDING`/`UNCERTAIN` 批次产物；阶段 7.7 起按 `operations.cleanup.retention.temp-files`（默认 1d）仅清理受控目录中本应用遗留写入临时文件（artifact 批次目录 `.tmp-*.epub` 与实例标记目录 `instance-token-*.tmp`），不递归、不跟随符号链接、不删除目录或非匹配文件。当前代码抓取在内存处理，无抓取临时目录或磁盘抓取临时文件；不匹配命名的文件仍不会被自动清理。备份/恢复时需核对数据库记录的 `artifact_location`、大小与 SHA-256，并保留或一起恢复该标记文件：备份恢复导致数据库令牌与本地文件不一致或文件缺失时，启动会自动暂停自动投递（`BACKUP_RESTORE_SUSPECTED`），需人工核查后通过受保护运维 API 显式确认恢复。
- 阶段 7.6 起，当前登录用户可通过受会话与 CSRF 保护的隐私删除 API 删除本人数据与受控 EPUB artifact，并将账号匿名停用；删除需要应用进程对 `app_data` 中购买/生成的 artifact 文件具有删除权限，且不会自动清理数据库备份或 NAS 备份中的历史副本。执行删除前应先按备份流程评估备份保留策略；已生成的备份副本不会因在线删除而消失，需按备份轮换/过期策略处理。
- 后端镜像以非 root UID `10001` 运行并预创建 `/var/lib/open-kindle-rss`（目录权限 `0750`）；首次启动需在 NAS 确认卷所有者/权限，避免将数据卷设为全局可写。
- NAS 快照不替代异机/异介质备份；见 docs/13。

## 5. 首次部署

1. 参考仓库 `compose.yaml` 与 `.env.example`，通过 shell 或同目录 `.env` 提供变量（Compose 只用 `.env` 做变量插值，应用自身不会自动加载 `.env`）；创建 `secrets/db_password` 与 `secrets/smtp_password` 文件并收紧权限（如 `chmod 600`），不把实际 secret 发给 agent 或提交 Git。两者都是必需文件；暂未启用 SMTP 时也需在 `smtp_password` 放一个非 `change-me` 的本地随机占位值，启用 SMTP 时替换为真实密码。
2. 设置 `APP_PUBLIC_BASE_URL`（生产必须为 `https://`）、允许登录邮箱 `APP_ALLOWED_LOGIN_EMAILS`、SMTP 参数与持久化目录；`APP_ALLOWED_LOGIN_EMAILS` 为空时无人可登录。
3. 启动 PostgreSQL 并检查健康状态；首次启动 `app` 执行 Flyway 迁移并报告版本；检查 readiness。
4. 管理员语义（阶段 1 收尾确认）：首版没有独立管理员账户、管理员角色、默认密码或初始化令牌。部署管理员通过 `APP_ALLOWED_LOGIN_EMAILS` 指定可登录邮箱；允许邮箱首次请求 magic link 时自动创建 `ACTIVE` 用户。随后按登录页提示完成邮件验证。增加用户只需把邮箱加入允许列表并重启/重新部署应用；移除邮箱只阻止新的登录请求，已存在的活跃会话不会立即失效。需要立即撤销某用户访问时，由数据库管理员将其 `app.app_user.status` 设为 `DISABLED` 并记录审计，例如：
   ```sql
   UPDATE app.app_user
   SET status = 'DISABLED', updated_at = now()
   WHERE email_normalized = '<规范化邮箱>';
   ```
   该操作要求先备份并确认目标邮箱；后续阶段可提供受保护的管理界面/命令。阶段 7.6 提供用户自助隐私删除（`GET /api/v1/operations/privacy/deletion-preview` 与 `POST /api/v1/operations/privacy/delete`，需显式 `confirmDelete=true`）：删除当前用户个人数据与受控 artifact 并把账号匿名停用为墓碑；当前用户需先确认已备份并理解在线删除不影响历史备份副本；删除前若存在 `BUILDING`/`SENDING` 批次或 artifact 无法安全删除会被拒绝且不修改数据。
5. 配置 Kindle 收件地址和 SMTP 发件允许列表（阶段 6 已提供手动发送端点与 `DELIVERY_SEND_LEASE_DURATION`；阶段 1 仅验证登录邮件）；执行小规模手动投递并确认收到 EPUB 附件与 `delivery_attempt` 状态（真实 Send-to-Kindle 未验证前仅按测试/自有 SMTP 闭环记录）。
6. 检查备份可运行后，才启用自动 Quartz 投递计划（阶段 7）。自动计划、自动发送与恢复作业相关环境变量见 `.env.example`、`compose.yaml` 与 docs/12（阶段 7.2 的 `OPERATIONS_RECOVERY_*` 默认启用恢复作业，`OPERATIONS_RECOVERY_ENABLED=false` 仅关闭周期注册，启动恢复仍执行；阶段 7.3 的 `OPERATIONS_CLEANUP_*` 默认关闭周期清理作业且即使启用也只做 dry-run，实际删除前建议先备份并调用 dry-run 核对候选，再显式 `confirmApply=true` 执行）。部署后可按需登录调用受保护的 `GET /api/v1/operations/status` 查看 Quartz 是否运行、自动任务开关、Feed 失败/租约积压、正文积压、投递门控与本人批次、SMTP 是否存在、artifact/临时卷可用空间、最近备份时间/是否过期及最近清理摘要；该端点不返回路径、邮箱、正文或 SMTP 配置值。最近备份时间来自外部备份流程在成功备份后以原子方式写入的单行 UTC ISO-8601 时间戳文件（阶段 7.8 的 `OPERATIONS_BACKUP_STATUS_FILE`，Compose 默认为 `app_data` 卷内 `/var/lib/open-kindle-rss/runtime/last-backup-at`；`OPERATIONS_BACKUP_MAX_AGE` 默认 `7d`，范围 `1h`–`365d`）：应用只读解析，不创建或修改该文件，不返回路径；文件缺失、非法、为符号链接/目录或晚于当前时刻时状态为不可用且过期。部署备份脚本必须以原子替换方式写入成功备份时间（例如临时文件写好后 `mv` 到目标路径），仅写入实际成功且已校验的备份时间；该字段只表示最近成功备份记录，不替代真实恢复演练。长时间关机或恢复后若自动投递积压超过 `DELIVERY_AUTOMATION_MAX_BACKLOG_WINDOWS`（默认 3，范围 1–365），计划会被挂起并保留原窗口：先调用受保护的 `GET /api/v1/operations/delivery-backlog` 查看下一原窗口、到期窗口数与挂起状态，人工核查积压窗口与待处理批次后，再通过 `POST /api/v1/operations/delivery-backlog/release` 显式提交 `confirmBacklogReviewed=true` 释放；释放不会解除实例级暂停门控、不会自动重发 `UNCERTAIN` 或发送批次，随后自动调度仍逐窗口补处理。部署后还可登录调用受保护的只读 `GET /api/v1/operations/diagnostics` 查看应用名称/构建版本/Java 版本、数据库可达性与产品版本、Flyway 迁移版本与是否有待应用迁移、liveness/readiness 探针状态码及既有运维状态摘要；该端点不返回凭据、连接串、路径、正文或健康明细，各观测点失败独立降级，当前不是 ZIP 诊断包，也不包含错误码样例或配置导出。

初始化令牌或默认密码不得写在日志或永久文档中。若初始化流程失败，提供安全可重复执行的恢复说明。

## 6. 升级

- 镜像固定版本或 digest；禁止生产使用浮动 latest。
- 读 release notes 和迁移清单 → 暂停定时投递/后台任务 → 备份 DB 与归档文件 → 拉取新镜像 → 运行迁移 → 检查 readiness 和 Quartz → 确认失败队列/批次 → 手工恢复投递计划。
- 应用和数据库的兼容窗口写入每个版本说明。数据库 schema 升级优先向前兼容，失败时恢复备份，而不是期待自动 downgrade。
- Compose rollback 需考虑数据库迁移已执行的状态；如果新版本写入不可逆数据，禁止只回滚镜像。

## 7. 资源限制和维护

对 app CPU、内存、并发抓取、最大响应、单批文章数、EPUB 大小设置合理上限。具体数值在目标 NAS 压测后提供默认值。监控磁盘空间、PostgreSQL 卷增长、临时目录、备份空间和容器重启。

NAS 关机/睡眠期间错过的轮询可逐步补跑；邮件投递不应在恢复后突发重复发送。恢复语义由 docs/10 定义。

## 8. 部署验收记录

实施状态需记录 NAS 型号/架构、Docker 版本、内存、Compose 版本、端口绑定、反向代理方式、恢复测试日期、数据库迁移版本及端到端 Kindle 验收结果。不要在公共日志或仓库记录公网 IP 和真实邮箱。
