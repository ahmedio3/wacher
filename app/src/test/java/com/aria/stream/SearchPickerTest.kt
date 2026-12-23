package com.aria.stream

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import com.aria.stream.data.remote.rules.RuleSource
import com.aria.stream.data.remote.rules.RulesCatalog
import com.aria.stream.ui.components.navigation.SearchPickerEntry
import com.aria.stream.ui.components.navigation.SearchSourcePicker
import com.aria.stream.ui.components.navigation.searchPickerEntries
import com.aria.stream.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression (1.4.43/1.4.44, owner's device video): choosing A3R in the
 * search-source dropdown kept cancelling straight back to TMDB, from any
 * previous state. The picker is now always-visible chips, and tapping
 * the A3R chip must select exactly rules:anime3rb and stick.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchPickerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val anime3rb = RuleSource(
        id = "anime3rb",
        name = "Anime3rb",
        shortName = "A3R",
        description = "Anime3rb • ترجمة عربية",
        language = "ar",
        subtitleMode = "hardsub",
        contentTypes = listOf("anime", "tv", "movie"),
        rulesPath = "rules/anime3rb.json",
        order = 10
    )

    @Test
    fun tappingA3RChipSelectsExactlyAnime3rb() {
        val picked = mutableListOf<String>()
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MyApplicationTheme(darkTheme = true) {
                    SearchSourcePicker(
                        entries = searchPickerEntries(listOf(anime3rb), "tmdb"),
                        selectedKey = "tmdb",
                        chipBg = Color.DarkGray,
                        chipBorder = Color.Gray,
                        textColor = Color.White,
                        onSelect = { picked.add(it) }
                    )
                }
            }
        }
        composeRule.onNodeWithText("A3R").performClick()
        assertEquals(listOf("rules:anime3rb"), picked)
        composeRule.onNodeWithText("MB").performClick()
        composeRule.onNodeWithText("TMDB").performClick()
        assertEquals(listOf("rules:anime3rb", "moviebox", "tmdb"), picked)
    }

    @Test
    fun chosenRulesEntryIsVisibleBeforeCatalogLoads() {
        // Catalog not landed yet: the chosen entry must still be in the
        // picker, so the selection never looks like TMDB.
        val entries = searchPickerEntries(emptyList(), "rules:anime3rb")
        assertEquals(
            listOf("tmdb", "moviebox", "rules:anime3rb"),
            entries.map { it.key }
        )
        assertEquals(
            listOf(SearchPickerEntry("tmdb", "TMDB"), SearchPickerEntry("moviebox", "MB")),
            searchPickerEntries(emptyList(), "tmdb")
        )
    }

    @Test
    fun emptyCachedCatalogNeverBeatsBundled() {
        val bundled = 2026122302L to listOf(anime3rb)
        val poisonedCache = 9999999999L to emptyList<RuleSource>()
        assertEquals(bundled, RulesCatalog.chooseCatalog(bundled, poisonedCache))
        val newerCache = 2026122400L to listOf(anime3rb)
        assertEquals(newerCache, RulesCatalog.chooseCatalog(bundled, newerCache))
        assertEquals(bundled, RulesCatalog.chooseCatalog(bundled, null))
    }

    @Test
    fun indexWithLeadingSlashRulesPathStillParses() {
        val json = """
            {"schema":1,"version":7,"sources":[
              {"id":"anime3rb","name":"Anime3rb","shortName":"A3R",
               "rules":"/rules/anime3rb.json","enabled":true,"order":10}
            ]}
        """.trimIndent()
        val parsed = RulesCatalog.parseIndex(json)
        assertEquals(listOf("anime3rb"), parsed!!.second.map { it.id })
        assertEquals("rules/anime3rb.json", parsed.second.first().rulesPath)
    }
}
