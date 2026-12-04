# Contributing

## Build and test

```
./gradlew build
./gradlew test
```

Tests run without a server. They cover storage, settings parsing and rule logic; anything that needs a live
world must be checked on a test server before it is marked as server tested.

## Rules for code

- No player-facing text in Java. Add a key to `src/main/resources/languages/en_us/<module>.yml` and use it
  through `Messages`. Every other language must get the same key; `TranslationFilesTest` checks keys,
  placeholders and MiniMessage syntax for all supported languages.
- Player messages do not start with the plugin name.
- Every command has a full name and a short form (`d.command("home", "h")`).
- Every feature is declared with `d.feature(...)` and needs a description at `feature.<module>.<id>` in
  `features-<module>.yml`. Only mark a feature `unitTested()` when a test actually covers it.
- Placeholders must not use MiniMessage tag names such as `color`, `key`, `lang`, `font` or `click`.
- Avoid record components named `notify` or `wait` (they clash with `Object` methods).
- Database work goes through `Database.query` / `transaction`, never on the main thread.
- Configuration is read through `SettingsReader`, which records problems for `/sc reload validate`.

## Commits

Short, specific English messages that describe the change, for example "Add mail with attached items".
One logical change per commit. Do not commit generated files, secrets or local server configuration.
