# Contributing to PACQ

Bug reports, questions and pull requests are welcome. For a bigger change, open an issue first, so that we agree on it before you write it. Report a vulnerability as [SECURITY.md](SECURITY.md) says, not in an issue.

## No real card data

Never put real card data, or messages from a real system, into an issue, a test or a commit. Use invented values or public test card numbers, such as `4111111111111111`. A test scans the resources of the modules, the README and the docs for numbers that look like a card; add an invented one to [the list](pacq-test-fixtures/src/test/resources/scrub/synthetic-allowlist.txt) with the reason.

## Build

You need a JDK 17 or newer. The wrapper downloads Maven:

```bash
./mvnw verify
```

It compiles with ErrorProne, runs the tests, and checks the code coverage (80 % of instructions), SpotBugs, the Javadoc and the license headers. It also compares the public API with the last release on Maven Central and fails on a change that breaks its callers, such as a renamed public method.

For one module add `-am`, because `pacq-test-fixtures` is never installed:

```bash
./mvnw -pl pacq-core -am test
```

## Pull requests

- Every change to `main` goes through a pull request with a green `./mvnw verify`.
- Start the title with `feat:`, `fix:`, `docs:`, `refactor:`, `test:` or `chore:`.
- Describe a change users can see in [CHANGELOG.md](CHANGELOG.md) under `Unreleased`.

## Code

- `pacq-core` holds no message format: it never depends on a format module.
- Only `pacq-trace-jackson` depends on Jackson.
- A format module is `pacq-<format>` with a `module-info.java` and a package of the same name, for example `dev.pacq.iso8583`. Nothing is found through `META-INF/services`.
- Every `.java` file starts with the license header, see [header.txt](header.txt).

## Tests

- JUnit 5 with AssertJ (`assertThat`).
- Test names usually say `test_<action>_<when>_<expected>`.
- Whole messages of a format module are `.bin` files in `src/test/resources/conformance/`.
- The Java code and the output in the README come from [the example](pacq-iso8583/src/test/java/dev/pacq/example), the code of its GICC section from [another one](pacq-gicc/src/test/java/dev/pacq/example). Change both together, tests compare them.

## License

By submitting a pull request you agree to license your contribution under the [Apache License 2.0](LICENSE).
