package app.damail.android.feature.reader.share

import androidx.core.content.FileProvider

/** Own subclass so the manifest entry cannot collide with another module's FileProvider. */
class ReaderFileProvider : FileProvider()
