package dev.omalauncher.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class RoutinesTest {
    @Test fun aRuleNamesTheAppsItHides() {
        val labels = mapOf("com.instagram.android" to "Instagram", "com.reddit.frontpage" to "Reddit")
        assertEquals("weekdays 08:00-17:30 dnd hide Instagram, Reddit page 2", readable("weekdays 08:00-17:30 dnd hide com.instagram.android,com.reddit.frontpage page 2", labels))
        assertEquals("daily hide gone.app", readable("daily hide gone.app", labels))
        assertEquals("mon-fri page 2", readable("mon-fri page 2", labels))
    }
}
