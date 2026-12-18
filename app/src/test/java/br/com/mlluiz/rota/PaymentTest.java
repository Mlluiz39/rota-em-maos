package br.com.mlluiz.rota;
import android.content.Context;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.json.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class PaymentTest {
 private Store db;private Context context;private long trip,client,id;
 @Before public void before(){
  context=RuntimeEnvironment.getApplication();context.deleteDatabase("routes.db");db=new Store(context);
  client=db.insert("clients",Store.values("name","Cliente","note","Portão azul","lat",-23.6,"lon",-46.4));
  trip=db.createTrip("Hoje");db.addStop(trip,client);id=db.stops(trip).get(0).optLong("id");
 }
 @After public void after(){db.close();context.deleteDatabase("routes.db");}
 private JSONObject stop(){return db.stops(trip).get(0);}
 @Test public void paymentAndNoteSurviveBackupAndRemainSeparateFromDelivery() throws Exception {
  db.saveStopDetails(id,"  Recebido na portaria  ","PIX",true);long paidAt=stop().optLong("paid_at");
  assertEquals(0,paidAt);assertEquals(0,stop().optLong("delivered"));assertEquals("Recebido na portaria",stop().optString("delivery_note"));
  db.saveStopDetails(id,"Portaria B","PIX",true);assertEquals(paidAt,stop().optLong("paid_at"));
  String backup=db.backup();db.saveStopDetails(id,"","",false);db.restore(backup);
  assertEquals("PIX",stop().optString("payment_method"));assertEquals("Portaria B",stop().optString("delivery_note"));assertEquals(paidAt,stop().optLong("paid_at"));
 }
 @Test public void boletoStaysPendingUntilExplicitConfirmationEvenAfterFinalization(){
  db.saveStopDetails(id,"Vence amanhã","Boleto",false);assertEquals(0,stop().optLong("paid_at"));
  db.exec("UPDATE trips SET state='done' WHERE id=?",trip);db.saveStopDetails(id,"Confirmado","Boleto",true);assertTrue(stop().optLong("paid_at")>0);
  db.saveStopDetails(id,"Correção: em aberto","Boleto",false);assertEquals(0,stop().optLong("paid_at"));
 }
 @Test public void rejectsPaidWithoutMethod(){
  try{db.saveStopDetails(id,"","",true);fail();}catch(IllegalArgumentException expected){}assertEquals(0,stop().optLong("paid_at"));
 }
 @Test public void unpaidClearsReceiptAndSurvivesBackup() throws Exception {
  db.saveStopDetails(id,"","Dinheiro",true);
  db.exec("UPDATE stops SET cash_cents=1500 WHERE id=?",id);
  db.saveStopDetails(id,"","Não pagou",false);
  db.restore(db.backup());
  assertEquals("Não pagou",stop().optString("payment_method"));
  assertEquals(0,stop().optLong("paid_at"));
  assertEquals(0,stop().optLong("cash_cents"));
 }
 @Test public void oldBackupImportsWithPendingPayment() throws Exception {
  JSONObject backup=new JSONObject(db.backup()).put("version",1);JSONObject s=backup.getJSONArray("stops").getJSONObject(0);
  s.remove("delivery_note");s.remove("payment_method");s.remove("paid_at");db.restore(backup.toString());
  assertEquals("",stop().optString("delivery_note"));assertEquals("",stop().optString("payment_method"));assertEquals(0,stop().optLong("paid_at"));
 }
 @Test public void reuseDoesNotCopyPaymentOrVisitNote(){
  db.saveStopDetails(id,"Pago ontem","Dinheiro",true);db.exec("UPDATE trips SET state='done' WHERE id=?",trip);
  trip=db.createTrip("Amanhã");db.addStop(trip,client);
  assertEquals("",stop().optString("delivery_note"));assertEquals("",stop().optString("payment_method"));assertEquals(0,stop().optLong("paid_at"));
 }
 @Test public void invalidBackupPaymentLeavesExistingDataUntouched() throws Exception {
  db.saveStopDetails(id,"Original","Dinheiro",true);JSONObject b=new JSONObject(db.backup());b.getJSONArray("stops").getJSONObject(0).put("payment_method","Inválido");
  try{db.restore(b.toString());fail();}catch(JSONException expected){}assertEquals("Dinheiro",stop().optString("payment_method"));assertEquals("Original",stop().optString("delivery_note"));
 }
 @Test public void migratesVersionOneWithoutLosingStoredStops(){
  db.close();context.deleteDatabase("routes.db");android.database.sqlite.SQLiteDatabase old=context.openOrCreateDatabase("routes.db",0,null);
  old.execSQL("CREATE TABLE clients(id INTEGER PRIMARY KEY,name TEXT,note TEXT,lat REAL,lon REAL)");
  old.execSQL("CREATE TABLE trips(id INTEGER PRIMARY KEY,name TEXT,state TEXT,started INTEGER,ended INTEGER)");
  old.execSQL("CREATE TABLE stops(id INTEGER PRIMARY KEY,trip INTEGER,client INTEGER,position INTEGER,delivered INTEGER)");
  old.execSQL("INSERT INTO clients VALUES(1,'Original','Portão',-23.6,-46.4)");old.execSQL("INSERT INTO trips VALUES(1,'Original','done',100,200)");old.execSQL("INSERT INTO stops VALUES(1,1,1,1,150)");old.setVersion(1);old.close();
  db=new Store(context);JSONObject s=db.stops(1).get(0);assertEquals("Original",s.optString("name"));assertEquals(150,s.optLong("delivered"));assertEquals("",s.optString("payment_method"));assertEquals(0,s.optLong("paid_at"));assertEquals(14,db.getReadableDatabase().getVersion());assertEquals("",s.optString("returned_items","missing"));assertEquals("",db.activeClients().get(0).optString("directory_id","missing"));assertEquals(0,s.optLong("stopped_at"));assertEquals(0,s.optLong("invoice"));assertEquals("pending",s.optString("status"));
 }
}
