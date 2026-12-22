package app.damail.android.feature.people

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import app.damail.android.core.model.ContactPage
import app.damail.android.core.model.SubscriptionCounts
import app.damail.android.core.model.SubscriptionFilter
import app.damail.android.core.model.SubscriptionPage
import app.damail.android.core.model.SubscriptionRow
import app.damail.android.core.network.DamailJson
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.people.contacts.ContactQuery
import app.damail.android.feature.people.contacts.ContactSort
import app.damail.android.feature.people.contacts.ContactsContent
import app.damail.android.feature.people.contacts.ContactsUiState
import app.damail.android.feature.people.subscriptions.SubscriptionSort
import app.damail.android.feature.people.subscriptions.SubscriptionSortField
import app.damail.android.feature.people.subscriptions.SubscriptionsContent
import app.damail.android.feature.people.subscriptions.SubscriptionsUiState
import app.damail.android.feature.people.subscriptions.openRate
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavBackStack

/** The controls that moved into the bottom toolbar, the contact sheet and the row buttons still do what they did. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
class PeopleScreensTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<Any>()

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalNavigator provides Navigator(NavBackStack().also { it.add(Route.Main) })) {
                DamailTheme { Scaffold { content() } }
            }
        }
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun contacts(query: ContactQuery = ContactQuery(), ignoredBy: String? = null) {
        val ann = Fixtures.contact("ann@example.com", "Ann", ignored = ignoredBy != null)
        val page = DamailJson.decodeFromString(ContactPage.serializer(), Fixtures.contacts(1, ann))
        show {
            ContactsContent(
                state = ContactsUiState(query, page.items, page.total, refreshing = false, ignorePatterns = setOfNotNull(ignoredBy)),
                events = emptyFlow(),
                onSearch = { calls += it },
                onSelect = { sort, ignored -> calls += sort to ignored },
                onLoadMore = {},
                onRefresh = {},
                onRetry = {},
                onSaveAlias = { address, alias -> calls += "$address=$alias" },
                onSetIgnored = { address, ignored -> calls += address to ignored },
                onOpen = { calls += it },
            )
        }
    }

    @Test fun `the search field reports what is typed and can be cleared`() {
        contacts()
        compose.onNodeWithContentDescription("Search").performTextInput("ann")
        compose.onNodeWithContentDescription("Search").performImeAction()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.waitForIdle()
        assertEquals(listOf<Any>("ann", ""), calls)
    }

    @Test fun `another order starts at the top of its list`() {
        val people = List(60) { "p%02d@example.com".format(it) }
        fun page(addresses: List<String>, query: ContactQuery): ContactsUiState {
            val rows = addresses.map { Fixtures.contact(it, it.substringBefore('@')) }.toTypedArray()
            val page = DamailJson.decodeFromString(ContactPage.serializer(), Fixtures.contacts(rows.size, *rows))
            return ContactsUiState(query, page.items, page.total, refreshing = false)
        }
        var state by mutableStateOf(page(people, ContactQuery()))
        show { ContactsContent(state, emptyFlow(), {}, { _, _ -> }, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}) }
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(40)
        compose.onNodeWithText("p00").assertDoesNotExist()
        state = page(people.reversed(), ContactQuery(sort = ContactSort.Recent))
        compose.onNodeWithText("p59").assertIsDisplayed()
    }

    @Test fun `a refresh that fails says so above the rows`() {
        val rows = Array(60) { Fixtures.contact("p$it@example.com", if (it == 0) "Ann" else null) }
        val page = DamailJson.decodeFromString(ContactPage.serializer(), Fixtures.contacts(rows.size, *rows))
        var state by mutableStateOf(ContactsUiState(ContactQuery(), page.items, page.total, refreshing = false))
        show { ContactsContent(state, emptyFlow(), {}, { _, _ -> }, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}) }
        val before = compose.onNodeWithText("Ann").getUnclippedBoundsInRoot().top
        state = state.copy(error = IllegalStateException("down"))
        assertTrue(compose.onNodeWithText("Ann").getUnclippedBoundsInRoot().top > before)
    }

    @Test fun `the sort menu keeps the not-analyzed filter while the order changes`() {
        contacts(ContactQuery(ignoredOnly = true))
        compose.onNodeWithContentDescription("Sort").performClick()
        compose.waitForIdle()
        tap("Most recent")
        assertEquals(listOf<Any>(ContactSort.Recent to true), calls)
    }

    @Test fun `switching analysis off asks first, the sheet makes room for the question`() {
        contacts()
        tap("Ann")
        tap("Don't analyze")
        compose.onNodeWithText("Stop analyzing mail from ann@example.com?").assertIsDisplayed()
        compose.onNodeWithText("Existing AI analyses will be deleted").assertIsDisplayed()
        compose.onNodeWithText("Write").assertDoesNotExist()
        tap("Cancel")
        compose.onNodeWithText("Stop analyzing mail from ann@example.com?").assertDoesNotExist()
        assertEquals(emptyList<Any>(), calls)
        tap("Ann")
        tap("Don't analyze")
        assertEquals(emptyList<Any>(), calls)
        tap("Stop analyzing")
        assertEquals(listOf<Any>("ann@example.com" to true), calls)
    }

    @Test fun `one address is analyzed again at once`() {
        contacts(ignoredBy = "ann@example.com")
        tap("Ann")
        compose.onNode(isToggleable()).performClick()
        compose.waitForIdle()
        assertEquals(listOf<Any>("ann@example.com" to false), calls)
    }

    @Test fun `freeing a whole domain asks first`() {
        contacts(ignoredBy = "@example.com")
        tap("Ann")
        compose.onNode(isToggleable()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Analyze all mail from @example.com again?").assertIsDisplayed()
        tap("Cancel")
        assertEquals(emptyList<Any>(), calls)
        tap("Ann")
        compose.onNode(isToggleable()).performClick()
        compose.waitForIdle()
        tap("Analyze again")
        assertEquals(listOf<Any>("ann@example.com" to false), calls)
    }

    @Test fun `the contact sheet writes, shows their mail and renames`() {
        contacts()
        tap("Ann")
        tap("Write")
        assertEquals(listOf<Any>(Route.Compose(to = "ann@example.com")), calls)
        tap("Ann")
        tap("Their mail")
        assertEquals("from:ann@example.com", (calls.last() as Route.Search).filter.query)
        tap("Ann")
        tap("Nickname")
        // Nothing changed yet, so there is nothing to save.
        compose.onNodeWithText("Save").assertIsNotEnabled()
        // The other field is the search of the page behind.
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("Aunt")
        tap("Save")
        assertEquals("ann@example.com=Aunt", calls.last())
    }

    @Test fun `subscriptions filter and sort from the toolbar and unsubscribe from the row`() {
        val page = DamailJson.decodeFromString(
            SubscriptionPage.serializer(),
            Fixtures.subscriptions(1, rows = arrayOf(Fixtures.subscription(7))),
        )
        show {
            SubscriptionsContent(
                state = SubscriptionsUiState(items = page.items, total = 1, counts = SubscriptionCounts(12, 4, 2), refreshing = false),
                events = emptyFlow(),
                onFilter = { calls += it },
                onSort = { calls += it },
                onLoadMore = {},
                onRefresh = {},
                onRetry = {},
                onAskUnsubscribe = { calls += it.key },
                onConfirm = {},
                onDismissConfirm = {},
                onOpen = { calls += it },
            )
        }
        tap("All 12")
        tap("Rarely 4")
        compose.onNodeWithContentDescription("Sort").performClick()
        compose.waitForIdle()
        tap("Open rate")
        tap("Unsubscribe")
        assertEquals(listOf<Any>(SubscriptionFilter.Ignored, SubscriptionSort(SubscriptionSortField.OpenRate), "1:list-7"), calls)
    }

    @Test fun `the open rate is the read share and zero for an empty list`() {
        fun row(count: Int, unread: Int) = SubscriptionRow(1, "k", count = count, unread = unread, latestMessageId = 1)
        assertEquals(listOf(16, 100, 0), listOf(row(6, 5), row(2, 0), row(0, 0)).map(::openRate))
    }
}
