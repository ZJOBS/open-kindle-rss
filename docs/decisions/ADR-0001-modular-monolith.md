# ADR-0001：采用模块化单体

- **状态：** Accepted（本设计基线）
- **日期：** 设计文档生成时
- **背景：** 项目由个人维护、在服务器/NAS 上以 Docker 运行，首要目标是功能完整和可恢复。早期拆分服务会增加部署、监控、网络和事务复杂度。
- **决策：** 使用 Java 25 + Spring Boot 3 单体进程，内部按 identity、catalog、subscription、ingestion、content、library、delivery、epub、mail、operations 等业务模块划分。前端为独立构建的 React/TypeScript SPA；PostgreSQL 17 同时持有业务数据及 Quartz JDBC JobStore（逻辑 schema 分离）。
- **影响：** 首版单容器部署和本地事务简单；必须用模块依赖规则隔离职责，不能形成跨模块随意访问表的“大泥球”。单实例作为默认运行形态。
- **替代方案：** 微服务、独立 crawler/worker、服务端渲染全栈单体。当前阶段均增加部署复杂度或与用户选择不符，不采纳。
- **重新评估条件：** 真实负载、可用性或独立扩缩容要求证明单体受限；在此之前先做性能测量并提新 ADR。
