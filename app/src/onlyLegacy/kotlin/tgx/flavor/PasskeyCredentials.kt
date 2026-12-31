@file:JvmName("PasskeyCredentials")

package tgx.flavor

import android.content.Context
import android.os.CancellationSignal
import me.vkryl.core.lambda.RunnableData
import me.vkryl.core.lambda.RunnableInt

// Android 4.x cannot use Credential Manager.

fun isAvailable(context: Context): Boolean = false

fun openSettings(context: Context) {
  error("Unsupported")
}

fun create(
  context: Context,
  requestJson: String,
  clientDataHash: ByteArray,
  origin: String,
  onSuccess: RunnableData<String>,
  onFailure: RunnableInt
) {
  error("Unsupported")
}

fun get(
  context: Context,
  requestJson: String,
  clientDataHash: ByteArray,
  origin: String,
  immediateOnly: Boolean,
  cancellationSignal: CancellationSignal,
  onSuccess: RunnableData<String>,
  onFailure: RunnableInt
) {
  error("Unsupported")
}
