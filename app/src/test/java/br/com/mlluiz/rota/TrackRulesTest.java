package br.com.mlluiz.rota;
import org.junit.Test;
import static org.junit.Assert.*;
public class TrackRulesTest {
 @Test public void rejectsInvalidCoordinates(){assertFalse(TrackRules.validCoordinate(91,0));assertFalse(TrackRules.validCoordinate(0,Double.NaN));assertTrue(TrackRules.validCoordinate(-23.66,-46.46));}
 @Test public void rejectsOldAndImpreciseFixes(){assertFalse(TrackRules.fresh(120001,60000,5));assertFalse(TrackRules.fresh(100000,99000,90));assertFalse(TrackRules.fresh(100000,100001,5));assertTrue(TrackRules.fresh(100000,99000,20));}
 @Test public void skipsNoiseButKeepsPeriodicStationaryPoints(){assertFalse(TrackRules.accept(2,5000));assertTrue(TrackRules.accept(0,30000));assertTrue(TrackRules.accept(10,5000));}
 @Test public void rejectsTeleportAndDuplicateTime(){assertFalse(TrackRules.accept(1000,5000));assertFalse(TrackRules.accept(10,0));}
}
