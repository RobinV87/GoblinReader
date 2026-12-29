package online.goblin.reader

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

// Same PayPal recipient as SheetGoblin. Only the donation description differs.
internal const val READER_SUPPORT_URL = "https://www.paypal.com/donate/?business=evildutchrebel%40gmail.com&item_name=GoblinReader%20coffee%20tip"

internal fun openReaderSupport(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(READER_SUPPORT_URL)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No app is available to open PayPal.", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "Unable to open PayPal.", Toast.LENGTH_SHORT).show()
    }
}
