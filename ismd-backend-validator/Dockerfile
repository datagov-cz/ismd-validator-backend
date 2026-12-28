### Build stage
# Ubuntu-based Temurin tags (not -alpine) are published multi-arch
# (linux/amd64 + linux/arm64). The -alpine variants are amd64-only, which
# breaks `docker build`/`pull` on Apple Silicon. bash ships in these images,
# so no extra install is needed.
# Both base images are pinned to the multi-arch index digest (same as ismd-tool-backend);
# Dependabot (docker ecosystem) raises the bump PRs.
FROM eclipse-temurin:17-jdk@sha256:1d0ac6d98a063ae0e3971141faa815077dbf7a76aff7759fd1123d7256307ca9 AS builder
WORKDIR /app

# Copy the validator module from repo root context (self-contained: all deps come from Maven Central)
COPY ismd-backend-validator/ ./ismd-backend-validator

# Switch to validator module root (contains mvnw)
WORKDIR /app/ismd-backend-validator

# Normalize line endings (handle CRLF from Windows checkouts) and make mvnw executable
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw

# Build arguments with defaults
ARG MODULE_VERSION=unknown
ARG REVISION=0.0.1

# Build the validator application
# Pass -Drevision to set version from Git tag
RUN ./mvnw clean install -Drevision=${REVISION} -DskipTests

### Runtime stage
FROM eclipse-temurin:17-jre@sha256:7b3f930567d8ba7b2abb76dda6a57a4ee8d626e561358e59913dd10a86284acf AS runtime
WORKDIR /app

# Get build arguments
ARG MODULE_VERSION=unknown

# Set environment variables
ENV APP_VERSION=${MODULE_VERSION}
ENV SPRING_PROFILES_ACTIVE=production

# Copy the built JAR
COPY --from=builder /app/ismd-backend-validator/target/ismd-backend-validator-*.jar app.jar

# Application Insights Java agent — baked in but NOT activated here on purpose.
# Activation is a runtime toggle: Terraform sets
# JAVA_TOOL_OPTIONS=-javaagent:/app/applicationinsights-agent.jar per env
# (enable_app_insights_agent), so one image serves all envs and telemetry can be
# flipped on/off without a rebuild. The agent reads APPLICATIONINSIGHTS_CONNECTION_STRING
# (injected by TF) for its destination. The checksum must change with the version.
# --chmod: ADD from a URL creates the file 0600 root-owned, which the non-root runtime user could not read.
ADD --checksum=sha256:a9b07058abd6520b8a5c9d94602d9e8003212beb6bce99777780fa08a958097a --chmod=0644 \
    https://github.com/microsoft/ApplicationInsights-Java/releases/download/3.7.11/applicationinsights-agent-3.7.11.jar /app/applicationinsights-agent.jar

# Add labels for better image identification
LABEL org.opencontainers.image.title="ISMD Backend Validator"
LABEL org.opencontainers.image.version="${MODULE_VERSION}"

# Run as an unprivileged user. Only /tmp (Tomcat work dir, multipart buffering) needs to be writable.
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app
USER 10001:10001

EXPOSE 8080
# Heap sized from the container memory limit (JVM default is only 25%). 70 matches ismd-tool-backend and leaves
# room for metaspace, thread stacks and the App Insights agent. Kept on the command line rather than in
# JAVA_TOOL_OPTIONS, which Terraform owns (App Insights agent); command-line flags take precedence anyway.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
