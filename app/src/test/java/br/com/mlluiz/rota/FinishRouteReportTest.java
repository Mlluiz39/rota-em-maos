package br.com.mlluiz.rota;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import java.io.File;
import java.lang.reflect.Method;
import java.util.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/**
 * Fim do roteiro de confeitaria: o app tem de fechar a saída e entregar o relatório
 * completo (todos os clientes, chegada, observações e pagamento) para compartilhamento.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class FinishRouteReportTest {
 private Context context;private Store db;

 @Before public void before(){
  context=RuntimeEnvironment.getApplication();
  context.deleteDatabase("routes.db");
  db=new Store(context);
 }
 @After public void after(){
  try{db.close();}catch(Exception ignored){}
  context.deleteDatabase("routes.db");
 }

 private long client(String name,double lat,double lon){return db.insert("clients",Store.values("name",name,"note","Confeitaria","lat",lat,"lon",lon,"address",""));}

 private void seed(){
  long a=client("Medalhão",-23.680,-46.460),b=client("Dona Lurdes",-23.681,-46.462),c=client("Boa Sorte",-23.682,-46.464);
  long trip=db.createTrip("Confeitaria");
  for(long id:new long[]{a,b,c})db.addStop(trip,id);
  long now=System.currentTimeMillis();
  db.exec("UPDATE stops SET delivered=?,stopped_at=?,payment_method='PIX',paid_at=? WHERE client=?",now,now-180000L,now,a);
  db.exec("UPDATE stops SET delivered=?,stopped_at=?,payment_method='Dinheiro',paid_at=0 WHERE client=?",now,now-120000L,b);
  db.exec("UPDATE stops SET delivered=?,stopped_at=?,payment_method='',paid_at=0 WHERE client=?",now,now-60000L,c);
  db.exec("UPDATE stops SET delivery_note='Deixando 4 caixas e recolhendo 2 caixas' WHERE client=?",a);
  db.exec("UPDATE stops SET delivery_note='Pagamento em dinheiro na próxima visita' WHERE client=?",b);
  db.exec("UPDATE stops SET delivery_note='Deixado 3 caixas e recolhido 0' WHERE client=?",c);
  db.exec("UPDATE trips SET state='active',started=? WHERE id=?",now,trip);
 }

 @Test public void finishingConfeitariaOffersCompleteReportForSharing() throws Exception {
  seed();
  ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup();
  MainActivity activity=controller.get();

  Method finish=MainActivity.class.getDeclaredMethod("finishTrip");
  finish.setAccessible(true);
  finish.invoke(activity);

  AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
  assertNotNull("pediu confirmação para finalizar",confirm);
  confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
  ShadowLooper.idleMainLooper();

  assertEquals("saída encerrada","done",db.trip(1).optString("state"));

  AlertDialog options=ShadowAlertDialog.getLatestAlertDialog();
  assertNotNull("ofereceu o relatório ao finalizar",options);
  assertEquals("Percurso finalizado!",String.valueOf(shadowOf(options).getTitle()));
  assertNotNull("opção de relatório do dia",shadowOf(options).getItems());
  assertEquals(2,shadowOf(options).getItems().length);
  shadowOf(options).clickOnItem(0);
  ShadowLooper.idleMainLooper();

  File report=awaitReport();
  assertNotNull("relatório do dia gerado no cache",report);
  assertTrue("arquivo com conteúdo",report.length()>1500);

  String text=pdfText(report);
  for(String name:new String[]{"Medalhão","Dona Lurdes","Boa Sorte"})assertTrue("contém "+name,text.contains(name));
  assertEquals("uma seção por saída",1,count(text,"CONFEITARIA"));
  assertTrue("PIX a conferir",text.contains("A conferir"));
  assertFalse("PIX não confirma recebimento",text.contains("Pago"));
  assertTrue("mostra pagamento pendente",text.contains("Pendente"));
  assertTrue("mostra forma de pagamento",text.contains("PIX")&&text.contains("Dinheiro"));
  assertTrue("mostra observação da entrega",text.contains("Obs. da entrega:"));
  assertTrue("mostra observação do cliente",text.contains("Obs. do cliente:"));
  assertTrue("mostra o horário de chegada quando difere da entrega",text.contains("Chegada:"));
  assertTrue("tem três clientes numerados",text.contains("1. Medalhão")&&text.contains("2. Dona Lurdes")&&text.contains("3. Boa Sorte"));

  Intent chooser=shadowOf(activity).getNextStartedActivity();
  assertNotNull("abriu o compartilhamento",chooser);
  assertEquals(Intent.ACTION_CHOOSER,chooser.getAction());
  assertTrue("abriu o compartilhamento",chooser.hasExtra(Intent.EXTRA_INTENT));
 }

 private int count(String text,String needle){
  int n=0,i=0;
  while((i=text.indexOf(needle,i))>=0){n++;i+=needle.length();}
  return n;
 }

 private File awaitReport() throws Exception {
  File dir=new File(context.getCacheDir(),"reports");
  long limit=System.currentTimeMillis()+15000;
  while(System.currentTimeMillis()<limit){
   ShadowLooper.idleMainLooper();
   File[] files=dir.listFiles();
   if(files!=null)for(File f:files)if(f.getName().endsWith(".pdf")&&f.length()>1000)return f;
   Thread.sleep(100);
  }
  return null;
 }

 private String pdfText(File file) throws Exception {
  try(com.tom_roush.pdfbox.pdmodel.PDDocument document=com.tom_roush.pdfbox.pdmodel.PDDocument.load(file)){
   return new com.tom_roush.pdfbox.text.PDFTextStripper().getText(document);
  }
 }
}
