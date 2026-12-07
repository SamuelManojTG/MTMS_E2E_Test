# MTMS E2E automation image (Java 21 / Maven / TestNG).
# Runs ONE TestNG suite file, selected at `docker run` time via TEST_SUITE (a file
# name under src/test/resources/testng/, default testng-api.xml). See
# docs/AWS_CODEBUILD.md for the full CodeBuild/ECR setup this image is built for.
#
# This is intentionally NOT a JRE-only runtime image: the entrypoint invokes
# `mvn test` directly, so a full Maven + JDK toolchain must be present at container
# RUN time, not just at image-build time. A "compile once, ship a thin JRE" split
# would need a shaded jar plus a custom TestNG runner - new execution machinery that
# is out of scope (see docs/AWS_CODEBUILD.md, "Why the image keeps the full Maven
# toolchain").
#
# Two stages, for Docker layer-caching: the "deps" stage resolves Maven dependencies
# from a pom.xml-only build context, so that layer is only invalidated when pom.xml
# changes - not on every source edit. The final stage reuses that cache and adds src.
#
# Build args:
#   INSTALL_CHROME=false (default)  API-only image; UI suites should use GRID_URL
#                                   (remote Selenium Grid).
#   INSTALL_CHROME=true             Also installs Google Chrome + required libs so UI
#                                   suites can run headless inside this container
#                                   (UI_BROWSER=chrome UI_HEADLESS=true, no GRID_URL).
#                                   Chrome .deb is amd64-only; use an amd64 build host.
#                                   chromedriver is resolved at run time by Selenium
#                                   Manager (needs outbound internet access).
#
# Java version: pom.xml targets Java 21 - this image uses a Java 21 Maven base image.

ARG INSTALL_CHROME=false

FROM maven:3.9-eclipse-temurin-21 AS deps
WORKDIR /app
# Local Maven repo lives under /app/.m2 (not ~/.m2) so it can be chowned to the
# non-root user created in the final stage.
ENV MAVEN_OPTS="-Dmaven.repo.local=/app/.m2/repository"
COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline

FROM maven:3.9-eclipse-temurin-21
# ARGs declared before the first FROM must be re-declared to be usable in a stage.
ARG INSTALL_CHROME=false
WORKDIR /app
ENV MAVEN_OPTS="-Dmaven.repo.local=/app/.m2/repository"

# Optional: headless Chrome for running UI suites inside the container.
RUN if [ "$INSTALL_CHROME" = "true" ]; then \
      set -eux; \
      [ "$(dpkg --print-architecture)" = "amd64" ] || { echo "INSTALL_CHROME=true requires an amd64 build (Google Chrome .deb is amd64-only)"; exit 1; }; \
      apt-get update; \
      apt-get install -y --no-install-recommends ca-certificates curl gnupg fonts-liberation unzip; \
      curl -fsSL -o /tmp/chrome.deb https://dl.google.com/linux/direct/google-chrome-stable_current_amd64.deb; \
      apt-get install -y --no-install-recommends /tmp/chrome.deb; \
      rm -f /tmp/chrome.deb; \
      rm -rf /var/lib/apt/lists/*; \
      google-chrome --version; \
    fi

COPY --from=deps /app/.m2 /app/.m2
COPY pom.xml .
# src/ is copied WITHOUT config/local.properties or config/*credentials* (excluded
# via .dockerignore) - this image must never contain real credentials. Credentials
# are supplied as environment variables at `docker run` time (API_USERNAME,
# API_PASSWORD, UI_USERNAME, UI_PASSWORD), or resolved by the framework from SSM
# when <KEY>_SSM_PARAMETER is set. See docs/AWS_CODEBUILD.md.
COPY src ./src

# Compile main + test sources so the image build fails fast on any compile error and
# the eventual `docker run` doesn't recompile from scratch.
RUN mvn -B -ntp -q test-compile

# No fixed --uid: the base image may already own UID 1000, so a hardcoded uid can
# collide and fail the build - let useradd assign the next free UID.
RUN useradd --create-home apprunner \
    && chown -R apprunner:apprunner /app
USER apprunner

# Suite is selected by TEST_SUITE (file name under src/test/resources/testng/).
# `sh -c` expands the variable at run time; `exec` makes mvn PID 1's replacement so
# signals reach it and its exit code is the container's exit code (no swallowing).
# Pass-through env (all optional): TEST_ENV, API_BASE_URL, UI_URL, UI_BROWSER,
# UI_HEADLESS, GRID_URL, PARALLEL_MODE, PARALLEL_THREAD_COUNT, plus the secrets listed above.
ENV TEST_SUITE=testng-api.xml
ENTRYPOINT ["sh", "-c", "exec mvn -B -ntp clean test -DsuiteXmlFile=src/test/resources/testng/${TEST_SUITE:-testng-api.xml}"]
