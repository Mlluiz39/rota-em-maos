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
 @Test public void generatesLongReportWithoutDroppingLastClient() throws Exception {
  List<JSONObject> stops=new ArrayList<>();
  for(int i=1;i<=6;i++)stops.add(stop("Cliente de exemplo "+i,"Observação detalhada: confirmar quantidade e conferir a embalagem antes de sair. ".repeat(12)+"\nIdentificação: "+"X".repeat(200)));
  File pdf=sample("itinerario-exemplo.pdf");DeliveryPdf.write(RuntimeEnvironment.getApplication(),pdf,"Itinerário completo com observações extensas",stops);assertTrue(pdf.length()>1000);
  try(com.tom_roush.pdfbox.pdmodel.PDDocument document=com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf)){
   assertTrue(document.getNumberOfPages()>1);
   String text=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(document);assertTrue(text.contains("Cliente de exemplo 6"));assertTrue(text.contains("Identificação"));
  }
 }
}
