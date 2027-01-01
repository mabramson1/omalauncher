package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTest {
    private val apps = listOf("Maps", "YouTube", "Uber", "Amazon Shopping", "Spotify", "X")

    @Test fun whatsToDoOnTheScreenGoesLive() {
        for (
            said in listOf(
                "Open Maps and find the closest pharmacy", "can you order me a large latte", "reply to this email and say thanks", "Please book a table for two tonight", "scroll down a bit",
                "text Dana I'll be there tomorrow", "find a coffee shop in Maps", "search for lamps on YouTube", "get me an Uber home", "play the next episode", "turn off notifications for Slack",
                "add this to my cart", "Skip the ad", "fill in this form", "walk me through this form", "look for the refund button on this page", "I want you to delete the old photos",
            )
        ) assertTrue(said, Route.onScreen(said, apps))
    }

    @Test fun questionsWritingAndLongWorkStayWithOma() {
        for (
            said in listOf(
                "what's the weather", "how do I turn off notifications", "research the best espresso grinders", "write a summary of this page", "make a widget for my shifts", "remind me to call Dana",
                "every morning open my calendar and read it to me", "open Maps when I get in the car", "explain this", "find me a good restaurant", "compare these two phones", "draft an email to Sam",
                "who won last night", "tell me a joke", "play", "is it going to rain", "fix the bug in my script", "send me a report about my sleep", "",
            )
        ) assertFalse(said, Route.onScreen(said, apps))
    }

    private val phone = listOf("Maps", "YouTube", "Uber", "Amazon Shopping", "Spotify", "X", "Gmail", "Messages", "Epic Haiku", "Calendar", "DoorDash", "Chrome", "Settings", "Balatro", "WhatsApp", "Photos", "Clock", "OpenTable")

    private val onThePhone =
        """
            pull up my last Amazon order and return the blender
            get me directions to Mount Sinai
            put my phone in dark mode
            make the text bigger on this phone
            find the nearest gas station and take me there
            check if my package shipped on Amazon
            cancel my Uber
            order pad thai from DoorDash
            open the camera and take a selfie
            show me my photos from last weekend
            swipe left on this one
            post this photo to X
            unsubscribe me from this newsletter
            go to the next page
            buy more coffee beans on Amazon
            change my wallpaper
            connect to the hospital wifi
            turn my brightness down
            make a reservation at Casa Enrique on OpenTable for two at seven
            find the email from Dana in Gmail and open the attachment
            add eggs and milk to my cart
            play some jazz on Spotify
            win this round of Balatro
            beat this level for me
            press continue
            skip this intro
            look up flights to Boston in Chrome
            log me into this site
            upload my latest photo here
            rate this app five stars
            close all my tabs
            send the last picture I took to Dana on WhatsApp
            accept the cookies and get rid of this popup
            mark all my emails as read
            let's go through my unread messages together
            clear my notifications
            help me check out
            hit like and subscribe
            zoom in on the map
            can you finish this form
            check in for my flight in the Delta app
            reorder my usual from DoorDash
            turn on airplane mode
            turn the volume all the way up
            send Dana my location
            find the closest Citi Bike and unlock one
            put this video on full screen
            set my status to busy on WhatsApp
            go into settings and forget the hotel wifi
            delete the last photo I took
            type out my address here
            pay the ConEd bill
            share this with Sam
            watch the next one
            track my DoorDash order
            apply the coupon at checkout
            get past this menu
            scroll until you see the comments
            leave a five star review
            report this ad
            text my wife I'm running ten minutes late
            play the highlights from last night on YouTube
            call me an Uber to Penn Station
            move this app to my home screen
            add Dana to the invite on this page
            choose the cheapest option
            remove the second item from the cart
            reply to the top comment
            switch to the other account
            find my parking spot in Maps
        """.trimIndent().lines()

    private val atTheDesk =
        """
            what's on my calendar today
            who's playing tonight
            how many people live in Queens
            do I have any meetings after three
            give me a recipe for pad thai
            what does this error mean
            plan a weekend in Boston
            come up with names for a podcast
            write a python script that renames files
            find out when the next train leaves
            look into the best noise cancelling headphones
            make me a widget with my shifts
            summarize my unread emails
            every Friday send me a summary of the week
            wake me when the laundry is done
            what did Dana text me
            read me my latest messages
            help me think through a hard conversation
            proofread this paragraph
            turn this into bullet points
            figure out why my build is failing
            update my dotfiles
            search the web for new CAR-T papers
            teach me about tubular physiology
            how's the weather in Boston this weekend
            create a new note about the meeting
            convert 250 pounds to kilos
            set up a new project folder
            give me a pep talk
            when is my next flight
            run the tests again
            commit my changes
            what song is this
            check the news
            find a good name for my boat
            add a dark theme to my widget
            open a pull request
            translate good morning into Spanish
            tell Claude to refactor the parser
            when I get home turn on the wifi
            what should I cook tonight
            how do I reset my router
            explain hyponatremia like I'm a student
            draft a letter to my landlord
            tell me about the game last night
            make a checklist for the trip
            rewrite my last message to sound nicer
            research daycare options in Long Island City
            find three papers on ICI nephritis and compare them
            who won the election
            write a haiku about coffee
            remind me at five to call the pharmacy
            put together a study plan for my fellows
            analyze this spreadsheet
            clean up my downloads folder
            fix the widget that broke this morning
            install ripgrep
            what time is it in Tokyo
            give me three gift ideas for my brother
            keep an eye on the price of this and tell me when it drops
            every night back up my notes
            list the files in my home directory
            is my package here yet
            read me the news while I drive
            brainstorm titles for my grand rounds
            look over my slides and suggest changes
            why is my battery draining
            schedule a daily summary at eight
            ask Claude what it thinks of this plan
            make the clock widget show seconds
        """.trimIndent().lines()

    @Test fun plentyOfEverydayRequestsGoToTheRightOne() {
        assertEquals(emptyList<String>(), onThePhone.filter { !Route.onScreen(it, phone) })
        assertEquals(emptyList<String>(), atTheDesk.filter { Route.onScreen(it, phone) })
    }

    @Test fun askingForOmaPassesTheRestOn() {
        assertEquals("look into flights to Boston", Route.toOma("ask Oma to look into flights to Boston"))
        assertEquals("write it up", Route.toOma("Can you let Oma write it up."))
        assertEquals("", Route.toOma("Switch to Oma."))
        assertEquals(Route.CARRY_ON, Route.toOma("hand it over to Omar"))
        assertEquals("do it", Route.toOma("okay, ask Oma to do it"))
        for (said in listOf("tell Omar I'm late", "Oma, open Maps", "open Maps", "tell my grandma hi")) assertNull(said, Route.toOma(said))
    }

    @Test fun heySkydiveIsCalledLikeItsHeard() {
        for (said in listOf("Hey Skydive.", "High skydive.", "Hey Sky Dyes.", "Hi Skydy.", "Skydive.", "Hey Skydive, open my messages.", "Hey guy die.", "Pay Sky Dive.", "Please skydive.")) assertTrue(said, SpokenStop.callsLive(said))
        for (said in listOf("The sky is blue", "Hey, how are you?", "we went skydiving", "Hey Oma", "Hey guys", "I skydive on weekends", "skydive looks fun")) assertFalse(said, SpokenStop.callsLive(said))
        assertEquals("open my messages.", SpokenStop.withoutLiveCall("Hey Skydive, open my messages."))
    }

    @Test fun typedTasksForThePhoneGoLiveAndWorkForTheAgentStays() {
        val apps = listOf("Uber Eats", "Spotify", "Gmail", "Settings")
        for (text in listOf("order my usual from Uber Eats", "play lofi on Spotify", "turn on dark mode", "text Adam I'm running late", "open https://x.com and like the first post")) assertTrue(text, Route.typed(text, apps))
        for (text in listOf("delete the old logs in /tmp", "update my dotfiles", "fix the bug in Main.kt", "run pacman -Syu", "close the server", "what's on my calendar", "add a test for the parser.py file", "write a poem")) assertFalse(text, Route.typed(text, apps))
    }

    @Test fun theQuickModelIsAskedFirstUnlessItsWorkForTheAgent() {
        for (
            said in listOf(
                "when is my check out", "what time does my flight leave", "doomscroll for me", "doomscroll X for me", "who won last night", "what's this post about", "is it going to rain",
                "read me the replies", "let me know when the Uber is here", "tell me a joke", "open Maps and find the closest pharmacy", "surprise me with something on YouTube",
            )
        ) assertTrue(said, Route.quickFirst(said, apps))
        for (
            said in listOf(
                "research the best espresso grinders", "make a widget for my shifts", "remind me to call Dana", "every morning open my calendar and read it to me", "fix the bug in my script",
                "summarize the project folder", "draft an email to Sam", "hey", "",
            )
        ) assertFalse(said, Route.quickFirst(said, apps))
    }

    @Test fun aQuestionOnTheSideNeedsNothingFromOma() {
        for (said in listOf("when is my check out", "what's the weather tomorrow", "who won last night", "how much is a taxi to JFK")) assertTrue(said, Route.asksAside(said))
        for (said in listOf("what does that mean", "how long will it take", "how is the script coming along", "open Maps", "ask Oma what time it is", "no, I meant Sam", "add a chart too")) assertFalse(said, Route.asksAside(said))
    }
}
