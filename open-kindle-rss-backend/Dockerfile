# syntax=docker/dockerfile:1
# 后端镜像：构建阶段使用 JDK 25 与仓库内 Maven Wrapper 打包，运行阶段仅保留 JRE 与非 root 用户。
# 尚未在 Docker 环境实际构建验证，见 docs/17。

FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Maven Wrapper（only-script）在镜像内下载 Maven 需要 curl 与 unzip。
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl unzip \
    && rm -rf /var/lib/apt/lists/*

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B -DskipTests dependency:go-offline

COPY src/ src/
RUN ./mvnw -B -DskipTests package

FROM eclipse-temurin:25-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 openkindlerss \
    && useradd --system --uid 10001 --gid openkindlerss --home-dir /var/lib/open-kindle-rss --shell /usr/sbin/nologin openkindlerss \
    && install -d -o openkindlerss -g openkindlerss -m 0750 /var/lib/open-kindle-rss

WORKDIR /app
COPY --from=build --chown=10001:10001 /workspace/target/open-kindle-rss-*.jar /app/app.jar

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0"

USER 10001:10001
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
