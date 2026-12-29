package pl.mobilemanagement.izarzadca.tabs.profile.promote;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PromotionRadiusParserTest {
    @Test
    public void preservesTenThousandKilometreRadius() {
        assertEquals(10000.0, PromoteServiceActivity.parsePromotionRadiusKm("10000 km"), 0.001);
    }

    @Test
    public void parsesLocalizedThousandsSeparators() {
        assertEquals(10000.0, PromoteServiceActivity.parsePromotionRadiusKm("10 000 km"), 0.001);
        assertEquals(10000.0, PromoteServiceActivity.parsePromotionRadiusKm("10,000 km"), 0.001);
        assertEquals(10000.0, PromoteServiceActivity.parsePromotionRadiusKm("10.000 km"), 0.001);
    }

    @Test
    public void preservesDecimalComma() {
        assertEquals(10.5, PromoteServiceActivity.parsePromotionRadiusKm("10,5 km"), 0.001);
    }

    @Test
    public void enforcesTheServerMinimumRadius() {
        assertEquals(1.0, PromoteServiceActivity.parsePromotionRadiusKm("0.5 km"), 0.001);
    }

    @Test
    public void acceptsTheServerMaximumRadius() {
        assertEquals(20015.1, PromoteServiceActivity.parsePromotionRadiusKm("20015.1 km"), 0.001);
    }

    @Test
    public void usesSafeDefaultForMissingOrInvalidArea() {
        assertEquals(10.0, PromoteServiceActivity.parsePromotionRadiusKm(null), 0.001);
        assertEquals(10.0, PromoteServiceActivity.parsePromotionRadiusKm("not set"), 0.001);
    }
}