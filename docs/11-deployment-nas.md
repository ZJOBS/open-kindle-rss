# 11 — Docker / NAS 部署

## 1. 部署目标

目标环境为常见 x86_64 或 ARM64 Linux NAS，Docker Engine + Compose 插件。部署包含单个 Spring Boot/React 服务和 PostgreSQL 17；反向代理可由 NAS 内置服务或单独容器承担 TLS。首版只运行一个应用实例，避免 Quartz 集群和本地临时文件共享复杂度。

镜像架构、NAS 型号、内存/CPU 最低值和外网访问方式需在目标设备测试后记录，本文不承诺未经验证的硬件兼容性。

## 2. Compose 服务边界

~~~yaml
services:
  app:
    image: registry-or-local/open-kindle-rss:PINNED_VERSION
    restart: unless-stopped
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://db:5432/open_kindle_rss
      SPRING_DATASOURCE_USERNAME: open_kindle_rss
      SPRING_DATASOURCE_PASSWORD_FILE: /run/secrets/db_password
      APP_PUBLIC_BASE_URL: https://reader.example.invalid
      APP_TIMEZONE: Asia/Shanghai
      SMTP_HOST: smtp.example.invalid
      SMTP_PORT: "587"
      SMTP_USERNAME: user@example.invalid
      SMTP_PASSWORD_FILE: /run/secrets/smtp_password
    secrets:
      - db_password
      - smtp_password
    depends_on:
      db:
        condition: service_healthy
    ports:
      - "127.0.0.1:8080:8080"
    volumes:
      - app_data:/var/lib/open-kindle-rss
    healthcheck:
      test: ["CMD", "curl", "-fsS", "http://127.0.0.1:8080/actuator/health/readiness"]
      interval: 30s
      timeout: 5s
      retries: 3

  db:
    image: postgres:17
    restart: unless-stopped
    environment:
      POSTGRES_DB: open_kindle_rss
      POSTGRES_USER: open_kindle_rss
      POSTGRES_PASSWORD_FILE: /run/secrets/db_password
    secrets:
      - db_password
    volumes:
      - postgres_data:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U open_kindle_rss -d open_kindle_rss"]
      interval: 10s
      timeout: 5s
      retries: 5

volumes:
  postgres_data:
  app_data:

secrets:
  db_password:
    file: ./secrets/db_password
  smtp_password:
    file: ./secrets/smtp_password
~~~

以上是结构示例而非可直接部署成品：镜像名、Compose 文件、健康检查工具、主机端口、反向代理、资源限制和用户权限需随交付产物确定。应用已支持 `SPRING_DATASOURCE_PASSWORD_FILE` 与 `SMTP_PASSWORD_FILE`（分别与直接密码变量二选一），且登录邮件通过 SMTP 配置发送；Docker/Compose 实机验证尚未执行。不得把 `.invalid` 示例值用于生产。

## 3. 网络暴露

- PostgreSQL 只加入内部 Compose 网络，不映射 NAS 主机公网端口。
- 应用端口默认仅绑定 loopback，并由 HTTPS 反向代理访问；如 NAS 内置代理需要不同绑定，按实际网络做最小暴露。
- 不直接向公网暴露未启用 HTTPS 的 magic link 登录页面。
- 管理端点、Actuator 详细信息不公开；反向代理设置上传/下载体积和超时与应用配置一致。
- 个人部署建议仅通过 VPN、可信 LAN 或带身份保护的 HTTPS 入口访问。具体入口由用户环境决定。

## 4. 持久化与权限

- PostgreSQL 数据卷必须使用 NAS 持久化目录；升级/重建容器不得删除卷。
- app_data 用于应用需要保留的生成 EPUB（若启用归档）和必要本地状态；临时抓取/EPUB 工作目录单独放在可清理位置。
- 文件所有者按镜像非 root UID 设置；首次启动说明如何在 NAS 界面配置权限，避免将数据卷设为全局可写。
- NAS 快照不替代异机/异介质备份；见 docs/13。

## 5. 首次部署

1. 复制 Compose 示例和 .env.example；创建 secrets 文件并收紧权限，不把实际 secret 发给 agent 或提交 Git。
2. 设置公共基础 URL、时区、允许登录邮箱、SMTP 参数和持久化目录。
3. 启动 PostgreSQL，检查健康状态；首次启动 app 执行数据库迁移并报告版本。
4. 通过安全初始化流程创建管理员邮箱，发送并验证 magic link。
5. 配置 Kindle 收件地址和 SMTP 发件允许列表；执行小规模手动投递。
6. 检查备份可运行后，才启用自动 Quartz 投递计划。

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
