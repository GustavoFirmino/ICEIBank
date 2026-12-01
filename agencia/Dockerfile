# ICEIBank - Sprint 4 - Parte A: imagem de uma agencia.
# Estagio 1 compila o .jar dentro do Docker (funciona "do zero", sem Java nem Maven na maquina).
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

# Estagio 2: so o JRE e o .jar.
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/target/agencia-1.0.0.jar app.jar
# Estado e logs precisam sobreviver ao container: ficam em um volume.
ENV DATA_DIR=/dados
VOLUME /dados
# forma "exec": o codigo de saida da JVM e o do container (e o que dispara o restart: on-failure)
CMD ["java", "-jar", "app.jar"]
