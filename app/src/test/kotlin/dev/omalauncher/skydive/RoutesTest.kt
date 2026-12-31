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

    @Test fun whatTheUserShowedIsKeptAsTheyShowedIt() {
        val routes = routes()
        val shown = steps(listOf("open", "Coffee"), listOf("tap", "text", "Dana 10:42"), listOf("fill", "two shots"), listOf("tap", "text", "Add"))
        routes.teach("My usual coffee", shown)
        val match = routes.match("order my usual coffee", "a.home")
        assertNull(match)
        for (said in listOf("My usual coffee", "do my usual coffee please", "Hey, run my usual coffee.")) assertEquals(said, shown, routes.match(said, "a.home")?.steps)
        repeat(5) { routes.ran(routes.all().single(), well = false) }
        val again = Routes(File(folder.root, "routes.json"))
        assertTrue(again.all().single().runsAlone)
        assertEquals("My usual coffee", again.all().single().example)
    }

    @Test fun whatTheUserShowedTakesOtherWordsWhereItsNameHasThem() {
        val routes = routes()
        routes.teach("look up pizza in Maps", steps(listOf("open", "Maps"), listOf("tap", "text", "Search here"), listOf("fill", "pizza"), listOf("key", "enter")))
        assertFalse(routes.all().single().runsAlone)
        assertEquals(listOf("fill", "sushi"), routes.match("look up sushi in maps", null)!!.steps[2].words)
        assertTrue(routes.all().single().taught)
    }

    @Test fun nothingOrNoNameTeachesNothing() {
        val routes = routes()
        assertFalse(routes.teach("  ", steps(listOf("open", "Maps"))))
        assertFalse(routes.teach("maps", emptyList()))
        assertEquals(0, routes.all().size)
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

    @Test fun aShownTaskRunsByItsNameAsLongAsNothingIsLeftToFillIn() {
        val routes = Routes(folder.newFolder().resolve("routes.json"))
        val steps = listOf(RouteStep(listOf("open", "Coffee")), RouteStep(listOf("tap", "text", "Flat white")))
        routes.teach("Order my usual coffee", steps)
        routes.teach("Text Sam running late", listOf(RouteStep(listOf("open", "Messages")), RouteStep(listOf("type", "running late"))))
        routes.learn(Route("open the news", "open the news", null, steps))
        assertEquals(listOf("Order my usual coffee"), routes.alone().map { it.example }.filter { "coffee" in it })
        assertEquals("Order my usual coffee", routes.named("order my usual coffee ")?.example)
        assertEquals(null, routes.named("open the news"))
        assertEquals(null, routes.named(""))
        assertEquals(routes.all().count { it.runsAlone }, routes.alone().size)
    }
}
