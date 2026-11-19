package br.com.mlluiz.rota;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class MainActivityTest {
 @Test public void startsWithoutLocationPermissionOrStoredClients(){
  try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
   assertNotNull(c.get().findViewById(android.R.id.content));
   assertFalse(TrackingService.running);
  }
 }
 @Test @Config(qualifiers="land") public void startsInLandscapeWithoutCrash(){
  try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
   assertNotNull(c.get().findViewById(android.R.id.content));
   assertTrue(c.get().getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE);
  }
 }
}
