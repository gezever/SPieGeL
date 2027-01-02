# syntax=docker/dockerfile:1

# The image holds the jar that Maven has built and tested, so build that first: mvn verify.
# See "Running SPieGeL in a container" in the README.

# The jar is the same for every platform, so taking it apart is done on that of the builder
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b AS layers
WORKDIR /layers
ARG JAR=spiegel-bootstrap/target/spiegel-bootstrap-*.jar
COPY ${JAR} spiegel.jar
RUN java -Djarmode=tools -jar spiegel.jar extract --layers --destination extracted

FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b
LABEL org.opencontainers.image.title="SPieGeL" \
      org.opencontainers.image.description="A configurable Linked Data publishing server" \
      org.opencontainers.image.source="https://github.com/milieuinfo/SPieGeL" \
      org.opencontainers.image.licenses="EUPL-1.2"

# Without this, Java takes no more than a quarter of the memory of the container. The rest is for
# what Java keeps outside its heap.
ENV JDK_JAVA_OPTIONS="-XX:MaxRAMPercentage=70"

WORKDIR /app
# What changes least comes first, so that a new version of SPieGeL is a small download
COPY --from=layers /layers/extracted/dependencies/ ./
COPY --from=layers /layers/extracted/spring-boot-loader/ ./
COPY --from=layers /layers/extracted/snapshot-dependencies/ ./
COPY --from=layers /layers/extracted/application/ ./

# A number and not a name, so that Kubernetes can see that it is not root. The files belong to root,
# so SPieGeL cannot change itself.
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "spiegel.jar"]
