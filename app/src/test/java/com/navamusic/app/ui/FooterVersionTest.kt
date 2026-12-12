package com.navamusic.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FooterVersionTest {
    @Test fun persianDigitsKeepTheDots() {
        assertEquals("۱.۵.۱", footerVersion("1.5.1", persian = true))
        assertEquals("۱.۱۰.۰", footerVersion("1.10.0", persian = true))
    }

    @Test fun otherLanguagesKeepLatinDigits() {
        assertEquals("1.5.1", footerVersion("1.5.1", persian = false))
    }
}
