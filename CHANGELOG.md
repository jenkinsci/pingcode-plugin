# Changelog

## Unreleased

- Enable Jenkins GitHub continuous delivery. Release versions after `1.1.17` use the form `1.1.<commit-depth>.v<commit>`.
- Keep Java 8 compatibility for `WTHelper.toSafeTs` when the plugin is compiled on newer JDKs used by GitHub CD.
- Fix SpotBugs warnings that failed the Jenkins CI quality gate.
