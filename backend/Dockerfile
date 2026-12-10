FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app

ARG MAVEN_CENTRAL_MIRROR=""
RUN if [ -n "$MAVEN_CENTRAL_MIRROR" ]; then \
      mkdir -p /root/.m2 && \
      printf '<settings><mirrors><mirror><id>central-mirror</id><url>%s</url><mirrorOf>central</mirrorOf></mirror></mirrors></settings>\n' "$MAVEN_CENTRAL_MIRROR" > /root/.m2/settings.xml; \
    fi

COPY pom.xml .
RUN mvn -B --no-transfer-progress dependency:go-offline

COPY src ./src
RUN mvn -B --no-transfer-progress package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app

RUN apt-get update && \
    apt-get install -y --no-install-recommends python3 python3-pip git curl && \
    (pip3 install --no-cache-dir --break-system-packages radon || pip3 install --no-cache-dir radon || true) && \
    rm -rf /var/lib/apt/lists/*

COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
