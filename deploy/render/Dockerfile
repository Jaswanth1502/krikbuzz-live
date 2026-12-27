# syntax=docker/dockerfile:1
# One container for a small free host: nginx serves the web app and proxies /api and /ws to the backend in the
# same container, so the site has a single address and needs no CORS setup. Build context: the repository root.
# --- web: static bundle ---
FROM node:22-alpine AS web
WORKDIR /app
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# --- api: Spring Boot jar, unpacked because that starts faster than the single jar ---
FROM maven:3.9-eclipse-temurin-21 AS api
WORKDIR /src
COPY deploy/render/maven-settings.xml /root/.m2/settings.xml
COPY backend/pom.xml .
RUN mvn -B -q dependency:go-offline
COPY backend/src ./src
RUN mvn -B -q -DskipTests package \
 && java -Djarmode=tools -jar target/krikbuzz-backend-*.jar extract --destination /out \
 && mv /out/krikbuzz-backend-*.jar /out/app.jar

# --- runtime ---
FROM eclipse-temurin:21-jre-alpine AS jre

FROM nginx:1.29-alpine
ENV JAVA_HOME=/opt/java/openjdk
COPY --from=jre /opt/java/openjdk /opt/java/openjdk
COPY --from=api /out /app
COPY --from=web /app/dist /usr/share/nginx/html
COPY deploy/render/nginx.conf.template deploy/render/start.sh /deploy/
USER nginx
EXPOSE 10000
ENTRYPOINT ["sh", "/deploy/start.sh"]
