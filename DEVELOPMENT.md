# 本地开发说明

本文件描述当前代码骨架的构建方式。产品与架构约束以 `AGENTS.md` 和 `docs/` 为准；本文件只记录实际可执行的开发命令。

## 当前范围

阶段 0.2 已建立 PostgreSQL 17 + Flyway + Spring Data JPA 数据层基线：

- 后端：Spring Boot 3.5、Java 25、Actuator 健康端点；数据源由环境变量配置，Flyway 在 `app` schema 执行版本迁移，JPA `ddl-auto=validate` 只校验映射；已映射 `app_user`、`login_token`、`user_session` 的实体与 Spring Data 仓库；已实现统一 API 错误包络与 `X-Request-Id` 请求关联 ID；已实现 `POST /api/v1/auth/magic-link` 登录链接请求（允许列表、哈希 token 存储、TTL、IP/邮箱/全局限流）、`POST /api/v1/auth/verify` 一次性 token 校验与会话 Cookie（默认 30 天，只存令牌哈希）、`GET /api/v1/auth/me` 会话校验、`POST /api/v1/auth/logout` 撤销当前会话并清除 Cookie，以及 SMTP 适配器/GreenMail 测试 sink。
- 测试：仓库集成测试通过 Zonky `embedded-postgres` 启动临时 PostgreSQL 17.12.0，实例进程无需本机 Docker 或已安装的 PostgreSQL；登录邮件测试使用 GreenMail 2.1.18 动态端口本地 SMTP sink。
- 前端：Vite + React + TypeScript + Ant Design，目前仍只有一个读取后端 readiness 状态的页面。
- 尚未实现：Docker Compose、CSRF、前端登录页、API 业务功能、其他领域模块的 JPA 映射。

## 环境要求

- JDK 25（构建与运行基线；`.java-version` 已声明，`pom.xml` 使用 `--release 25`）
- Node.js 22+（当前开发机使用 Node 26 验证）
- npm 10+
- 仅运行应用时需要可访问的 PostgreSQL 17；`./mvnw test` 使用嵌入式 PostgreSQL 17
- 后端构建使用仓库内 Maven Wrapper，不要求全局 Maven

macOS 上如安装了多个 JDK，构建前显式指定：

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home
```

嵌入式 PostgreSQL 测试二进制通过 Maven profile 按平台选择，当前覆盖 Linux x86_64/ARM64 与 macOS x86_64/ARM64。

## 后端

```bash
cd open-kindle-rss-backend
./mvnw test
./mvnw verify
```

启动应用前需准备 PostgreSQL 17 数据库和用户。默认连接：

```text
SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/open_kindle_rss
SPRING_DATASOURCE_USERNAME=open_kindle_rss
SPRING_DATASOURCE_PASSWORD=
```

可通过环境变量覆盖 URL、用户名、密码及连接池上限/空闲数（`DB_POOL_MAX_SIZE`、`DB_POOL_MIN_IDLE`）。不得把真实 secret 写入仓库。

```bash
./mvnw spring-boot:run
```

启动时 Flyway 执行 `src/main/resources/db/migration` 下的版本迁移，Hibernate 只校验实体与表结构是否一致，不自动建表或改表。默认监听 `http://127.0.0.1:8080`。健康端点：

- `GET /actuator/health/liveness`：进程存活状态
- `GET /actuator/health/readiness`：包含 `readinessState` 与数据库连接检查 `db`
- `/actuator/health` 不返回组件细节，其他 Actuator 端点不暴露
- 数据库不可用或迁移失败时应用不会启动，readiness 也不会返回 `UP`

## 前端

```bash
cd open-kindle-rss-frontend
npm install
npm run dev
```

默认监听 `http://127.0.0.1:5173`，并把 `/api` 与 `/actuator` 代理到 `http://127.0.0.1:8080`。后端地址可通过 `BACKEND_URL` 覆盖：

```bash
BACKEND_URL=http://127.0.0.1:8080 npm run dev
```

构建与静态检查：

```bash
npm run lint
npm run build
```

## 目录与模块边界

```text
open-kindle-rss-backend/src/main/java/com/openkindlerss/
  <module>/domain/      # 纯领域对象与枚举；不得依赖 Spring/ORM/抓取库
  <module>/application/ # 应用服务与跨模块协作接口
  <module>/adapter/     # web、persistence、job 等适配器
  identity/domain/      # EmailAddress、UserAccount、UserStatus、LoginTokenDeliveryStatus
  identity/application/ # MagicLinkService、端口 LoginTokenStore/UserAccountStore
  identity/adapter/persistence/ # 当前 JPA 实体 AppUser/LoginToken/UserSession 与 Spring Data 仓库
  identity/adapter/web/ # AuthController：/api/v1/auth/magic-link
  mail/application/     # MailSender 端口与 MailMessage
  mail/adapter/smtp/    # SmtpMailSender（Spring Mail）
  common/web/           # 统一 API 错误响应、请求关联 ID 过滤器
  config/               # 跨模块基础配置（AppProperties、Clock、secret 文件注入）
open-kindle-rss-backend/src/main/resources/
  application.yml       # 数据源、JPA、Flyway、Actuator 运行配置
  db/migration/         # 纯 SQL Flyway 版本迁移
open-kindle-rss-frontend/src/
  api/                  # HTTP 访问封装
  components/           # 跨页面展示组件
  pages/                # 路由页面
```

后端保持一个 Maven 模块，模块之间只通过 `application` 应用服务接口协作；模块仅使用 `domain`、`application`、`adapter` 分层包，依赖方向为 `adapter → application → domain`。`ModuleArchitectureTest`（ArchUnit）已固化这些规则并随 `./mvnw test` 运行：禁止跨模块循环、禁止跨模块访问 `domain`/`adapter`、禁止 `domain` 依赖框架或 ORM、`config`/`common` 不得反向依赖业务模块，顶层业务包只允许文档定义的模块。跨模块不做 JPA 关联遍历；并发敏感的租约/`SKIP LOCKED`/批量更新使用 `JdbcTemplate` 显式 SQL。前端不直接访问数据库或第三方 feed，所有授权由后端执行。

## 配置与 secret

仓库只提交示例配置。实际 `.env`、`.env.*`（`.env.example` 除外）、`secrets/`、抓取产物和构建输出不得提交；secret 只从环境变量或 `_FILE` 挂载读取，具体规则见 `docs/12-configuration-security.md`。

数据库密码二选一：

```bash
# 直接环境变量（不要把真实值写入仓库）
SPRING_DATASOURCE_PASSWORD='...'

# 或 secret 文件，应用启动时按白名单读取
SPRING_DATASOURCE_PASSWORD_FILE=/run/secrets/db_password
```

`_FILE` 文件需为 UTF-8 普通文件，内容非空且不超过 64 KiB；仅移除末尾 CR/LF，其他空白保留；拒绝示例占位值 `change-me`。错误信息只指出变量名，不打印 secret 内容。当前 `_FILE` 白名单为数据库密码和 `SMTP_PASSWORD_FILE`；`.env` 不会自动加载，需要由 shell 或 Compose 显式注入。

登录与 SMTP 配置示例（详见 `.env.example`）：

```bash
APP_PUBLIC_BASE_URL=http://127.0.0.1:5173
APP_ALLOWED_LOGIN_EMAILS=admin@example.com
APP_LOGIN_TOKEN_TTL=15m
APP_SESSION_TTL=30d
RATE_LIMIT_LOGIN_PER_IP=10
RATE_LIMIT_LOGIN_PER_EMAIL=3
RATE_LIMIT_LOGIN_GLOBAL=100
RATE_LIMIT_LOGIN_WINDOW=15m
SMTP_HOST=127.0.0.1
SMTP_PORT=1025
SMTP_FROM_ADDRESS=no-reply@example.invalid
SMTP_AUTH=false
SMTP_STARTTLS=false
```

`APP_ALLOWED_LOGIN_EMAILS` 为空时不允许任何邮箱请求登录；允许邮箱首次请求会创建 `ACTIVE` 用户。`SMTP_PASSWORD_FILE` 与 `SMTP_PASSWORD` 二选一，不得同时配置。SMTP 未配置时应用仍可启动，登录请求保持统一响应但 token 投递标记为 `FAILED`。`APP_SESSION_TTL` 控制会话 Cookie 有效期；`APP_PUBLIC_BASE_URL` 使用 `https://` 时 Cookie 自动带 `Secure`，本地 HTTP 开发地址不带。`RATE_LIMIT_LOGIN_*` 控制 magic link 请求限流，计数只保存在当前进程，重启后清空；超限返回 429 与 `Retry-After`。
