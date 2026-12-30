package com.niconex.filevibes

import com.niconex.filevibes.data.diskFolder
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.fs.under
import com.niconex.filevibes.fs.parseDav
import com.niconex.filevibes.ops.NaturalOrder
import com.niconex.filevibes.ops.Sort
import com.niconex.filevibes.ops.SortBy
import com.niconex.filevibes.ops.batchNames
import com.niconex.filevibes.ops.freeName
import com.niconex.filevibes.ops.safeParts
import com.niconex.filevibes.ops.sortedWith
import com.niconex.filevibes.ops.validName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    @Test fun foldersAskedForByOtherApps() {
        assertEquals(Loc("primary", "/"), diskFolder("primary"))
        assertEquals(Loc("primary", "/"), diskFolder("primary:"))
        assertEquals(Loc("12AB-34CD", "/Music/Live"), diskFolder("12AB-34CD:Music/Live"))
        assertNull(diskFolder("primary:../../data"))
    }

    @Test fun numbersSortByValue() = assertEquals(
        listOf("a1", "A2", "a10", "a99999999999999999999", "b"),
        listOf("b", "a10", "a99999999999999999999", "A2", "a1").sortedWith(NaturalOrder),
    )

    @Test fun foldersStayFirst() {
        val list = listOf(Entry(Loc("m", "/z"), true), Entry(Loc("m", "/a"), false, 1), Entry(Loc("m", "/b"), false, 9))
        assertEquals(listOf("z", "b", "a"), list.sortedWith(Sort(SortBy.Size, descending = true)).map { it.name })
    }

    @Test fun takenNamesGetANumberBeforeTheExtension() {
        assertEquals("a (3).tar.gz", freeName("a.tar.gz", false) { it in setOf("a.tar.gz", "a (2).tar.gz") })
        assertEquals("v1.2 (2)", freeName("v1.2", true) { it == "v1.2" })
        assertEquals(".env (2)", freeName(".env", false) { it == ".env" })
    }

    @Test fun batch() = assertEquals(
        listOf("Trip 01.jpg", "Trip 10.png"),
        batchNames("Trip", List(10) { Entry(Loc("m", if (it == 9) "/x.png" else "/$it.jpg"), false) }).let { listOf(it.first(), it.last()) },
    )

    @Test fun names() {
        assertTrue(validName("è una prova.txt"))
        listOf("", " ", "..", "a/b", "a:b", "x".repeat(256)).forEach { assertFalse(it, validName(it)) }
    }

    @Test fun archivePathsStayInside() {
        assertNull(safeParts("../../etc/passwd"))
        assertNull(safeParts("a\\..\\..\\b"))
        assertEquals(listOf("etc", "passwd"), safeParts("/etc/./passwd"))
    }

    @Test fun paths() {
        assertEquals(Loc("m", "/"), Loc("m", "/a").parent)
        assertTrue(Loc("m", "/a/b") in Loc("m", "/a"))
        assertFalse(Loc("m", "/ab") in Loc("m", "/a"))
        assertEquals("/", under("", "/"))
        assertEquals("/base/x", under("/base/", "/x"))
    }

    @Test fun davAnswer() {
        val xml = """<?xml version="1.0"?><D:multistatus xmlns:D="DAV:"><D:response><D:href>http://h:80/dav/a%20+b/</D:href><D:propstat><D:prop>
            <D:resourcetype><D:collection/></D:resourcetype><D:getlastmodified>Thu, 01 Jan 1970 00:00:10 GMT</D:getlastmodified></D:prop></D:propstat></D:response></D:multistatus>"""
        val e = parseDav(xml.byteInputStream()).single()
        assertEquals("/dav/a +b", e.path)
        assertTrue(e.isDir)
        assertEquals(10_000, e.modified)
    }
}
