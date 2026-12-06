package br.com.mlluiz.rota;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.robolectric.Shadows.shadowOf;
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
 @Test public void todaySavesDeliveryAndMovesPastClosedCustomer(){
  try(Store store=new Store(RuntimeEnvironment.getApplication())){
   long trip=store.createTrip("Confeitaria");
   long first=store.insert("clients",Store.values("name","Padaria Um","note","","lat",-23.6,"lon",-46.4));
   long second=store.insert("clients",Store.values("name","Padaria Dois","note","","lat",-23.61,"lon",-46.4));
   store.setContainers(trip,java.util.List.of(Containers.CAIXA,Containers.TELA25));
   store.addStop(trip,first);
   store.addStop(trip,second);
   try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
    View screen=controller.get().getWindow().getDecorView();
    findText(screen,"Atender").performClick();
    AlertDialog stop=ShadowAlertDialog.getLatestAlertDialog();
    View form=stop.getWindow().getDecorView();
    findText(form,"Faltou item").performClick();
    ((EditText)findText(form,"Produto e quantidade")).setText("2 broas");
    findText(form,"Sim").performClick();
    stop.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    assertEquals("partial",store.stop(trip,first).optString("status"));
    assertEquals("2 broas",store.stop(trip,first).optString("missing_items"));
    assertEquals(1,store.stop(trip,first).optInt("night_trays"));
    findText(screen,"Desfazer").performClick();
    assertEquals("pending",store.stop(trip,first).optString("status"));
    findText(screen,"Atender").performClick();
    stop=ShadowAlertDialog.getLatestAlertDialog();
    form=stop.getWindow().getDecorView();
    findText(form,"Não informado").performClick();
    AlertDialog payment=ShadowAlertDialog.getLatestAlertDialog();
    shadowOf(payment).clickOnItem(0);
    findText(form,"Recebi em dinheiro").performClick();
    ((EditText)findText(form,"Valor recebido (R$)")).setText("28,50");
    stop.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    assertEquals(2850,store.stop(trip,first).optLong("cash_cents"));
    assertNotNull(findText(screen,"Desfazer"));
    assertNotNull(findText(screen,"Padaria Dois"));
    findText(screen,"Atender").performClick();
    findText(ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView(),"Não consegui entregar").performClick();
    shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0);
    assertEquals("closed",store.stop(trip,second).optString("status"));
    assertNotNull(findText(screen,"Todas as paradas foram registradas"));
    findText(screen,"Finalizar rota").performClick();
    AlertDialog closing=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(shadowOf(closing).getMessage().toString().contains("28,50"));
    assertTrue(shadowOf(closing).getMessage().toString().contains("Padaria Dois"));
    closing.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    org.robolectric.shadows.ShadowLooper.idleMainLooper();
    assertEquals("done",store.trip(trip).optString("state"));
   }
  }
 }
 @Test public void gpsUpdatesNextCustomerAndPendingOrder(){
  try(Store store=new Store(RuntimeEnvironment.getApplication())){
   long trip=store.createTrip("Teste de proximidade");
   long west=store.insert("clients",Store.values("name","Oeste","note","","lat",-23.6,"lon",-46.50));
   long east=store.insert("clients",Store.values("name","Leste","note","","lat",-23.6,"lon",-46.30));
   long middle=store.insert("clients",Store.values("name","Centro","note","","lat",-23.6,"lon",-46.40));
   for(long id:new long[]{west,east,middle})store.addStop(trip,id);
   try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
    MainActivity activity=controller.get();
    android.location.Location gps=new android.location.Location("gps");
    gps.setLatitude(-23.6);gps.setLongitude(-46.31);gps.setAccuracy(5);
    gps.setElapsedRealtimeNanos(android.os.SystemClock.elapsedRealtimeNanos());
    activity.onLocationChanged(gps);
    assertEquals(east,store.stops(trip).get(0).optLong("client"));
    assertEquals(middle,store.stops(trip).get(1).optLong("client"));
    assertNotNull(findText(activity.getWindow().getDecorView(),"Leste"));
    android.location.Location moved=new android.location.Location(gps);
    moved.setLongitude(-46.49);
    activity.onLocationChanged(moved);
    assertEquals(west,store.stops(trip).get(0).optLong("client"));
    assertNotNull(findText(activity.getWindow().getDecorView(),"Oeste"));
   }
  }
 }
 private static View findText(View view,String label){
  if(view instanceof TextView text&&(label.contentEquals(text.getText())||label.equals(text.getHint())))return view;
  if(view instanceof ViewGroup group){
   for(int i=0;i<group.getChildCount();i++){
    View found=findText(group.getChildAt(i),label);
    if(found!=null)return found;
   }
  }
  return null;
 }
}
