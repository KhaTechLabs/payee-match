# Contributing to payee-match

Thank you for helping. This page covers what we can accept, how to build and test, and how to send
a change.

For a security problem, do not open an issue: follow [SECURITY.md](SECURITY.md).

## What we can accept

payee-match is used to check payee names before money moves, and it must stay free to
redistribute. So every contribution has to be your own work, or come from a source whose licence
allows redistribution under Apache-2.0.

Do not contribute:

- **Scheme material that is not public.** This includes the Pay.UK Confirmation of Payee
  specification and anything else issued only to scheme participants, or under a non-disclosure
  agreement. Do not paste from it, paraphrase it or write code from it, even if your employer has a
  copy. If you work for a participant, describe behaviour only as it is publicly documented.
- **Code or data from commercial products**, including their documentation, test files and
  outputs.
- **Real personal or customer data**, in tests, examples, issues or logs. Use made-up names, or the
  sandbox accounts.
- **Name lists or rule data without a source.** Data you write from general knowledge is fine. Data
  taken from anywhere else needs a row in the module's `PROVENANCE.md` (for the UK and EU rule files, `payee-match-core/PROVENANCE.md`), with its source, licence
  and date.

## Developer Certificate of Origin

Every commit must be signed off under the [Developer Certificate of Origin
1.1](https://developercertificate.org/). By signing off you state that you wrote the change, or
otherwise have the right to submit it under the project's licence, and that it follows the rules
above.

Add the sign-off with `git commit -s`. It adds a line with your real name and email:

```
Signed-off-by: Your Name <you@example.com>
```

To sign off commits you have already made, run `git rebase --signoff develop` and force-push your
branch. Pull requests with unsigned commits are not merged.

## Building

You need JDK 17 or newer and Maven 3.8.1 or newer.

### Java 17 is the baseline

The library must compile and run on JDK 17 and on every later version. **A change that needs
anything newer than Java 17 is not accepted**, even if it works on your JDK 21 or 25. That means:

- No language features after 17: for example record patterns, pattern matching in `switch`, unnamed
  variables and patterns, or string templates.
- No library APIs after 17: for example `SequencedCollection` and its `getFirst()`, `getLast()` and
  `reversed()` methods (Java 21), `Thread.ofVirtual()` and virtual threads, `String.indexOf` with a
  range, or `Math.clamp`.
- No preview or incubator features, and no `--enable-preview`.
- No dependency that needs a Java version after 17.

The build helps you: the compiler is set to `--release 17`, so a newer language feature or API fails
to compile even when you run Maven on JDK 21 or 25. The CI workflow, which a maintainer starts by hand, builds and tests on JDK 17, 21 and 25. To be sure
before you send a change, run `mvn verify` once on JDK 17. If CI fails on one version only, fix
the change; do not raise the baseline.

```
mvn verify
```

This compiles with Error Prone (warnings fail the build), runs the tests, and checks formatting
(the Eclipse formatter through Spotless, set up in `config/eclipse-formatter.xml`, with lines up to 200 characters) and Checkstyle. To fix formatting:

```
mvn spotless:apply
```

If your change touches matching, also run the mutation tests for the core module (slow):
`mvn -pl payee-match-core -am -Pmutation verify`. Benchmarks are in `payee-match-bench`; see `docs/performance-0.1.md`.

## Sending a change

1. For anything bigger than a small fix, open an issue first so we can agree the approach.
2. Branch from `develop`, and open the pull request against `develop`. `main` holds released code.
3. Keep each pull request to one change, with tests. Bug fixes need a test that fails without the
   fix.
4. Write commit messages in the [Conventional Commits](https://www.conventionalcommits.org/) form,
   for example `fix(core): keep hyphenated surnames together`.
5. Update the docs in `docs/` when behaviour or settings change.

### Changes that need extra care

- **Matching rules and thresholds.** Run the accuracy tests in `payee-match-testkit` and say in the
  pull request how the false accept and false reject rates changed. A change must not let a
  different person or business reach `MATCH`.
- **Reason codes, public types and settings.** These follow semantic versioning. Removing or
  renaming them is a breaking change; say so in the pull request.
- **Security code.** Signature, token, TLS and replay changes need tests for the failure cases as
  well as the success case.
- **Logging.** Never log names, account numbers, tokens, keys or message bodies.

## Code of conduct

Be respectful and assume good faith. Maintainers may remove comments, or block people, that harass
others or derail discussion.
