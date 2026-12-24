package online.goblin.reader

import android.app.Activity
import android.app.Application
import android.content.Context

class ReaderSyncApplication : Application()
internal fun readerSyncAvailable() = false
internal fun openReaderSync(activity: Activity) = Unit
internal fun queueReaderSync(context: Context) = Unit
