# Payee Match sandbox: a local UK Confirmation of Payee responder for testing. Not for production.
#
# Build the jar first, from the repository root:
#   mvn -pl payee-match-sandbox -am package -DskipTests
# Then build and run the image:
#   docker build -t payee-match-sandbox payee-match-sandbox
#   docker run --rm -p 8443:8443 -v "$PWD/sandbox-out:/sandbox/out" payee-match-sandbox
#
# The generated certificates, keys, accounts and addresses are written to /sandbox/out.
# Options after the image name replace the defaults below; see Main for the list.

FROM eclipse-temurin:21-jre

RUN useradd --system --uid 10001 --home-dir /sandbox sandbox \
    && mkdir -p /sandbox/out \
    && chown sandbox /sandbox/out

WORKDIR /sandbox
COPY target/lib/ lib/
# A release build also leaves -sources and -javadoc jars in target; keep only the runnable one.
COPY target/payee-match-sandbox-*.jar /tmp/jars/
RUN for f in /tmp/jars/*.jar; do \
      case "$f" in *-sources.jar|*-javadoc.jar|*-tests.jar) ;; *) cp "$f" payee-match-sandbox.jar ;; esac; \
    done \
    && rm -rf /tmp/jars \
    && test -f payee-match-sandbox.jar

USER sandbox
EXPOSE 8443
VOLUME /sandbox/out

ENTRYPOINT ["java", "-cp", "/sandbox/payee-match-sandbox.jar:/sandbox/lib/*", "com.khatechlabs.payeematch.sandbox.Main", "--bind", "0.0.0.0", "--out", "/sandbox/out"]
CMD ["--port", "8443"]
