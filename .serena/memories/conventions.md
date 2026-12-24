# Conventions

## Architecture pattern (project-specific, non-obvious)
- No MVP/MVVM, no ViewModels, no LiveData, no Fragments, no Hilt/Dagger. Custom stack:
  - `Provider` (a-provider) = service-locator DI container assembled from `ProviderModule` implementations; accessed via `getProvider()`.
  - `INavigator` (a-navigator) = stack navigation; screens are `StatefulView` custom views — pages, dialogs, and list items are all views pushed on the stack. Only 2 activities exist (`MainActivity` hosts everything).
- Business logic lives in Rx command objects `*Cmd.java` (return Completable/Single), repositories, and `*Coordinator.java` classes.
- UI reactivity via RxJava subjects in `*ChangeNotifier.java` classes (e.g. `SuggestedCardChangeNotifier`) — not LiveData/Flow.

## Naming
- Pages `*Page.java`, dialogs `*SVDialog.java`, list/item views `*SV.java`, commands `*Cmd.java`, WorkManager jobs `*Worker.java`, notifiers `*ChangeNotifier.java`, state modifiers `*Modifier.java`.

## Code style
- GPL-3 header on source files; match surrounding style. No .editorconfig, no lint config; minify disabled; proguard-rules.pro is the untouched template.
- Conventional commits (`feat:`, `fix:`, `chore:`, `docs:`); single long-lived `master` branch; releases via `v*` tags only.

## Dependency-injection pattern in StatefulViews (a-navigator)
- Route-pushed `StatefulView`s / `StatefulViewDialog`s implement `RequireComponent<Provider>`; a-navigator calls `provideComponent(Provider)` BEFORE `initState`/`createView` (initial push AND process-death restore, `Navigator.injectStatefulView`), so all provider deps resolve into `transient` fields there; `createView` stays pure view-wiring. Per-view scoped provider via `provider.get(IStatefulViewProvider.class)`; dispose-then-reget when provideComponent re-runs.
- Child `StatefulView`s inside a page (e.g. settings menu items) get injected via the parent's `@NavInject ArrayList<StatefulView>` field — a-navigator iterates it and runs the same injection per element (incl. `provideComponent`).
- Keep fields that must survive process death NON-transient only if serializable (pure-state holders, e.g. `SerialBehaviorSubject` from rx-utils); UI objects (Adapter etc.) must stay `transient`.

## base/model vs base/util (settlement as of the daily-limits work)
- `base/util` = pure static, stateless calculators/helpers, tests moved beside them: `UiUtils`, `DailyLimitCalculator`, `ReviewStatsCalculator`, `NotificationTimeWindow`, `FsrsParams`, `FsrsScheduler`, `ReviewScheduler`, `SchedulerMode`, `TestMode`.
- `base/model` = state/POJOs/events/wrappers only: `TestState`, `TestEvent`, `GradeUndo`, `ReviewStateSnapshot`, projections/aggregates (`DeckDueCount`, `CardLastReview`, `ReviewStats`, `TrueRetention`, `LimitedStudySelection`, `LimitedDueCounts`, `McqOptions`), import/export (`DeckModel`, `DeckImportPayload`), events.
- Rule of thumb for new classes: pure input→output math/predicates on primitives → `util`; state holders or classes that mutate domain entities/encode scheduling policy → `model`. Data POJOs in model should `implements Serializable` (simple POJOs without pinned serialVersionUID; pin only if embedded in long-lived serialized state like TestState).

## Data
- Room entities/DAOs per module (`base/entity` + `bot/entity`); DB version bumps need a migration (auto-annotation or manual in `base/.../room/DbMigration.java`) + updated exported schema in module `schemas/` dir (migration tests load from there).
- Test sessions are Java-serialized to files (not Room) — keep serialization compatibility in mind for `TestState`.

## i18n
- User-visible strings must exist in BOTH `app/src/main/res/values-*` (note `values-in` = Indonesian) AND `fastlane/metadata/android/<locale>/` (11 locales). Keep the two locale sets in sync.

## AI cards
- Gemini output is stored with Anki-style math delimiters `\(...\)` / `\[...\]` (converted from Markdown LaTeX) — rendering expects these.
