# Releasing

Omen publishes `omen-core`, `omen-okhttp` and `omen-spring` to Maven Central through the
[Sonatype Central Portal](https://central.sonatype.com/), using the
[`com.vanniktech.maven.publish`](https://vanniktech.github.io/gradle-maven-publish-plugin/central/) Gradle plugin.
The configuration lives in `build-logic/src/main/kotlin/omen.java-library.gradle.kts`, so all three modules share
the same POM metadata, sources and Javadoc jars, and GPG signing.

Releases are published by hand from a maintainer's machine. There is no CI release workflow yet.

## One-time setup

1. **Central Portal account and namespace.** Sign in at <https://central.sonatype.com/> and check that the
   `ch.fasteque` namespace is verified under *Namespaces*.
2. **User token.** In the Portal, open *View Account* → *Generate User Token*. The token's username and password are
   the publishing credentials. They are not your Portal login.
3. **GPG key.** Create a signing key if you don't have one, and publish its public part to a key server that Central
   checks:

   ```sh
   gpg --full-generate-key                    # RSA 4096 or ed25519, with a passphrase
   gpg --list-secret-keys --keyid-format=long # note the key id
   gpg --keyserver keyserver.ubuntu.com --send-keys <LONG_KEY_ID>
   ```

4. **Credentials.** Put them in `~/.gradle/gradle.properties`, which is outside this repository. Never add them to
   the project's `gradle.properties`.

   ```properties
   mavenCentralUsername=<token username>
   mavenCentralPassword=<token password>

   # Signing with a key ring file. signing.keyId is the last 8 hex characters of the key id.
   signing.keyId=<SHORT_KEY_ID>
   signing.password=<key passphrase>
   signing.secretKeyRingFile=/Users/<you>/.gnupg/omen-signing.gpg
   ```

   GnuPG 2.1 and later no longer writes a `secring.gpg`, so export the key ring file once:

   ```sh
   gpg --export-secret-keys <LONG_KEY_ID> > ~/.gnupg/omen-signing.gpg
   chmod 600 ~/.gnupg/omen-signing.gpg
   ```

   **Alternative: environment variables.** Gradle reads any `ORG_GRADLE_PROJECT_<name>` variable as a project property,
   so you can export these in the shell instead (or keep them in a password manager and inject them at release time):

   ```sh
   export ORG_GRADLE_PROJECT_mavenCentralUsername=<token username>
   export ORG_GRADLE_PROJECT_mavenCentralPassword=<token password>
   export ORG_GRADLE_PROJECT_signingInMemoryKey="$(gpg --export-secret-keys --armor <LONG_KEY_ID>)"
   export ORG_GRADLE_PROJECT_signingInMemoryKeyPassword=<key passphrase>
   ```

## Releasing a version

The example releases `0.1.0`. Start from a clean, up-to-date `main`.

1. **Set the release version.** In `gradle.properties`, change `version=0.1.0-SNAPSHOT` to `version=0.1.0`. If this
   is the first release, also remove the "not published yet" note from the README's *Install* section. Update any
   version numbers in the README.
2. **Build and check.**

   ```sh
   ./gradlew clean build
   ```

3. **Optional: inspect the signed artifacts locally.**

   ```sh
   ./gradlew publishToMavenLocal
   ls ~/.m2/repository/ch/fasteque/omen/*/0.1.0/
   ```

   Each module should have the jar, `-sources.jar`, `-javadoc.jar`, `.pom` and `.module`, each with a `.asc`
   signature.
4. **Commit and tag.**

   ```sh
   git commit -am "Release 0.1.0"
   git tag -a v0.1.0 -m "Release 0.1.0"
   ```

5. **Upload to the Central Portal.**

   ```sh
   ./gradlew publishToMavenCentral --no-configuration-cache
   ```

   This uploads all three modules as one deployment and prints its id. It does not release it.
   `--no-configuration-cache` stops Gradle from storing the credentials, even encrypted, in the configuration cache
   under `.gradle/`.
6. **Review and publish.** Open <https://central.sonatype.com/publishing/deployments>, wait for the deployment to reach
   *Validated*, check the file list, then click **Publish**. If validation fails, click **Drop**, fix the problem,
   and upload again. Nothing reaches Maven Central until you click Publish, and a published version can never be
   changed or deleted.

   Once you trust the process, `./gradlew publishAndReleaseToMavenCentral --no-configuration-cache` does steps 5 and
   6 in one go. It waits for validation and then releases automatically.
7. **Wait for Maven Central.** The artifacts usually show up at
   <https://repo1.maven.org/maven2/ch/fasteque/omen/> 10 to 30 minutes after publishing. Search results on
   central.sonatype.com can take longer.
8. **Start the next development version.** Set `version=0.2.0-SNAPSHOT` in `gradle.properties`, then:

   ```sh
   git commit -am "Prepare next development version"
   git push origin main v0.1.0
   ```

9. **GitHub release (optional).** Create a release from the `v0.1.0` tag with the release notes.

## Snapshots

With a `-SNAPSHOT` version, `./gradlew publishToMavenCentral` uploads straight to the Central snapshot repository
(<https://central.sonatype.com/repository/maven-snapshots/>). There is no review step. Snapshots must first be enabled
for the `ch.fasteque` namespace in the Portal's *Namespaces* page.

## Troubleshooting

- **`No configured signatory`**: the signing properties are missing. Check `~/.gradle/gradle.properties` or the
  `ORG_GRADLE_PROJECT_signing*` variables. Release versions are always signed. `./gradlew build` never signs, so CI
  does not need the key.
- **401 on upload**: you used your Portal login instead of a user token, or the token was revoked.
- **Validation fails on signatures**: the public key isn't on a key server yet, or it hasn't propagated. Run
  `gpg --keyserver keyserver.ubuntu.com --recv-keys <LONG_KEY_ID>` to confirm it's there.
