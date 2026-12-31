FROM maven:3.9-eclipse-temurin-21 AS build
ARG SERVICE
WORKDIR /source
COPY pom.xml .
COPY commerce-core commerce-core
COPY customer-service/pom.xml customer-service/pom.xml
COPY payment-service/pom.xml payment-service/pom.xml
COPY fulfillment-service/pom.xml fulfillment-service/pom.xml
COPY detail-cache detail-cache
COPY api-baseline api-baseline
COPY catalog-service/pom.xml catalog-service/pom.xml
COPY order-service/pom.xml order-service/pom.xml
COPY inventory-service/pom.xml inventory-service/pom.xml
COPY monolith-baseline/pom.xml monolith-baseline/pom.xml
COPY ${SERVICE}/src ${SERVICE}/src
RUN mvn -B -pl "${SERVICE}" -am package && cp "${SERVICE}/target/${SERVICE}.jar" /service.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN mkdir -p /app/data && chown 10001:10001 /app/data
COPY --from=build /service.jar /app/service.jar
USER 10001:10001
ENV SERVER_ADDRESS=0.0.0.0
ENTRYPOINT ["java", "-jar", "/app/service.jar"]
