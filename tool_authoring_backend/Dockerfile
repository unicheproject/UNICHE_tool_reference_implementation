# Development toolchain only: the source is bind-mounted at /workspace (compose.override.yaml).
# The production stage (build the jar, run it on a JRE) arrives with CI.
FROM eclipse-temurin:21-jdk AS dev

# The container runs as the host user (HOST_UID in .env), which has no passwd entry and no
# home. A world-writable HOME gives Maven a place for ~/.m2 whatever that uid is.
ENV HOME=/home/dev
RUN mkdir -p /home/dev/.m2 && chmod -R 1777 /home/dev
# Mount point of the asset volume. A new volume takes over these permissions, so the host user the
# container runs as can write to it.
RUN mkdir -p /data/assets && chmod 1777 /data/assets

WORKDIR /workspace
EXPOSE 8080 5005
CMD ["./mvnw", "-B", "spring-boot:run"]
