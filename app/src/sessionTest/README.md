# Session tests

Skydive's live session against a fake Gemini on this machine: dropped, silent and refusing connections, a failing
microphone, quick stops and starts, and random trouble. They need Robolectric, so the normal test run leaves them out:

    ./gradlew :app:testFossDebugUnitTest -PsessionTests --tests '*SkydiveSession*'

Without network access for Robolectric, give the folder that holds its android-all-instrumented jar for SDK 34:
`-PsessionTests=/path/to/jars`.
