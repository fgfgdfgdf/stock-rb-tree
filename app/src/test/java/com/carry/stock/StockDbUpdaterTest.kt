package com.carry.stock

import com.carry.stock.data.RepoRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StockDbUpdaterTest {
    @Test
    fun parsesGithubRepoUrls() {
        assertEquals(RepoRef("fgfgdfgdf", "db-gen-stock", null), RepoRef.parse("https://github.com/fgfgdfgdf/db-gen-stock"))
        assertEquals(RepoRef("fgfgdfgdf", "db-gen-stock", null), RepoRef.parse("https://github.com/fgfgdfgdf/db-gen-stock/"))
        assertEquals(RepoRef("fgfgdfgdf", "db-gen-stock", null), RepoRef.parse("https://github.com/fgfgdfgdf/db-gen-stock.git"))
        assertEquals(RepoRef("fgfgdfgdf", "db-gen-stock", "dev"), RepoRef.parse("https://github.com/fgfgdfgdf/db-gen-stock/tree/dev"))
        assertEquals(RepoRef("a", "my.repo", null), RepoRef.parse("  https://github.com/a/my.repo  "))
    }

    @Test
    fun rejectsNonGithubUrls() {
        assertNull(RepoRef.parse(""))
        assertNull(RepoRef.parse("https://gitlab.com/a/b"))
        assertNull(RepoRef.parse("https://github.com/onlyowner"))
        assertNull(RepoRef.parse("not a url"))
        assertNull(RepoRef.parse("https://github.com/a/b/c"))
    }
}
