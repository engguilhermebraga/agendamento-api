# syntax=docker/dockerfile:1

# ===== Etapa 1: build com o Maven Wrapper do projeto (mesma versão do CI) =====
FROM eclipse-temurin:21-jdk AS build
# unzip: sem ele o mvnw baixa o .tar.gz do Maven, cujo SHA-256 não é o fixado em maven-wrapper.properties
RUN apt-get update && apt-get install -y --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
WORKDIR /build

# Dependências primeiro: só baixam de novo quando o pom.xml muda
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline

COPY src src
# Os testes rodam no CI; aqui só empacota
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -DskipTests package \
    && cp target/agendamento-api-*.jar app.jar

# ===== Etapa 2: imagem final só com o JRE =====
FROM eclipse-temurin:21-jre

# Usuário sem privilégios; logs/ é onde o logback grava os arquivos
RUN groupadd --system app && useradd --system --gid app --home /app app \
    && mkdir -p /app/logs && chown -R app:app /app
WORKDIR /app
COPY --from=build --chown=app:app /build/app.jar app.jar
USER app

# Sem perfil explícito a aplicação já usa prod; as credenciais vêm do ambiente (veja .env.example)
ENV SPRING_PROFILES_ACTIVE=prod
# Fuso das regras de horário ("no passado", horários de hoje, antecedência do cancelamento):
# os horários são gravados na hora local da clínica, então a JVM precisa rodar nesse fuso
# (sem isto o container fica em UTC, 3 horas à frente de Brasília). Mude com a variável TZ.
ENV TZ=America/Sao_Paulo
EXPOSE 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
