package app.damail.android.feature.settings.diagnostics

import androidx.core.content.FileProvider

/** Own subclass so the manifest entry cannot collide with another module's FileProvider. */
class DiagnosticsFileProvider : FileProvider()
