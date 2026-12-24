package ranarth.yomika.app.di

import ranarth.yomika.app.features.migration.data.BookMigrationTargets
import ranarth.yomika.app.features.migration.data.MigrationSearch
import ranarth.yomika.data.library.migration.BookMigrationCoordinator

/** One read/write surface for the migration sheet and the full screen. */
class MigrationGraph(
    val coordinator: BookMigrationCoordinator,
    val search: MigrationSearch,
    val targets: BookMigrationTargets,
)
