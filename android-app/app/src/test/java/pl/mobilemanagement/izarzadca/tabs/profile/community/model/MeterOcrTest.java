package pl.mobilemanagement.izarzadca.tabs.profile.community.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * Digital meter OCR candidate picking: the display value must win over
 * serial numbers, dates and labels, for water / electricity / gas alike.
 */
public class MeterOcrTest {

    @Test
    public void waterDisplayWithLeadingZeros() {
        assertEquals("1260", MeterOcr.bestCandidate("001260 m3", 1248, 12));
    }

    @Test
    public void electricityDecimalDisplay() {
        assertEquals("2015.5", MeterOcr.bestCandidate("002015.5 kWh", 1842, 180));
    }

    @Test
    public void gasCommaDecimalDisplay() {
        assertEquals("340.4", MeterOcr.bestCandidate("00340,4", 312, 28));
    }

    @Test
    public void thousandsGroupIsNotDecimal() {
        assertEquals("1260", MeterOcr.bestCandidate("1.260", 1248, 12));
    }

    @Test
    public void spacedDisplayDigits() {
        assertEquals("1260", MeterOcr.bestCandidate("1 2 6 0", 1248, 12));
    }

    @Test
    public void serialNumberAndDateAreRejected() {
        String text = "Serial No. 12345678901\n02.12.2026\n001260";
        assertEquals("1260", MeterOcr.bestCandidate(text, 1248, 12));
    }

    @Test
    public void valueBelowPreviousLosesToPlausibleReading() {
        assertEquals("1260", MeterOcr.bestCandidate("1240\n1260", 1248, 12));
    }

    @Test
    public void noReadingInText() {
        assertNull(MeterOcr.bestCandidate("WATER METER", 1248, 12));
        assertNull(MeterOcr.bestCandidate("", 1248, 12));
        assertNull(MeterOcr.bestCandidate(null, 1248, 12));
    }

    @Test
    public void firstReadingWithoutPrevious() {
        assertEquals("312", MeterOcr.bestCandidate("00312 m³", 0, 28));
    }
}
