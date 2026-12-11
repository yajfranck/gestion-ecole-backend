# syntax=docker/dockerfile:1
# Le stage build de Jenkins produit le JAR avant la création de cette image.
FROM eclipse-temurin:21-jre-jammy

# Après compilation : docker build -t gestion-ecole-api:local .

# curl sert au healthcheck ; les polices sont nécessaires aux reçus JasperReports.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl fontconfig fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 school \
    && useradd --uid 10001 --gid school --no-create-home school \
    && mkdir -p /app /var/lib/gestion-ecole/learning-private \
    && chown -R school:school /app /var/lib/gestion-ecole

WORKDIR /app
# L'image est construite pour etre deployee : profil production (PostgreSQL) par
# defaut, surchargeable avec -e SPRING_PROFILES_ACTIVE=local pour un essai H2.
# Variables requises a l'execution : POSTGRES_DB, POSTGRES_USER,
# POSTGRES_PASSWORD, JWT_SECRET, SMTP_PASSWORD, INVITATION_SCHEME/HOST/PORT.
ENV SPRING_PROFILES_ACTIVE=production
ARG JAR_FILE=target/gestion-ecole-*.jar
COPY --chown=school:school ${JAR_FILE} /app/application.jar
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=6 \
    CMD curl --fail --silent --output /dev/null http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-Djava.awt.headless=true", "-jar", "/app/application.jar"]
