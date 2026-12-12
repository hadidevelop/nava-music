package com.navamusic.app.art

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// "Wrong cover" shows only for a phone song whose cover came from an online
// lookup, never for an Aviko Beat catalog song.
class CoverReportRuleTest {
    @Test fun catalogSongsNeverOfferIt() {
        for (o in CoverReport.Origin.values()) assertFalse(CoverReport.canReport(true, o))
        assertFalse(CoverReport.canReport(true, null))
    }

    @Test fun phoneSongsOnlyForOnlineCovers() {
        assertTrue(CoverReport.canReport(false, CoverReport.Origin.ONLINE))
        assertFalse(CoverReport.canReport(false, CoverReport.Origin.EMBEDDED))
        assertFalse(CoverReport.canReport(false, CoverReport.Origin.MANUAL))
        assertFalse(CoverReport.canReport(false, CoverReport.Origin.NONE))
        // Not known yet (still read from disk): hidden.
        assertFalse(CoverReport.canReport(false, null))
    }
}
