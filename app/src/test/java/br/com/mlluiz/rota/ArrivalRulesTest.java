package br.com.mlluiz.rota;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArrivalRulesTest {
    @Test public void rejectsPoorAccuracy() {
        assertTrue(ArrivalRules.usableFix(0));
        assertTrue(ArrivalRules.usableFix(40));
        assertFalse(ArrivalRules.usableFix(40.1f));
        assertFalse(ArrivalRules.usableFix(-1));
    }

    @Test public void radiusIsFiftyMeters() {
        assertTrue(ArrivalRules.withinRadius(0));
        assertTrue(ArrivalRules.withinRadius(50));
        assertFalse(ArrivalRules.withinRadius(50.1));
    }

    @Test public void requiresFiveSecondsStopped() {
        assertFalse(ArrivalRules.dwelled(4_999));
        assertTrue(ArrivalRules.dwelled(5_000));
    }

    @Test public void usesSpeedOrDisplacement() {
        assertTrue(ArrivalRules.slowEnough(1.4f, true, 100, 5000));
        assertFalse(ArrivalRules.slowEnough(1.6f, true, 0, 5000));
        assertTrue(ArrivalRules.slowEnough(0, false, 5, 5000));
        assertFalse(ArrivalRules.slowEnough(0, false, 20, 5000));
        assertTrue(ArrivalRules.slowEnough(0, false, 0, 0));
    }

    @Test public void driftResetsTheDwell() {
        assertFalse(ArrivalRules.drifted(12));
        assertTrue(ArrivalRules.drifted(12.1));
    }

    @Test public void cooldownIsTenMinutes() {
        long now = 1_000_000;
        assertTrue(ArrivalRules.cooledDown(now, 0));
        assertFalse(ArrivalRules.cooledDown(now, now - 60_000));
        assertTrue(ArrivalRules.cooledDown(now, now - ArrivalRules.COOLDOWN_MS));
    }
}
