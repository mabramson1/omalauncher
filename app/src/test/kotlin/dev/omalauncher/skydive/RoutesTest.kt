package dev.omalauncher.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RoutesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun steps(vararg s: List<String>) = s.map { RouteStep(it) }

    private fun routes() = Routes(File(folder.root, "routes.json"))

    @Test fun whatWasTypedBecomesABlankToFill() {
        val route = Routes.make("Search for pizza in Maps", steps(listOf("open", "Maps"), listOf("tap", "text", "Search here"), listOf("type", "pizza"), listOf("key", "enter")), "a.home")!!
        assertEquals("search for {1} in maps", route.ask)
        assertEquals("search for … in maps", route.example)
        assertNull(route.from)
        val routes = routes().apply { learn(route) }
        val match = routes.match("Hey, search for Joe's Pizza in maps please.", "anything")!!
        assertEquals(listOf("type", "Joe's Pizza"), match.steps[2].words)
        assertEquals(listOf("open", "Maps"), match.steps[0].words)
        assertNull(routes.match("search for pizza in Yelp", null))
        assertNull(routes.match("don't search for pizza in maps", null))
    }

    @Test fun aRouteWithoutBlanksNeedsTheSameRequest() {
        val routes = routes().apply { learn(Routes.make("turn on Wi-Fi", steps(listOf("open", "Settings"), listOf("tap", "text", "Connections"), listOf("tap", "text", "Wi-Fi")), null)!!) }
        assertNotNull(routes.match("Turn on wifi", null))
        assertNotNull(routes.match("turn on Wi Fi, please", null))
        assertNull(routes.match("turn off wifi", null))
        assertNull(routes.match("turn on wifi at home", null))
    }

    @Test fun onlyWhatWillStillBeTrueTomorrowIsKept() {
        assertNull(Routes.make("reply to her", steps(listOf("tap", "text", "Reply"), listOf("type", "Sounds good, see you then")), "a.mail"))
        assertNull(Routes.make("open the first email", steps(listOf("open", "Gmail"), listOf("tap", "text", "Your invoice from Acme for December is ready to view")), null))
        assertNull(Routes.make("open my last chat", steps(listOf("open", "Messages"), listOf("tap", "text", "Dana 10:42")), null))
        assertNull(Routes.make("wifi", steps(listOf("open", "Settings")), null))
        assertNotNull(Routes.make("text Dana I'm late", steps(listOf("open", "Messages"), listOf("tap", "text", "Dana"), listOf("type", "I'm late"), listOf("tap", "text", "Send")), null))
    }

    @Test fun detoursAreTakenOut() {
        val route = Routes.make("show battery usage", steps(listOf("open", "Settings"), listOf("tap", "text", "Display"), listOf("back"), listOf("scroll", "down"), listOf("scroll", "down"), listOf("tap", "text", "Battery")), null)!!
        assertEquals(listOf(listOf("open", "Settings"), listOf("scroll", "to", "Battery"), listOf("tap", "text", "Battery")), route.steps.map { it.words })
    }

    @Test fun aRouteThatStartsInAnAppWaitsForThatApp() {
        val routes = routes().apply { learn(Routes.make("go to my playlists", steps(listOf("tap", "text", "Library"), listOf("tap", "text", "Playlists")), "a.music")!!) }
        assertNull(routes.match("go to my playlists", "a.mail"))
        assertNotNull(routes.match("go to my playlists", "a.music"))
    }

    @Test fun routesSurviveARestartAndBadOnesAreForgotten() {
        val route = Routes.make("turn on dark mode", listOf(RouteStep(listOf("open", "Settings")), RouteStep(listOf("tap", "text", "Dark"), was = false)), null)!!
        routes().learn(route)
        val again = routes()
        assertEquals(route, again.all().single())
        again.ran(route, well = false)
        assertEquals(1, again.all().size)
        again.ran(route, well = false)
        assertTrue(routes().all().isEmpty())
    }

    @Test fun whatPointsAtSomethingElseIsntARoute() {
        for (vague in listOf("open the latest one", "play that again louder", "message her back", "delete the first photo")) {
            assertNull(vague, Routes.make(vague, steps(listOf("open", "Photos"), listOf("tap", "text", "Dana")), null))
        }
    }

    @Test fun aButtonKnownBySightIsKeptAsItWas() {
        val step = RouteStep(listOf("tap", "50.0%", "85.0%"), sight = "AAAA")
        val route = Routes.make("start a new run", listOf(step), "a.game", more = true)!!
        routes().learn(route)
        assertEquals(step, routes().all().single().steps.single())
        assertTrue(routes().all().single().more)
        assertNull(Routes.make("start a new run", listOf(RouteStep(listOf("tap", "50.0%", "85.0%"))), "a.game"))
    }

    @Test fun aCorrectionMeansItWasntRight() {
        for (no in listOf("no, the other one", "Wrong app", "undo that", "that's not it", "oops")) assertTrue(no, Routes.corrects(no))
        for (yes in listOf("thanks", "now open Maps", "great, what's next", "nobody called?")) assertFalse(yes, Routes.corrects(yes))
    }
}
