package com.gathin.tvhome;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PowerOnIntroTest {
    @Test
    public void theBootIntroHoldsBeforeItStartsToFade() {
        assertTrue(PowerOnIntro.HOLD_AT_MS > 2_600L);   // the greeting is written by then
        assertTrue(PowerOnIntro.HOLD_AT_MS < PowerOnIntro.LENGTH_MS);
        assertTrue(PowerOnIntro.HOLD_MAX_MS > PowerOnIntro.LENGTH_MS);
    }
}