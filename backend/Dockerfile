# Image du backend. À construire depuis la RACINE du projet (voir docker-compose.yml),
# car le build a besoin du dossier database/ en plus du dossier backend/.

# --- Étape 1 : compilation avec le Maven Wrapper ---
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY database database
COPY backend backend
WORKDIR /workspace/backend
RUN chmod +x mvnw && ./mvnw -q -DskipTests package

# --- Étape 2 : image finale légère, avec seulement le JAR ---
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /workspace/backend/target/backend-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
