FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --chown=10001:10001 target/quotaguard-*.jar /app/quotaguard.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/quotaguard.jar", "--spring.profiles.active=prod"]
