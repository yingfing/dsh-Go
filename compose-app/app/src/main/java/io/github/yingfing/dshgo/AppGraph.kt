package io.github.yingfing.dshgo

import android.content.Context
import io.github.yingfing.dshgo.data.HostStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 简单的应用级单例容器。 */
object AppGraph {
    lateinit var hostStore: HostStore
        private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        hostStore = HostStore(context.applicationContext)
    }
}
