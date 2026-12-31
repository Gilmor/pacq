# Contributing to PACQ

Thank you for considering a contribution to PACQ.

## Getting Started

### Prerequisites

- Java 17+ (OpenJDK or Temurin recommended)
- Git

### Building

**Always build through the Maven wrapper — never bare `mvn`:**

```bash
./mvnw verify
```

`pacq-test-fixtures` is never installed; single-module runs must add `-am`, e.g. `./mvnw -pl pacq-core -am test`.

The `maven-enforcer-plugin` rejects Maven < 3.9 and Java < 17. The wrapper downloads Maven 3.9.9 automatically on first use.

The full gate chain run by `./mvnw verify`:

1. `maven-enforcer-plugin` — Maven >= 3.9, Java >= 17
2. `maven-compiler-plugin` — Java 17 release, ErrorProne static analysis
3. `maven-surefire-plugin` — JUnit 5 unit tests
4. `jacoco-maven-plugin` — code coverage (>= 80% instruction ratio, enforced once code is present)
5. `spotbugs-maven-plugin` — SpotBugs static analysis (effort=Max, threshold=Low)
6. `maven-javadoc-plugin` — Javadoc completeness (`-Xdoclint:all`)
7. `license-maven-plugin` — Apache 2.0 header on every `.java` file

### CI-only gate (GitHub Actions, not run locally by default)

```bash
NVD_API_KEY=<your_key> ./mvnw verify -Pci
```

This adds OWASP dependency-check with NVD API key access. It is not required for local development.

## Branch & PR Policy

- **No direct commits to `main`.** All changes go through pull requests.
- **Squash merge preferred** for single-commit changes; merge commit allowed for multi-step changes.
- **PR title** should follow conventional commit style: `feat:`, `fix:`, `docs:`, `chore:`, `refactor:`.
- Every PR must have `./mvnw verify` green locally before requesting review.

## Format Module Conventions

When adding or extending a format module:

1. Each format module lives under `pacq-<format>/` with its own `pom.xml` inheriting from `pacq-parent`.
2. Every module ships a `module-info.java` (JPMS) and a root `package-info.java`.
3. JPMS module name follows `dev.pacq.<module>` pattern (e.g., `dev.pacq.iso8583`).
4. Package name matches the JPMS module name (e.g., `dev.pacq.iso8583`).
5. `pacq-core` has zero payment-domain dependencies — never add format-module deps to core.
6. Only `pacq-trace-jackson` may depend on Jackson.
7. No `META-INF/services` SPI auto-discovery anywhere.
8. All `.java` files must carry the Apache 2.0 license header (enforced by `license-maven-plugin`).

## Test Conventions

- Use AssertJ (`assertThat(...)`) — not JUnit `assertEquals` / `assertTrue`.
- Test method naming: `test_<action>_<when>_<expected>`.
- Mirror source layout: `src/test/java/dev/pacq/<module>/`.
- Conformance fixtures (byte arrays) go under `src/test/resources/conformance/` as `.bin` files.

## IDE Setup for Auto-Completion

PACQ uses JPMS (`module-info.java`) and ErrorProne. Some manual IDE setup is needed for best experience:

### IntelliJ IDEA

1. Import as Maven project (root `pom.xml`).
2. In **Project Structure → SDKs**, ensure JDK 17 or 21 is configured.
3. Enable **Build → Compiler → Java Compiler → Use compiler from module target JVM (if specified)**.
4. JPMS modules are auto-resolved once Maven import completes.
5. ErrorProne: IntelliJ does not run ErrorProne at edit time — it runs during Maven build.

### Eclipse

1. Use **File → Import → Existing Maven Projects**.
2. Ensure the JDK (not JRE) is set in **Window → Preferences → Java → Installed JREs**.
3. Module path is configured automatically by m2e.

### VS Code (java.lsp / Extension Pack for Java)

1. Open the repo root folder.
2. Ensure the Java Language Server picks up Java 17+ (`java.jdt.ls.java.home` setting).
3. Maven extension auto-imports the multi-module reactor.
4. JPMS support requires Java Language Server version 1.28+.

## License

All contributions are licensed under the Apache License 2.0. By submitting a pull request, you agree to license your contribution under these terms.
