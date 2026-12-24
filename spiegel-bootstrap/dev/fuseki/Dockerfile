# Apache Jena publishes no Fuseki image. This one holds the official server from Maven Central, in
# the version of Jena that SPieGeL uses.
FROM eclipse-temurin:21-jre-alpine

ADD --chmod=644 \
    --checksum=sha256:2c92c598e65ab69d99820052e05f4277ed1d77980a8845f87545ad35b71a76ee \
    https://repo.maven.apache.org/maven2/org/apache/jena/jena-fuseki-server/6.2.0/jena-fuseki-server-6.2.0.jar \
    /fuseki/fuseki-server.jar

# Fuseki writes its own files here; the user below cannot write anywhere else.
ENV FUSEKI_BASE=/tmp/fuseki

WORKDIR /fuseki
USER nobody
EXPOSE 3030

# The dataset is read into memory when the server starts, and cannot be updated.
ENTRYPOINT ["java", "-jar", "/fuseki/fuseki-server.jar"]
CMD ["--file=/fuseki/dataset.ttl", "--port=3030", "/ds"]
