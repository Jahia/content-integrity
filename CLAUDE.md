# content-integrity

Jahia module which scans the JCR for integrity errors. The checks are in
`src/main/java/org/jahia/modules/contentintegrity/services/checks`, the documentation of their errors in
`docs/embedded-tests.md`, with a screenshot of each check and of each error type in `docs/img/checks`.

## Changing a check: what goes with it

When an error type is added, renamed or removed, or when the way an error is displayed changes (message, extra infos,
fix), update in the same change:

1. **Fixture** `tests/cypress/fixtures/groovy/checks/<Check>.groovy`: the content which reproduces the error. The demo
   is built from these fixtures, so an error without a fixture gets no screenshot.
2. **Spec** `tests/cypress/e2e/checks/<Check>.cy.ts`: the error is detected, a valid case is not reported, and the fix
   (or `expectNoFix`).
3. **Documentation** `docs/embedded-tests.md`, in the section of the check: a `#### <title>` with
   `` `Error code: <TYPE>` ``, the screenshot line `![<TYPE> in the results of a scan](img/checks/<Check>/<TYPE>.png)`,
   the description (with the extra infos), what to do, and `**Fix**:`.
4. **Fix description** `src/main/resources/javascript/locales/en.json`, `fr.json` and `de.json`, only for a fixable error.
5. **Release notes** `docs/release-notes.md`: an item in the list of the section of the current version (`#### 5.0.0`).
   The first change of a version opens its section, above the previous one, and moves the anchor `latest` to it.
6. **Coverage count** in `tests/README.md` ("They cover N of the M error types").

## Screenshots

No workflow regenerates the screenshots of `docs/img`: Claude regenerates them, with the documentation, when the
developer asks, following the skill `regenerate-screenshots` (`.claude/skills/regenerate-screenshots/SKILL.md`). The
screenshot line of the checklist can be written before its image exists: the next regeneration creates it.

## Reading property values in a check

Read the values from the real node (`node.getRealNode()`), not through the `JCRNodeWrapper`: the wrapper runs the
interceptors, which rewrite the stored values (the `URLInterceptor` replaces each `##ref:linkN##` of a text, by `#` when
it is broken, and logs a warning for each one). A check must see the stored values.

## Format and lint

`mise install` installs dprint and oxlint, with the configuration of Jahia/jahia-dev that `dprint.json` and
`oxlint.config.ts` load. A pull request formats each file that it adds, with `mise exec -- dprint fmt <file>`, and
lints each script that it adds or modifies, with `mise exec -- oxlint <file>`. The job `Format and lint` of
`on-code-change.yml` checks both, and leaves the other files as they are.
