package app.damail.android.feature.mail.tabs

import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailCategory
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.MailApi
import app.damail.android.feature.mail.FakeCacheDao
import app.damail.android.feature.mail.data.MailRepository
import app.damail.android.feature.mail.mailboxes.NavMailApi
import app.damail.android.feature.mail.mailboxes.SyncActionsApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.IOException

/** The server's categories (some of them) and [labelCount] labels. Synthetic data only. */
internal class TabsMailApi(private val labelCount: Int = 2) : MailApi by NavMailApi() {
    @Volatile var offline = false

    override suspend fun categories(): List<MailCategory> {
        if (offline) throw IOException("offline")
        return listOf(
            MailCategory("work", "Work", color = "blue"),
            MailCategory("finance", "Bills", color = "gold"),
            MailCategory("shipping", "Shipping", color = "cyan"),
            MailCategory("notification", "Notices", color = "default"),
            MailCategory("social", "Social", color = "geekblue"),
            MailCategory("marketing", "Marketing", color = "default"),
            MailCategory("spam", "Spam", color = "default"),
        )
    }

    override suspend fun labels(): List<Label> {
        if (offline) throw IOException("offline")
        return (1L..labelCount).map { Label(it, "Label $it", names = mapOf("en" to "Label $it", "zh-CN" to "标签 $it"), color = "orange") }
    }
}

internal fun repository(api: TabsMailApi, cache: FakeCacheDao = FakeCacheDao(), io: CoroutineDispatcher = Dispatchers.IO) =
    MailRepository(api, SyncActionsApi(), JsonCache(cache, DamailJson), io = io)
