# syntax=docker/dockerfile:1
# =====================================================================
#  Couche d'intégration — image multi-cibles (un seul build Maven).
#  Contexte de build : la RACINE du dépôt, pour lire les contrats fournis
#  (rail.idl, air.xsd) sans jamais les copier dans nos sources.
#
#    docker build -f integration/Dockerfile --target rail-bridge .
#    docker build -f integration/Dockerfile --target air-bridge .
#    docker build -f integration/Dockerfile --target carsharing-service .
#    docker build -f integration/Dockerfile --target api-gateway .
#    docker build -f integration/Dockerfile --target notification-service .
#    docker build -f integration/Dockerfile --target saga-orchestrator .
# =====================================================================

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src

# 1) Contrats publiés par les legacy (font foi)
COPY rail-operator-corba/src/main/idl/rail.idl      rail-operator-corba/src/main/idl/rail.idl
COPY air-partner-soap/src/main/resources/xsd/air.xsd air-partner-soap/src/main/resources/xsd/air.xsd

# 2) Sources de la couche d'intégration
COPY integration integration

# 3) Build (cache Maven partagé entre les cibles et les rebuilds)
RUN --mount=type=cache,target=/root/.m2 \
    cd integration && mvn -B -q -DskipTests package

# ---------------------------------------------------------------------
FROM eclipse-temurin:25-jre AS runtime-base
WORKDIR /app
RUN useradd --system --uid 10001 app
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080

FROM runtime-base AS rail-bridge
COPY --from=build /src/integration/rail-bridge/target/rail-bridge-1.0.0.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]

FROM runtime-base AS air-bridge
COPY --from=build /src/integration/air-bridge/target/air-bridge-1.0.0.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]

FROM runtime-base AS carsharing-service
COPY --from=build /src/integration/carsharing-service/target/carsharing-service-1.0.0.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]

FROM runtime-base AS api-gateway
COPY --from=build /src/integration/api-gateway/target/api-gateway-1.0.0.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]

FROM runtime-base AS notification-service
COPY --from=build /src/integration/notification-service/target/notification-service-1.0.0.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]

FROM runtime-base AS saga-orchestrator
COPY --from=build /src/integration/saga-orchestrator/target/saga-orchestrator-1.0.0.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
