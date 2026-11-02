package dev.johann.injector

import android.content.Context
import dev.johann.injector.connection.ConnectionManager
import dev.johann.injector.codes.CodesController
import dev.johann.injector.data.InjectorDatabase
import dev.johann.injector.export.CsvExporter
import dev.johann.injector.fillups.FillUpRepository
import dev.johann.injector.vcds.VcdsImporter
import dev.johann.injector.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-wired dependencies; one instance per process, owned by [InjectorApp]. */
class AppContainer(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepository(context)
    val database = InjectorDatabase.create(context)
    val connection = ConnectionManager(context, settings, database.drives(), scope)
    val codes = CodesController(connection::liveSession, scope)
    val fillUps = FillUpRepository(database.fillUps(), database.drives(), settings, scope)
    val exporter = CsvExporter(database)
    val vcds = VcdsImporter(database.drives(), settings, fillUps)
}
