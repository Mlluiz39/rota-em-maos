package br.com.mlluiz.rota;
import android.content.Context;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.json.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class StoreTest {
 private Store db;private Context context;
 @Before public void before(){context=RuntimeEnvironment.getApplication();context.deleteDatabase("routes.db");db=new Store(context);}
 @After public void after(){db.close();context.deleteDatabase("routes.db");}
 private long containerTotal(long trip,String container,String column) throws Exception {
  for(JSONObject m:db.tripTotals(trip))if(m.optString("container").equals(container))return m.optLong(column);
  return 0;
 }
 @Test public void directoryUpdatesKeepSelectedStopsAndLocalClients() throws Exception {
  long local=client("Cliente local");
  JSONObject remote=new JSONObject().put("id","0123456789abcdef0123456789abcdef").put("name","Padaria").put("address","Rua A, 10").put("lat",0).put("lon",0);
  JSONArray snapshot=new JSONArray().put(remote);
  db.applyDirectory(snapshot);
  long id=db.rows("SELECT id FROM clients WHERE directory_id!=''").get(0).getLong("id");
  long trip=db.saveSelection(0,0,"Entrega",Set.of(id));
  remote.put("address","Rua B, 20");
  db.applyDirectory(snapshot);
  assertEquals(2,db.activeClients().size());
  assertEquals("Rua B, 20",db.stops(trip).get(0).getString("address"));
  try{db.applyDirectory(new JSONArray().put(remote).put(remote));fail();}catch(JSONException expected){}
  db.restore(db.backup());
  db.applyDirectory(new JSONArray());
  assertEquals(local,db.activeClients().get(0).getLong("id"));
  assertEquals(1,db.activeClients().size());
  assertNotNull(db.stop(trip,id));
 }
 @Test public void selectedStopsAndArchivePreserveTripHistory() throws Exception {
  long a=client("Mercado A"),b=client("Mercado B"),c=client("Mercado C");
  long route=db.saveRoute("Manhã","");
  db.setRouteClient(route,a,1,4,0,0);db.setRouteClient(route,b,2,2,0,0);
  long trip=db.saveSelection(0,route,"Manhã",new LinkedHashSet<>(List.of(a,c)));
  assertEquals(2,db.stops(trip).size());assertNull(db.stop(trip,b));
  assertEquals(2,db.routeClients(route).size());
  db.beginVisit(trip,a);
  try{db.saveSelection(trip,0,"",Set.of(b));fail("Visita em andamento deve permanecer");}
  catch(IllegalStateException expected){}
  assertNotNull(db.stop(trip,a));assertNotNull(db.stop(trip,c));assertNull(db.stop(trip,b));
  db.saveSelection(trip,0,"",new LinkedHashSet<>(List.of(a,b)));
  assertNull(db.stop(trip,c));
  db.archiveClient(a);db.restore(db.backup());
  assertEquals(2,db.activeClients().size());
  assertEquals(1,db.routeClients(route).size());
  assertNotNull(db.stop(trip,a));
 }
 @Test public void operationSnapshotContainsOnlySelectedTrip() throws Exception {
  long client=client("Padaria"),trip=db.createTrip("Rota"),other=db.createTrip("Outra");
  db.addStop(trip,client);db.addStop(other,client);
  db.saveDriverVisit(trip,client,new int[]{4,3,1},new int[]{2,0,0},new int[3],"",false,"partial","Dinheiro",true,"2 broas","1 bolo",2850,1);
  android.location.Location gps=new android.location.Location("gps");
  gps.setLatitude(-23.5);gps.setLongitude(-46.5);gps.setTime(12345);
  JSONObject route=OperationSync.snapshot(db,db.trip(trip),gps);
  assertEquals(12345,route.getJSONObject("location").getLong("time"));
  assertEquals(1,route.getJSONArray("stops").length());
  JSONObject stop=route.getJSONArray("stops").getJSONObject(0);
  assertEquals("partial",stop.getString("status"));
  assertEquals("2 broas",stop.getString("missing"));
  assertEquals("1 bolo",stop.getString("returned"));
  assertEquals(2850,stop.getInt("cash"));
  assertEquals(4,stop.getInt("boxesLeft"));
  assertEquals(2,stop.getInt("boxesBack"));
  assertEquals(3,stop.getInt("tray25"));
  assertEquals(1,stop.getInt("tray30"));
  assertEquals(1,stop.getInt("night"));
 }
 @Test public void customerPdfsReadPartialVisitFromDatabase() throws Exception {
  long c=client("Padaria de exemplo"),t=db.createTrip("Teste");
  db.addStop(t,c);
  db.saveDriverVisit(t,c,new int[]{4,0,0},new int[]{2,0,0},new int[3],
      "",false,"partial","",false,"1 bauruzinho","2 bolos",0,-1);
  var items=List.of(new InvoiceParser.Item("Pão doce",3,250));
  long invoice=db.saveInvoice(t,c,"123",items);
  db.setInvoiceItemDelivered(db.invoiceItems(invoice).get(0).getLong("id"),2);
  db.setInvoiceConference(invoice,123456);
  JSONObject visit=db.visitReport(t,c);
  var report=DeliveryPdf.create(context,"Visita",List.of(visit));
   try(var doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(report)){
    String text=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc);
    assertFalse(text.matches("(?s).*Obs\\. da entrega:\\s*Sem observações.*"));
    assertFalse(text.contains("Pão doce"));
    assertFalse(text.contains("Conferência:"));
    for(String expected:List.of("Entrega parcial","1 bauruzinho","2 bolos","Deixei 4 caixas","Recolhi 2 caixas"))
     assertTrue(expected,text.contains(expected));
   }
  var sample=new java.io.File("build/reports/pdf-samples/visita-parcial.pdf");
  sample.getParentFile().mkdirs();
  java.nio.file.Files.copy(report.toPath(),sample.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
 }
 @Test public void backupBeforeReturnsPreservesMissingItems() throws Exception {
  long c=client("Padaria"),t=db.createTrip("Entrega");
  db.addStop(t,c);
  db.exec("UPDATE stops SET missing_items=? WHERE trip=?","2 broas",t);
  JSONObject old=new JSONObject(db.backup()).put("version",13);
  old.getJSONArray("stops").getJSONObject(0).remove("returned_items");
  old.getJSONArray("stops").getJSONObject(0).remove("load_confirmed");
  db.restore(old.toString());
  JSONObject stop=db.stop(t,c);
  assertEquals(0,stop.getInt("load_confirmed"));
  assertEquals("2 broas",stop.getString("missing_items"));
  assertEquals("",stop.getString("returned_items"));
 }
 @Test public void driverVisitSurvivesBackupAndUndo() throws Exception {
  long c=client("Padaria"),t=db.createTrip("Entrega");
  db.addStop(t,c);
  db.saveLoad(t,c,5,6,0);
  JSONObject before=db.visitState(t,c);
  db.saveDriverVisit(t,c,new int[]{4,6,0},new int[]{2,0,0},new int[]{5,6,0},
      "",false,"partial","Dinheiro",true,"2 pães","1 bolo",12550,1);
  db.restore(db.backup());
  JSONObject stop=db.stop(t,c);
  assertEquals("2 pães",stop.getString("missing_items"));
  assertEquals("1 bolo",stop.getString("returned_items"));
  assertEquals(12550,stop.getLong("cash_cents"));
  assertEquals(1,stop.getInt("night_trays"));
  assertEquals(4,containerTotal(t,"caixa","delivered"));
  assertEquals(2,containerTotal(t,"caixa","collected"));
  assertEquals(6,containerTotal(t,"tela25","delivered"));
  db.undoVisit(t,c,before);
  JSONObject restored=db.stop(t,c);
  assertEquals(0,restored.getLong("cash_cents"));
  assertEquals("",restored.getString("missing_items"));
  assertEquals("",restored.getString("returned_items"));
  assertEquals(-1,restored.getInt("night_trays"));
  assertEquals(0,containerTotal(t,"caixa","collected"));
  assertEquals(5,containerTotal(t,"caixa","loaded"));
 }
 @Test public void visitLedgerKeepsBalanceAndDoesNotDuplicate() throws Exception {
  long c=client("Padaria Central"),t=db.createTrip("Confeitaria");db.addStop(t,c);
  assertFalse(db.balances(c).get(1).optBoolean("known"));
  db.saveVisit(t,c,0,5,0,0,3,0,0,0,0,"Entreguei na portaria",true,"done");
  JSONObject tela25=db.balances(c).get(1);
  assertEquals("tela25",tela25.optString("container"));
  assertEquals(2,tela25.optInt("balance"));assertTrue(tela25.optBoolean("known"));
  db.saveVisit(t,c,0,5,0,0,3,0,0,0,0,"Entreguei na portaria",true,"done");
  assertEquals(2,db.balances(c).get(1).optInt("balance"));
  assertEquals(5,containerTotal(t,"tela25","delivered"));
  assertEquals(3,containerTotal(t,"tela25","collected"));
  JSONObject stop=db.stop(t,c);assertTrue(stop.optLong("delivered")>0);
  assertEquals(1,stop.optLong("invoice"));assertEquals("done",stop.optString("status"));
  assertEquals(1,db.invoiceCount(t));

 }
 @Test public void openingCountAndDivergenceAreRecorded() throws Exception {
  long c=client("Cliente com saldo inicial");
  assertFalse(db.balances(c).get(2).optBoolean("known"));
  db.setOpening(c,Containers.TELA30,4,"Contagem de janeiro");
  assertEquals(4,db.balances(c).get(2).optInt("balance"));
  String warning=db.confirmCount(c,Containers.TELA30,6,"Cheguei a 6 telas");
  assertTrue(warning.contains("sobram"));
  assertEquals(6,db.balances(c).get(2).optInt("balance"));
  assertEquals(6,db.balances(c).get(2).optLong("counted"));
  assertTrue(db.movements(c,20).size()>=3);
 }
 @Test public void routeTemplateStartsTripWithoutPaymentsAndKeepsOrder() throws Exception {
  long a=client("Cliente A"),b=client("Cliente Y"),t=db.createTrip("Pães frescos • Mauá");
  db.addStop(t,a);db.addStop(t,b);
  db.exec("UPDATE stops SET payment_method='PIX',paid_at=999,delivery_note='visitа antiga' WHERE trip=?",t);
  long route=db.saveTripAsRoute(t,"Pães frescos • Mauá");
  db.setRouteClient(route,a,1,3,0,0);db.setRouteClient(route,b,2,2,0,0);
  db.exec("UPDATE trips SET state='done' WHERE id=?",t);
  long next=db.startTripFromRoute(route,"Pães frescos • Mauá • nova saída");
  assertEquals("caixa,tela25,tela30",db.trip(next).optString("containers"));
  assertEquals(2,db.stops(next).size());
  for(JSONObject s:db.stops(next)){assertEquals(0,s.optLong("paid_at"));assertEquals("",s.optString("payment_method"));assertEquals("",s.optString("delivery_note"));assertEquals("pending",s.optString("status"));}
  assertEquals(3,db.routeClients(route).get(0).optInt("caixa"));
  db.saveVisit(next,a,5,0,0,0,0,0,3,0,0,"",false,"done");
  assertEquals(3,db.routeClients(route).get(0).optInt("caixa"));
  assertEquals(3,containerTotal(next,"caixa","loaded"));
  assertEquals(5,containerTotal(next,"caixa","delivered"));
 }
 @Test public void versionThreeBackupStillRestores() throws Exception {
  long c=client("Cliente antigo"),t=db.createTrip("Rota antiga");db.addStop(t,c);
  db.saveVisit(t,c,2,0,0,0,0,0,0,0,0,"",true,"done");
  JSONObject old=new JSONObject(db.backup()).put("version",3);
  old.remove("movements");old.remove("routes");old.remove("route_clients");
  db.restore(old.toString());
  assertEquals(1,db.rows("SELECT * FROM clients").size());
  assertEquals(0,db.rows("SELECT * FROM movements").size());
  assertEquals("pending",db.stops(t).get(0).optString("status"));
 }
 private long client(String name){return db.insert("clients",Store.values("name",name,"note","Portão lateral","lat",-23.6,"lon",-46.4));}
 @Test public void backupRestoresStopsAndPoints() throws Exception {
  long c=client("Marcelo"),t=db.createTrip("Segunda");db.addStop(t,c);
  db.exec("UPDATE stops SET delivered=123 WHERE trip=?",t);
  db.exec("UPDATE trips SET state='active' WHERE id=?",t);
  db.insert("points",Store.values("trip",t,"lat",-23.6,"lon",-46.4,"time",100,"accuracy",5,"segment",1));
  String backup=db.backup();client("Temporário");db.restore(backup);
  assertEquals(1,db.rows("SELECT * FROM clients").size());assertEquals(123,db.stops(t).get(0).optLong("delivered"));
  assertEquals("interrupted",db.trip(t).optString("state"));assertEquals(1,db.rows("SELECT * FROM points").size());
 }
 @Test public void invalidForeignKeyRollsBackEntireRestore() throws Exception {
  long c=client("Original"),t=db.createTrip("Original");db.addStop(t,c);
  JSONObject backup=new JSONObject(db.backup());backup.getJSONArray("stops").getJSONObject(0).put("client",99999);
  try{db.restore(backup.toString());fail("Should reject foreign key");}catch(Exception expected){}
  assertEquals("Original",db.rows("SELECT * FROM clients").get(0).optString("name"));assertEquals(c,db.stops(t).get(0).optLong("client"));
 }
 @Test public void movingStopsAndReusingDoesNotCopyDelivery() {
  long a=client("A"),b=client("B"),t=db.createTrip("Dia 1");db.addStop(t,a);db.addStop(t,a);db.addStop(t,b);
  assertEquals(2,db.stops(t).size());db.moveStop(db.stops(t).get(1).optLong("id"),-1);
  assertEquals(b,db.stops(t).get(0).optLong("client"));db.exec("UPDATE stops SET delivered=123 WHERE trip=?",t);
  db.exec("UPDATE trips SET state='done' WHERE id=?",t);long second=db.createTrip("Dia 2");
  for(JSONObject s:db.stops(t))db.addStop(second,s.optLong("client"));
  assertEquals(b,db.stops(second).get(0).optLong("client"));assertEquals(0,db.stops(second).get(0).optLong("delivered"));
 }
 @Test public void malformedBackupPreservesData() throws Exception {
  client("Preservado");try{db.restore("{}");fail();}catch(JSONException expected){}
  assertEquals(1,db.rows("SELECT * FROM clients").size());
 }
 @Test public void clientHistoryListsRouteDeliveryAndPayment() {
  long c=client("Cliente"),t=db.createTrip("Pães frescos • Mauá");db.addStop(t,c);
  db.saveStopDetails(db.stops(t).get(0).optLong("id"),"Portaria","PIX",true);
  db.exec("UPDATE stops SET delivered=777 WHERE trip=?",t);
  assertEquals(1,db.clientHistory(c).size());assertEquals("Pães frescos • Mauá",db.clientHistory(c).get(0).optString("trip_name"));
  assertEquals("PIX",db.clientHistory(c).get(0).optString("payment_method"));assertEquals(777,db.clientHistory(c).get(0).optLong("delivered"));
  assertEquals(t,db.clientHistory(c).get(0).optLong("trip_id"));assertEquals("Portaria",db.clientHistory(c).get(0).optString("delivery_note"));
 }
 @Test public void visitNoteCreatesStopAndAppearsInHistory() throws Exception {
  long c=client("Padaria Central"),t=db.createTrip("Rota");assertEquals(0,db.stops(t).size());
  db.visitNote(t,c,"Entreguei na portaria. Trazer dois pacotes de pães decorados.");
  List<JSONObject> s=db.stops(t);assertEquals(1,s.size());assertTrue(s.get(0).optLong("stopped_at")>0);assertEquals(0,s.get(0).optLong("delivered"));
  assertEquals("Entreguei na portaria. Trazer dois pacotes de pães decorados.",db.visitNotes(t).get(0).optString("note"));
  assertEquals(1,db.visitNotesAll().size());
  long[] stats=db.mapStats(t);assertEquals(0,stats[0]);assertEquals(1,stats[1]);assertEquals(0,stats[2]);
  db.exec("UPDATE stops SET delivered=7 WHERE trip=?",t);assertEquals(1,db.mapStats(t)[2]);
 }
 @Test public void versionTwoBackupWithoutStoppedAtStillRestores() throws Exception {
  long c=client("Cliente"),t=db.createTrip("Rota");db.addStop(t,c);
  String json=db.backup().replaceAll("\"version\": \\d+","\"version\": 2").replaceAll(",\\s*\"stopped_at\": 0","");
  db.restore(json);assertEquals(1,db.stops(t).size());assertEquals("Cliente",db.rows("SELECT * FROM clients").get(0).optString("name"));
 }
 @Test public void renamesAndDeletesItineraryWithItsChildren() throws Exception {
  long c=client("Cliente da saída"),t=db.createTrip("Confeitaria");db.addStop(t,c);
  db.insert("points",Store.values("trip",t,"lat",-23.6,"lon",-46.4,"time",100,"accuracy",5,"segment",1));
  db.saveVisit(t,c,2,0,0,0,0,0,0,0,0,"Deixando 2 caixas",false,"done");
  db.renameTrip(t,"Confeitaria renomeada");
  assertEquals("Confeitaria renomeada",db.trip(t).optString("name"));
  db.deleteTrip(t);
  assertNull("saída apagada",db.trip(t));
  assertEquals("sem paradas",0,db.stops(t).size());
  assertEquals("sem pontos",0,db.rows("SELECT * FROM points WHERE trip=?",""+t).size());
  assertEquals("sem movimentações",0,db.rows("SELECT * FROM movements WHERE trip=?",""+t).size());
  assertEquals("cliente preservado",1,db.rows("SELECT * FROM clients").size());
 }
 @Test public void renamesAndDeletesHabitualRouteKeepingHistory() throws Exception {
  long c=client("Cliente do modelo"),t=db.createTrip("Massas");db.addStop(t,c);
  long route=db.saveTripAsRoute(t,"Massas");
  db.renameRoute(route,"Massas • Ribeirão");
  assertEquals("Massas • Ribeirão",db.routes().get(0).optString("name"));
  db.deleteRoute(route);
  assertEquals("rota apagada",0,db.routes().size());
  assertEquals("sem clientes no modelo",0,db.rows("SELECT * FROM route_clients").size());
  assertNotNull("saída do histórico preservada",db.trip(t));
 }
 @Test public void renameRejectsEmptyAndDuplicateNames() throws Exception {
  long a=client("A"),b=client("B"),t1=db.createTrip("Rota A");db.addStop(t1,a);
  long t2=db.createTrip("Rota B");db.addStop(t2,b);
  try{db.renameTrip(t1,"  ");fail("nome vazio deveria falhar");}catch(IllegalArgumentException expected){}
  long r1=db.saveTripAsRoute(t1,"Modelo A"),r2=db.saveTripAsRoute(t2,"Modelo B");
  try{db.renameRoute(r2,"Modelo A");fail("nome repetido deveria falhar");}catch(IllegalArgumentException expected){}
  assertEquals("Modelo B",db.routes().get(1).optString("name"));
 }

 @Test public void versionSixBackupWithoutInvoiceTablesStillRestores() throws Exception {
  long c=client("Cliente do backup antigo"),t=db.createTrip("Confeitaria 19/11");db.addStop(t,c);
  db.saveVisit(t,c,2,0,0,0,0,0,0,0,0,"Deixando 2 caixas",false,"done");
  JSONObject old=new JSONObject(db.backup()).put("version",6);
  old.remove("invoices");old.remove("invoice_items");
  db.restore(old.toString());
  assertEquals(1,db.rows("SELECT * FROM clients").size());
  assertEquals(1,db.stops(t).size());
  assertEquals(0,db.rows("SELECT * FROM invoices").size());
 }

 @Test public void startingRouteFromTheFactoryKeepsOrder() throws Exception {
  long a=client("Primeiro"),b=client("Meio"),c=client("Último");
  long trip=db.createTrip("Confeitaria");db.addStop(trip,a);db.addStop(trip,b);db.addStop(trip,c);
  long route=db.saveTripAsRoute(trip,"Confeitaria");
  db.exec("UPDATE trips SET state='done' WHERE id=?",trip);
  long forward=db.startTripFromRoute(route,"Confeitaria",false);
  List<JSONObject> stops=db.stops(forward);
  assertEquals("Primeiro",stops.get(0).optString("name"));
  assertEquals("Último",stops.get(2).optString("name"));
  db.exec("UPDATE trips SET state='done' WHERE id=?",forward);
  long backward=db.startTripFromRoute(route,"Confeitaria",true);
  List<JSONObject> reversed=db.stops(backward);
  assertEquals("Último",reversed.get(0).optString("name"));
  assertEquals("Primeiro",reversed.get(2).optString("name"));
  String[] ends=db.tripEnds(backward);
  assertEquals("Último",ends[0]);
  assertEquals("Primeiro",ends[1]);
 }

 @Test public void stopOrderFollowsTheChosenStart() throws Exception {
  long a=client("Perto da fábrica"),b=client("Meio"),c=client("Longe da fábrica");
  long trip=db.createTrip("Massas");db.addStop(trip,a);db.addStop(trip,b);db.addStop(trip,c);
  db.setStopOrder(trip,List.of(c,b,a));
  List<JSONObject> stops=db.stops(trip);
  assertEquals("Longe da fábrica",stops.get(0).optString("name"));
  assertEquals("Perto da fábrica",stops.get(2).optString("name"));
  String[] ends=db.tripEnds(trip);
  assertEquals("Longe da fábrica",ends[0]);
  assertEquals("Perto da fábrica",ends[1]);
 }
}
