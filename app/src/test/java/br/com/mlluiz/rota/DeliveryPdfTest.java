package br.com.mlluiz.rota;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import org.json.JSONObject;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)

public class DeliveryPdfTest {
 private JSONObject stop(String name,String note) throws Exception{return new JSONObject().put("name",name).put("note","Entrada pelo portão lateral. Procurar a recepção.").put("delivery_note",note).put("delivered",1794405600000L).put("payment_method","PIX").put("paid_at",1794405600000L);}
 private File sample(String name){File dir=new File("build/reports/pdf-samples");dir.mkdirs();return new File(dir,name);}
 @Test public void generatesSingleClientReportAndRestrictedShareUri() throws Exception {
  var context=RuntimeEnvironment.getApplication();
  File file=DeliveryPdf.create(context,"Entregas de quarta-feira",List.of(stop("Cliente de exemplo","Deixei os produtos com a responsável da loja. Entregar antes das 11h na próxima visita.")));
  byte[] data=Files.readAllBytes(file.toPath());assertTrue(data.length>500);assertEquals("%PDF",new String(data,0,4,java.nio.charset.StandardCharsets.US_ASCII));
  android.net.Uri uri=androidx.core.content.FileProvider.getUriForFile(context,context.getPackageName()+".files",file);
  assertEquals("content",uri.getScheme());assertEquals("application/pdf",context.getContentResolver().getType(uri));
  Files.copy(file.toPath(),sample("cliente-exemplo.pdf").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
 }
 @Test public void partialReportIncludesOldNoteAndDriverFields() throws Exception {
  JSONObject legacy=stop("Cliente A","Deixando e retirando 2 caixas, faltou 1 bauruzinho").put("status","partial");
  JSONObject current=stop("Cliente B","").put("status","partial").put("missing_items","2 broas")
      .put("cash_cents",2850).put("night_pickup",1).put("night_trays",1).put("embalagens",new org.json.JSONArray()
          .put(new JSONObject().put("container","caixa").put("kind","left").put("qty",4))
          .put(new JSONObject().put("container","caixa").put("kind","collected").put("qty",2)));
  File pdf=DeliveryPdf.create(RuntimeEnvironment.getApplication(),"Teste",List.of(legacy,current));
  try(var document=com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf)){
   String text=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(document);
   for(String expected:List.of("Entrega parcial","faltou 1 bauruzinho","Itens faltantes: 2 broas","28,50",
       "Deixei 4 caixas","Recolhi 2 caixas","Recolheu telas da noite? Sim"))assertTrue(expected,text.contains(expected));
   assertFalse(text.contains("concluída às"));
  }
 }
 @Test public void generatesLongReportWithoutDroppingLastClient() throws Exception {
  List<JSONObject> stops=new ArrayList<>();
  for(int i=1;i<=6;i++)stops.add(stop("Cliente de exemplo "+i,"Observação detalhada: confirmar quantidade e conferir a embalagem antes de sair. ".repeat(12)+"\nIdentificação: "+"X".repeat(200)));
  File pdf=sample("itinerario-exemplo.pdf");DeliveryPdf.write(RuntimeEnvironment.getApplication(),pdf,"Itinerário completo com observações extensas",stops);assertTrue(pdf.length()>1000);
  try(com.tom_roush.pdfbox.pdmodel.PDDocument document=com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf)){
   assertTrue(document.getNumberOfPages()>1);
   String text=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(document);assertTrue(text.contains("Cliente de exemplo 6"));assertTrue(text.contains("Identificação"));
  }
 }
 @Test public void singleTripReportShowsArrivalTime() throws Exception {
  JSONObject s=stop("Cliente com chegada","Entreguei na portaria");
  s.put("stopped_at",1794406320000L);
  File pdf=sample("cliente-chegada.pdf");
  DeliveryPdf.write(RuntimeEnvironment.getApplication(),pdf,"Confeitaria",List.of(s));
  try(com.tom_roush.pdfbox.pdmodel.PDDocument document=com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf)){
   String text=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(document);
   assertTrue(text.contains("Chegada:"));
  }
 }
 @Test public void dayReportHasOneSectionPerTripAndShowsArrivalTimes() throws Exception {
  List<JSONObject> trips=new ArrayList<>();
  JSONObject first=new JSONObject().put("name","Confeitaria").put("started",1794410340000L);
  first.put("stops",new org.json.JSONArray(List.of(
   stop("Fábrica","Saída do roteiro").put("stopped_at",1794410400000L),
   stop("Medalhão","Deixando 2 caixas e retirando 4"))));
  trips.add(first);
  JSONObject second=new JSONObject().put("name","1ª saída — Massas").put("started",1794428040000L);
  second.put("stops",new org.json.JSONArray(List.of(
   stop("Armazém","Deixando 5 telas de 30 e recolhendo as telas"))));
  trips.add(second);
  File pdf=sample("relatorio-dia-exemplo.pdf");
  DeliveryPdf.writeDay(RuntimeEnvironment.getApplication(),pdf,"18/11/2026",trips);
  assertTrue(pdf.length()>1000);
  try(com.tom_roush.pdfbox.pdmodel.PDDocument document=com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf)){
   String text=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(document);
   assertTrue(text.contains("Relatório consolidado de entregas"));
   assertTrue(text.contains("CONFEITARIA"));
   assertTrue(text.contains("MASSAS"));
   assertTrue(text.contains("Chegada:"));
   assertTrue(text.contains("Medalhão"));
   assertTrue(text.contains("Armazém"));
   assertTrue(text.contains("Obs. da entrega:"));
  }
 }
}
