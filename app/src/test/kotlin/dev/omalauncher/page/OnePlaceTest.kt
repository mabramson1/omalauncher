package dev.omalauncher.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnePlaceTest {
    private val places = OnePlace<String>()

    @Test fun theNewestPlaceTakesTheAppAndGivesItBack() {
        assertNull(places.show("maps", "tile"))
        assertNull(places.show("maps", "tile"))
        assertEquals("tile", places.show("maps", "panel"))
        assertEquals("tile", places.hide("maps", "panel"))
    }

    @Test fun aPlaceOutOfSightKeepsTheAppUntilAnotherWantsIt() {
        places.show("maps", "page")
        assertNull(places.hide("maps", "page"))
        assertEquals("page", places.show("maps", "tile"))
        assertNull(places.hide("maps", "tile"))
    }

    @Test fun aPlaceThatLostTheAppHasNothingToGiveBack() {
        places.show("maps", "tile")
        places.show("maps", "panel")
        assertNull(places.hide("maps", "tile"))
        assertNull(places.hide("maps", "panel"))
    }

    @Test fun theAppGoesBackToThePlaceThatHadItLast() {
        places.show("maps", "tile")
        places.show("maps", "page")
        places.show("maps", "panel")
        assertEquals("page", places.hide("maps", "panel"))
    }

    @Test fun onlyTheLastPlaceHoldsTheApp() {
        places.show("maps", "tile")
        places.show("maps", "panel")
        assertEquals(false, places.holds("maps", "tile"))
        assertEquals(true, places.holds("maps", "panel"))
        places.hide("maps", "panel")
        places.show("maps", "tile")
        assertEquals(false, places.holds("maps", "panel"))
        places.leaves("maps")
        assertEquals(false, places.holds("maps", "tile"))
    }

    @Test fun differentAppsDontMeet() {
        places.show("maps", "tile")
        assertNull(places.show("mail", "panel"))
        assertNull(places.hide("mail", "panel"))
    }

    @Test fun anAppOpenedFullScreenIsNoPlaces() {
        places.show("maps", "tile")
        places.leaves("maps")
        assertNull(places.show("maps", "panel"))
        assertNull(places.hide("maps", "panel"))
    }
}

class FittingDensityTest {
    @Test fun aNarrowTileShowsTheAppSmallerSoItStillFits() {
        assertEquals(420, fittingDensity(1080, 420))
        assertEquals(250, fittingDensity(500, 420))
        assertEquals(120, fittingDensity(240, 420))
    }

    @Test fun aTinyTileStillGetsADensity() {
        assertEquals(72, fittingDensity(10, 420))
    }

    @Test fun zoomMakesTheAppBiggerOrSmallerInTheSameBox() {
        assertEquals(375, fittingDensity(500, 420, 1.5))
        assertEquals(294, fittingDensity(1080, 420, 0.7))
        assertEquals(840, fittingDensity(1080, 420, 9.0))
        assertEquals(420, fittingDensity(1080, 420, Double.NaN))
    }
}
