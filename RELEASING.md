# Releasing payee-match

Releases go to Maven Central under the `com.khatechlabs` group, with the sandbox image on GitHub
Container Registry (pushed by the separate [Sandbox image workflow](.github/workflows/sandbox-image.yml)).
The [Release workflow](.github/workflows/release.yml) does the Central work when you start it by hand for a
version tag. This page lists the one-off setup and the steps for each release.

## One-off setup

1. **Central namespace.** Sign in at <https://central.sonatype.com>, add the namespace
   `com.khatechlabs` and verify it with the DNS TXT record it gives you on `khatechlabs.com`. Then create a
   user token (**View Account → Generate User Token**).
2. **Signing key.** Create a GPG key for releases and publish its public key:

   ```
   gpg --quick-generate-key "payee-match releases" ed25519 sign 2y
   gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>
   gpg --armor --export-secret-keys <KEY_ID>      # for the GPG_PRIVATE_KEY secret
   ```

3. **GitHub environment.** In the repository settings, create an environment named `release`.
   Restrict it to tags matching `v*`, add yourself as a required reviewer, and add these secrets:

   | Secret | Value |
   |---|---|
   | `CENTRAL_USERNAME` | User token name from step 1 |
   | `CENTRAL_TOKEN` | User token password from step 1 |
   | `GPG_PRIVATE_KEY` | ASCII-armoured private key from step 2 |
   | `GPG_PASSPHRASE` | Its passphrase |

4. **Repository settings.** Turn on private vulnerability reporting (**Security → Private
   vulnerability reporting**), which [SECURITY.md](SECURITY.md) points reporters to, and Dependabot
   alerts.

## Each release

1. On `develop`, move the entries under *Unreleased* in [CHANGELOG.md](CHANGELOG.md) to a heading with
   the version and date, set the release version and commit it. The version is the `<revision>`
   property in the root `pom.xml`; every module takes it from there, so this is the only line to change:

   ```
   sed -i 's#<revision>.*</revision>#<revision>0.5.0</revision>#' pom.xml
   git commit -am "chore(release): 0.5.0"
   ```

2. Bring the release commits to `main`, push, and wait for CI to pass on `main`.
3. If there is an earlier release, check the public API against it. Breaking changes are allowed
   before 1.0, but must be listed in the release notes and in [CHANGELOG.md](CHANGELOG.md):

   ```
   mvn verify -Djapicmp.baseline=0.4.0
   ```

   Reports are written to `*/target/japicmp/`.
4. Tag `main` and push the tag (pushing it does not start the release):

   ```
   git tag -s v0.5.0 -m "payee-match 0.5.0"
   git push origin v0.5.0
   ```

5. On GitHub, open **Actions > Release > Run workflow**, choose the tag (for example `v0.5.0`) under "Use workflow from", and run it; then approve the `release` environment. The workflow checks the tag matches the
   version, runs the tests, then signs and uploads to Central, and creates a GitHub release with the SBOMs.
   Then run **Actions > Sandbox image** the same way (no approval needed); it pushes
   `ghcr.io/khatechlabs/payee-match-sandbox:0.5.0`. The two workflows are independent.
   Edit the GitHub release and put the text from `docs/releases/<version>.md` at the top (copy
   `0.1.0.md` and adjust it). Do not mark it as a pre-release.
6. At <https://central.sonatype.com/publishing/deployments>, check the deployment and press
   **Publish**. (Uploads are not published automatically; pass `-Dcentral.autoPublish=true` to
   change that.) Artifacts reach Maven Central within about 30 minutes.
7. Update the accuracy and performance reports in `docs/` if matching changed, and set `develop` to
   the next snapshot by changing `<revision>` to, for example, `0.6.0-SNAPSHOT`. That commit stays on `develop`.

## What is published

All modules except `payee-match-bench`, each with sources, javadoc, a CycloneDX SBOM
(`-cyclonedx.json`) and signatures. Import `payee-match-bom` to keep module versions aligned.

## Trying the release build locally

```
mvn -Prelease -Dgpg.skip -Dmaven.test.skip=true package
```

This builds the sources, javadoc and SBOM without signing or uploading. `-Dmaven.test.skip=true` (not `-DskipTests`) also leaves out the responder test jar, which is not published. `payee-match-protocol` and `payee-match-security` are not uploaded either: their classes are shaded into the responder and requester jars, their sources are added to the sources and javadoc jars of those two (the `release` profile in their POMs merges the three source folders), and the published POMs list the dependencies directly. The release workflow runs the tests in a step of their own first.
