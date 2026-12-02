# Architecture and implementation plan

## Scope

Version 0.5.0 includes phases 1–5: persistence/settings/editors/exchange, active workouts and recovery, history/session actions, full backup/restore, cleanup, and text import. Details of the later additions are in `phase4.md` and `phase5.md`.

1. Establish the Android project, immutable domain models, Room v1, transactional repositories, DataStore settings, navigation, and persistence tests.
2. Build exercise/program/workout editors, reorder gestures, and an independent JSON v1 exchange schema with import preview and confirmation.
3. Add sequence-based Home suggestions, start/resume, one scrollable active workout, inline logging, and the persistent rest timer.
4. Add finish summaries, detailed workout/exercise history, and explicitly distinct session/template replacement actions.
5. Add full backup/restore, text parsing, accessibility polish, and end-to-end UI coverage.

## Domain / Room model

```mermaid
erDiagram
    Program ||--o{ WorkoutTemplate : owns
    WorkoutTemplate ||--o{ WorkoutExerciseTemplate : owns
    WorkoutExerciseTemplate ||--o{ SetTemplate : prescribes
    Exercise ||--o{ ExerciseAlias : has
    Exercise ||--o{ WorkoutExerciseTemplate : references
    WorkoutTemplate o|--o{ WorkoutSession : source
    WorkoutSession ||--o{ ExerciseSession : snapshots
    Exercise o|--o{ ExerciseSession : source
    WorkoutExerciseTemplate o|--o{ ExerciseSession : source
    ExerciseSession ||--o{ SetLog : records
```

Every identifier is a UUID. Room stores UUID strings, epoch-millisecond UTC timestamps, and explicit enum names. Domain models use UUID and Instant. Ordered children have unique `(parentId, orderIndex)` indexes, and repository boundaries require zero-based contiguous ordering. Queries/mappers sort explicitly rather than relying on relation query order.

Program templates hold prescriptions and rest times, never training weights. Sessions copy workout names, exercise names/equipment/notes, rest seconds, set types, and repetition/duration prescriptions. Set logs store canonical kilograms and actual repetitions/duration. A completed session is immutable through the repository API.

Deleting template trees cascades only within templates. Optional source references in session records use `SET NULL`; their snapshots and results survive. Exercises referenced by templates use `RESTRICT`. Updating templates uses upsert rather than SQLite `REPLACE`, which would delete parents and sever session references. Reorder operations temporarily vacate ordering slots within the same transaction to preserve stable IDs and references.

Starting a workout snapshots the tree atomically. It copies editable values from completed sets of the latest finished exercise session by order, type, and repetition/duration compatibility. New logs are always pending. A repeated start resumes the existing active session; a different concurrent workout is rejected. The single-active-workout rule is enforced inside Room transactions in this single-process application.

Completing a set persists its result, actual completion timestamp, and absolute rest deadline in one transaction. Repeated completion is idempotent. Completion order is independent from visual order. Finishing marks unperformed sets skipped, clears the rest deadline, and never writes a template. Reopening a file-backed database recovers the active session and deadline.

## Packages

```text
app/src/main/java/br/com/treino/
  AppContainer.kt             manual application-scoped dependencies
  data/
    db/                       Room, converters, explicit migrations
    dao/                      queries and internal relation projections
    entity/                   persistence-only rows
    mapper/                   persistence to immutable domain objects
    repository/               transactions and DataStore implementation
  domain/
    model/                    templates, catalog, snapshots, settings
    repository/               repository contracts
    usecase/                  name normalization
  ui/
    home/ programs/ exercises/ history/ settings/ components/
```

Phase 2 adds `importexport/{schema,importer,exporter,migration}` with external DTOs and program/library editor ViewModels. Phase 3 adds `ui/workout/`, a dedicated Home ViewModel, `data/timer/`, and pure workout calculations/number parsing/FIFO use cases. Neither import nor backup may serialize Room entities. Database version and external schema version are independent. No unused backend/DI/service placeholders are included. See `phase2.md` and `phase3.md` for the respective workflows and verification boundaries.

## Decisions and remaining risks

- Minimum Android 8 / API 26 keeps date/time and filesystem APIs simple. SDK 35 is used to compile/target this initial project.
- Room schema 2 added per-field edit flags; schema 3 adds a restored-settings outbox. Explicit migrations 1→2→3 retain all data, protect legacy non-null results, and permit recovery of committed backup settings. Exported schemas 1/2/3 are retained. Tests construct real old schemas and open through the production builder, covering both the populated 1→2→3 chain and direct 2→3. Destructive fallback is prohibited. Program JSON and full backup JSON are separate version-1 schemas.
- DataStore holds only vibration, sound, display unit, and theme. Values/results are always stored in kilograms; UI conversion belongs to the logging phase.
- Rest deadlines are persisted with atomic acknowledgement. Version 0.5.0 uses a bundled media/headphone chime and independent two-pulse vibration, delivered with application lifetime. Android 12+ can grant exact-alarm access; otherwise an inexact fallback is used. Android/OEM policies still apply. Tests on API 28/35 simulate output/routing/permissions; physical device sound, vibration, locking, and process-kill behavior remain distinct checks.
- Session-only replacement resets only the active exercise snapshot/results. Future-template replacement changes only the linked template reference and preserves active/finished snapshots. Notes, reorder, and removal are active-session operations; finished sessions remain read-only.
- Portable exercise identity is not registered in v1. Local UUIDs alone are not portable matching evidence. Unique exact name/alias matches resolve automatically; ambiguous or fuzzy suggestions require explicit selection in the import preview.
- Full backup has independent DTOs and bounded structural/reference validation. Restore previews a complete replacement, refuses local active workouts/stale previews, and commits all database rows plus a settings outbox atomically. DataStore application is retried after a crash/failure. History cleanup deletes only reviewed finished IDs. Automatic Android cloud backup remains disabled; explicit files use the user's chosen document provider.
- Text parsing is conservative and shares JSON's intermediate model, catalogue matching, preview, and atomic import. Large-history pagination and additional physical-device accessibility/alert validation are remaining polish, not claims established by JVM simulations.

The reference ABC plan is in `fixtures/treino-abc.program.v1.json` and is bundled as an asset. The Example ABC button opens its preview; it is never automatically inserted into a user's program list. The built-in exercise catalogue uses deterministic seed IDs and never overwrites user edits.
