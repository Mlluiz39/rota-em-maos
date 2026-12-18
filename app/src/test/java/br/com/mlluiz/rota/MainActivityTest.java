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
 @Test public void backReturnsToMapAndOnlyExitButtonFinishes(){
  try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
   MainActivity activity=controller.get();
   View screen=activity.getWindow().getDecorView();
   findText(screen,"Mais").performClick();
   assertNotNull(findText(screen,"Sair do aplicativo"));
   activity.onBackPressed();
   assertNotNull(findText(screen,"Cheguei"));
   activity.onBackPressed();
   assertFalse(activity.isFinishing());
   findText(screen,"Mais").performClick();
   findText(screen,"Sair do aplicativo").performClick();
   assertTrue(activity.isFinishing());
  }
 }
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
    assertNotNull(findText(screen,"Cheguei"));
    findText(screen,"Entregas").performClick();
    findText(screen,"Carga do dia").performClick();
    findType(screen,EditText.class).setText("8");
    findText(screen,"Salvar carga de todos os clientes").performClick();
    assertNotNull(findText(screen,"Caixas da fábrica: 8"));
    findText(screen,"Atender").performClick();
    AlertDialog stop=ShadowAlertDialog.getLatestAlertDialog();
    View form=stop.getWindow().getDecorView();
    assertEquals("8",findType(form,EditText.class).getText().toString());
    findText(form,"Faltou item").performClick();
    AlertDialog picker=ShadowAlertDialog.getLatestAlertDialog();
    android.widget.ListView products=findType(picker.getWindow().getDecorView(),android.widget.ListView.class);
    assertEquals(230,products.getCount());
    products.performItemClick(products,0,0);
    AlertDialog qty=ShadowAlertDialog.getLatestAlertDialog();
    findType(qty.getWindow().getDecorView(),EditText.class).setText("2");
    qty.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    findText(form,"Devolução").performClick();
    picker=ShadowAlertDialog.getLatestAlertDialog();
    products=findType(picker.getWindow().getDecorView(),android.widget.ListView.class);
    products.performItemClick(products,0,0);
    qty=ShadowAlertDialog.getLatestAlertDialog();
    findType(qty.getWindow().getDecorView(),EditText.class).setText("3");
    qty.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    assertNull(findText(form,"Telas de 25 pães deixadas"));
    assertNull(findText(form,"Recolheu as telas da noite?"));
    stop.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    assertTrue(store.stop(trip,first).optLong("visit_start")>0);
    assertTrue(store.stop(trip,first).optLong("visit_end")>=store.stop(trip,first).optLong("visit_start"));
    assertEquals("partial",store.stop(trip,first).optString("status"));
    assertEquals(0xffffe2aa,findText(screen,"Corrigir").getBackgroundTintList().getDefaultColor());
    assertTrue(store.stop(trip,first).optString("returned_items").startsWith("3 UN × "));
    assertTrue(store.stop(trip,first).optString("missing_items").startsWith("2 UN × "));
    assertEquals(-1,store.stop(trip,first).optInt("night_trays"));
    store.exec("UPDATE clients SET night_pickup=1 WHERE id=?",first);
    findText(screen,"Desfazer").performClick();
    assertEquals("pending",store.stop(trip,first).optString("status"));
    findText(screen,"Retomar visita").performClick();
    stop=ShadowAlertDialog.getLatestAlertDialog();
    form=stop.getWindow().getDecorView();
    assertNotNull(findText(form,"Recolheu as telas da noite?"));
    findText(form,"Sim").performClick();
    findText(form,"Não pagou").performClick();
    AlertDialog payment=ShadowAlertDialog.getLatestAlertDialog();
    shadowOf(payment).clickOnItem(0);
    findText(form,"Recebi em dinheiro").performClick();
    ((EditText)findText(form,"Valor recebido (R$)")).setText("28,50");
    stop.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    assertEquals(2850,store.stop(trip,first).optLong("cash_cents"));
    assertEquals(1,store.stop(trip,first).optInt("night_trays"));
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
 @Test public void arrivedOnMapTimesTheNamedVisitAndSavesNote() throws Exception {
  try(Store store=new Store(RuntimeEnvironment.getApplication())){
   long trip=store.createTrip("Teste de visita");
   long id=store.insert("clients",Store.values("name","Cliente da chegada","note","","lat",-23.60,"lon",-46.40));
   store.addStop(trip,id);
   try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
    MainActivity activity=controller.get();
    android.location.Location location=new android.location.Location("gps");
    location.setLatitude(-23.60);location.setLongitude(-46.40);location.setAccuracy(5);
    location.setElapsedRealtimeNanos(android.os.SystemClock.elapsedRealtimeNanos());
    activity.onLocationChanged(location);
    findText(activity.getWindow().getDecorView(),"Cheguei").performClick();
    AlertDialog visit=ShadowAlertDialog.getLatestAlertDialog();
    assertEquals("Chegou em Cliente da chegada",shadowOf(visit).getTitle().toString());
    long started=store.stop(trip,id).getLong("visit_start");
    assertTrue(started>0);
    store.exec("UPDATE stops SET visit_start=? WHERE trip=? AND client=?",started-90000,trip,id);
    ((EditText)findText(visit.getWindow().getDecorView(),"Anotações da visita")).setText("Entrega na portaria");
    visit.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    var saved=store.stop(trip,id);
    assertEquals("Entrega na portaria",saved.getString("delivery_note"));
    assertTrue(saved.getLong("visit_end")-saved.getLong("visit_start")>=90000);
    assertNull(store.openVisit(trip));
    store.restore(store.backup());
    assertEquals(saved.getLong("visit_end"),store.stop(trip,id).getLong("visit_end"));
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
    findText(activity.getWindow().getDecorView(),"Entregas").performClick();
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
 private static <T extends View>T findType(View view,Class<T> type){
  if(type.isInstance(view))return type.cast(view);
  if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
   T found=findType(group.getChildAt(i),type);if(found!=null)return found;
  }
  return null;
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
