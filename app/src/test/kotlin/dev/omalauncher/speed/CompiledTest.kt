package dev.omalauncher.speed

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class CompiledTest {
    private val app = "dev.omalauncher.plus"
    private val home = "/data/app/~~oPv-N2mDe==/$app-KkY2nR25==/"

    private fun map(
        access: String,
        file: String,
    ) = "7e2d16200000-7e2d16988000 $access 001e4000 fe:25 1234                       $file"

    @Test fun codeAndroidCompiledIsMappedToRun() {
        assertTrue(OatFile.runs(sequenceOf(map("r--s", "${home}base.apk"), map("r--p", "${home}oat/arm64/base.odex"), map("r-xp", "${home}oat/arm64/base.odex")), app))
        assertTrue("compiled by a command", OatFile.runs(sequenceOf(map("r-xp", "/data/dalvik-cache/arm64/data@app@~~x==@$app-y==@base.apk@classes.dex")), app))
    }

    @Test fun nothingOfItsOwnToRunMeansNotCompiled() {
        val maps =
            sequenceOf(
                map("r--p", "${home}oat/arm64/base.odex"),
                map("r-xp", "${home}lib/arm64/libonnxruntime.so"),
                map("r-xp", "/data/app/~~z==/dev.omalauncher-q==/oat/arm64/base.odex"),
                map("r-xp", "/apex/com.android.art/javalib/arm64/boot.oat"),
                "7e2d16200000-7e2d16988000 r-xp 00000000 00:00 0",
            )
        assertFalse(OatFile.runs(maps, app))
    }

    @Test fun theFileSaysHowItWasCompiled() {
        val head = byteArrayOf(127) + "ELF".toByteArray() + ByteArray(4_000) + "oat\n2450\u0000apex-versions\u00001/2\u0000compiler-filter\u0000speed-profile\u0000concurrent-copying\u0000true\u0000".toByteArray()
        assertEquals("speed-profile", OatFile.filter(head))
        assertNull(OatFile.filter(ByteArray(100)))
        assertNull("cut off", OatFile.filter("compiler-filter\u0000speed-pro".toByteArray()))
    }

    @Test fun itsFileIsFoundWithoutListingTheFolder() {
        assertEquals(listOf("arm64", "arm"), OatFile.folders(listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals(listOf("x86_64"), OatFile.folders(listOf("x86_64")))
    }

    @Test fun whatIsCompiledCountsFromTheNextStart() {
        assertEquals(Compiled.Running, Compiled.of(runs = true, filter = "verify"))
        assertEquals(Compiled.NextStart, Compiled.of(runs = false, filter = "speed-profile"))
        assertEquals(Compiled.NextStart, Compiled.of(runs = false, filter = "speed"))
        assertEquals(Compiled.Not, Compiled.of(runs = false, filter = "verify"))
        assertEquals(Compiled.Not, Compiled.of(runs = false, filter = null))
    }

    @Test fun theProfileGoesAlongAsAndroidWantsIt() {
        val profile = "pro\u0000015 and the rest".toByteArray()
        ZipInputStream(dexMetadata(profile).inputStream()).use { zip ->
            val entry = zip.nextEntry
            assertEquals("primary.prof", entry.name)
            assertEquals(ZipEntry.STORED, entry.method)
            assertArrayEquals(profile, zip.readBytes())
            assertNull(zip.nextEntry)
        }
    }

    @Test fun onlyAProfileIsTakenForOne() {
        assertTrue(isProfile("pro\u0000015\u0000...".toByteArray()))
        assertFalse(isProfile(ByteArray(0)))
        assertFalse(isProfile("PK34".toByteArray()))
    }

    @Test fun aNewVersionIsCompiledOnceByItself() {
        assertTrue(compilesByItself(wanted = true, Compiled.Not, version = 40, tried = 39))
        assertFalse("tried already", compilesByItself(wanted = true, Compiled.Not, version = 40, tried = 40))
        assertFalse(compilesByItself(wanted = false, Compiled.Not, version = 40, tried = 39))
        assertFalse(compilesByItself(wanted = true, Compiled.Running, version = 40, tried = 39))
        assertTrue("the helper compiled it, so only the restart is left", compilesByItself(wanted = true, Compiled.NextStart, version = 40, tried = 39))
    }
}
